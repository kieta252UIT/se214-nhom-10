package com.realestates.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.controller.DanhSachTinCuaToiController;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.MacDinhBanDoAdapter;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import com.realestates.backend.report.application.KiemDuyetBaoCaoService;
import com.realestates.backend.report.controller.BaoCaoViPhamController;
import com.realestates.backend.report.controller.KiemDuyetBaoCaoController;
import com.realestates.backend.report.exception.ReportExceptionHandler;
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository;
import com.realestates.backend.report.infrastructure.InMemoryKiemDuyetBaoCaoRepository;
import com.realestates.backend.wallet.domain.GoiDayTin;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

class KiemDuyetBaoCaoInMemoryApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant T0 = Instant.parse("2026-11-10T03:00:00Z");

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private CurrentPermissionAndCsrfService permissionAndCsrfService;
    private InMemoryAnhTinRepository anhTinRepository;
    private InMemoryAnhStorageAdapter anhStorageAdapter;
    private InMemoryTinDangRepository tinDangRepository;
    private InMemoryGoiDayTinRepository goiDayTinRepository;
    private InMemoryBaoCaoViPhamRepository baoCaoRepository;
    private InMemoryKiemDuyetBaoCaoRepository kiemDuyetBaoCaoRepository;
    private TinDangService tinDangService;
    private MockMvc mockMvc;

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
        anhStorageAdapter = new InMemoryAnhStorageAdapter();
        tinDangRepository = new InMemoryTinDangRepository(anhTinRepository);
        goiDayTinRepository = new InMemoryGoiDayTinRepository();
        baoCaoRepository = new InMemoryBaoCaoViPhamRepository(tinDangRepository);
        kiemDuyetBaoCaoRepository = new InMemoryKiemDuyetBaoCaoRepository(
                baoCaoRepository,
                tinDangRepository,
                anhTinRepository,
                goiDayTinRepository
        );
        Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
        tinDangService = new TinDangService(
                permissionAndCsrfService,
                tinDangRepository,
                new MacDinhBanDoAdapter("sandbox"),
                fixedClock
        );
        QuanLyTinService quanLyTinService = new QuanLyTinService(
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
        KiemDuyetBaoCaoService kiemDuyetBaoCaoService = new KiemDuyetBaoCaoService(
                permissionAndCsrfService,
                kiemDuyetBaoCaoRepository,
                anhStorageAdapter,
                fixedClock
        );
        ObjectMapper objectMapper = new ObjectMapper();
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new BaoCaoViPhamController(guiBaoCaoService, cookieConfig, objectMapper),
                        new KiemDuyetBaoCaoController(kiemDuyetBaoCaoService, cookieConfig, objectMapper),
                        new DanhSachTinCuaToiController(quanLyTinService, cookieConfig)
                )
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
    void taoBaoCaoDocHangChoGuiQuyetDinhVaDocLaiTrangThaiTrongInMemory() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "tin-inmem-1");
        goiDayTinRepository.save(GoiDayTin.taoMoiDangHoatDong(tin.tinId(), Duration.ofDays(7), T0));

        String baoCaoId = guiBaoCao(nguoiGui, tin, "gui-bc-inmem-1", "Tin có dấu hiệu sai giá bán so với thực tế");

        mockMvc.perform(get("/api/moderation/reports")
                        .param("trangThai", "cho_xu_ly")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung.length()").value(1))
                .andExpect(jsonPath("$.noiDung[0].id").value(baoCaoId))
                .andExpect(jsonPath("$.noiDung[0].tinId").value(tin.tinId().toString()))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("cho_xu_ly"));

        MvcResult chiTietResult = mockMvc.perform(get("/api/moderation/reports/{id}", baoCaoId)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.id").value(baoCaoId))
                .andExpect(jsonPath("$.phienBanDaDuyetId").value(tin.phienBanDaDuyetId().toString()))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.id").value(tin.phienBanDaDuyetId().toString()))
                .andReturn();

        String etag = chiTietResult.getResponse().getHeader(HttpHeaders.ETAG);
        String csrfKdv = sessionLifecycleAdapter.issueSessionCsrfToken(kdv.rawSessionCookie());
        String lyDoGo = "Tin rao sai thong tin gia sau khi kiem tra";

        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCaoId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, etag)
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qdkdv-inmem-1")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "phienBanDaDuyetDaXemId", tin.phienBanDaDuyetId().toString(),
                                "ketLuan", "xac_nhan_vi_pham",
                                "lyDo", lyDoGo
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_xac_nhan"))
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$.ketLuan").value("xac_nhan_vi_pham"));

        mockMvc.perform(get("/api/moderation/reports")
                        .param("trangThai", "cho_xu_ly")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(0))
                .andExpect(jsonPath("$.noiDung.length()").value(0));

        mockMvc.perform(get("/api/moderation/reports")
                        .param("trangThai", "da_xac_nhan")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].id").value(baoCaoId))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("da_xac_nhan"));

        mockMvc.perform(get("/api/moderation/reports/{id}", baoCaoId)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThai").value("da_xac_nhan"))
                .andExpect(jsonPath("$.lyDoQuyetDinh").value(lyDoGo))
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"));

        mockMvc.perform(get("/api/me/listings/{id}", tin.tinId())
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), chu.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThai").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$.lyDoNgungHienThi").value(lyDoGo));

        assertThat(goiDayTinRepository.findGoiChuaKetThuc(tin.tinId())).isEmpty();
    }

    @Test
    void phanTrang51BaoCaoDaDongVaMoDuocBaoCaoThu51() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "tin-inmem-51");

        UUID baoCaoThu51Id = null;
        for (int i = 0; i < 51; i++) {
            UUID id = baoCaoRepository.luuBaoCaoChoTest(
                    tin.tinId(),
                    nguoiGui.taiKhoanId(),
                    tin.phienBanDaDuyetId(),
                    "da_dong_" + i,
                    "da_dong",
                    T0.plusSeconds(i)
            );
            if (i == 50) {
                baoCaoThu51Id = id;
            }
        }

        mockMvc.perform(get("/api/moderation/reports")
                        .param("trangThai", "da_dong")
                        .param("trang", "1")
                        .param("kichThuoc", "50")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(51))
                .andExpect(jsonPath("$.noiDung.length()").value(1))
                .andExpect(jsonPath("$.noiDung[0].id").value(baoCaoThu51Id.toString()));

        mockMvc.perform(get("/api/moderation/reports/{id}", baoCaoThu51Id)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(baoCaoThu51Id.toString()))
                .andExpect(jsonPath("$.trangThai").value("da_dong"));
    }

    @Test
    void bacBoReplayVaKiemTraXungDotPhienBanTrongInMemory() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "tin-inmem-bacbo");

        String baoCao1 = guiBaoCao(nguoiGui, tin, "gui-bb-1", "Noi dung khong dung");
        String csrfKdv = sessionLifecycleAdapter.issueSessionCsrfToken(kdv.rawSessionCookie());

        // Lệch If-Match -> 412 PHIEN_BAN_CU
        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCao1)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"99\"")
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qd-stale")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "phienBanDaDuyetDaXemId", tin.phienBanDaDuyetId().toString(),
                                "ketLuan", "bac_bo",
                                "lyDo", "Tin hop le"
                        ))))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.maLoi").value("PHIEN_BAN_CU"));

        // Bác bỏ hợp lệ -> 200 da_bac_bo
        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCao1)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"0\"")
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qd-bb-1")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "phienBanDaDuyetDaXemId", tin.phienBanDaDuyetId().toString(),
                                "ketLuan", "bac_bo",
                                "lyDo", "Khong du can cu vi pham"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_bac_bo"));

        // Gửi ý định mới vào báo cáo đã xử lý -> 409 BAO_CAO_DA_XU_LY
        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCao1)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"0\"")
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qd-bb-dup")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "phienBanDaDuyetDaXemId", tin.phienBanDaDuyetId().toString(),
                                "ketLuan", "bac_bo",
                                "lyDo", "Khong du can cu vi pham"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("BAO_CAO_DA_XU_LY"));
    }

    @Test
    void chuTinBiKhoaVaQuanTriVienTraCoTheDeXuatKhoaFalseInMemory() throws Exception {
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);

        // Chủ tin hoạt động đạt 3 vi phạm -> coTheDeXuatKhoa = true ở lần thứ 3
        Fixture chuHoatDong = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao h1 = taoTinCongKhai(chuHoatDong, "hd-1");
        TinDaTao h2 = taoTinCongKhai(chuHoatDong, "hd-2");
        TinDaTao h3 = taoTinCongKhai(chuHoatDong, "hd-3");
        xacNhanViPham(kdv, guiBaoCao(nguoiGui, h1, "g-hd-1", "Vi phạm tin 1"), h1, "q-hd-1", false);
        xacNhanViPham(kdv, guiBaoCao(nguoiGui, h2, "g-hd-2", "Vi phạm tin 2"), h2, "q-hd-2", false);
        xacNhanViPham(kdv, guiBaoCao(nguoiGui, h3, "g-hd-3", "Vi phạm tin 3"), h3, "q-hd-3", true);

        // Chủ tin bị khóa trước khi xác nhận tin thứ 3 -> vẫn 200 da_xac_nhan, coTheDeXuatKhoa = false
        Fixture chuBiKhoa = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao l1 = taoTinCongKhai(chuBiKhoa, "bk-1");
        TinDaTao l2 = taoTinCongKhai(chuBiKhoa, "bk-2");
        TinDaTao l3 = taoTinCongKhai(chuBiKhoa, "bk-3");
        String bcL1 = guiBaoCao(nguoiGui, l1, "g-bk-1", "Vi phạm 1");
        String bcL2 = guiBaoCao(nguoiGui, l2, "g-bk-2", "Vi phạm 2");
        String bcL3 = guiBaoCao(nguoiGui, l3, "g-bk-3", "Vi phạm 3");
        xacNhanViPham(kdv, bcL1, l1, "q-bk-1", false);
        xacNhanViPham(kdv, bcL2, l2, "q-bk-2", false);
        TaiKhoan tkBiKhoa = taiKhoanRepository.findById(chuBiKhoa.taiKhoanId()).orElseThrow()
                .capNhatTrangThai(TrangThaiTaiKhoan.BI_KHOA, T0.plusSeconds(10));
        taiKhoanRepository.save(tkBiKhoa);
        xacNhanViPham(kdv, bcL3, l3, "q-bk-3", false);

        // Chủ tin có vai trò Quản trị viên -> coTheDeXuatKhoa = false
        Fixture chuAdmin = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao a1 = taoTinCongKhai(chuAdmin, "ad-1");
        TinDaTao a2 = taoTinCongKhai(chuAdmin, "ad-2");
        TinDaTao a3 = taoTinCongKhai(chuAdmin, "ad-3");
        String bcA1 = guiBaoCao(nguoiGui, a1, "g-ad-1", "Vi phạm admin 1");
        String bcA2 = guiBaoCao(nguoiGui, a2, "g-ad-2", "Vi phạm admin 2");
        String bcA3 = guiBaoCao(nguoiGui, a3, "g-ad-3", "Vi phạm admin 3");
        xacNhanViPham(kdv, bcA1, a1, "q-ad-1", false);
        xacNhanViPham(kdv, bcA2, a2, "q-ad-2", false);
        TaiKhoan tkGoc = taiKhoanRepository.findById(chuAdmin.taiKhoanId()).orElseThrow();
        taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                tkGoc.getId(),
                tkGoc.getSupabaseAuthUserId(),
                tkGoc.getEmail(),
                tkGoc.getHoTen(),
                tkGoc.getSoDienThoai(),
                VaiTroTaiKhoan.QUAN_TRI_VIEN,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                tkGoc.getMocThuHoi(),
                tkGoc.getTrangThaiDongBoAuth(),
                tkGoc.getMaThaoTacAuth(),
                tkGoc.getCapNhatAuthLuc(),
                tkGoc.getTaoLuc(),
                T0.plusSeconds(20)
        ));
        xacNhanViPham(kdv, bcA3, a3, "q-ad-3", false);
    }

    private String guiBaoCao(Fixture nguoiGui, TinDaTao tin, String key, String lyDo) throws Exception {
        String csrfGui = sessionLifecycleAdapter.issueSessionCsrfToken(nguoiGui.rawSessionCookie());
        MvcResult taoResult = mockMvc.perform(post("/api/listings/{id}/reports", tin.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfGui)
                        .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, key)
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), nguoiGui.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfGui)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "lyDo", lyDo,
                                "moTa", "Mô tả chi tiết để kiểm duyệt viên kiểm tra"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(taoResult.getResponse().getContentAsString(), "$.baoCaoId");
    }

    private void xacNhanViPham(
            Fixture kdv,
            String baoCaoId,
            TinDaTao tin,
            String key,
            boolean kyVongDeXuatKhoa
    ) throws Exception {
        String csrfKdv = sessionLifecycleAdapter.issueSessionCsrfToken(kdv.rawSessionCookie());
        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCaoId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"0\"")
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, key)
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ChuanHoaJson.toJsonString(Map.of(
                                "phienBanDaDuyetDaXemId", tin.phienBanDaDuyetId().toString(),
                                "ketLuan", "xac_nhan_vi_pham",
                                "lyDo", "Xác nhận tin vi phạm quy định"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_xac_nhan"))
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$.coTheDeXuatKhoa").value(kyVongDeXuatKhoa));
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
        tinDangRepository.datTrangThaiTinChoTest(kq.tinId(), "da_duyet", kq.phienBanHienTaiId());
        return new TinDaTao(kq.tinId(), kq.phienBanHienTaiId());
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
