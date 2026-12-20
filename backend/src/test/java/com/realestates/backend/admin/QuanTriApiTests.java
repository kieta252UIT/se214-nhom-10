package com.realestates.backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.realestates.backend.admin.application.QuanTriTaiKhoanService;
import com.realestates.backend.admin.application.TaoTaiKhoanService;
import com.realestates.backend.admin.infrastructure.InMemoryYDinhTaoTaiKhoanRepository;
import com.realestates.backend.auth.application.SupabaseAuthPort;
import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import org.mockito.Mockito;
import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.admin.controller.KdvYeuCauKhoaController;
import com.realestates.backend.admin.controller.QuanTriPayloadReader;
import com.realestates.backend.admin.controller.QuanTriTaiKhoanController;
import com.realestates.backend.admin.controller.QuanTriYeuCauKhoaController;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.SuKienViPhamRow;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaRow;
import com.realestates.backend.admin.exception.AdminExceptionHandler;
import com.realestates.backend.admin.infrastructure.InMemoryQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.auth.exception.UnauthenticatedSessionException;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * Kiểm thử API nhánh Quản trị (S2-07, S2-09; UC-14b, UC-15/16, UC-17, UC-18) với kho trong bộ nhớ.
 * Truy vết TSP-S2: TS2-038..TS2-059. Khóa dòng/ACID thật nằm ở PostgreSqlQuanTriTests.
 */
class QuanTriApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant T0 = Instant.parse("2026-11-28T03:00:00Z");

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private CurrentPermissionAndCsrfService permissionAndCsrfService;
    private InMemoryQuanTriTaiKhoanRepository quanTriRepository;
    private MockMvc mockMvc;
    private SupabaseAuthPort provider;

    @BeforeEach
    void setUp() {
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);
        cookieConfig = taoCookieConfig();
        permissionAndCsrfService = new CurrentPermissionAndCsrfService(
                taiKhoanRepository, phienXacThucRepository, sessionLifecycleAdapter, List.of(ORIGIN)
        );
        quanTriRepository = new InMemoryQuanTriTaiKhoanRepository(taiKhoanRepository);
        Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
        QuanTriTaiKhoanService taiKhoanService =
                new QuanTriTaiKhoanService(permissionAndCsrfService, quanTriRepository, taiKhoanRepository, clock);
        YeuCauKhoaService yeuCauKhoaService = new YeuCauKhoaService(permissionAndCsrfService, quanTriRepository, clock);
        QuanTriPayloadReader reader = new QuanTriPayloadReader(new ObjectMapper());
        provider = Mockito.mock(SupabaseAuthPort.class);
        var createService = new TaoTaiKhoanService(permissionAndCsrfService, new InMemoryYDinhTaoTaiKhoanRepository(),
                taiKhoanRepository, quanTriRepository, new InMemoryViDienTuRepository(), provider,
                new SupabaseAuthProperties(), UUID.randomUUID().toString());
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new QuanTriTaiKhoanController(taiKhoanService, createService, cookieConfig, reader),
                        new QuanTriYeuCauKhoaController(yeuCauKhoaService, cookieConfig, reader),
                        new KdvYeuCauKhoaController(yeuCauKhoaService, cookieConfig, reader)
                )
                .setControllerAdvice(
                        new AuthSessionSecurityExceptionHandler(),
                        new AuthExceptionHandler(),
                        new AdminExceptionHandler(),
                        new GlobalApiExceptionHandler()
                )
                .addFilters(new CsrfAndOriginProtectionFilter(permissionAndCsrfService, cookieConfig))
                .alwaysDo(com.realestates.backend.contract.P5HttpEvidence::record)
                .build();
    }

    @Test
    void taoTaiKhoanKiemQuyenVaKiemTraDauVaoTruocKhiGoiAuth() throws Exception {
        String url = "/api/admin/accounts";
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        for (var role : List.of(VaiTroTaiKhoan.KIEM_DUYET_VIEN, VaiTroTaiKhoan.NGUOI_DUNG)) {
            mockMvc.perform(ghiTho(post(url), tao(role, TrangThaiTaiKhoan.HOAT_DONG), "invalid", "{"))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post(url).cookie(phien(admin)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(ghiTho(post(url), admin, "no-body", "null")).andExpect(status().isBadRequest());
        Map<String, Object> data = new java.util.HashMap<>(Map.of("email", "test@example.test",
                "matKhau", "short", "hoTen", "Hồ Tâm", "vaiTro", "nguoi_dung"));
        mockMvc.perform(ghi(post(url), admin, "short", data)).andExpect(status().isBadRequest());
        data.put("matKhau", UUID.randomUUID().toString());
        mockMvc.perform(ghi(post(url), admin, null, data)).andExpect(status().isBadRequest());
        data.put("vaiTro", "ADMIN");
        mockMvc.perform(ghi(post(url), admin, "role", data)).andExpect(status().isBadRequest());
        data.put("vaiTro", "nguoi_dung");
        data.put("emailDaXacMinh", true);
        mockMvc.perform(ghi(post(url), admin, "extra", data)).andExpect(status().isBadRequest());
        Mockito.verifyNoInteractions(provider);
    }

    @Test
    void taoVaPhanQuyenKhongLoMatKhauVaChiGuiEmailMotLan() throws Exception {
        String url = "/api/admin/accounts";
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Mockito.when(provider.createManagedUser(Mockito.any(), Mockito.anyString(), Mockito.anyString(), Mockito.any()))
                .thenAnswer(invocation -> UUID.randomUUID());
        for (var role : VaiTroTaiKhoan.values()) {
            String email = role.getGiaTri() + "@example.test";
            Map<String, Object> data = new java.util.HashMap<>(Map.of("email", email.toUpperCase(java.util.Locale.ROOT),
                    "matKhau", UUID.randomUUID().toString(), "hoTen", " Hồ Tâm ", "vaiTro", role.getGiaTri()));
            for (int i = 0; i < 2; i++) {
                mockMvc.perform(ghi(post(url), admin, email, data))
                        .andExpect(status().isCreated()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.hoTen").value("Hồ Tâm"))
                        .andExpect(jsonPath("$.vaiTro").value(role.getGiaTri()))
                        .andExpect(jsonPath("$.emailDaXacMinh").value(false))
                        .andExpect(jsonPath("$.matKhau").doesNotExist())
                        .andExpect(jsonPath("$.supabaseAuthUserId").doesNotExist());
            }
            Mockito.verify(provider).sendSignupVerificationEmail(email);
            mockMvc.perform(ghi(post(url), admin, "other-" + email, data)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.maLoi").value("EMAIL_DA_TON_TAI"));
            data.put("matKhau", UUID.randomUUID().toString());
            mockMvc.perform(ghi(post(url), admin, email, data)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        }
    }

    @Test
    void taoThanhCongNhungGuiEmailBiGioiHanVanTraVeTaiKhoan() throws Exception {
        var admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        String email = "mail-limited@example.test";
        Mockito.when(provider.createManagedUser(Mockito.any(), Mockito.anyString(), Mockito.anyString(), Mockito.any()))
                .thenReturn(UUID.randomUUID());
        Mockito.doThrow(new com.realestates.backend.auth.exception.AuthRateLimitExceededException())
                .when(provider).sendSignupVerificationEmail(email);
        mockMvc.perform(ghi(post("/api/admin/accounts"), admin, "mail", Map.of("email", email,
                        "matKhau", UUID.randomUUID().toString(), "hoTen", "Hồ Tâm", "vaiTro", "nguoi_dung")))
                .andExpect(status().isCreated()).andExpect(header().string("X-Verification-Resend-Needed", "true"))
                .andExpect(jsonPath("$.emailDaXacMinh").value(false));
        assertThat(taiKhoanRepository.existsByEmail(email)).isTrue();
    }

    // ================================================================== UC-15/16

    @Test
    @DisplayName("TS2-053: chỉ Admin hoạt động xem danh sách; không lộ supabaseAuthUserId/mocThuHoi")
    void danhSachTaiKhoanChiChoAdmin() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA);

        mockMvc.perform(get("/api/admin/lock-requests")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        mockMvc.perform(get("/api/admin/lock-requests").cookie(phien(kdv))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(get("/api/admin/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        mockMvc.perform(get("/api/admin/accounts").cookie(phien(kdv)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(get("/api/admin/accounts").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.tongSo").value(3))
                .andExpect(jsonPath("$.noiDung[0].supabaseAuthUserId").doesNotExist())
                .andExpect(jsonPath("$.noiDung[0].mocThuHoi").doesNotExist());
        mockMvc.perform(get("/api/admin/accounts").param("trangThai", "bi_khoa").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("bi_khoa"));
        mockMvc.perform(get("/api/admin/accounts").param("vaiTro", "sieu_admin").cookie(phien(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mockMvc.perform(get("/api/admin/accounts").param("kichThuoc", "51").cookie(phien(admin)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("TS2-054/057: RBAC trước allowlist; trường ngoài {hoTen, soDienThoai, vaiTro} bị 400")
    void capNhatKiemQuyenTruocAllowlist() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        Map<String, Object> bodyLa = Map.of("email", "moi@example.test");

        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), kdv, "k1", bodyLa))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "k1", bodyLa))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        for (String truong : List.of("trangThai", "mocThuHoi", "supabaseAuthUserId", "id")) {
            mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "k-" + truong,
                            Map.of(truong, "x")))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, null, Map.of("hoTen", "Tên mới")))
                .andExpect(status().isBadRequest());
        assertThat(taiKhoanRepository.findById(u1.id()).orElseThrow().getHoTen()).isEqualTo("Người thử");
    }

    @Test
    @DisplayName("TS2-056: cấp quyền KDV có hiệu lực ở request kế tiếp; audit cap_nhat_tai_khoan")
    void capVaiTroVaHoSo() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vaiTro", "kiem_duyet_vien");
        body.put("hoTen", "  Kiểm duyệt viên mới  ");
        body.put("soDienThoai", null);
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "cap-kdv", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vaiTro").value("kiem_duyet_vien"))
                .andExpect(jsonPath("$.hoTen").value("Kiểm duyệt viên mới"))
                .andExpect(jsonPath("$.soDienThoai").isEmpty());

        TaiKhoan sau = taiKhoanRepository.findById(u1.id()).orElseThrow();
        assertThat(sau.getVaiTro()).isEqualTo(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        assertThat(sau.getMocThuHoi()).isZero();
        // Phiên cũ của U1 vẫn hợp lệ và mang vai trò mới đọc từ kho chính
        assertThat(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai(u1.cookie()).getVaiTro())
                .isEqualTo(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("cap_nhat_tai_khoan");
    }

    @Test
    @DisplayName("TS2-059 (S2-02): Admin không tự hạ quyền; vẫn được sửa hồ sơ của chính mình")
    void khongTuHaQuyen() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);

        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", admin.id()), admin, "tu-ha",
                        Map.of("vaiTro", "nguoi_dung")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("KHONG_THE_TU_HA_QUYEN"));
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", admin.id()), admin, "sua-ten",
                        Map.of("hoTen", "Admin đổi tên")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vaiTro").value("quan_tri_vien"));
    }

    @Test
    @DisplayName("Replay PATCH: cùng khóa cùng nội dung trả lại kết quả cũ; khác nội dung 409 XUNG_DOT_MA_Y_DINH; 404 khi không có tài khoản")
    void replayCapNhat() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);

        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "r1", Map.of("hoTen", "Tên A")))
                .andExpect(status().isOk());
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "r1", Map.of("hoTen", "Tên A")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hoTen").value("Tên A"));
        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", u1.id()), admin, "r1", Map.of("hoTen", "Tên B")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        assertThat(quanTriRepository.cacHanhDongNhatKy()).hasSize(1);

        mockMvc.perform(ghi(patch("/api/admin/accounts/{id}", UUID.randomUUID()), admin, "r2", Map.of("hoTen", "X")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
    }

    // ================================================================== UC-18

    @Test
    @DisplayName("TS2-047: mở khóa cần lyDo + canCuEmail; giữ moc_thu_hoi nên phiên cũ không sống lại")
    void moKhoaCoCanCu() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        permissionAndCsrfService.khoaTaiKhoanNguyenTu(u1.id(), T0);
        long mocSauKhoa = taiKhoanRepository.findById(u1.id()).orElseThrow().getMocThuHoi();

        mockMvc.perform(ghi(post("/api/admin/accounts/{id}/unlock", u1.id()), admin, "mo-1",
                        Map.of("lyDo", "Chấp thuận kháng cáo")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(ghi(post("/api/admin/accounts/{id}/unlock", u1.id()), admin, "mo-1",
                        Map.of("lyDo", "Chấp thuận kháng cáo", "canCuEmail", "Email kháng cáo 27/11 #A12")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThai").value("hoat_dong"));

        TaiKhoan sau = taiKhoanRepository.findById(u1.id()).orElseThrow();
        assertThat(sau.getTrangThai()).isEqualTo(TrangThaiTaiKhoan.HOAT_DONG);
        assertThat(sau.getMocThuHoi()).isEqualTo(mocSauKhoa);
        assertThatThrownBy(() -> permissionAndCsrfService.kiemTraPhienVaQuyenHienTai(u1.cookie()))
                .isInstanceOf(UnauthenticatedSessionException.class);

        // Retry cùng ý định sau khi đã mở khóa: không 409
        mockMvc.perform(ghi(post("/api/admin/accounts/{id}/unlock", u1.id()), admin, "mo-1",
                        Map.of("lyDo", "Chấp thuận kháng cáo", "canCuEmail", "Email kháng cáo 27/11 #A12")))
                .andExpect(status().isOk());
        // Ý định mới trên tài khoản đã hoạt động: 409 TRANG_THAI_KHONG_HOP_LE
        mockMvc.perform(ghi(post("/api/admin/accounts/{id}/unlock", u1.id()), admin, "mo-2",
                        Map.of("lyDo", "Lặp", "canCuEmail", "Email")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("TRANG_THAI_KHONG_HOP_LE"));
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("mo_khoa_tai_khoan");
    }

    // ================================================================== UC-14b

    @Test
    @DisplayName("TS2-038/039/042: dưới 3 tin vi phạm bị 409; đủ 3 tạo đúng 1 phiếu cho_admin kèm snapshot căn cứ")
    void kdvTaoPhieuKhoa() throws Exception {
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        themViPham(chu, T0.minusSeconds(300));
        themViPham(chu, T0.minusSeconds(200));
        Map<String, Object> body = Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin vi phạm");

        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), u1, "p0", body))
                .andExpect(status().isForbidden());
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "p1", body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA"));

        UUID sk3 = themViPham(chu, T0.minusSeconds(100));
        Map<String, Object> bodyChon = Map.of(
                "taiKhoanBiDeXuatId", chu.id().toString(),
                "lyDo", "Đủ ba tin vi phạm",
                "suKienViPhamIds", List.of(sk3.toString())
        );
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "p2", bodyChon))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trangThai").value("cho_admin"))
                .andExpect(jsonPath("$.taiKhoanBiDeXuat.id").value(chu.id().toString()))
                .andExpect(jsonPath("$.canCu.soTinViPham").value(3))
                .andExpect(jsonPath("$.canCu.suKienViPham.length()").value(3))
                .andExpect(jsonPath("$.canCu.suKienViPhamDaChon[0]").value(sk3.toString()));

        // Retry đúng ý định trả lại phiếu cũ; ý định mới bị chặn vì đã có phiếu chờ
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "p2", bodyChon))
                .andExpect(status().isCreated());
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "p3", body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("YEU_CAU_KHOA_DANG_CHO"));
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("tao_yeu_cau_khoa");
    }

    @Test
    @DisplayName("UC-14b: không đề xuất khóa Admin (403); sự kiện vi phạm của người khác trong suKienViPhamIds bị 400")
    void kdvKhongDeXuatAdminVaKiemSuKien() throws Exception {
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture khac = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        for (int i = 0; i < 3; i++) {
            themViPham(chu, T0.minusSeconds(100 + i));
        }
        UUID skKhac = themViPham(khac, T0.minusSeconds(50));

        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "a1",
                        Map.of("taiKhoanBiDeXuatId", admin.id().toString(), "lyDo", "Thử")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "a2",
                        Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Thử",
                                "suKienViPhamIds", List.of(skKhac.toString()))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "a3",
                        Map.of("taiKhoanBiDeXuatId", UUID.randomUUID().toString(), "lyDo", "Thử")))
                .andExpect(status().isNotFound());
    }

    // ================================================================== UC-17

    @Test
    @DisplayName("PATCH JSON sai cú pháp -> KDV 403 (kiểm vai trò trước khi đọc body), Admin 400")
    void patchJsonHongKiemVaiTroTruoc() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        String hong = "{\"vaiTro\": ";
        mockMvc.perform(ghiTho(patch("/api/admin/accounts/{id}", u1.id()), kdv, "pj-kdv", hong))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(ghiTho(patch("/api/admin/accounts/{id}", u1.id()), admin, "pj-adm", hong))
                .andExpect(status().isBadRequest());
        assertThat(quanTriRepository.cacHanhDongNhatKy()).isEmpty();
    }

    @Test
    @DisplayName("UC-14b: lỗi CSDL khác DuplicateKey khi lập phiếu -> AuthProviderUnavailableException (503), không 500")
    void loiCsdlKhiLapPhieuThanh503() {
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        InMemoryQuanTriTaiKhoanRepository hong = new InMemoryQuanTriTaiKhoanRepository(taiKhoanRepository) {
            @Override
            public synchronized List<YeuCauKhoaRow> khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(UUID taiKhoanId) {
                throw new DataAccessResourceFailureException("mất kết nối");
            }
        };
        YeuCauKhoaService service = new YeuCauKhoaService(permissionAndCsrfService, hong, Clock.fixed(T0, ZoneOffset.UTC));

        assertThatThrownBy(() -> service.taoYeuCauKhoa(kdv.cookie(), "db-1",
                Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Thử")))
                .isInstanceOf(AuthProviderUnavailableException.class)
                .hasCauseInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    @DisplayName("UC-14b: JSON sai cú pháp khi lập phiếu -> người dùng thường 403 (kiểm vai trò trước), KDV 400")
    void lapPhieuJsonHongKiemVaiTroTruoc() throws Exception {
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture u1 = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        String hong = "{\"lyDo\": ";
        mockMvc.perform(ghiTho(post("/api/moderation/lock-requests"), u1, "lj-u1", hong))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(ghiTho(post("/api/moderation/lock-requests"), kdv, "lj-kdv", hong))
                .andExpect(status().isBadRequest());
        assertThat(quanTriRepository.cacHanhDongNhatKy()).isEmpty();
    }

    @Test
    @DisplayName("TS2-043: chấp thuận khóa -> bi_khoa, moc_thu_hoi + 1, phiên mục tiêu bị thu hồi; retry không tăng mốc lần hai")
    void adminChapThuanKhoa() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        UUID yeuCauId = taoPhieu(kdv, chu);

        mockMvc.perform(get("/api/admin/lock-requests").cookie(phien(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].id").value(yeuCauId.toString()));

        Map<String, Object> body = Map.of("quyetDinh", "chap_thuan", "lyDo", "Vi phạm lặp lại");
        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "d1", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yeuCau.trangThai").value("da_duyet"))
                .andExpect(jsonPath("$.taiKhoan.trangThai").value("bi_khoa"));

        TaiKhoan sau = taiKhoanRepository.findById(chu.id()).orElseThrow();
        assertThat(sau.getTrangThai()).isEqualTo(TrangThaiTaiKhoan.BI_KHOA);
        assertThat(sau.getMocThuHoi()).isEqualTo(1L);
        assertThat(phienXacThucRepository.findByTaiKhoanId(chu.id())).allMatch(PhienXacThuc::isDaThuHoi);

        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "d1", body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yeuCau.trangThai").value("da_duyet"));
        assertThat(taiKhoanRepository.findById(chu.id()).orElseThrow().getMocThuHoi()).isEqualTo(1L);

        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "d2",
                        Map.of("quyetDinh", "tu_choi", "lyDo", "Đổi ý")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("YEU_CAU_KHOA_DA_XU_LY"));
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("tao_yeu_cau_khoa", "khoa_tai_khoan");
    }

    @Test
    @DisplayName("TS2-046/041: từ chối giữ tài khoản; đề xuất lại chỉ khi có vi phạm mới sau mốc từ chối (Q03)")
    void tuChoiVaDeXuatLai() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        UUID yeuCauId = taoPhieu(kdv, chu);

        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "t1",
                        Map.of("quyetDinh", "tu_choi", "lyDo", "Chưa đủ nghiêm trọng")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yeuCau.trangThai").value("bi_tu_choi"))
                .andExpect(jsonPath("$.yeuCau.quyetDinhLuc").exists())
                .andExpect(jsonPath("$.taiKhoan.trangThai").value("hoat_dong"));

        Map<String, Object> deXuat = Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đề xuất lại");
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "lai-1", deXuat))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA"));

        themViPham(chu, T0.plusSeconds(60));
        mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "lai-2", deXuat))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.canCu.soTinViPham").value(4))
                .andExpect(jsonPath("$.canCu.mocTuChoiGanNhat").value(T0.toString()));
    }

    @Test
    @DisplayName("S2-02 UC-17: mục tiêu được cấp Admin sau khi lập phiếu -> 409 KHONG_THE_KHOA_TAI_KHOAN; phiếu vẫn cho_admin")
    void khongKhoaAdminCapSauPhieu() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        UUID yeuCauId = taoPhieu(kdv, chu);
        permissionAndCsrfService.capNhatVaiTroTaiKhoanNguyenTu(chu.id(), VaiTroTaiKhoan.QUAN_TRI_VIEN, T0);

        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "x1",
                        Map.of("quyetDinh", "chap_thuan", "lyDo", "Khóa")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("KHONG_THE_KHOA_TAI_KHOAN"));
        assertThat(taiKhoanRepository.findById(chu.id()).orElseThrow().getTrangThai())
                .isEqualTo(TrangThaiTaiKhoan.HOAT_DONG);
        mockMvc.perform(get("/api/admin/lock-requests").cookie(phien(admin)))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("cho_admin"));
    }

    @Test
    @DisplayName("UC-17: KDV không quyết định phiếu (403); quyetDinh sai giá trị (400); phiếu không tồn tại (404)")
    void quyenVaDauVaoQuyetDinh() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        UUID yeuCauId = taoPhieu(kdv, chu);

        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), kdv, "q1",
                        Map.of("quyetDinh", "chap_thuan", "lyDo", "x")))
                .andExpect(status().isForbidden());
        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", yeuCauId), admin, "q2",
                        Map.of("quyetDinh", "khoa_luon", "lyDo", "x")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(ghi(post("/api/admin/lock-requests/{id}/decision", UUID.randomUUID()), admin, "q3",
                        Map.of("quyetDinh", "tu_choi", "lyDo", "x")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("S2-09: JSON sai cú pháp ở quyết định phiếu và mở khóa -> KDV 403 (kiểm vai trò trước), Admin 400")
    void jsonHongKiemVaiTroTruoc() throws Exception {
        Fixture admin = tao(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture kdv = tao(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG);
        Fixture chu = tao(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG);
        UUID yeuCauId = taoPhieu(kdv, chu);
        String hong = "{\"quyetDinh\": ";
        for (String duongDan : List.of("/api/admin/lock-requests/" + yeuCauId + "/decision",
                "/api/admin/accounts/" + chu.id() + "/unlock")) {
            mockMvc.perform(ghiTho(post(duongDan), kdv, "j-kdv", hong))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
            mockMvc.perform(ghiTho(post(duongDan), admin, "j-adm", hong))
                    .andExpect(status().isBadRequest());
        }
        assertThat(quanTriRepository.cacHanhDongNhatKy()).containsExactly("tao_yeu_cau_khoa");
    }

    // ================================================================== Tiện ích

    private UUID taoPhieu(Fixture kdv, Fixture chu) throws Exception {
        for (int i = 0; i < 3; i++) {
            themViPham(chu, T0.minusSeconds(1000 - i));
        }
        MvcResult kq = mockMvc.perform(ghi(post("/api/moderation/lock-requests"), kdv, "phieu-" + chu.id(),
                        Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin vi phạm")))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(JsonPath.read(kq.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"));
    }

    private UUID themViPham(Fixture chu, Instant thoiDiem) {
        UUID id = UUID.randomUUID();
        quanTriRepository.themSuKienViPham(chu.id(), new SuKienViPhamRow(
                id, UUID.randomUUID(), UUID.randomUUID(), thoiDiem, List.of(UUID.randomUUID())
        ));
        return id;
    }

    private MockHttpServletRequestBuilder ghi(
            MockHttpServletRequestBuilder builder, Fixture nguoiGoi, String idempotencyKey, Map<String, Object> body
    ) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(nguoiGoi.cookie());
        MockHttpServletRequestBuilder b = builder
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .cookie(
                        new Cookie(cookieConfig.getSessionCookieName(), nguoiGoi.cookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf)
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(ChuanHoaJson.toJsonString(body));
        if (idempotencyKey != null) {
            b = b.header("Idempotency-Key", idempotencyKey);
        }
        return b;
    }

    private MockHttpServletRequestBuilder ghiTho(
            MockHttpServletRequestBuilder builder, Fixture nguoiGoi, String idempotencyKey, String rawBody
    ) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(nguoiGoi.cookie());
        return builder
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .header("Idempotency-Key", idempotencyKey)
                .cookie(
                        new Cookie(cookieConfig.getSessionCookieName(), nguoiGoi.cookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf)
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody);
    }

    private Cookie phien(Fixture f) {
        return new Cookie(cookieConfig.getSessionCookieName(), f.cookie());
    }

    private Fixture tao(VaiTroTaiKhoan vaiTro, TrangThaiTaiKhoan trangThai) {
        UUID id = UUID.randomUUID();
        taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "u-" + id + "@example.test", "Người thử", "0901234567",
                vaiTro, trangThai, true, 0L, "san_sang", null, T0, T0, T0
        ));
        String rawCookie = "sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), id, sessionLifecycleAdapter.hashSessionCookie(rawCookie), 0L, T0, null, null,
                UUID.randomUUID(), "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                T0.plusSeconds(3600), "v1", 0L, null, null, false
        ));
        return new Fixture(id, rawCookie);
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

    private record Fixture(UUID id, String cookie) {
    }
}
