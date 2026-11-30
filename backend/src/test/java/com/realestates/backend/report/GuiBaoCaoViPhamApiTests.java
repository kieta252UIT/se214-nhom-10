package com.realestates.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.TinDangRepository.DuLieuXoaTin;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.MacDinhBanDoAdapter;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import com.realestates.backend.notification.application.ThongBaoService;
import com.realestates.backend.notification.controller.ThongBaoController;
import com.realestates.backend.notification.dto.ThongBao;
import com.realestates.backend.notification.infrastructure.InMemoryThongBaoRepository;
import com.realestates.backend.report.application.AnhBangChungService;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.report.controller.AnhBangChungController;
import com.realestates.backend.report.controller.BaoCaoViPhamController;
import com.realestates.backend.report.exception.ReportExceptionHandler;
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

class GuiBaoCaoViPhamApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant T0 = Instant.parse("2026-11-09T03:00:00Z");

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private CurrentPermissionAndCsrfService permissionAndCsrfService;
    private InMemoryAnhTinRepository anhTinRepository;
    private final AtomicReference<UUID> tinChuaThayKhiDocSoBo = new AtomicReference<>();
    private final List<Set<UUID>> taiKhoanKhoaMoiLanGhi = new ArrayList<>();
    private InMemoryTinDangRepository tinDangRepository;
    private InMemoryBaoCaoViPhamRepository baoCaoRepository;
    private TinDangService tinDangService;
    private MockMvc mockMvc;
    private InMemoryThongBaoRepository thongBaoRepository;

    @BeforeEach
    void setUp() {
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);
        cookieConfig = taoCookieConfig();
        permissionAndCsrfService = new CurrentPermissionAndCsrfService(
                taiKhoanRepository,
                phienXacThucRepository,
                sessionLifecycleAdapter,
                List.of(ORIGIN)
        );
        anhTinRepository = new InMemoryAnhTinRepository();
        tinDangRepository = new InMemoryTinDangRepository(anhTinRepository);
        baoCaoRepository = new InMemoryBaoCaoViPhamRepository(tinDangRepository) {
            @Override
            public Optional<UUID> docChuTinKhongKhoa(UUID tinId) {
                UUID tinChuaThay = tinChuaThayKhiDocSoBo.get();
                if (tinId.equals(tinChuaThay) && tinChuaThayKhiDocSoBo.compareAndSet(tinChuaThay, null)) {
                    return Optional.empty();
                }
                return super.docChuTinKhongKhoa(tinId);
            }

            @Override
            public synchronized KetQuaGhiBaoCao ghiBaoCaoTrongTransaction(DuLieuGhiBaoCao duLieu, Clock clock) {
                taiKhoanKhoaMoiLanGhi.add(Set.copyOf(duLieu.taiKhoanDaKhoa().keySet()));
                return super.ghiBaoCaoTrongTransaction(duLieu, clock);
            }
        };
        Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
        tinDangService = new TinDangService(
                permissionAndCsrfService,
                tinDangRepository,
                new MacDinhBanDoAdapter("sandbox"),
                fixedClock
        );
        GuiBaoCaoViPhamService guiBaoCaoService = new GuiBaoCaoViPhamService(
                permissionAndCsrfService,
                baoCaoRepository,
                fixedClock
        );
        thongBaoRepository = new InMemoryThongBaoRepository();
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new BaoCaoViPhamController(guiBaoCaoService, cookieConfig, new ObjectMapper()),
                        new AnhBangChungController(new AnhBangChungService(permissionAndCsrfService, baoCaoRepository,
                                new AnhBangChungStorage(new InMemoryAnhStorageAdapter())), cookieConfig),
                        new ThongBaoController(new ThongBaoService(permissionAndCsrfService, thongBaoRepository), cookieConfig))
                .setControllerAdvice(
                        new AuthSessionSecurityExceptionHandler(),
                        new AuthExceptionHandler(),
                        new ListingExceptionHandler(),
                        new ReportExceptionHandler(),
                        new GlobalApiExceptionHandler()
                )
                .addFilters(new CsrfAndOriginProtectionFilter(permissionAndCsrfService, cookieConfig))
                .build();
    }

    @Test
    void thongBaoChiTraCuaPhienHienTaiVaPhanTrangMoiNhatTruoc() throws Exception {
        Fixture a = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture b = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        thongBaoRepository.luu(a.taiKhoanId(), new ThongBao(UUID.randomUUID(), UUID.randomUUID(),
                "bao_cao_bac_bo", "Báo cáo cũ", "Thông báo A cũ", true, T0.minusSeconds(60)));
        thongBaoRepository.luu(a.taiKhoanId(), new ThongBao(UUID.randomUUID(), UUID.randomUUID(),
                "bao_cao_xac_nhan", "Báo cáo mới", "Thông báo A mới", false, T0));
        thongBaoRepository.luu(b.taiKhoanId(), new ThongBao(UUID.randomUUID(), UUID.randomUUID(),
                "bao_cao_dong_tin_xoa", "Thông báo riêng B", "Chỉ B đọc được", false, T0.plusSeconds(60)));

        mockMvc.perform(yeuCauThongBao(a).param("kichThuoc", "1").param("nguoiNhanId", b.taiKhoanId().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE))
                .andExpect(jsonPath("$.noiDung.length()").value(1))
                .andExpect(jsonPath("$.noiDung[0].tieuDe").value("Báo cáo mới"))
                .andExpect(jsonPath("$.noiDung[0].taoLuc").value(T0.toString()))
                .andExpect(jsonPath("$.noiDung[0].nguoiNhanId").doesNotExist())
                .andExpect(jsonPath("$.coTrangTiep").value(true));
        mockMvc.perform(yeuCauThongBao(a).param("kichThuoc", "1").param("trang", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noiDung.length()").value(1))
                .andExpect(jsonPath("$.noiDung[0].tieuDe").value("Báo cáo cũ"))
                .andExpect(jsonPath("$.coTrangTiep").value(false));
        mockMvc.perform(yeuCauThongBao(b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noiDung.length()").value(1))
                .andExpect(jsonPath("$.noiDung[0].tieuDe").value("Thông báo riêng B"));
        mockMvc.perform(yeuCauThongBao(a).param("trang", "100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.noiDung").isEmpty());
        mockMvc.perform(yeuCauThongBao(a).param("kichThuoc", "51"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
    }

    @Test
    void thongBaoYeuCauPhienNguoiDungHoatDongDaXacMinh() throws Exception {
        mockMvc.perform(get("/api/me/notifications"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE));
        for (VaiTroTaiKhoan vaiTro : List.of(VaiTroTaiKhoan.KIEM_DUYET_VIEN, VaiTroTaiKhoan.QUAN_TRI_VIEN)) {
            Fixture staff = taoNguoiDung(vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true);
            mockMvc.perform(yeuCauThongBao(staff).param("trang", "-1"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        }
        Fixture biKhoa = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA, true);
        mockMvc.perform(yeuCauThongBao(biKhoa))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));
        Fixture chuaXacMinh = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, false);
        mockMvc.perform(yeuCauThongBao(chuaXacMinh))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("EMAIL_CHUA_XAC_MINH"));
    }

    private MockHttpServletRequestBuilder yeuCauThongBao(Fixture nguoiNhan) {
        return get("/api/me/notifications")
                .cookie(new Cookie(cookieConfig.getSessionCookieName(), nguoiNhan.rawSessionCookie()));
    }

    @Test
    void taiGanVaDocAnhRieng() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture gui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture admin = taoNguoiDung(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture chuaXacMinh = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, false);
        Fixture biKhoa = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA, true);
        TinDaTao tin = taoTinCongKhai(chu, "anh-bang-chung");
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        var tep = new MockMultipartFile("tep", "anh.webp", "image/webp", webp);

        mockMvc.perform(multipart("/api/report-images").file(tep))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("CSRF_KHONG_HOP_LE"));
        String anonCsrf = sessionLifecycleAdapter.issueAnonymousCsrfToken();
        mockMvc.perform(multipart("/api/report-images").file(tep)
                        .header(HttpHeaders.ORIGIN, ORIGIN).header("X-CSRF-Token", anonCsrf)
                        .cookie(new Cookie(cookieConfig.getCsrfCookieName(), anonCsrf)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        for (Fixture fixture : List.of(kdv, admin, chuaXacMinh, biKhoa)) {
            mockMvc.perform(taiAnh(fixture, tep)).andExpect(status().isForbidden());
        }
        mockMvc.perform(taiAnh(gui, new MockMultipartFile("tep", "anh.webp", "application/pdf", webp)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mockMvc.perform(taiAnh(gui, new MockMultipartFile("tep", "giamao.webp", "image/webp",
                        "%PDF-1.4".getBytes(StandardCharsets.US_ASCII))))
                .andExpect(status().isBadRequest());

        String response = mockMvc.perform(taiAnh(gui, tep))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE))
                .andExpect(jsonPath("$.trangThai").value("tam"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(response, "$.id");
        String url = JsonPath.read(response, "$.duongDanDoc");
        assertThat(url).isEqualTo("/api/report-images/" + id + "/content");
        mockMvc.perform(docAnh(url, gui)).andExpect(status().isOk()).andExpect(content().bytes(webp));
        for (Fixture fixture : List.of(chu, kdv, admin, biKhoa, chuaXacMinh)) {
            kiemTraAnhKhongTimThay(docAnh(url, fixture));
        }
        kiemTraAnhKhongTimThay(get(url));
        kiemTraAnhKhongTimThay(docAnh("/api/report-images/" + UUID.randomUUID() + "/content", gui));

        mockMvc.perform(yeuCauBaoCao(gui.rawSessionCookie(), tin.tinId(), "report-with-webp",
                        Map.of("lyDo", "Thông tin sai lệch", "anhIds", List.of(id))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.anhIds[0]").value(id));
        assertThat(baoCaoRepository.timAnhBangChungChoTest(UUID.fromString(id))).get()
                .extracting(InMemoryBaoCaoViPhamRepository.AnhBangChungLuuTru::trangThai).isEqualTo("da_gan");
        mockMvc.perform(docAnh(url, gui)).andExpect(status().isOk()).andExpect(content().bytes(webp));
        mockMvc.perform(docAnh(url, kdv)).andExpect(status().isOk())
                .andExpect(content().contentType("image/webp"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE));
        kiemTraAnhKhongTimThay(docAnh(url, chu));
        kiemTraAnhKhongTimThay(docAnh(url, admin));
    }

    private MockMultipartHttpServletRequestBuilder taiAnh(Fixture fixture, MockMultipartFile tep) {
        String csrf = sessionLifecycleAdapter.issueSessionCsrfToken(fixture.rawSessionCookie());
        return multipart("/api/report-images").file(tep)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrf)
                .cookie(new Cookie(cookieConfig.getSessionCookieName(), fixture.rawSessionCookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf));
    }

    private MockHttpServletRequestBuilder docAnh(String url, Fixture fixture) {
        return get(url).cookie(new Cookie(cookieConfig.getSessionCookieName(), fixture.rawSessionCookie()));
    }

    private void kiemTraAnhKhongTimThay(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE));
    }

    @Test
    void kiemQuyenTruocKhiGiaiMaJson() throws Exception {
        UUID tinId = UUID.randomUUID();
        Fixture admin = taoNguoiDung(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        String anonCsrf = sessionLifecycleAdapter.issueAnonymousCsrfToken();

        for (String body : List.of("[]", "{")) {
            mockMvc.perform(post("/api/listings/{id}/reports", tinId)
                            .header(HttpHeaders.ORIGIN, ORIGIN)
                            .header("X-CSRF-Token", anonCsrf)
                            .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, "malformed")
                            .cookie(new Cookie(cookieConfig.getCsrfCookieName(), anonCsrf))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
            mockMvc.perform(yeuCauBaoCao(admin.rawSessionCookie(), tinId, "malformed", body))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
            mockMvc.perform(yeuCauBaoCao(nguoiGui.rawSessionCookie(), tinId, "malformed", body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
    }

    @Test
    void khoaLaiChuTinKhiLanDocSoBoChuaThayTin() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "dang-xuat-hien");
        UUID anhId = baoCaoRepository.luuAnhBangChungTamChoTest(nguoiGui.taiKhoanId());
        tinChuaThayKhiDocSoBo.set(tin.tinId());

        mockMvc.perform(yeuCauBaoCao(nguoiGui.rawSessionCookie(), tin.tinId(), "bc-xuat-hien",
                        Map.of("lyDo", "Thông tin sai lệch", "anhIds", List.of(anhId.toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.anhIds[0]").value(anhId.toString()));

        assertThat(baoCaoRepository.layBaoCaoTheoTinChoTest(tin.tinId())).hasSize(1);
        assertThat(baoCaoRepository.layAuditTheoTinChoTest(tin.tinId())).hasSize(1);
        assertThat(taiKhoanKhoaMoiLanGhi).containsExactly(
                Set.of(nguoiGui.taiKhoanId()), Set.of(nguoiGui.taiKhoanId(), chu.taiKhoanId()));
        assertThat(baoCaoRepository.timAnhBangChungChoTest(anhId)).get()
                .extracting(InMemoryBaoCaoViPhamRepository.AnhBangChungLuuTru::trangThai)
                .isEqualTo("da_gan");
    }

    @Test
    @DisplayName("RBAC & QD-S2-01: Chặn Khách (401), tài khoản khóa/chưa xác minh/KDV/Admin/chủ tự báo cáo (403)")
    void kiemTraQuyenVaChongTuBaoCao() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiBiKhoa = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA, true);
        Fixture chuaXacMinh = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, false);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture admin = taoNguoiDung(VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);

        TinDaTao tin = taoTinCongKhai(chu, "dang-1");
        Map<String, Object> body = Map.of("lyDo", "Nội dung không đúng sự thật");

        // Khách không cookie phiên -> 401 CHUA_DANG_NHAP
        String anonCsrf = sessionLifecycleAdapter.issueAnonymousCsrfToken();
        mockMvc.perform(post("/api/listings/{id}/reports", tin.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", anonCsrf)
                        .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, "bc-guest")
                        .cookie(new Cookie(cookieConfig.getCsrfCookieName(), anonCsrf))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(body)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));

        // Tài khoản bị khóa -> 403 TAI_KHOAN_BI_KHOA
        mockMvc.perform(yeuCauBaoCao(nguoiBiKhoa.rawSessionCookie(), tin.tinId(), "bc-locked", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));

        // Chưa xác minh email -> 403 EMAIL_CHUA_XAC_MINH
        mockMvc.perform(yeuCauBaoCao(chuaXacMinh.rawSessionCookie(), tin.tinId(), "bc-unverified", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("EMAIL_CHUA_XAC_MINH"));

        // KDV & Admin -> 403 KHONG_DU_QUYEN (Least Privilege)
        mockMvc.perform(yeuCauBaoCao(kdv.rawSessionCookie(), tin.tinId(), "bc-kdv", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        mockMvc.perform(yeuCauBaoCao(admin.rawSessionCookie(), tin.tinId(), "bc-admin", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        // Chủ tin tự báo cáo tin của mình -> 403 KHONG_DU_QUYEN (QD-S2-01)
        mockMvc.perform(yeuCauBaoCao(chu.rawSessionCookie(), tin.tinId(), "bc-self", body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        // Người dùng hợp lệ -> 201 Created
        mockMvc.perform(yeuCauBaoCao(nguoiGui.rawSessionCookie(), tin.tinId(), "bc-ok", body))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE))
                .andExpect(jsonPath("$.trangThai").value("cho_xu_ly"))
                .andExpect(jsonPath("$.phienBanThamChieuId").value(tin.phienBanDaDuyetId().toString()));
    }

    @Test
    @DisplayName("KV-BC-01, KV-BC-02, KV-BC-03: Biên 5 báo cáo/24h trượt, dọn ảnh tạm khi chặn, tách phạm vi (người gửi, tin)")
    void kiemTraBien5BaoCaoVaCuaSo24Gio() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture r1 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture r2 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin1 = taoTinCongKhai(chu, "dang-tin-1");
        TinDaTao tin2 = taoTinCongKhai(chu, "dang-tin-2");

        // Seed 4 báo cáo trong 24h trượt cho R1 trên tin1
        for (int i = 1; i <= 4; i++) {
            baoCaoRepository.luuBaoCaoChoTest(
                    tin1.tinId(), r1.taiKhoanId(), tin1.phienBanDaDuyetId(), "Lý do " + i, "cho_xu_ly",
                    T0.minusSeconds(i * 3600L)
            );
        }

        // Báo cáo thứ 5 thành công (gắn 2 ảnh bằng chứng)
        UUID anh1 = baoCaoRepository.luuAnhBangChungTamChoTest(r1.taiKhoanId());
        UUID anh2 = baoCaoRepository.luuAnhBangChungTamChoTest(r1.taiKhoanId());
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin1.tinId(), "bc-5", Map.of(
                        "lyDo", "Báo cáo thứ 5",
                        "moTa", "Chi tiết 5",
                        "anhIds", List.of(anh1.toString(), anh2.toString())
                )))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.anhIds.length()").value(2));
        assertThat(baoCaoRepository.timAnhBangChungChoTest(anh1)).get()
                .extracting(InMemoryBaoCaoViPhamRepository.AnhBangChungLuuTru::trangThai)
                .isEqualTo("da_gan");

        // Báo cáo thứ 6 bị chặn 429 VUOT_HAN_MUC_BAO_CAO và dọn ảnh tạm
        UUID anhBiChan = baoCaoRepository.luuAnhBangChungTamChoTest(r1.taiKhoanId());
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin1.tinId(), "bc-6", Map.of(
                        "lyDo", "Báo cáo thứ 6",
                        "anhIds", List.of(anhBiChan.toString())
                )))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.maLoi").value("VUOT_HAN_MUC_BAO_CAO"));
        assertThat(baoCaoRepository.layBaoCaoTheoTinChoTest(tin1.tinId())).hasSize(5);
        assertThat(baoCaoRepository.timAnhBangChungChoTest(anhBiChan)).get()
                .extracting(InMemoryBaoCaoViPhamRepository.AnhBangChungLuuTru::trangThai)
                .isEqualTo("cho_don");

        // KV-BC-03: R1 vẫn gửi được cho tin2, và R2 vẫn gửi được cho tin1
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin2.tinId(), "bc-r1-tin2", Map.of("lyDo", "Tin 2")))
                .andExpect(status().isCreated());
        mockMvc.perform(yeuCauBaoCao(r2.rawSessionCookie(), tin1.tinId(), "bc-r2-tin1", Map.of("lyDo", "R2 báo cáo")))
                .andExpect(status().isCreated());

        // KV-BC-02: Đúng 24h00m01s trước nằm ngoài cửa sổ -> R2 có 4 cái trong 24h + 1 cái ngoài 24h vẫn gửi được cái thứ 5
        for (int i = 1; i <= 3; i++) {
            baoCaoRepository.luuBaoCaoChoTest(
                    tin1.tinId(), r2.taiKhoanId(), tin1.phienBanDaDuyetId(), "R2-" + i, "cho_xu_ly",
                    T0.minusSeconds(i * 3600L)
            );
        }
        // Cái thứ 5 của R2 nằm ở t0 - 24h00m01s (ngoài cửa sổ) -> tổng trong cửa sổ là 4 -> gửi mới phải thành công
        baoCaoRepository.luuBaoCaoChoTest(
                tin1.tinId(), r2.taiKhoanId(), tin1.phienBanDaDuyetId(), "R2-old", "cho_xu_ly",
                T0.minusSeconds(24 * 3600 + 1)
        );
        mockMvc.perform(yeuCauBaoCao(r2.rawSessionCookie(), tin1.tinId(), "bc-r2-window-ok", Map.of("lyDo", "Trong hạn mức")))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("KV-BC-07 & KV-BC-08: Chặn tin chuyển chờ duyệt (409), tin xóa/gỡ/từ chối/chủ khóa (404 không lộ nội dung)")
    void kiemTraTrangThaiTinMucTieu() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture chuBiKhoa = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA, true);
        Fixture r1 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);

        TinDaTao tinSuaCho = taoTinCongKhai(chu, "dang-sua-cho");
        doiTrangThaiTin(tinSuaCho.tinId(), "cho_kiem_duyet", tinSuaCho.phienBanDaDuyetId());

        TinDaTao tinTuChoi = taoTinCongKhai(chu, "dang-tu-choi");
        doiTrangThaiTin(tinTuChoi.tinId(), "bi_tu_choi", tinTuChoi.phienBanDaDuyetId());

        TinDaTao tinXoa = taoTinCongKhai(chu, "dang-xoa");
        doiTrangThaiTin(tinXoa.tinId(), "da_xoa", tinXoa.phienBanDaDuyetId());

        Fixture chu2 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tinGo = taoTinCongKhai(chu2, "dang-go");
        doiTrangThaiTin(tinGo.tinId(), "bi_go_vi_pham", tinGo.phienBanDaDuyetId());

        // Tin công khai nhưng chủ bị khóa
        Fixture chuTam = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tinChuKhoa = taoTinCongKhai(chuTam, "dang-chu-khoa");
        permissionAndCsrfService.khoaTaiKhoanNguyenTu(chuTam.taiKhoanId(), T0);

        Map<String, Object> body = Map.of("lyDo", "Nội dung vi phạm");

        // L-SUA-CHO -> 409 TRANG_THAI_KHONG_HOP_LE
        String resp409 = mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tinSuaCho.tinId(), "bc-sua-cho", body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("TRANG_THAI_KHONG_HOP_LE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(resp409).doesNotContain("Tiêu đề công khai");

        // Duyệt lại tin -> gửi lại bằng ý định mới thành công (KV-BC-08b)
        doiTrangThaiTin(tinSuaCho.tinId(), "da_duyet", tinSuaCho.phienBanDaDuyetId());
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tinSuaCho.tinId(), "bc-sua-duyet-lai", body))
                .andExpect(status().isCreated());

        // L-SUA-TUCHOI / L-XOA / L-GO / L-PUB-K / không tồn tại -> đều 404 KHONG_TIM_THAY
        for (UUID id : List.of(tinTuChoi.tinId(), tinXoa.tinId(), tinGo.tinId(), tinChuKhoa.tinId(), UUID.randomUUID())) {
            String resp404 = mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), id, "bc-404-" + id, body))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(resp404).doesNotContain("Tiêu đề công khai");
        }
        assertThat(chuBiKhoa.taiKhoanId()).isNotNull();
    }

    @Test
    @DisplayName("KV-BC-10 (a..e): Replay trả đúng báo cáo cũ kể cả khi tin đổi chờ duyệt/xóa hoặc đã đủ 5; khác nội dung trả 409; tách biệt giữa R1 và R2")
    void kiemTraReplayBaoCaoDaNhan() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture r1 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture r2 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "dang-replay");

        Map<String, Object> body = Map.of("lyDo", "Tin lừa đảo", "moTa", "Bằng chứng rõ ràng");
        String firstResp = mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String baoCaoId = JsonPath.read(firstResp, "$.baoCaoId");

        // (a) Retry khi tin vẫn công khai -> trả đúng baoCaoId cũ
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.baoCaoId").value(baoCaoId));

        // (e) R2 dùng cùng chuỗi I-REPLAY-1 -> tạo báo cáo độc lập của R2, không nhận baoCaoId của R1
        String r2Resp = mockMvc.perform(yeuCauBaoCao(r2.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(r2Resp, "$.baoCaoId")).isNotEqualTo(baoCaoId);

        // (d) R1 đạt đủ 5 báo cáo trên tin -> retry I-REPLAY-1 vẫn trả đúng baoCaoId cũ (không bị 429)
        for (int i = 2; i <= 5; i++) {
            mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-OTHER-" + i, Map.of("lyDo", "Lý do " + i)))
                    .andExpect(status().isCreated());
        }
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.baoCaoId").value(baoCaoId));

        // (b) Chủ sửa tin sang cho_kiem_duyet -> retry I-REPLAY-1 của R1 vẫn trả đúng baoCaoId cũ
        doiTrangThaiTin(tin.tinId(), "cho_kiem_duyet", tin.phienBanDaDuyetId());
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.baoCaoId").value(baoCaoId));

        // (c) Chủ xóa tin sang da_xoa -> retry I-REPLAY-1 của R1 vẫn trả đúng baoCaoId cũ
        doiTrangThaiTin(tin.tinId(), "da_xoa", tin.phienBanDaDuyetId());
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.baoCaoId").value(baoCaoId));

        // Dùng lại I-REPLAY-1 với nội dung khác -> 409 XUNG_DOT_MA_Y_DINH
        mockMvc.perform(yeuCauBaoCao(r1.rawSessionCookie(), tin.tinId(), "I-REPLAY-1", Map.of("lyDo", "Lý do khác")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));

        // Tổng báo cáo của R1 trên tin vẫn đúng 5 (+ 1 của R2 = 6)
        assertThat(baoCaoRepository.layBaoCaoTheoTinChoTest(tin.tinId())).hasSize(6);
    }

    @Test
    void xoaTinTrongInMemoryTuDongDongBaoCaoChoXuLyKhongChamBaoCaoDaKetLuan() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture r1 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "L-DEL-INMEM-1");

        String responseBody = mockMvc.perform(yeuCauBaoCao(
                        r1.rawSessionCookie(),
                        tin.tinId(),
                        "I-DEL-PENDING-1",
                        Map.of("lyDo", "Tin sai giá niêm yết")
                ))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        UUID baoCaoChoXuLyId = UUID.fromString(JsonPath.read(responseBody, "$.baoCaoId"));
        UUID baoCaoDaBacBoId = baoCaoRepository.luuBaoCaoChoTest(
                tin.tinId(),
                r1.taiKhoanId(),
                tin.phienBanDaDuyetId(),
                "Báo cáo cũ đã bác bỏ",
                "da_bac_bo",
                T0.minusSeconds(60)
        );

        long phienBanCapNhat = tinDangRepository.timTinTheoId(tin.tinId()).orElseThrow().phienBanCapNhat();
        Instant thoiDiemXoa = T0.plusSeconds(300);
        tinDangRepository.xoaTinTrongTransaction(new DuLieuXoaTin(
                tin.tinId(),
                chu.taiKhoanId(),
                phienBanCapNhat,
                thoiDiemXoa,
                "DEL-KEY-1",
                "hash-del-1"
        ));

        Map<UUID, InMemoryBaoCaoViPhamRepository.BaoCaoLuuTru> baoCaoMap = new LinkedHashMap<>();
        for (InMemoryBaoCaoViPhamRepository.BaoCaoLuuTru bc : baoCaoRepository.layBaoCaoTheoTinChoTest(tin.tinId())) {
            baoCaoMap.put(bc.id(), bc);
        }

        InMemoryBaoCaoViPhamRepository.BaoCaoLuuTru choXuLySauXoa = baoCaoMap.get(baoCaoChoXuLyId);
        assertThat(choXuLySauXoa).isNotNull();
        assertThat(choXuLySauXoa.trangThai()).isEqualTo(InMemoryBaoCaoViPhamRepository.TRANG_THAI_DA_DONG);
        assertThat(choXuLySauXoa.lyDoDong()).isEqualTo(InMemoryBaoCaoViPhamRepository.LY_DO_DONG_TIN_DA_XOA);
        assertThat(choXuLySauXoa.dongLuc()).isEqualTo(thoiDiemXoa);

        InMemoryBaoCaoViPhamRepository.BaoCaoLuuTru daBacBoSauXoa = baoCaoMap.get(baoCaoDaBacBoId);
        assertThat(daBacBoSauXoa).isNotNull();
        assertThat(daBacBoSauXoa.trangThai()).isEqualTo("da_bac_bo");
        assertThat(daBacBoSauXoa.lyDoDong()).isNull();
        assertThat(daBacBoSauXoa.dongLuc()).isNull();
    }

    private MockHttpServletRequestBuilder yeuCauBaoCao(
            String rawSessionCookie,
            UUID tinId,
            String idempotencyKey,
            Map<String, Object> body
    ) {
        return yeuCauBaoCao(rawSessionCookie, tinId, idempotencyKey, ChuanHoaJson.toJsonString(body));
    }

    private MockHttpServletRequestBuilder yeuCauBaoCao(
            String rawSessionCookie,
            UUID tinId,
            String idempotencyKey,
            String body
    ) {
        String csrfToken = sessionLifecycleAdapter.issueSessionCsrfToken(rawSessionCookie);
        return post("/api/listings/{id}/reports", tinId)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-CSRF-Token", csrfToken)
                .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, idempotencyKey)
                .cookie(
                        new Cookie(cookieConfig.getSessionCookieName(), rawSessionCookie),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
                )
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private Fixture taoNguoiDung(VaiTroTaiKhoan vaiTro, TrangThaiTaiKhoan trangThai, boolean emailDaXacMinh) {
        UUID taiKhoanId = UUID.randomUUID();
        TaiKhoan tk = TaiKhoan.khoiPhucTuLuuTru(
                taiKhoanId,
                UUID.randomUUID(),
                "user-" + taiKhoanId + "@example.test",
                "Người thử",
                "0901234567",
                vaiTro,
                trangThai,
                emailDaXacMinh,
                0L,
                "san_sang",
                null,
                T0,
                T0,
                T0
        );
        taiKhoanRepository.save(tk);
        String rawCookie = "sess-" + UUID.randomUUID();
        String hash = sessionLifecycleAdapter.hashSessionCookie(rawCookie);
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(),
                taiKhoanId,
                hash,
                0L,
                T0,
                null,
                null,
                UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8),
                "refresh".getBytes(StandardCharsets.UTF_8),
                T0.plusSeconds(3600),
                "v1",
                0L,
                null,
                null,
                false
        ));
        return new Fixture(taiKhoanId, rawCookie);
    }

    private TinDaTao taoTinCongKhai(Fixture chu, String idempotencyKey) {
        UUID anhId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(anhId, chu.taiKhoanId(), anhId + ".jpg", anhId + "-d.jpg", DinhDangAnh.JPEG, 1024);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tieuDe", "Tiêu đề công khai " + idempotencyKey);
        payload.put("moTa", "Mô tả chi tiết căn hộ trung tâm quận 1");
        payload.put("loaiGiaoDich", "ban");
        payload.put("loaiBds", "can_ho");
        payload.put("giaGoc", "2500000000");
        payload.put("donViGia", "vnd_tong");
        payload.put("dienTichM2", "65");
        payload.put("diaChi", "123 Lê Lợi, Quận 1");
        payload.put("khuVuc", "quan_1");
        payload.put("viDo", "10.7769");
        payload.put("kinhDo", "106.7009");
        payload.put("anhIds", List.of(anhId.toString()));
        TinGhiKetQua kq = tinDangService.dangTin(chu.rawSessionCookie(), idempotencyKey, payload);
        doiTrangThaiTin(kq.tinId(), "da_duyet", kq.phienBanHienTaiId());
        return new TinDaTao(kq.tinId(), kq.phienBanHienTaiId());
    }

    private void doiTrangThaiTin(UUID tinId, String trangThaiMoi, UUID phienBanDaDuyetId) {
        tinDangRepository.datTrangThaiTinChoTest(tinId, trangThaiMoi, phienBanDaDuyetId);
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

    private record Fixture(UUID taiKhoanId, String rawSessionCookie) {
    }

    private record TinDaTao(UUID tinId, UUID phienBanDaDuyetId) {
    }
}
