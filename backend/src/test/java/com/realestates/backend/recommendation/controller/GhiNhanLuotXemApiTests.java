package com.realestates.backend.recommendation.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.recommendation.application.TuongTacApplicationService;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class GhiNhanLuotXemApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant NOW = Instant.parse("2026-11-24T10:00:00Z");

    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private InMemoryKiemTraTinChoGoiYAdapter kiemTraTinAdapter;
    private InMemoryLichSuXemRepository lichSuXemRepository;
    private MockMvc mockMvc;

    private UUID tinCongKhaiId;
    private UUID tinChoDuyetId;
    private UUID tinChuKhoaId;

    @BeforeEach
    void setUp() {
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);
        cookieConfig = taoCookieConfig();
        CurrentPermissionAndCsrfService permissionAndCsrfService = new CurrentPermissionAndCsrfService(
                taiKhoanRepository, phienXacThucRepository, sessionLifecycleAdapter, List.of(ORIGIN));

        kiemTraTinAdapter = new InMemoryKiemTraTinChoGoiYAdapter();
        kiemTraTinAdapter.clear();
        tinCongKhaiId = UUID.randomUUID();
        tinChoDuyetId = UUID.randomUUID();
        tinChuKhoaId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCongKhaiId, UUID.randomUUID(), "Tin công khai", "Mô tả", "ban", "can_ho",
                new BigDecimal("1500000000"), "vnd_tong", new BigDecimal("1500000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                NOW, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinChoDuyetId, UUID.randomUUID(), "Tin chờ duyệt", "Mô tả", "ban", "can_ho",
                new BigDecimal("1500000000"), "vnd_tong", new BigDecimal("1500000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                NOW, null, "cho_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinChuKhoaId, UUID.randomUUID(), "Tin chủ bị khóa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1500000000"), "vnd_tong", new BigDecimal("1500000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                NOW, null, "da_duyet", "bi_khoa", false));

        lichSuXemRepository = new InMemoryLichSuXemRepository(kiemTraTinAdapter);
        TuongTacApplicationService service = new TuongTacApplicationService(
                permissionAndCsrfService, lichSuXemRepository, kiemTraTinAdapter, Clock.fixed(NOW, ZoneOffset.UTC));

        mockMvc = MockMvcBuilders.standaloneSetup(new LuotXemTinController(service, cookieConfig))
                .setControllerAdvice(
                        new ListingExceptionHandler(),
                        new AuthExceptionHandler(),
                        new AuthSessionSecurityExceptionHandler(),
                        new GlobalApiExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(permissionAndCsrfService, cookieConfig))
                .build();
    }

    @Test
    @DisplayName("Review Point 6: Khách chưa đăng nhập gọi POST /api/listings/{id}/views trả 401")
    void khachTraVe401() throws Exception {
        String csrf = sessionLifecycleAdapter.issueAnonymousCsrfToken();
        mockMvc.perform(post("/api/listings/{listingId}/views", tinCongKhaiId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrf)
                        .cookie(new Cookie(cookieConfig.getCsrfCookieName(), csrf)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
    }

    @Test
    @DisplayName("Review Point 6: KDV và QTV gọi POST /api/listings/{id}/views trả 403")
    void kdvVaQtvTraVe403() throws Exception {
        Fixture kdv = taoPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        mockMvc.perform(withAuth(post("/api/listings/{listingId}/views", tinCongKhaiId), kdv.rawSessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        Fixture qtv = taoPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        mockMvc.perform(withAuth(post("/api/listings/{listingId}/views", tinCongKhaiId), qtv.rawSessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
    }

    @Test
    @DisplayName("Review Point 6: Tin không tồn tại hoặc không công khai (BR-01) trả 404 KHONG_TIM_THAY và không ghi lịch sử")
    void tinKhongCongKhaiTraVe404KhongTimThay() throws Exception {
        Fixture nguoiDung = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID khongTonTai = UUID.randomUUID();

        for (UUID tinKhongHopLe : List.of(khongTonTai, tinChoDuyetId, tinChuKhoaId)) {
            mockMvc.perform(withAuth(post("/api/listings/{listingId}/views", tinKhongHopLe), nguoiDung.rawSessionCookie()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        }

        assertThat(lichSuXemRepository.findByTaiKhoanId(nguoiDung.taiKhoan().getId())).isEmpty();
    }

    @Test
    @DisplayName("Review Point 6: Người dùng xem tin công khai hợp lệ trả 200 và ghi nhận lịch sử")
    void nguoiDungXemTinCongKhaiTraVe200() throws Exception {
        Fixture nguoiDung = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);

        mockMvc.perform(withAuth(post("/api/listings/{listingId}/views", tinCongKhaiId), nguoiDung.rawSessionCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true));

        assertThat(lichSuXemRepository.findByTaiKhoanId(nguoiDung.taiKhoan().getId()))
                .hasSize(1)
                .allSatisfy(ls -> assertThat(ls.tinId()).isEqualTo(tinCongKhaiId));
    }

    private MockHttpServletRequestBuilder withAuth(MockHttpServletRequestBuilder builder, String rawSessionCookie) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(rawSessionCookie);
        return builder
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .cookie(
                        new Cookie(cookieConfig.getSessionCookieName(), rawSessionCookie),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf)
                );
    }

    private Fixture taoPhien(VaiTroTaiKhoan vaiTro) {
        UUID userId = UUID.randomUUID();
        TaiKhoan taiKhoan = TaiKhoan.khoiPhucTuLuuTru(
                userId,
                UUID.randomUUID(),
                vaiTro.name().toLowerCase() + "+" + userId + "@example.test",
                "Người thử",
                "0900000000",
                vaiTro,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L,
                "san_sang",
                NOW,
                NOW,
                NOW
        );
        taiKhoanRepository.save(taiKhoan);
        String rawSessionCookie = sessionLifecycleAdapter.generateRawSessionCookie();
        PhienXacThuc phien = PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(),
                userId,
                sessionLifecycleAdapter.hashSessionCookie(rawSessionCookie),
                0L,
                NOW,
                UUID.randomUUID(),
                "cipher-access".getBytes(StandardCharsets.UTF_8),
                "cipher-refresh".getBytes(StandardCharsets.UTF_8),
                NOW.plusSeconds(3600),
                "v1"
        );
        phienXacThucRepository.save(phien);
        return new Fixture(taiKhoan, rawSessionCookie);
    }

    private static AuthSessionCookieConfig taoCookieConfig() {
        AuthSessionCookieConfig config = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(config, "cookieSecure", true);
        ReflectionTestUtils.setField(config, "sessionCookieName", AuthSessionCookieConfig.SESSION_COOKIE_NAME);
        ReflectionTestUtils.setField(config, "sessionMaxAgeSeconds", AuthSessionCookieConfig.SESSION_MAX_AGE_SECONDS);
        ReflectionTestUtils.setField(config, "csrfCookieName", AuthSessionCookieConfig.CSRF_COOKIE_NAME);
        ReflectionTestUtils.setField(config, "sessionPersistent", true);
        return config;
    }

    private record Fixture(TaiKhoan taiKhoan, String rawSessionCookie) {}
}
