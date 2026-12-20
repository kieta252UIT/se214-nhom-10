package com.realestates.backend.wallet.infrastructure.payment.payos;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Máy chủ payOS giả chạy tại 127.0.0.1 cho test: tạo link, tra cứu link, ký webhook bằng checksum key. */
public final class PayosGia implements AutoCloseable {

    public static final String CLIENT_ID = "client-test";
    public static final String API_KEY = "api-key-test";
    public static final String CHECKSUM_KEY = "checksum-key-test";

    private static final ObjectMapper JSON = new ObjectMapper();

    public record Link(long orderCode, long amount, String id, String description, long expiredAt,
                       String returnUrl, String cancelUrl) {
    }

    private final HttpServer server;
    private final Map<String, Link> theoId = new ConcurrentHashMap<>();
    private final Map<Long, Link> theoOrderCode = new ConcurrentHashMap<>();
    private final Map<String, String> trangThai = new ConcurrentHashMap<>();
    private final Map<String, String> thuLuc = new ConcurrentHashMap<>();
    private final List<String> loi = new ArrayList<>();
    private volatile int soLanTao;
    private volatile int soLanTraCuu;
    private volatile int httpLoi;

    public PayosGia() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        server.createContext("/v2/payment-requests", this::xuLy);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public int soLanTao() {
        return soLanTao;
    }

    public int soLanTraCuu() {
        return soLanTraCuu;
    }

    /** Lỗi xác thực phía payOS giả (sai khóa, sai chữ ký yêu cầu): test phải thấy danh sách này rỗng. */
    public List<String> loi() {
        return List.copyOf(loi);
    }

    public Link linkTheoOrderCode(long orderCode) {
        return theoOrderCode.get(orderCode);
    }

    public Link linkDuyNhat() {
        if (theoId.size() != 1) {
            throw new IllegalStateException("payOS giả đang có " + theoId.size() + " link");
        }
        return theoId.values().iterator().next();
    }

    public void datTrangThai(String id, String status, String transactionDateTime) {
        trangThai.put(id, status);
        if (transactionDateTime != null) {
            thuLuc.put(id, transactionDateTime);
        }
    }

    /** Mọi lời gọi sau đó nhận mã HTTP này; 0 để trở lại bình thường. */
    public void datHttpLoi(int status) {
        httpLoi = status;
    }

    public String webhookDaThu(Link link, long amount, String transactionDateTime) {
        ObjectNode data = JSON.createObjectNode();
        data.put("orderCode", link.orderCode());
        data.put("amount", amount);
        data.put("description", link.description());
        data.put("accountNumber", "12345678");
        data.put("reference", "TF" + link.orderCode());
        data.put("transactionDateTime", transactionDateTime);
        data.put("currency", "VND");
        data.put("paymentLinkId", link.id());
        data.put("code", "00");
        data.put("desc", "Thành công");
        data.put("counterAccountBankId", "");
        data.putNull("counterAccountName");
        return webhook(data, CHECKSUM_KEY);
    }

    public static String webhook(JsonNode data, String checksumKey) {
        ObjectNode goc = JSON.createObjectNode();
        goc.put("code", "00");
        goc.put("desc", "success");
        goc.put("success", true);
        goc.set("data", data);
        goc.put("signature", ChuKyPayos.hmacHex(checksumKey, ChuKyPayos.chuoiKyDuLieu(data)));
        return goc.toString();
    }

    private void xuLy(HttpExchange ex) throws IOException {
        try {
            if (httpLoi != 0) {
                tra(ex, httpLoi, "{\"code\":\"500\",\"desc\":\"loi\"}");
                return;
            }
            if (!CLIENT_ID.equals(ex.getRequestHeaders().getFirst("x-client-id"))
                    || !API_KEY.equals(ex.getRequestHeaders().getFirst("x-api-key"))) {
                loi.add("sai khóa truy cập");
                tra(ex, 401, "{\"code\":\"401\",\"desc\":\"Unauthorized\"}");
                return;
            }
            String path = ex.getRequestURI().getPath();
            if ("POST".equals(ex.getRequestMethod()) && "/v2/payment-requests".equals(path)) {
                tao(ex);
            } else if ("GET".equals(ex.getRequestMethod())) {
                traCuu(ex, path.substring(path.lastIndexOf('/') + 1));
            } else {
                tra(ex, 404, "{\"code\":\"404\",\"desc\":\"not found\"}");
            }
        } finally {
            ex.close();
        }
    }

    private void tao(HttpExchange ex) throws IOException {
        soLanTao++;
        JsonNode b = JSON.readTree(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        long orderCode = b.get("orderCode").longValue();
        long amount = b.get("amount").longValue();
        String description = b.get("description").asString();
        String returnUrl = b.get("returnUrl").asString();
        String cancelUrl = b.get("cancelUrl").asString();
        String mongDoi = ChuKyPayos.hmacHex(CHECKSUM_KEY, "amount=" + amount + "&cancelUrl=" + cancelUrl
                + "&description=" + description + "&orderCode=" + orderCode + "&returnUrl=" + returnUrl);
        if (!mongDoi.equals(b.get("signature").asString())) {
            loi.add("sai chữ ký yêu cầu tạo link");
            tra(ex, 200, "{\"code\":\"201\",\"desc\":\"Mã kiểm tra(signature) không hợp lệ\"}");
            return;
        }
        if (description.length() > 9) {
            loi.add("mô tả dài hơn 9 ký tự");
        }
        if (theoOrderCode.containsKey(orderCode)) {
            tra(ex, 200, "{\"code\":\"231\",\"desc\":\"Đơn thanh toán đã tồn tại\"}");
            return;
        }
        String id = String.format("%032x", orderCode);
        Link link = new Link(orderCode, amount, id, description, b.get("expiredAt").longValue(), returnUrl, cancelUrl);
        theoId.put(id, link);
        theoOrderCode.put(orderCode, link);
        trangThai.put(id, "PENDING");
        ObjectNode data = JSON.createObjectNode();
        data.put("bin", "970422");
        data.put("accountNumber", "12345678");
        data.put("amount", amount);
        data.put("description", description);
        data.put("orderCode", orderCode);
        data.put("currency", "VND");
        data.put("paymentLinkId", id);
        data.put("status", "PENDING");
        data.put("checkoutUrl", "https://pay.payos.vn/web/" + id);
        data.put("qrCode", "000201");
        tra(ex, 200, boc(data));
    }

    private void traCuu(HttpExchange ex, String idHoacOrderCode) throws IOException {
        soLanTraCuu++;
        Link link = theoId.get(idHoacOrderCode);
        if (link == null && idHoacOrderCode.matches("[0-9]+")) {
            link = theoOrderCode.get(Long.parseLong(idHoacOrderCode));
        }
        if (link == null) {
            tra(ex, 200, "{\"code\":\"101\",\"desc\":\"Không tìm thấy đơn thanh toán\"}");
            return;
        }
        String status = trangThai.get(link.id());
        boolean daThu = "PAID".equals(status);
        ObjectNode data = JSON.createObjectNode();
        data.put("id", link.id());
        data.put("orderCode", link.orderCode());
        data.put("amount", link.amount());
        data.put("amountPaid", daThu ? link.amount() : 0);
        data.put("amountRemaining", daThu ? 0 : link.amount());
        data.put("status", status);
        data.put("createdAt", "2026-12-20T03:00:00.000Z");
        var giaoDich = data.putArray("transactions");
        if (daThu) {
            ObjectNode t = giaoDich.addObject();
            t.put("reference", "TF" + link.orderCode());
            t.put("amount", link.amount());
            t.put("transactionDateTime", thuLuc.get(link.id()));
        }
        tra(ex, 200, boc(data));
    }

    private static String boc(ObjectNode data) {
        ObjectNode goc = JSON.createObjectNode();
        goc.put("code", "00");
        goc.put("desc", "success");
        goc.set("data", data);
        goc.put("signature", ChuKyPayos.hmacHex(CHECKSUM_KEY, ChuKyPayos.chuoiKyDuLieu(data)));
        return goc.toString();
    }

    private static void tra(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
