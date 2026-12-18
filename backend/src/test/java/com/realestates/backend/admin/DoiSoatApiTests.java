package com.realestates.backend.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.realestates.backend.admin.application.DoiSoatService;
import com.realestates.backend.admin.controller.DoiSoatController;
import com.realestates.backend.admin.controller.QuanTriPayloadReader;
import com.realestates.backend.admin.exception.AdminExceptionHandler;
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
import com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.infrastructure.InMemoryDoiSoatRepository;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanProperties;
import com.realestates.backend.wallet.infrastructure.payment.XuatNguonDoiSoatDocLapAdapter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/** S3-10 (UC-22): HTTP đối soát với cổng mô phỏng thật và kho trong bộ nhớ — 201/200, khop/co_sai_lech, export, 403. */
class DoiSoatApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant T0 = Instant.parse("2026-12-15T03:00:00Z");

    @TempDir
    Path thuMuc;

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private CongThanhToanMoPhongAdapter cong;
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
        CongThanhToanProperties props = new CongThanhToanProperties();
        props.setSimulatorStorePath(thuMuc.resolve("so-cong.json").toString());
        cong = new CongThanhToanMoPhongAdapter(props, Clock.fixed(T0, ZoneOffset.UTC));
        DoiSoatService service = new DoiSoatService(permission, new InMemoryDoiSoatRepository(), cong,
                new XuatNguonDoiSoatDocLapAdapter(), new InMemoryJobLeaseRepository(), Clock.fixed(T0, ZoneOffset.UTC));
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new DoiSoatController(service, cookieConfig, new QuanTriPayloadReader(new ObjectMapper())))
                .setControllerAdvice(new AuthSessionSecurityExceptionHandler(), new AuthExceptionHandler(),
                        new AdminExceptionHandler(), new GlobalApiExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(permission, cookieConfig))
                .build();
    }

    @Test
    @DisplayName("TS3-028/030 qua HTTP: 201 rồi 200 replay; nguồn đủ + sổ rỗng khop_hoan_toan; thiếu nguồn co_sai_lech; CSV; KDV 403")
    void doiSoatQuaHttp() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        String body = "{\"tuNgay\":\"2026-12-14\",\"denNgay\":\"2026-12-14\"}";

        cong.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.SAN_SANG, null);
        String json = mockMvc.perform(ghi(admin, "ds-khoa-1", body))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.loaiChay").value("thu_cong"))
                .andExpect(jsonPath("$.trangThai").value("khop_hoan_toan"))
                .andExpect(jsonPath("$.laMoPhong").value(true))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String id = JsonPath.read(json, "$.id");
        mockMvc.perform(ghi(admin, "ds-khoa-1", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mockMvc.perform(get("/api/admin/reconciliations/" + id + "/export").param("format", "csv").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("ma_thu_tien_cong,")));
        mockMvc.perform(get("/api/admin/reconciliations/" + id + "/export").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nhanMoPhong").value("[MÔ PHỎNG]"));

        cong.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.THIEU_NGUON, "[MÔ PHỎNG] Sổ cổng mất dữ liệu");
        mockMvc.perform(ghi(admin, "ds-khoa-2", body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trangThai").value("co_sai_lech"))
                .andExpect(jsonPath("$.trangThaiNguonCong").value("THIEU_NGUON"))
                .andExpect(jsonPath("$.danhSachSaiLech[0].loaiSaiLech").value("THIEU_NGUON_CONG"));

        mockMvc.perform(get("/api/admin/reconciliations").param("trangThai", "co_sai_lech").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1));
        mockMvc.perform(ghi(kdv, "ds-khoa-3", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(ghi(admin, "ds-khoa-4", "{\"tuNgay\":\"2026-12-14\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
    }

    @Test
    @DisplayName("Review #64 lần 4 (3): ghiChu chứa NUL ở đầu/giữa/cuối trả 400, không tạo phiên")
    void ghiChuChuaNulTra400() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        int i = 0;
        for (String ghiChu : List.of("\\u0000abc", "abc\\u0000def", "abc\\u0000")) {
            mockMvc.perform(ghi(admin, "ds-nul-khoa-" + i++,
                            "{\"tuNgay\":\"2026-12-14\",\"denNgay\":\"2026-12-14\",\"ghiChu\":\"" + ghiChu + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
        mockMvc.perform(get("/api/admin/reconciliations").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(0));
    }

    private MockHttpServletRequestBuilder ghi(Fixture nguoiGoi, String key, String body) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(nguoiGoi.cookie());
        return post("/api/admin/reconciliations/run")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .header("Idempotency-Key", key)
                .cookie(new Cookie(cookieConfig.getSessionCookieName(), nguoiGoi.cookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private Cookie phien(Fixture f) {
        return new Cookie(cookieConfig.getSessionCookieName(), f.cookie());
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
