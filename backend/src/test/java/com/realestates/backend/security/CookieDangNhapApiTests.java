package com.realestates.backend.security;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.NGUOI_DUNG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.SupabaseAuthenticatedSession;
import com.realestates.backend.config.AuthSessionCookieConfig;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.TestPropertySource;

class CookieDangNhapApiTests extends CookieDangNhapSupport {

    @Test
    void cookieHttpsBatSecure() throws Exception {
        kiemTraCookieDangNhap(true);
    }
}

// Trên HTTP local không dùng tiền tố __Host- vì trình duyệt yêu cầu Secure cho tiền tố này.
@TestPropertySource(properties = {
        "app.security.cookie-secure=false",
        "app.security.session-cookie-name=local_session",
        "app.security.csrf-cookie-name=local_csrf"
})
class CookieDangNhapHttpLocalTests extends CookieDangNhapSupport {

    @Test
    void cookieHttpLocalVanCoHttpOnlyVaSameSite() throws Exception {
        kiemTraCookieDangNhap(false);
    }
}

abstract class CookieDangNhapSupport extends BaoMatInMemorySupport {

    void kiemTraCookieDangNhap(boolean secure) throws Exception {
        var tk = taiKhoan.findById(taoPhien(NGUOI_DUNG).id()).orElseThrow();
        String matKhauThu = UUID.randomUUID().toString();
        when(supabase.authenticateWithPassword(tk.getEmail(), matKhauThu))
                .thenReturn(new SupabaseAuthenticatedSession(tk.getSupabaseAuthUserId(), tk.getEmail(),
                        true, UUID.randomUUID(), UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                        Instant.now().plusSeconds(3600), tk.getHoTen(), tk.getSoDienThoai()));

        var csrf = mvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        var cookieCsrf = MockCookie.parse(csrf.getHeader(HttpHeaders.SET_COOKIE));
        var response = mvc.perform(post("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .cookie(cookieCsrf)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME,
                                json.readTree(csrf.getContentAsByteArray()).path("csrfToken").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("email", tk.getEmail(), "matKhau", matKhauThu))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taiKhoan.id").value(tk.getId().toString()))
                .andReturn().getResponse();

        var phienDangNhap = response.getHeaders(HttpHeaders.SET_COOKIE).stream()
                .map(MockCookie::parse)
                .filter(c -> c.getName().equals(cookies.getSessionCookieName()))
                .toList();
        assertThat(phienDangNhap).hasSize(1);
        var cookie = phienDangNhap.getFirst();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.getSecure()).isEqualTo(secure);
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.getDomain()).isNull();
        mvc.perform(get("/api/me").cookie(cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(tk.getId().toString()));
    }
}
