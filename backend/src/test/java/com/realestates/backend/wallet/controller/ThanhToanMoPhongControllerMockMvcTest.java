package com.realestates.backend.wallet.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.wallet.application.NapViApplicationService;
import com.realestates.backend.wallet.exception.WalletPackageExceptionHandler;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryYeuCauNapViRepository;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanProperties;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Trang thanh toán của cổng [MÔ PHỎNG]: chọn kết quả phải đi qua đúng luồng webhook và chỉ cộng ví một lần. */
class ThanhToanMoPhongControllerMockMvcTest {
    private static final String NAP = "/api/me/wallet/deposits";
    private static final String PHIEN = "/api/payments/mo-phong/phien/{maPhienCong}";
    private static final String ORIGIN = "https://localhost";
    private static final String SESSION_COOKIE = "wallet_session";
    private static final String CSRF_COOKIE = "wallet_csrf";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path tempDir;

    private final Instant now = Instant.now();
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final InMemoryTaiKhoanRepository accounts = new InMemoryTaiKhoanRepository();
    private final InMemoryPhienXacThucRepository sessions = new InMemoryPhienXacThucRepository();
    private final DefaultAuthBrowserSessionLifecycleAdapter lifecycle =
            new DefaultAuthBrowserSessionLifecycleAdapter("s305-csrf-test-only-secret-of-32-bytes", sessions);
    private final CurrentPermissionAndCsrfService permissions =
            new CurrentPermissionAndCsrfService(accounts, sessions, lifecycle, List.of(ORIGIN));
    private final InMemoryViDienTuRepository wallets = new InMemoryViDienTuRepository();
    private final InMemoryGiaoDichViRepository ledger = new InMemoryGiaoDichViRepository();
    private final InMemoryYeuCauNapViRepository deposits = new InMemoryYeuCauNapViRepository();
    private final CongThanhToanProperties paymentProperties = new CongThanhToanProperties();
    private final AuthSessionCookieConfig cookies = new AuthSessionCookieConfig();
    private final UUID owner = UUID.randomUUID();

    private NapViApplicationService napVi;
    private CongThanhToanMoPhongAdapter gateway;
    private MockMvc mvc;
    private String session;
    private String csrf;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(cookies, "sessionCookieName", SESSION_COOKIE);
        ReflectionTestUtils.setField(cookies, "csrfCookieName", CSRF_COOKIE);
        paymentProperties.setWebhookSecret("s305-simulator-webhook-test-secret");
        paymentProperties.setSimulatorStorePath(tempDir.resolve("simulator.json").toString());
        gateway = new CongThanhToanMoPhongAdapter(paymentProperties, clock);
        napVi = new NapViApplicationService(permissions, accounts, wallets, ledger, deposits, gateway, null, clock);
        mvc = dungMvc(clock);

        accounts.save(TaiKhoan.taoNguoiDungDaXacMinh(owner, UUID.randomUUID(), owner + "@wallet.test", "Chủ ví",
                "0901234567", now));
        session = lifecycle.generateRawSessionCookie();
        sessions.save(PhienXacThuc.taoPhienMoi(UUID.randomUUID(), owner, lifecycle.hashSessionCookie(session), 0L,
                now, UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1"));
        csrf = permissions.phatHanhHoacTaiSuDungCsrfToken(session, null).csrfToken();
    }

    @Test
    void lienKetThanhToanTroVeTrangMoPhongVaXemDuocPhien() throws Exception {
        JsonNode nap = taoYeuCauNap();
        String ma = nap.path("maYeuCauNap").stringValue();
        String maPhien = maPhien(nap);
        assertThat(nap.path("urlThanhToan").stringValue())
                .isEqualTo("/mo-phong-cong-thanh-toan/pay/" + maPhien + "?maYeuCauNap=" + ma + "&moPhong=true");

        mvc.perform(get(PHIEN, maPhien).param("maYeuCauNap", ma)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.soTienVnd").value(20000))
                .andExpect(jsonPath("$.conHan").value(true))
                .andExpect(jsonPath("$.maYeuCauNap").value(ma));
    }

    @Test
    void thanhCongCongViDungMotLanDuBamLai() throws Exception {
        JsonNode nap = taoYeuCauNap();

        chon(nap, "thanh_cong").andExpect(status().isOk())
                .andExpect(jsonPath("$.hanhDong").value("CONG_VI_MOT_LAN"))
                .andExpect(jsonPath("$.trangThaiGiaoDich").value("thanh_cong"))
                .andExpect(jsonPath("$.thanhToanQuaHan").value(false));
        chon(nap, "thanh_cong").andExpect(status().isOk()).andExpect(jsonPath("$.daGhiNhanTruocDo").value(true));
        chon(nap, "da_huy").andExpect(status().isOk()).andExpect(jsonPath("$.trangThaiGiaoDich").value("thanh_cong"));

        var vi = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(vi.soDuVnd()).isEqualByComparingTo("20000");
        assertThat(ledger.findByViId(vi.id())).hasSize(1);
    }

    @Test
    void thatBaiVaHuyKhongCongVi() throws Exception {
        chon(taoYeuCauNap(), "that_bai").andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThaiGiaoDich").value("that_bai"));
        assertThat(wallets.findByTaiKhoanId(owner).map(vi -> vi.soDuVnd().signum()).orElse(0)).isZero();
    }

    @Test
    void tuChoiKhiSaiMaThieuCsrfKetQuaLaHoacHetHan() throws Exception {
        JsonNode nap = taoYeuCauNap();
        String ma = nap.path("maYeuCauNap").stringValue();
        String maPhien = maPhien(nap);

        mvc.perform(get(PHIEN, "SIM_SES_khong_ton_tai").param("maYeuCauNap", ma)).andExpect(status().isNotFound());
        mvc.perform(get(PHIEN, maPhien).param("maYeuCauNap", "NAP_khac")).andExpect(status().isNotFound());
        mvc.perform(get(PHIEN, maPhien)).andExpect(status().isNotFound());
        gui(mvc, "SIM_SES_khong_ton_tai", ma, "thanh_cong").andExpect(status().isNotFound());
        gui(mvc, maPhien, ma, "nap_gap_doi").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mvc.perform(post(PHIEN + "/ket-qua", maPhien).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maYeuCauNap\":\"" + ma + "\",\"ketQua\":\"thanh_cong\"}"))
                .andExpect(status().isForbidden());
        gui(dungMvc(Clock.offset(clock, java.time.Duration.ofSeconds(300))), maPhien, ma, "thanh_cong")
                .andExpect(status().isBadRequest());

        assertThat(wallets.findByTaiKhoanId(owner).map(vi -> vi.soDuVnd().signum()).orElse(0)).isZero();
    }

    private MockMvc dungMvc(Clock dongHo) {
        return MockMvcBuilders.standaloneSetup(new NapViController(napVi, cookies),
                        new ThanhToanMoPhongController(gateway, napVi, dongHo))
                .setControllerAdvice(new WalletPackageExceptionHandler(), new AuthSessionSecurityExceptionHandler(),
                        new AuthExceptionHandler(), new GlobalApiExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(permissions, cookies))
                .build();
    }

    private JsonNode taoYeuCauNap() throws Exception {
        return JSON.readTree(mvc.perform(post(NAP).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"soTienVnd\":20000}")
                        .header("Idempotency-Key", "mo-phong-" + UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                        .cookie(new Cookie(SESSION_COOKIE, session), new Cookie(CSRF_COOKIE, csrf)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray());
    }

    private static String maPhien(JsonNode nap) {
        String url = nap.path("urlThanhToan").stringValue();
        return url.substring(url.indexOf("/pay/") + 5, url.indexOf('?'));
    }

    private ResultActions chon(JsonNode nap, String ketQua) throws Exception {
        return gui(mvc, maPhien(nap), nap.path("maYeuCauNap").stringValue(), ketQua);
    }

    /** Gửi như trình duyệt của trang mô phỏng: có Origin và CSRF, không cần đăng nhập. */
    private ResultActions gui(MockMvc may, String maPhien, String ma, String ketQua) throws Exception {
        String csrfKhach = permissions.phatHanhHoacTaiSuDungCsrfToken(null, null).csrfToken();
        return may.perform(post(PHIEN + "/ket-qua", maPhien).contentType(MediaType.APPLICATION_JSON)
                .content("{\"maYeuCauNap\":\"" + ma + "\",\"ketQua\":\"" + ketQua + "\"}")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfKhach)
                .cookie(new Cookie(CSRF_COOKIE, csrfKhach)));
    }
}
