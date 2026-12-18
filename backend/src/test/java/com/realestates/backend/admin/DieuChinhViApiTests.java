package com.realestates.backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.admin.application.DieuChinhViService;
import com.realestates.backend.admin.controller.DieuChinhViController;
import com.realestates.backend.admin.controller.QuanTriPayloadReader;
import com.realestates.backend.admin.exception.AdminExceptionHandler;
import com.realestates.backend.admin.infrastructure.InMemoryQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.wallet.infrastructure.InMemoryDieuChinhViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/** S3-08 (UC-24): HTTP điều chỉnh ví với kho trong bộ nhớ — mã 201/200 replay/400/403/409. Khóa thật ở PostgreSqlDieuChinhViTests. */
class DieuChinhViApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant T0 = Instant.parse("2026-12-15T03:00:00Z");

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private InMemoryQuanTriTaiKhoanRepository quanTriRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);
        cookieConfig = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookieConfig, "cookieSecure", true);
        ReflectionTestUtils.setField(cookieConfig, "sessionCookieName", AuthSessionCookieConfig.SESSION_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "sessionMaxAgeSeconds", AuthSessionCookieConfig.SESSION_MAX_AGE_SECONDS);
        ReflectionTestUtils.setField(cookieConfig, "csrfCookieName", AuthSessionCookieConfig.CSRF_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "sessionPersistent", true);
        CurrentPermissionAndCsrfService permission = new CurrentPermissionAndCsrfService(
                taiKhoanRepository, phienXacThucRepository, sessionLifecycleAdapter, List.of(ORIGIN));
        quanTriRepository = new InMemoryQuanTriTaiKhoanRepository(taiKhoanRepository);
        InMemoryGiaoDichViRepository giaoDich = new InMemoryGiaoDichViRepository();
        DieuChinhViService service = new DieuChinhViService(permission, quanTriRepository, new InMemoryViDienTuRepository(),
                giaoDich, new InMemoryDieuChinhViRepository(giaoDich), Clock.fixed(T0, ZoneOffset.UTC));
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new DieuChinhViController(service, cookieConfig, new QuanTriPayloadReader(new ObjectMapper())))
                .setControllerAdvice(new AuthSessionSecurityExceptionHandler(), new AuthExceptionHandler(),
                        new AdminExceptionHandler(), new GlobalApiExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(permission, cookieConfig))
                .build();
    }

    @Test
    @DisplayName("201 lần đầu, 200 replay cùng key, 409 trừ vượt số dư, 400 thiếu lý do, 403 KDV; lịch sử và audit đúng")
    void dieuChinhQuaHttp() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG);
        String url = "/api/admin/wallets/" + chu.id() + "/adjustments";
        String cong = "{\"chieuBienDong\":\"cong\",\"soTienVnd\":150000,\"lyDo\":\"Hoàn tiền thủ công\"}";

        mockMvc.perform(ghi(post(url), admin, "k-khoa-1", cong))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.soDuTruocVnd").value(0))
                .andExpect(jsonPath("$.soDuSauVnd").value(150000))
                .andExpect(jsonPath("$.laBuThietHai").value(false))
                .andExpect(jsonPath("$.nguoiThucHienId").value(admin.id().toString()));
        mockMvc.perform(ghi(post(url), admin, "k-khoa-1", cong))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuSauVnd").value(150000));
        mockMvc.perform(ghi(post(url), admin, "k-khoa-2",
                        "{\"chieuBienDong\":\"tru\",\"soTienVnd\":150001,\"lyDo\":\"Thu hồi cộng nhầm\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("SO_DU_KHONG_DU"));
        mockMvc.perform(ghi(post(url), admin, "k-khoa-3", "{\"chieuBienDong\":\"cong\",\"soTienVnd\":1000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mockMvc.perform(ghi(post(url), admin, "k-khoa-nul",
                        "{\"chieuBienDong\":\"cong\",\"soTienVnd\":1000,\"lyDo\":\"Lý do\\u0000thử\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mockMvc.perform(ghi(post(url), kdv, "k-khoa-4", cong))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        mockMvc.perform(get(url).cookie(new Cookie(cookieConfig.getSessionCookieName(), admin.cookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].lyDo").value("Hoàn tiền thủ công"));
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("dieu_chinh_vi");
    }

    private MockHttpServletRequestBuilder ghi(MockHttpServletRequestBuilder b, Fixture nguoiGoi, String key, String body) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(nguoiGoi.cookie());
        return b.header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .header("Idempotency-Key", key)
                .cookie(new Cookie(cookieConfig.getSessionCookieName(), nguoiGoi.cookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private Fixture tao(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "u-" + id + "@example.test", "Người thử", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, T0, T0, T0));
        String rawCookie = "sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), id, sessionLifecycleAdapter.hashSessionCookie(rawCookie), 0L, T0, null, null,
                UUID.randomUUID(), "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                T0.plusSeconds(3600), "v1", 0L, null, null, false));
        return new Fixture(id, rawCookie);
    }

    private record Fixture(UUID id, String cookie) {
    }
}
