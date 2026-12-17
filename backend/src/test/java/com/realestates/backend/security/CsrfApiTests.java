package com.realestates.backend.security;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.KIEM_DUYET_VIEN;
import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.NGUOI_DUNG;
import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.QUAN_TRI_VIEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CsrfApiTests extends BaoMatInMemorySupport {

    private static final Set<RequestMethod> GHI = Set.of(
            RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

    @Autowired private RequestMappingHandlerMapping requestMappingHandlerMapping;

    enum Loi {
        THIEU_TOKEN, THIEU_HEADER, THIEU_COOKIE, LECH_HEADER, SAI_CHU_KY, PHIEN_KHAC, THIEU_ORIGIN, ORIGIN_LA
    }

    // Lấy cả alias từ Spring. Auth công khai vẫn yêu cầu CSRF khi trình duyệt có cookie phiên.
    // SDD-20 miễn riêng callback cổng thanh toán vì xác thực bằng chữ ký, độc lập phiên trình duyệt.
    Stream<Arguments> cacYeuCauGhi() {
        return requestMappingHandlerMapping.getHandlerMethods().entrySet().stream()
                .filter(e -> e.getValue().getBeanType().getPackageName().startsWith("com.realestates.backend."))
                .flatMap(e -> {
                    var mapping = e.getKey();
                    var methods = mapping.getMethodsCondition().getMethods();
                    return mapping.getPatternValues().stream().flatMap(url -> GHI.stream()
                            .filter(m -> methods.isEmpty() || methods.contains(m))
                            .filter(m -> !(m == RequestMethod.POST && url.equals("/api/payments/webhook/{providerCode}")))
                            .flatMap(m -> Arrays.stream(Loi.values()).map(loi -> Arguments.of(m, url, loi))));
                });
    }

    @ParameterizedTest(name = "{0} {1} — {2}")
    @MethodSource("cacYeuCauGhi")
    void chanTruocController(RequestMethod method, String url, Loi loi) throws Exception {
        VaiTroTaiKhoan vaiTro = url.startsWith("/api/admin/") ? QUAN_TRI_VIEN
                : url.startsWith("/api/moderation/") ? KIEM_DUYET_VIEN : NGUOI_DUNG;
        var hienTai = taoPhien(vaiTro);
        String raw = hienTai.raw();
        String token = phien.issueSessionCsrfToken(raw);
        String origin = ORIGIN;
        String cookieCsrf = token;
        String headerCsrf = token;
        switch (loi) {
            case THIEU_TOKEN -> {
                cookieCsrf = null;
                headerCsrf = null;
            }
            case THIEU_HEADER -> headerCsrf = null;
            case THIEU_COOKIE -> cookieCsrf = null;
            case LECH_HEADER -> headerCsrf = phien.issueSessionCsrfToken(raw);
            case SAI_CHU_KY -> {
                // Giữ nguyên định dạng và dùng cùng giá trị giả ở cả hai nơi.
                int i = token.lastIndexOf('.') + 1;
                cookieCsrf = token.substring(0, i) + (token.charAt(i) == 'A' ? 'B' : 'A') + token.substring(i + 1);
                headerCsrf = cookieCsrf;
            }
            case PHIEN_KHAC -> {
                // Hai phiên còn hiệu lực của cùng tài khoản để phát hiện trường hợp chỉ ràng buộc theo user ID.
                var khac = moPhien(taiKhoan.findById(hienTai.id()).orElseThrow());
                cookieCsrf = phien.issueSessionCsrfToken(khac.raw());
                headerCsrf = cookieCsrf;
            }
            case THIEU_ORIGIN -> origin = null;
            case ORIGIN_LA -> origin = "https://localhost.example.test";
        }

        var req = yeuCau(method, url).cookie(new Cookie(cookies.getSessionCookieName(), raw));
        if (origin != null) {
            req.header(HttpHeaders.ORIGIN, origin);
        }
        if (cookieCsrf != null) {
            req.cookie(new Cookie(cookies.getCsrfCookieName(), cookieCsrf));
        }
        if (headerCsrf != null) {
            req.header(AuthSessionCookieConfig.CSRF_HEADER_NAME, headerCsrf);
        }
        mvc.perform(req)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("CSRF_KHONG_HOP_LE"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(kq -> assertThat(kq.getHandler()).isNull());
    }

    private AbstractMockHttpServletRequestBuilder<?> yeuCau(RequestMethod method, String template) throws IOException {
        String url = template.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
        if (url.equals("/api/images") || url.equals("/api/report-images")) {
            return multipart(HttpMethod.valueOf(method.name()), url)
                    .file(new MockMultipartFile("tep", "anh.png", "image/png", png()));
        }
        return request(HttpMethod.valueOf(method.name()), url)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType(MediaType.APPLICATION_JSON).content("{}");
    }
}
