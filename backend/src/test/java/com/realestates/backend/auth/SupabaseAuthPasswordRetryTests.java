package com.realestates.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.InvalidCredentialsException;
import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.auth.infrastructure.SupabaseAuthRestClientAdapter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SupabaseAuthPasswordRetryTests {

    private static final String SUCCESS = """
            {"access_token":"access","refresh_token":"refresh",
             "user":{"id":"bd057c57-dfc5-48dd-944a-e7cd9bbfbba1","email":"login@example.com"}}
            """;

    private HttpServer server;
    private final List<Integer> clientPorts = new CopyOnWriteArrayList<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    private SupabaseAuthRestClientAdapter startServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Thread::startVirtualThread);
        server.createContext("/auth/v1/token", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                clientPorts.add(exchange.getRemoteAddress().getPort());
                requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getQuery());
                // Nếu handler không gửi header, đóng kết nối ngay sau khi đọc hết POST.
                handler.handle(exchange);
            }
        });
        server.start();
        var properties = new SupabaseAuthProperties();
        properties.setUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setAnonKey("test-only");
        properties.setAuthReadTimeoutMs(1000);
        return new SupabaseAuthRestClientAdapter(properties);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    @Test
    void retriesOnNewConnectionWhenReusedConnectionClosesBeforeStatus() throws IOException {
        var adapter = startServer(exchange -> {
            if (requests.size() != 2) {
                respond(exchange, 200, SUCCESS);
            }
        });

        for (int i = 0; i < 3; i++) {
            assertThat(adapter.authenticateWithPassword("login@example.com", "test").accessToken())
                    .isEqualTo("access");
        }
        assertThat(requests).hasSize(4).containsOnly("POST grant_type=password");
        assertThat(clientPorts.get(1)).isEqualTo(clientPorts.get(0));
        assertThat(clientPorts.get(2)).isNotEqualTo(clientPorts.get(1));
    }

    @Test
    void stopsAfterTwoClosedConnections() throws IOException {
        var adapter = startServer(exchange -> {});
        assertThatThrownBy(() -> adapter.authenticateWithPassword("login@example.com", "test"))
                .isInstanceOf(AuthProviderUnavailableException.class);
        assertThat(requests).containsExactly("POST grant_type=password", "POST grant_type=password");
    }

    @Test
    void doesNotRetryServerError() throws IOException {
        var adapter = startServer(exchange -> respond(exchange, 500, "{}"));
        assertThatThrownBy(() -> adapter.authenticateWithPassword("login@example.com", "test"))
                .isInstanceOf(AuthProviderUnavailableException.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void doesNotRetryInvalidCredentials() throws IOException {
        var adapter = startServer(exchange -> respond(exchange, 400, "{\"error_code\":\"invalid_credentials\"}"));
        assertThatThrownBy(() -> adapter.authenticateWithPassword("login@example.com", "wrong"))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void doesNotRetryIncompleteBodyAfterHttpStatus() throws IOException {
        var adapter = startServer(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
        });
        assertThatThrownBy(() -> adapter.authenticateWithPassword("login@example.com", "test"))
                .isInstanceOf(AuthProviderUnavailableException.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void doesNotRetryReadTimeout() throws IOException {
        var release = new CountDownLatch(1);
        var adapter = startServer(exchange -> {
            try {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertThatThrownBy(() -> adapter.authenticateWithPassword("login@example.com", "test"))
                    .isInstanceOf(AuthProviderUnavailableException.class)
                    .hasRootCauseInstanceOf(SocketTimeoutException.class);
            assertThat(requests).hasSize(1);
        } finally {
            release.countDown();
        }
    }

    @Test
    void doesNotRetryRefreshOnClosedConnection() throws IOException {
        var adapter = startServer(exchange -> {});
        assertThatThrownBy(() -> adapter.refreshSessionToken("test-refresh"))
                .isInstanceOf(AuthProviderUnavailableException.class);
        assertThat(requests).containsExactly("POST grant_type=refresh_token");
    }
}
