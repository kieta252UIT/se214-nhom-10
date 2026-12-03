package com.realestates.backend.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.config.WebConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.listing.application.BanDoPort;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.controller.DanhSachTinCuaToiController;
import com.realestates.backend.listing.controller.QuanLyTinController;
import com.realestates.backend.listing.controller.TinDangController;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.MacDinhBanDoAdapter;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.application.ViDienTuApplicationService;
import com.realestates.backend.wallet.controller.QuanLyGoiDayTinController;
import com.realestates.backend.wallet.controller.ViDienTuController;
import com.realestates.backend.wallet.exception.WalletPackageExceptionHandler;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryKiemTraTinAdapter;
import com.realestates.backend.wallet.infrastructure.InMemoryLanMuaGoiRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S2-17: Rà đường dẫn và chạy smoke ví trên bản tích hợp, tự động hóa bước ổn định.
 * Kiểm chứng toàn trình (End-to-End API Smoke):
 * 1. Xin CSRF (/api/csrf) & kiểm tra phiên (/api/me)
 * 2. Chủ tin đăng tin mới (/api/listings) -> duyệt tin sang da_duyet -> kiểm tra (/api/me/listings)
 * 3. Mở ví (/api/me/wallet & /api/wallet/me) = 0 VNĐ -> Nạp số dư thử nghiệm 500.000 VNĐ (/api/me/wallet/seed-test-balance)
 * 4. Báo giá gói đẩy tin (/api/listings/{id}/boost-quote & alias /packages/current)
 * 5. Mua mới gói 7 ngày (49.000 VNĐ) (/api/listings/{id}/boost-purchases) + Phát lại Replay Idempotency-Key
 * 6. Mua cộng dồn gói 30 ngày (179.000 VNĐ) theo luật Q16 -> Tổng hạn 37 ngày, số dư còn 272.000 VNĐ, sổ giao dịch khớp tuyệt đối 3 bút toán.
 */
class WalletIntegrationSmokeTest {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "SMOKE_TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MIN";
    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T09:00:00Z");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mockMvc;

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private InMemoryAnhTinRepository anhTinRepository;
    private InMemoryTinDangRepository tinDangRepository;
    private InMemoryViDienTuRepository viDienTuRepository;
    private InMemoryGiaoDichViRepository giaoDichViRepository;
    private InMemoryGoiDayTinRepository goiDayTinRepository;
    private InMemoryLanMuaGoiRepository lanMuaGoiRepository;

    private UUID ownerId;
    private String rawSessionCookie;

    @Configuration
    @EnableWebMvc
    @Import({
            WebConfig.class,
            WalletPackageExceptionHandler.class,
            AuthSessionSecurityExceptionHandler.class,
            AuthExceptionHandler.class,
            ListingExceptionHandler.class,
            GlobalApiExceptionHandler.class
    })
    static class SmokeWebMvcConfig {

        static AuthCsrfAndMeController authCsrfAndMeController;
        static TinDangController tinDangController;
        static DanhSachTinCuaToiController danhSachTinCuaToiController;
        static QuanLyTinController quanLyTinController;
        static ViDienTuController viDienTuController;
        static QuanLyGoiDayTinController quanLyGoiDayTinController;

        @Bean
        AuthCsrfAndMeController authCsrfAndMeController() {
            return authCsrfAndMeController;
        }

        @Bean
        TinDangController tinDangController() {
            return tinDangController;
        }

        @Bean
        DanhSachTinCuaToiController danhSachTinCuaToiController() {
            return danhSachTinCuaToiController;
        }

        @Bean
        QuanLyTinController quanLyTinController() {
            return quanLyTinController;
        }

        @Bean
        ViDienTuController viDienTuController() {
            return viDienTuController;
        }

        @Bean
        QuanLyGoiDayTinController quanLyGoiDayTinController() {
            return quanLyGoiDayTinController;
        }
    }

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);

        cookieConfig = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookieConfig, "cookieSecure", true);
        ReflectionTestUtils.setField(cookieConfig, "sessionCookieName", AuthSessionCookieConfig.SESSION_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "csrfCookieName", AuthSessionCookieConfig.CSRF_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "sessionMaxAgeSeconds", AuthSessionCookieConfig.SESSION_MAX_AGE_SECONDS);
        ReflectionTestUtils.setField(cookieConfig, "sessionPersistent", true);

        CurrentPermissionAndCsrfService permissionService = new CurrentPermissionAndCsrfService(
                taiKhoanRepository,
                phienXacThucRepository,
                sessionLifecycleAdapter,
                List.of(ORIGIN)
        );

        anhTinRepository = new InMemoryAnhTinRepository();
        tinDangRepository = new InMemoryTinDangRepository(anhTinRepository);
        BanDoPort banDoPort = new MacDinhBanDoAdapter("sandbox");

        TinDangService tinDangService = new TinDangService(
                permissionService,
                tinDangRepository,
                banDoPort,
                clock
        );
        QuanLyTinService quanLyTinService = new QuanLyTinService(
                permissionService,
                tinDangRepository,
                banDoPort,
                clock
        );

        viDienTuRepository = new InMemoryViDienTuRepository();
        giaoDichViRepository = new InMemoryGiaoDichViRepository();
        goiDayTinRepository = new InMemoryGoiDayTinRepository();
        lanMuaGoiRepository = new InMemoryLanMuaGoiRepository();
        InMemoryKiemTraTinAdapter kiemTraTinAdapter = new InMemoryKiemTraTinAdapter(Optional.of(tinDangRepository));

        // Bật choPhepKhoiTaoSoDuThu = true để kiểm thử trọn vẹn luồng nạp thử nghiệm trên trang Ví (/vi-tien)
        ViDienTuApplicationService viDienTuService = new ViDienTuApplicationService(
                permissionService,
                viDienTuRepository,
                giaoDichViRepository,
                clock,
                true
        );
        QuanLyGoiDayTinApplicationService goiDayTinService = new QuanLyGoiDayTinApplicationService(
                permissionService,
                taiKhoanRepository,
                kiemTraTinAdapter,
                viDienTuRepository,
                giaoDichViRepository,
                goiDayTinRepository,
                lanMuaGoiRepository,
                clock
        );

        SmokeWebMvcConfig.authCsrfAndMeController = new AuthCsrfAndMeController(permissionService, cookieConfig);
        SmokeWebMvcConfig.tinDangController = new TinDangController(tinDangService, cookieConfig);
        SmokeWebMvcConfig.danhSachTinCuaToiController = new DanhSachTinCuaToiController(quanLyTinService, cookieConfig);
        SmokeWebMvcConfig.quanLyTinController = new QuanLyTinController(quanLyTinService, cookieConfig);
        SmokeWebMvcConfig.viDienTuController = new ViDienTuController(viDienTuService, cookieConfig);
        SmokeWebMvcConfig.quanLyGoiDayTinController = new QuanLyGoiDayTinController(goiDayTinService, cookieConfig);

        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(SmokeWebMvcConfig.class);
        context.refresh();

        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new CsrfAndOriginProtectionFilter(permissionService, cookieConfig))
                .build();

        ownerId = UUID.randomUUID();
        taiKhoanRepository.save(TaiKhoan.taoNguoiDungDaXacMinh(
                ownerId,
                UUID.randomUUID(),
                "khanh.smoke@homefinder.test",
                "Trần Quốc Khánh",
                "0909123456",
                FIXED_NOW
        ));
        rawSessionCookie = sessionLifecycleAdapter.generateRawSessionCookie();
        phienXacThucRepository.save(PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(),
                ownerId,
                sessionLifecycleAdapter.hashSessionCookie(rawSessionCookie),
                0L,
                FIXED_NOW,
                UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8),
                "refresh".getBytes(StandardCharsets.UTF_8),
                FIXED_NOW.plusSeconds(3600),
                "v1"
        ));
    }

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    @DisplayName("S2-17 Smoke Ví Tự Động: Rà đường dẫn và chạy trọn vẹn 6 bước ổn định từ tạo/duyệt tin -> mở ví & nạp thử -> báo giá -> mua mới -> replay -> cộng dồn Q16 & kiểm toán sổ giao dịch")
    void endToEndWalletAndBoostPackageSmokeJourney() throws Exception {
        // =========================================================================================
        // BƯỚC 1: Xin CSRF token qua GET /api/csrf, đăng tin mới qua POST /api/listings,
        //         KDV duyệt tin sang da_duyet, chủ tin kiểm tra GET /api/me/listings
        // =========================================================================================
        MvcResult csrfResult = mockMvc.perform(get("/api/csrf")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andReturn();
        JsonNode csrfNode = OBJECT_MAPPER.readTree(csrfResult.getResponse().getContentAsString());
        String csrfToken = csrfNode.get("csrfToken").asString();
        assertThat(csrfToken).isNotBlank();

        UUID anhTinId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(
                anhTinId,
                ownerId,
                anhTinId + ".jpg",
                anhTinId + "-display.jpg",
                DinhDangAnh.JPEG,
                2048
        );

        String createListingPayload = """
                {
                  "tieuDe": "Nhà phố 3 tầng Thủ Đức kiểm thử Smoke Ví S2-17",
                  "moTa": "Mô tả chi tiết nhà phố 3 tầng gần Phạm Văn Đồng, sổ hồng riêng chính chủ.",
                  "loaiGiaoDich": "ban",
                  "loaiBds": "nha_rieng",
                  "giaGoc": "6500000000",
                  "donViGia": "vnd_tong",
                  "dienTichM2": "85",
                  "diaChi": "45 Hiệp Bình, Thành phố Thủ Đức",
                  "khuVuc": "thu_duc",
                  "viDo": "10.8456",
                  "kinhDo": "106.7345",
                  "anhIds": ["%s"]
                }
                """.formatted(anhTinId);

        MvcResult createListingResult = mockMvc.perform(post("/api/listings")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "SMOKE_CREATE_LISTING_01")
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createListingPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trangThai").value("cho_kiem_duyet"))
                .andReturn();

        TinGhiKetQua createdListing = OBJECT_MAPPER.readValue(
                createListingResult.getResponse().getContentAsString(),
                TinGhiKetQua.class
        );
        UUID listingId = createdListing.tinId();

        // Khi tin còn ở cho_kiem_duyet, báo giá gói đẩy tin phải báo duDieuKienMua = false
        mockMvc.perform(get("/api/listings/" + listingId + "/boost-quote")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tinId").value(listingId.toString()))
                .andExpect(jsonPath("$.trangThaiTin").value("cho_kiem_duyet"))
                .andExpect(jsonPath("$.duDieuKienMua").value(false));

        // KDV duyệt tin sang da_duyet -> chủ tin xem trong GET /api/me/listings thấy tin ở trạng thái da_duyet
        tinDangRepository.datTrangThaiTinChoTest(listingId, "da_duyet", createdListing.phienBanHienTaiId());

        mockMvc.perform(get("/api/me/listings")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(listingId.toString()))
                .andExpect(jsonPath("$[0].trangThai").value("da_duyet"));

        // =========================================================================================
        // BƯỚC 2: Mở ví qua GET /api/me/wallet (và alias /api/wallet/me) = 0 VNĐ,
        //         sau đó khởi tạo số dư thử nghiệm 500.000 VNĐ qua POST /api/me/wallet/seed-test-balance
        // =========================================================================================
        mockMvc.perform(get("/api/me/wallet")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taiKhoanId").value(ownerId.toString()))
                .andExpect(jsonPath("$.soDuVnd").value(0))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(0));

        mockMvc.perform(get("/api/wallet/me")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(0));

        mockMvc.perform(post("/api/me/wallet/seed-test-balance")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"soTien\":500000,\"ghiChu\":\"Khởi tạo số dư thử nghiệm Smoke Ví S2-17\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(1))
                .andExpect(jsonPath("$.giaoDichGanDay[0].loai").value("khoi_tao_thu_nghiem"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].chieuBienDong").value("cong"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soTien").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soDuSau").value(500000));

        // Kiểm tra alias /api/wallet/me trả về đúng số dư 500.000 VNĐ vừa nạp
        mockMvc.perform(get("/api/wallet/me")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(1));

        // =========================================================================================
        // BƯỚC 3: Xem báo giá gói đẩy tin qua GET /api/listings/{id}/boost-quote
        //         (và alias /api/listings/{id}/packages/current)
        // =========================================================================================
        mockMvc.perform(get("/api/listings/" + listingId + "/boost-quote")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tinId").value(listingId.toString()))
                .andExpect(jsonPath("$.trangThaiTin").value("da_duyet"))
                .andExpect(jsonPath("$.duDieuKienMua").value(true))
                .andExpect(jsonPath("$.canXacNhanCongDon").value(false))
                .andExpect(jsonPath("$.soDuHienTaiVnd").value(500000))
                .andExpect(jsonPath("$.cacGoiHoTro.length()").value(2))
                .andExpect(jsonPath("$.cacGoiHoTro[0].maGoi").value("GOI_7_NGAY"))
                .andExpect(jsonPath("$.cacGoiHoTro[0].giaVnd").value(49000))
                .andExpect(jsonPath("$.cacGoiHoTro[1].maGoi").value("GOI_30_NGAY"))
                .andExpect(jsonPath("$.cacGoiHoTro[1].giaVnd").value(179000));

        mockMvc.perform(get("/api/listings/" + listingId + "/packages/current")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duDieuKienMua").value(true));

        // =========================================================================================
        // BƯỚC 4: Mua mới gói 7 ngày (49.000 VNĐ) qua POST /api/listings/{id}/boost-purchases
        // =========================================================================================
        String buy7dPayload = "{\"maGoi\":\"GOI_7_NGAY\",\"maYDinh\":\"SMOKE_BUY_7D\",\"dongYCongDon\":false}";
        MvcResult buy7dResult = mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "SMOKE_BUY_7D")
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buy7dPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000))
                .andExpect(jsonPath("$.goi.trangThai").value("dang_hoat_dong"))
                .andExpect(jsonPath("$.goi.thoiLuongConLaiGiay").value(7L * 24 * 3600))
                .andExpect(jsonPath("$.goi.hetHanLuc").value(FIXED_NOW.plusSeconds(7L * 24 * 3600).toString()))
                .andReturn();

        JsonNode buy7dNode = OBJECT_MAPPER.readTree(buy7dResult.getResponse().getContentAsString());
        String firstTxId = buy7dNode.get("maGiaoDich").asString();
        String goiId = buy7dNode.get("goi").get("id").asString();

        // =========================================================================================
        // BƯỚC 5: Phát lại Replay cùng Idempotency-Key (SMOKE_BUY_7D) -> trả nguyên kết quả, không trừ tiền lần 2
        // =========================================================================================
        mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "SMOKE_BUY_7D")
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buy7dPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000))
                .andExpect(jsonPath("$.maGiaoDich").value(firstTxId))
                .andExpect(jsonPath("$.goi.id").value(goiId));

        // =========================================================================================
        // BƯỚC 6: Báo giá lại (canXacNhanCongDon = true), thử mua mà chưa xác nhận cộng dồn -> 409,
        //         sau đó mua cộng dồn gói 30 ngày (179.000 VNĐ) theo luật Q16 và kiểm toán sổ giao dịch
        // =========================================================================================
        mockMvc.perform(get("/api/listings/" + listingId + "/boost-quote")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duDieuKienMua").value(true))
                .andExpect(jsonPath("$.canXacNhanCongDon").value(true))
                .andExpect(jsonPath("$.soDuHienTaiVnd").value(451000))
                .andExpect(jsonPath("$.goiHienTai.coGoi").value(true))
                .andExpect(jsonPath("$.goiHienTai.trangThai").value("dang_hoat_dong"));

        // Chưa xác nhận cộng dồn (dongYCongDon = false) -> chặn 409 CAN_XAC_NHAN_CONG_DON
        mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "SMOKE_STACK_NO_CONFIRM")
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maGoi\":\"GOI_30_NGAY\",\"maYDinh\":\"SMOKE_STACK_NO_CONFIRM\",\"dongYCongDon\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("CAN_XAC_NHAN_CONG_DON"));

        // Xác nhận cộng dồn (dongYCongDon = true) qua alias /api/listings/{id}/packages/purchase -> nối tiếp hạn lên 37 ngày
        long expectedStackedSeconds = (7L + 30L) * 24 * 3600;
        mockMvc.perform(post("/api/listings/" + listingId + "/packages/purchase")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "SMOKE_STACK_30D")
                        .cookie(
                                new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie),
                                new Cookie(AuthSessionCookieConfig.CSRF_COOKIE_NAME, csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maGoi\":\"GOI_30_NGAY\",\"maYDinh\":\"SMOKE_STACK_30D\",\"dongYCongDon\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(272000))
                .andExpect(jsonPath("$.goi.id").value(goiId))
                .andExpect(jsonPath("$.goi.thoiLuongConLaiGiay").value(expectedStackedSeconds))
                .andExpect(jsonPath("$.goi.hetHanLuc").value(FIXED_NOW.plusSeconds(expectedStackedSeconds).toString()));

        // Kiểm toán sổ giao dịch trên GET /api/me/wallet: đúng 3 bút toán mới nhất trước và khớp phương trình số dư
        mockMvc.perform(get("/api/me/wallet")
                        .cookie(new Cookie(AuthSessionCookieConfig.SESSION_COOKIE_NAME, rawSessionCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(272000))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(3))
                // Bút toán 1 (mới nhất): Cộng dồn gói 30 ngày (-179.000)
                .andExpect(jsonPath("$.giaoDichGanDay[0].loai").value("mua_goi"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].chieuBienDong").value("tru"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soTien").value(179000))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soDuSau").value(272000))
                // Bút toán 2: Mua mới gói 7 ngày (-49.000)
                .andExpect(jsonPath("$.giaoDichGanDay[1].loai").value("mua_goi"))
                .andExpect(jsonPath("$.giaoDichGanDay[1].chieuBienDong").value("tru"))
                .andExpect(jsonPath("$.giaoDichGanDay[1].soTien").value(49000))
                .andExpect(jsonPath("$.giaoDichGanDay[1].soDuSau").value(451000))
                // Bút toán 3 (cũ nhất): Khởi tạo số dư thử nghiệm (+500.000)
                .andExpect(jsonPath("$.giaoDichGanDay[2].loai").value("khoi_tao_thu_nghiem"))
                .andExpect(jsonPath("$.giaoDichGanDay[2].chieuBienDong").value("cong"))
                .andExpect(jsonPath("$.giaoDichGanDay[2].soTien").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay[2].soDuSau").value(500000));
    }
}
