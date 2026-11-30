package com.realestates.backend.wallet;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class QuanLyGoiDayTinApiTest {

    private static final String COOKIE_NAME = "__Host-se214_session";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";

    private final UUID ownerId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final UUID listingId = UUID.randomUUID();

    private MockMvc mockMvc;
    private ViDienTuApplicationService viDienTuService;
    private String ownerCookie;
    private String otherCookie;

    @BeforeEach
    void setUp() {
        Instant now = Instant.parse("2026-11-23T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        InMemoryTaiKhoanRepository accountRepository = new InMemoryTaiKhoanRepository();
        InMemoryPhienXacThucRepository sessionRepository = new InMemoryPhienXacThucRepository();
        DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycle =
                new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, sessionRepository);
        CurrentPermissionAndCsrfService permissionService = new CurrentPermissionAndCsrfService(
                accountRepository,
                sessionRepository,
                sessionLifecycle,
                List.of("https://localhost")
        );
        ownerCookie = taoNguoiDung(
                accountRepository, sessionRepository, sessionLifecycle, ownerId, "owner@example.test", now
        );
        otherCookie = taoNguoiDung(
                accountRepository, sessionRepository, sessionLifecycle, otherId, "other@example.test", now
        );

        InMemoryViDienTuRepository walletRepository = new InMemoryViDienTuRepository();
        InMemoryGiaoDichViRepository ledgerRepository = new InMemoryGiaoDichViRepository();
        InMemoryGoiDayTinRepository packageRepository = new InMemoryGoiDayTinRepository();
        InMemoryLanMuaGoiRepository purchaseRepository = new InMemoryLanMuaGoiRepository();
        InMemoryKiemTraTinAdapter listingAdapter = new InMemoryKiemTraTinAdapter(Optional.empty());
        listingAdapter.mockTin(listingId, ownerId, "da_duyet");

        viDienTuService = new ViDienTuApplicationService(
                permissionService, walletRepository, ledgerRepository, clock
        );
        QuanLyGoiDayTinApplicationService packageService = new QuanLyGoiDayTinApplicationService(
                permissionService,
                accountRepository,
                listingAdapter,
                walletRepository,
                ledgerRepository,
                packageRepository,
                purchaseRepository,
                clock
        );

        AuthSessionCookieConfig cookieConfig = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookieConfig, "sessionCookieName", COOKIE_NAME);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new QuanLyGoiDayTinController(packageService, cookieConfig),
                        new ViDienTuController(viDienTuService, cookieConfig)
                )
                .setControllerAdvice(
                        new AuthExceptionHandler(),
                        new ListingExceptionHandler(),
                        new WalletPackageExceptionHandler(),
                        new GlobalApiExceptionHandler()
                )
                .build();
    }

    @Test
    void ownerCanViewAndPurchasePackageThroughApi() throws Exception {
        viDienTuService.khoiTaoSoDuThuNhatQuan(ownerId, new BigDecimal("500000"), "fixture");

        mockMvc.perform(get("/api/listings/{listingId}/packages/current", listingId)
                        .cookie(new Cookie(COOKIE_NAME, ownerCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tinId").value(listingId.toString()))
                .andExpect(jsonPath("$.soDuHienTaiVnd").value(500000));

        mockMvc.perform(post("/api/listings/{listingId}/packages/purchase", listingId)
                        .cookie(new Cookie(COOKIE_NAME, ownerCookie))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maGoi":"GOI_7_NGAY","maYDinh":"api-owner-1","dongYCongDon":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000));

        mockMvc.perform(post("/api/listings/{listingId}/packages/purchase", listingId)
                        .cookie(new Cookie(COOKIE_NAME, ownerCookie))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maGoi":"GOI_30_NGAY","maYDinh":"api-owner-1","dongYCongDon":true}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
    }

    @Test
    void anotherUserCannotViewOrPurchaseOwnersPackageThroughApi() throws Exception {
        mockMvc.perform(get("/api/listings/{listingId}/packages/current", listingId)
                        .cookie(new Cookie(COOKIE_NAME, otherCookie)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        mockMvc.perform(post("/api/listings/{listingId}/packages/purchase", listingId)
                        .cookie(new Cookie(COOKIE_NAME, otherCookie))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maGoi":"GOI_7_NGAY","maYDinh":"api-other-1","dongYCongDon":false}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
    }

    @Test
    void normalControllerConfigurationDoesNotExposeTestBalanceEndpoint() throws Exception {
        mockMvc.perform(post("/api/wallet/seed-test-balance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"soTien\":500000}"))
                .andExpect(status().isNotFound());
    }

    private static String taoNguoiDung(
            InMemoryTaiKhoanRepository accountRepository,
            InMemoryPhienXacThucRepository sessionRepository,
            DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycle,
            UUID accountId,
            String email,
            Instant now
    ) {
        TaiKhoan account = TaiKhoan.khoiPhucTuLuuTru(
                accountId,
                UUID.randomUUID(),
                email,
                "Test User",
                "0900000000",
                VaiTroTaiKhoan.NGUOI_DUNG,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L,
                "san_sang",
                now,
                now,
                now
        );
        accountRepository.save(account);

        String rawCookie = sessionLifecycle.generateRawSessionCookie();
        sessionRepository.save(PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(),
                accountId,
                sessionLifecycle.hashSessionCookie(rawCookie),
                0L,
                now,
                UUID.randomUUID(),
                "cipher-access".getBytes(StandardCharsets.UTF_8),
                "cipher-refresh".getBytes(StandardCharsets.UTF_8),
                now.plusSeconds(3600),
                "v1"
        ));
        return rawCookie;
    }
}
