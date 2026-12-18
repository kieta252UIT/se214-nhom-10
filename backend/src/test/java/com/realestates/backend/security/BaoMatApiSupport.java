package com.realestates.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.application.SupabaseAuthPort;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@TestPropertySource(properties = {
        "app.map.mode=sandbox",
        "app.security.allowed-origins=https://localhost",
        "app.security.cookie-secure=true",
        "supabase.url=http://127.0.0.1:1",
        "supabase.anon-key=unused-in-tests"
})
abstract class BaoMatApiSupport {

    static final String ORIGIN = "https://localhost";

    enum NguoiGoi {
        KHACH(null),
        NGUOI_DUNG(VaiTroTaiKhoan.NGUOI_DUNG),
        KIEM_DUYET_VIEN(VaiTroTaiKhoan.KIEM_DUYET_VIEN),
        QUAN_TRI_VIEN(VaiTroTaiKhoan.QUAN_TRI_VIEN);

        final VaiTroTaiKhoan vaiTro;

        NguoiGoi(VaiTroTaiKhoan vaiTro) {
            this.vaiTro = vaiTro;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthSessionCookieConfig cookies;
    @Autowired AuthBrowserSessionLifecyclePort phien;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository khoPhien;
    @Autowired CurrentPermissionAndCsrfService quyen;
    @Autowired TinDangService dangTin;
    @Autowired GuiBaoCaoViPhamService guiBaoCao;
    @MockitoBean SupabaseAuthPort supabase;

    <B extends AbstractMockHttpServletRequestBuilder<B>> B voiPhien(B request, String raw) {
        return raw == null ? request : request.cookie(new Cookie(cookies.getSessionCookieName(), raw));
    }

    // Khách cũng cần cặp CSRF hợp lệ để kiểm được 401 của nghiệp vụ sau bộ lọc.
    <B extends AbstractMockHttpServletRequestBuilder<B>> B ghi(B request, String raw) {
        String csrf = raw == null ? phien.issueAnonymousCsrfToken() : phien.issueSessionCsrfToken(raw);
        return voiPhien(request, raw)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .cookie(new Cookie(cookies.getCsrfCookieName(), csrf))
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf);
    }

    MockHttpServletRequestBuilder ghiJson(MockHttpServletRequestBuilder request, String raw, Object body) {
        return ghi(request, raw).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }

    void kiemTraQuyen(MockHttpServletRequestBuilder request, NguoiGoi nguoiGoi,
                       NguoiGoi choPhep, int thanhCong) throws Exception {
        ResultActions ketQua = mvc.perform(request);
        if (nguoiGoi == NguoiGoi.KHACH) {
            ketQua.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        } else if (nguoiGoi != choPhep) {
            ketQua.andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        } else {
            ketQua.andExpect(status().is(thanhCong));
        }
    }

    void docAnh(String url, String raw, boolean duocDoc) throws Exception {
        ResultActions ketQua = mvc.perform(voiPhien(get(url), raw))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(kq -> assertThat(kq.getResponse().getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.COOKIE));
        if (duocDoc) {
            ketQua.andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(content().bytes(png()));
        } else {
            ketQua.andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        }
    }

    static byte[] png() throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
