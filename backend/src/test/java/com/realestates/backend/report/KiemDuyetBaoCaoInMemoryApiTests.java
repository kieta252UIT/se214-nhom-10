package com.realestates.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaRow;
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
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository.ThongBaoLuuTru;
import com.realestates.backend.report.infrastructure.InMemoryKiemDuyetBaoCaoRepository;
import com.realestates.backend.wallet.domain.GoiDayTin;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository.SuKienGoiLuuTru;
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
import org.hamcrest.Matchers;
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
    private InMemoryQuanTriTaiKhoanRepository quanTriTaiKhoanRepository;
    private InMemoryBaoCaoViPhamRepository baoCaoRepository;
    private InMemoryKiemDuyetBaoCaoRepository kiemDuyetBaoCaoRepository;
    private TinDangService tinDangService;
    private QuanLyTinService quanLyTinService;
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
        quanTriTaiKhoanRepository = new InMemoryQuanTriTaiKhoanRepository(taiKhoanRepository);
        baoCaoRepository = new InMemoryBaoCaoViPhamRepository(tinDangRepository, quanTriTaiKhoanRepository);
        kiemDuyetBaoCaoRepository = new InMemoryKiemDuyetBaoCaoRepository(
                baoCaoRepository,
                tinDangRepository,
                anhTinRepository,
                goiDayTinRepository,
                taiKhoanRepository,
                quanTriTaiKhoanRepository
        );
        Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
        tinDangService = new TinDangService(
                permissionAndCsrfService,
                tinDangRepository,
                new MacDinhBanDoAdapter("sandbox"),
                fixedClock
        );
        quanLyTinService = new QuanLyTinService(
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
                .alwaysDo(com.realestates.backend.contract.P5HttpEvidence::record)
                .build();
    }

    @Test
    void taoBaoCaoDocHangChoGuiQuyetDinhVaDocLaiTrangThaiTrongInMemory() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui2 = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao tin = taoTinCongKhai(chu, "tin-inmem-1");
        GoiDayTin goi = GoiDayTin.taoMoiDangHoatDong(tin.tinId(), Duration.ofDays(7), T0);
        goiDayTinRepository.save(goi);

        String baoCaoId = guiBaoCao(nguoiGui, tin, "gui-bc-inmem-1", "Tin có dấu hiệu sai giá bán so với thực tế");
        String baoCao2Id = guiBaoCao(nguoiGui2, tin, "gui-bc-inmem-2", "Tin có dấu hiệu sai diện tích");

        mockMvc.perform(get("/api/moderation/reports")
                        .param("trangThai", "cho_xu_ly")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(2))
                .andExpect(jsonPath("$.noiDung.length()").value(2))
                .andExpect(jsonPath("$.noiDung[*].id").value(Matchers.containsInAnyOrder(baoCaoId, baoCao2Id)))
                .andExpect(jsonPath("$.noiDung[0].tinId").value(tin.tinId().toString()))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("cho_xu_ly"));

        MvcResult chiTietResult = mockMvc.perform(get("/api/moderation/reports/{id}", baoCaoId)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.id").value(baoCaoId))
                .andExpect(jsonPath("$.chuTinId").value(chu.taiKhoanId().toString()))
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

        // Replay cùng Idempotency-Key không tạo thêm thông báo hay sự kiện gói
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
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_xac_nhan"));

        // Báo cáo thứ 2 cho cùng tin xác nhận theo phiên bản cập nhật mới -> không ghi thêm sự kiện gói
        mockMvc.perform(post("/api/moderation/reports/{id}/decision", baoCao2Id)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfKdv)
                        .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"1\"")
                        .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qdkdv-inmem-2")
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
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_xac_nhan"))
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"));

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
                .andExpect(jsonPath("$.tongSo").value(2));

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
        GoiDayTin goiSauGo = goiDayTinRepository.findById(goi.id()).orElseThrow();
        assertThat(goiSauGo.trangThai()).isEqualTo("ket_thuc_do_go_tin");
        assertThat(goiSauGo.thoiLuongConLai()).isEqualTo(Duration.ZERO);
        assertThat(goiSauGo.hetHanLuc()).isNull();
        List<SuKienGoiLuuTru> suKienGoi = goiDayTinRepository.laySuKienGoiTheoGoiId(goi.id());
        assertThat(suKienGoi).hasSize(1);
        assertThat(suKienGoi.get(0).loai()).isEqualTo("ket_thuc_do_go_vi_pham");
        assertThat(suKienGoi.get(0).nguoiThucHienId()).isEqualTo(kdv.taiKhoanId());
        assertThat(suKienGoi.get(0).thoiLuongTruoc()).isEqualTo(Duration.ofDays(7));
        assertThat(suKienGoi.get(0).thoiLuongSau()).isEqualTo(Duration.ZERO);

        List<ThongBaoLuuTru> tb1 = baoCaoRepository.layThongBaoTheoBaoCao(UUID.fromString(baoCaoId));
        assertThat(tb1).hasSize(1);
        assertThat(tb1.get(0).loaiThongBao()).isEqualTo("bao_cao_xac_nhan");
        assertThat(tb1.get(0).nguoiNhanId()).isEqualTo(nguoiGui.taiKhoanId());
        assertThat(baoCaoRepository.layThongBaoTheoBaoCao(UUID.fromString(baoCao2Id))).hasSize(1);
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
            // Danh sách xếp mới nhất trước nên báo cáo gửi sớm nhất nằm ở vị trí thứ 51.
            if (i == 0) {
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

        // Replay cùng Idempotency-Key vẫn giữ đúng 1 thông báo bác bỏ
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

        List<ThongBaoLuuTru> tbBacBo = baoCaoRepository.layThongBaoTheoBaoCao(UUID.fromString(baoCao1));
        assertThat(tbBacBo).hasSize(1);
        assertThat(tbBacBo.get(0).loaiThongBao()).isEqualTo("bao_cao_bac_bo");
        assertThat(tbBacBo.get(0).nguoiNhanId()).isEqualTo(nguoiGui.taiKhoanId());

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

        // Chủ tin có sẵn phiếu chờ admin + 3 tin vi phạm -> vẫn 200 da_xac_nhan, coTheDeXuatKhoa = false
        Fixture chuChoAdmin = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        TinDaTao c1 = taoTinCongKhai(chuChoAdmin, "ca-1");
        TinDaTao c2 = taoTinCongKhai(chuChoAdmin, "ca-2");
        TinDaTao c3 = taoTinCongKhai(chuChoAdmin, "ca-3");
        String bcC1 = guiBaoCao(nguoiGui, c1, "g-ca-1", "Vi phạm chờ admin 1");
        String bcC2 = guiBaoCao(nguoiGui, c2, "g-ca-2", "Vi phạm chờ admin 2");
        String bcC3 = guiBaoCao(nguoiGui, c3, "g-ca-3", "Vi phạm chờ admin 3");
        xacNhanViPham(kdv, bcC1, c1, "q-ca-1", false);
        xacNhanViPham(kdv, bcC2, c2, "q-ca-2", false);
        quanTriTaiKhoanRepository.taoYeuCauKhoaTrongGiaoDich(new YeuCauKhoaRow(
                UUID.randomUUID(),
                chuChoAdmin.taiKhoanId(),
                kdv.taiKhoanId(),
                QuanTriTaiKhoanRepository.YEU_CAU_CHO_ADMIN,
                "Đã có phiếu chờ duyệt khóa",
                "{}",
                T0,
                null,
                null,
                null
        ));
        xacNhanViPham(kdv, bcC3, c3, "q-ca-3", false);
        assertThat(quanTriTaiKhoanRepository.docSuKienViPhamCuaChuTinTrongGiaoDich(chuChoAdmin.taiKhoanId()))
                .hasSize(3);
    }

    @Test
    void dongBaoCaoDoTinDaXoaVaKetThucGoiTamDungTrongInMemory() throws Exception {
        Fixture chu = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture nguoiGui = taoNguoiDung(VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true);
        Fixture kdv = taoNguoiDung(VaiTroTaiKhoan.KIEM_DUYET_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true);

        // Ca 1: Chủ tin xóa trước -> báo cáo đóng sẵn -> KDV gửi quyết định & replay cùng key vẫn giữ 1 thông báo
        TinDaTao tinDaXoa = taoTinCongKhai(chu, "tin-xoa-1");
        String bcDaXoa = guiBaoCao(nguoiGui, tinDaXoa, "gui-xoa-1", "Tin cần kiểm tra trước khi xóa");
        quanLyTinService.xoaTin(chu.rawSessionCookie(), tinDaXoa.tinId(), "chu-xoa-1", "\"0\"");
        String csrfKdv = sessionLifecycleAdapter.issueSessionCsrfToken(kdv.rawSessionCookie());
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/moderation/reports/{id}/decision", bcDaXoa)
                            .header(HttpHeaders.ORIGIN, ORIGIN)
                            .header("X-CSRF-Token", csrfKdv)
                            .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"0\"")
                            .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qd-dong-replay")
                            .cookie(
                                    new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                    new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                            )
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(ChuanHoaJson.toJsonString(Map.of(
                                    "phienBanDaDuyetDaXemId", tinDaXoa.phienBanDaDuyetId().toString(),
                                    "ketLuan", "xac_nhan_vi_pham",
                                    "lyDo", "Xác nhận báo cáo"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.trangThaiBaoCao").value("da_dong"))
                    .andExpect(jsonPath("$.lyDoDong").value("tin_da_xoa"));
        }
        List<ThongBaoLuuTru> tbDong = baoCaoRepository.layThongBaoTheoBaoCao(UUID.fromString(bcDaXoa));
        assertThat(tbDong).hasSize(1);
        assertThat(tbDong.get(0).loaiThongBao()).isEqualTo("bao_cao_dong_tin_xoa");

        // Ca 2: Tin đang da_xoa nhưng báo cáo vẫn cho_xu_ly -> quyết định đóng & ghi đúng 1 thông báo
        TinDaTao tinXoaTre = taoTinCongKhai(chu, "tin-xoa-2");
        String bcXoaTre = guiBaoCao(nguoiGui, tinXoaTre, "gui-xoa-2", "Tin vi phạm nội dung");
        tinDangRepository.datTrangThaiTinChoTest(tinXoaTre.tinId(), "da_xoa", tinXoaTre.phienBanDaDuyetId());
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/moderation/reports/{id}/decision", bcXoaTre)
                            .header(HttpHeaders.ORIGIN, ORIGIN)
                            .header("X-CSRF-Token", csrfKdv)
                            .header(KiemDuyetBaoCaoService.HEADER_IF_MATCH, "\"0\"")
                            .header(KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, "qd-dong-2")
                            .cookie(
                                    new Cookie(cookieConfig.getSessionCookieName(), kdv.rawSessionCookie()),
                                    new Cookie(cookieConfig.getCsrfCookieName(), csrfKdv)
                            )
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(ChuanHoaJson.toJsonString(Map.of(
                                    "phienBanDaDuyetDaXemId", tinXoaTre.phienBanDaDuyetId().toString(),
                                    "ketLuan", "xac_nhan_vi_pham",
                                    "lyDo", "Xác nhận báo cáo"
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.trangThaiBaoCao").value("da_dong"));
        }
        assertThat(baoCaoRepository.layThongBaoTheoBaoCao(UUID.fromString(bcXoaTre)))
                .hasSize(1)
                .first()
                .extracting(ThongBaoLuuTru::loaiThongBao)
                .isEqualTo("bao_cao_dong_tin_xoa");

        // Ca 3: Gói đang tam_dung_cho_duyet có thoiLuongConLai=1234s -> giữ đúng thoiLuongTruoc và hetHanLuc=null
        TinDaTao tinTamDung = taoTinCongKhai(chu, "tin-tam-dung");
        GoiDayTin goiTamDung = new GoiDayTin(
                UUID.randomUUID(),
                tinTamDung.tinId(),
                "tam_dung_cho_duyet",
                Duration.ofSeconds(1234),
                null
        );
        goiDayTinRepository.save(goiTamDung);
        String bcTamDung = guiBaoCao(nguoiGui, tinTamDung, "gui-tam-dung", "Vi phạm gói tạm dừng");
        xacNhanViPham(kdv, bcTamDung, tinTamDung, "qd-tam-dung", false);
        GoiDayTin goiTamDungSau = goiDayTinRepository.findById(goiTamDung.id()).orElseThrow();
        assertThat(goiTamDungSau.trangThai()).isEqualTo("ket_thuc_do_go_tin");
        assertThat(goiTamDungSau.thoiLuongConLai()).isEqualTo(Duration.ZERO);
        assertThat(goiTamDungSau.hetHanLuc()).isNull();
        List<SuKienGoiLuuTru> skTamDung = goiDayTinRepository.laySuKienGoiTheoGoiId(goiTamDung.id());
        assertThat(skTamDung).hasSize(1);
        assertThat(skTamDung.get(0).thoiLuongTruoc()).isEqualTo(Duration.ofSeconds(1234));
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
