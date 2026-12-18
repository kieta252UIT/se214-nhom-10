package com.realestates.backend.wallet.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.realestates.backend.wallet.application.NapViApplicationService;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.domain.YeuCauNapVi;
import com.realestates.backend.wallet.exception.WalletPackageExceptionHandler;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryYeuCauNapViRepository;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanChuaCauHinhAdapter;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanProperties;
import com.realestates.backend.wallet.infrastructure.payment.KichBanGiaLapCallback;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class NapViControllerMockMvcTest {
    private static final String PATH = "/api/me/wallet/deposits";
    private static final String ORIGIN = "https://localhost";
    private static final String SESSION_COOKIE = "wallet_session";
    private static final String CSRF_COOKIE = "wallet_csrf";
    private static final String INTENT = "deposit-intent-test";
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

    private MockMvc mvc;
    private String session;
    private String csrf;
    private CongThanhToanMoPhongAdapter gateway;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(cookies, "sessionCookieName", SESSION_COOKIE);
        ReflectionTestUtils.setField(cookies, "csrfCookieName", CSRF_COOKIE);
        paymentProperties.setWebhookSecret("s305-simulator-webhook-test-secret");
        paymentProperties.setSimulatorStorePath(tempDir.resolve("simulator.json").toString());
        gateway = spy(new CongThanhToanMoPhongAdapter(paymentProperties, clock));
        configureMvc(new NapViApplicationService(permissions, accounts, wallets, ledger, deposits, gateway, null, clock));
        session = taoPhien(owner);
        csrf = permissions.phatHanhHoacTaiSuDungCsrfToken(session, null).csrfToken();
    }

    @ParameterizedTest
    @ValueSource(strings = {"9999", "10001", "10000001", "-10000", "0", "null", "10000.5", "\"10000\"", "9223372036854775808"})
    void tuChoiSoTienNgoaiHopDong(String soTienJson) throws Exception {
        tao(INTENT, soTienJson).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        verify(gateway, times(0)).taoHoacTraCuuPhienThanhToan(any());
    }

    @ParameterizedTest
    @ValueSource(longs = {10000, 10000000})
    void taoNapBienVaReplayKhongGoiLaiCong(long soTien) throws Exception {
        JsonNode first = doc(tao(INTENT, Long.toString(soTien)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Vary", "Cookie"))
                .andExpect(jsonPath("$.laMoPhong").value(true))
                .andExpect(jsonPath("$.soDuViHienTaiVnd").value(0)));
        assertThat(first.path("nhanHienThi").stringValue()).contains("[MÔ PHỎNG]");
        assertThat(Instant.parse(first.path("hanThanhToan").stringValue()))
                .isEqualTo(Instant.parse(first.path("taoLuc").stringValue()).plusSeconds(300));
        JsonNode replay = doc(tao(INTENT, Long.toString(soTien)).andExpect(status().isOk()));
        assertThat(replay).isEqualTo(first);
        tao(INTENT, soTien == 10000 ? "20000" : "10000").andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        verify(gateway).taoHoacTraCuuPhienThanhToan(any());
    }

    @Test
    void batBuocIdempotencyKeyVaCsrfChoNguoiDung() throws Exception {
        mvc.perform(yeuCauTao("10000")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"soTienVnd\":10000}")
                        .header("Idempotency-Key", INTENT).cookie(new Cookie(SESSION_COOKIE, session)))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    void danhSachPhanTrangVaAnYeuCauNguoiKhac() throws Exception {
        String id = doc(tao(INTENT, "10000")).path("id").stringValue();
        tao(INTENT + "-2", "20000").andExpect(status().isCreated());
        mvc.perform(get(PATH).cookie(new Cookie(SESSION_COOKIE, session))
                        .param("trang", "1").param("kichThuoc", "1").param("trangThai", "cho_thanh_toan"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tongSo").value(2))
                .andExpect(jsonPath("$.noiDung.length()").value(1));
        mvc.perform(get(PATH + "/" + id).cookie(new Cookie(SESSION_COOKIE, session)).param("trangThai", "thanh_cong"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.trangThai").value("cho_thanh_toan"));
        mvc.perform(get(PATH + "/" + id).cookie(new Cookie(SESSION_COOKIE, taoPhien(UUID.randomUUID()))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
    }

    @Test
    void congTamGianDoanCoBanGhiVaThuLaiDuoc() throws Exception {
        gateway.datLoiTaoPhienTamThoi(true);
        tao(INTENT, "10000").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.maLoi").value("CONG_THANH_TOAN_TAM_GIAN_DOAN"));
        String id = doc(mvc.perform(get(PATH).cookie(new Cookie(SESSION_COOKIE, session)))
                .andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("cho_thanh_toan"))
                .andExpect(jsonPath("$.noiDung[0].soDuViHienTaiVnd").value(0)))
                .path("noiDung").get(0).path("id").stringValue();
        gateway.datLoiTaoPhienTamThoi(false);
        tao(INTENT, "10000").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.maPhienCong").isString());
    }

    @Test
    void congChuaCauHinhTra503VaKhongGhiYeuCauNap() throws Exception {
        var chuaCauHinh = new CongThanhToanChuaCauHinhAdapter(paymentProperties, clock);
        configureMvc(new NapViApplicationService(permissions, accounts, wallets, ledger, deposits,
                chuaCauHinh, null, clock));
        tao(INTENT, "10000").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.maLoi").value("CONG_THANH_TOAN_CHUA_CAU_HINH"));
        mvc.perform(get(PATH).cookie(new Cookie(SESSION_COOKIE, session)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tongSo").value(0));
        assertThat(wallets.findByTaiKhoanId(owner)).isEmpty();
    }

    @Test
    void tatCongVanPhatLaiYeuCauDaThanhToan() throws Exception {
        JsonNode dau = doc(tao(INTENT, "10000").andExpect(status().isCreated()));
        gui(gateway.taoCallbackGiaLap(dau.path("maYeuCauNap").stringValue(), KichBanGiaLapCallback.DUNG_HAN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hanhDong").value("CONG_VI_MOT_LAN"));
        configureMvc(new NapViApplicationService(permissions, accounts, wallets, ledger, deposits,
                new CongThanhToanChuaCauHinhAdapter(paymentProperties, clock), null, clock));

        tao(INTENT, "10000").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(dau.path("id").stringValue()))
                .andExpect(jsonPath("$.trangThai").value("thanh_cong"));
        tao(INTENT, "20000").andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        tao(INTENT + "-moi", "10000").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.maLoi").value("CONG_THANH_TOAN_CHUA_CAU_HINH"));

        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallets.findById(wallet.id()).orElseThrow().soDuVnd()).isEqualByComparingTo("10000");
        assertThat(ledger.findByViId(wallet.id())).hasSize(1);
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isEqualTo(1);
    }

    @Test
    void phatLaiPhucHoiUrlThanhToanBiThieu() throws Exception {
        JsonNode dau = doc(tao(INTENT, "10000").andExpect(status().isCreated()));
        UUID id = UUID.fromString(dau.path("id").stringValue());
        xoaUrlThanhToan(id);

        tao(INTENT, "10000").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.maPhienCong").value(dau.path("maPhienCong").stringValue()))
                .andExpect(jsonPath("$.urlThanhToan").value(dau.path("urlThanhToan").stringValue()));
        assertThat(deposits.findByIdForUpdate(id).orElseThrow().phien().urlThanhToan())
                .isEqualTo(dau.path("urlThanhToan").stringValue());
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isEqualTo(1);
        assertThat(ledger.findByViId(wallets.findByTaiKhoanId(owner).orElseThrow().id())).isEmpty();
        verify(gateway, times(2)).taoHoacTraCuuPhienThanhToan(any());
    }

    @Test
    void phienHetHanKhongMoLaiKhiThieuUrl() throws Exception {
        UUID id = UUID.fromString(doc(tao(INTENT, "10000").andExpect(status().isCreated())).path("id").stringValue());
        xoaUrlThanhToan(id);
        configureMvc(new NapViApplicationService(permissions, accounts, wallets, ledger, deposits, gateway, null,
                Clock.fixed(now.plusSeconds(301), ZoneOffset.UTC)));

        tao(INTENT, "10000").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.urlThanhToan").doesNotExist());
        verify(gateway, times(1)).taoHoacTraCuuPhienThanhToan(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", ""})
    void bodyHongHoacRongVanKiemPhienVaQuyenTruoc(String body) throws Exception {
        guiKhach(body).andExpect(status().isUnauthorized());
        UUID qtv = UUID.randomUUID();
        accounts.save(TaiKhoan.khoiPhucTuLuuTru(qtv, UUID.randomUUID(), qtv + "@wallet.test", "Nhân sự",
                "0901234567", VaiTroTaiKhoan.QUAN_TRI_VIEN, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang",
                null, now, now, now));
        yeuCauKhongKhoa(phienCho(qtv), body).andExpect(status().isForbidden());
        mvc.perform(yeuCauTaoVoiBody(body).header("Idempotency-Key", INTENT)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        verify(gateway, times(0)).taoHoacTraCuuPhienThanhToan(any());
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isZero();
        assertThat(wallets.findByTaiKhoanId(owner)).isEmpty();
    }

    @Test
    void khachVaSaiVaiTroNhan401Hoac403TruocKhiKiemBody() throws Exception {
        guiKhach("[]").andExpect(status().isUnauthorized());

        for (VaiTroTaiKhoan vaiTro : List.of(VaiTroTaiKhoan.QUAN_TRI_VIEN, VaiTroTaiKhoan.KIEM_DUYET_VIEN)) {
            UUID id = UUID.randomUUID();
            accounts.save(TaiKhoan.khoiPhucTuLuuTru(id, UUID.randomUUID(), id + "@wallet.test", "Nhân sự",
                    "0901234567", vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, now, now, now));
            yeuCauKhongKhoa(phienCho(id), "{\"soTienVnd\":1}").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        }

        UUID biKhoa = UUID.randomUUID();
        String phienBiKhoa = taoPhien(biKhoa);
        accounts.save(accounts.findById(biKhoa).orElseThrow().capNhatTrangThai(TrangThaiTaiKhoan.BI_KHOA, now));
        yeuCauKhongKhoa(phienBiKhoa, "{\"soTienVnd\":1}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));

        UUID chuaXacMinh = UUID.randomUUID();
        accounts.save(TaiKhoan.khoiPhucTuLuuTru(chuaXacMinh, UUID.randomUUID(), chuaXacMinh + "@wallet.test", "Chủ ví",
                "0901234567", VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, false, 0L, "san_sang",
                null, now, now, now));
        yeuCauKhongKhoa(phienCho(chuaXacMinh), "{\"soTienVnd\":1}").andExpect(status().isForbidden());
        verify(gateway, times(0)).taoHoacTraCuuPhienThanhToan(any());
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "10000",
            "{\"soTienVnd\":10000,\"vaiTro\":\"quan_tri_vien\",\"trangThai\":\"thanh_cong\"}",
            "{\"soTienVnd\":10000,\"chuId\":\"00000000-0000-0000-0000-000000000001\"}",
            "{\"soTienVnd\":10000,\"ghiChu\":\"ngoài hợp đồng\"}",
            "{\"soTienVnd\":10000,\"urlQuayLaiHienThi\":42}",
            "{\"soTienVnd\":10000,\"urlQuayLaiHienThi\":\"https://localhost/vi\\u0000\"}",
            "{\"soTienVnd\":10000,\"urlQuayLaiHienThi\":\"\\u0000https://localhost/vi\"}",
            "{\"soTienVnd\":10000,\"urlQuayLaiHienThi\":\"https://local\\u0000host/vi\"}"
    })
    void tuChoiBodyKhongPhaiObjectTruongBiCamTruongLaVaNul(String body) throws Exception {
        mvc.perform(yeuCauTaoVoiBody(body).header("Idempotency-Key", INTENT)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        verify(gateway, times(0)).taoHoacTraCuuPhienThanhToan(any());
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"deposit\u0000intent", "deposit\u0085intent", "\u2003\u00a0\u0085\u2003", "\u2003\u2003\u2003\u2003\u2003\u2003\u2003\u2003\u2003", "\u2003ngan\u00a0"})
    void idempotencyKeyCoNulHoacKhoangTrangUnicodeTra400(String key) throws Exception {
        tao(key, "10000").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isZero();
    }

    @Test
    void idempotencyKeyBoKhoangTrangUnicodeHaiDauKhiPhatLai() throws Exception {
        String id = doc(tao(INTENT, "10000").andExpect(status().isCreated())).path("id").stringValue();
        tao("\u2003" + INTENT + "\u00a0", "10000").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void webhookXacMinhRawBodyVaVanCongViKhiChuBiKhoa() throws Exception {
        String maNap = doc(tao(INTENT, "10000")).path("maYeuCauNap").stringValue();
        for (KichBanGiaLapCallback ban : List.of(KichBanGiaLapCallback.SAI_MA_YEU_CAU,
                KichBanGiaLapCallback.SAI_SO_TIEN, KichBanGiaLapCallback.SAI_DON_VI_TIEN_TE)) {
            gui(gateway.taoCallbackGiaLap(maNap, ban)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
        var callback = gateway.taoCallbackGiaLap(maNap, KichBanGiaLapCallback.DUNG_HAN);
        mvc.perform(webhook(callback).content(callback.rawPayload() + " "))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHU_KY_WEBHOOK_KHONG_HOP_LE"));
        gui(gateway.taoCallbackGiaLap(maNap, KichBanGiaLapCallback.SAI_CHU_KY))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHU_KY_WEBHOOK_KHONG_HOP_LE"));
        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallet.soDuVnd()).isZero();
        assertThat(ledger.findByViId(wallet.id())).isEmpty();
        accounts.save(accounts.findById(owner).orElseThrow().capNhatTrangThai(TrangThaiTaiKhoan.BI_KHOA, now));
        gui(callback).andExpect(status().isOk()).andExpect(jsonPath("$.hanhDong").value("CONG_VI_MOT_LAN"));
        gui(callback).andExpect(status().isOk()).andExpect(jsonPath("$.daGhiNhanTruocDo").value(true));
        for (KichBanGiaLapCallback ban : List.of(KichBanGiaLapCallback.DA_HUY, KichBanGiaLapCallback.THAT_BAI)) {
            gui(gateway.taoCallbackGiaLap(maNap, ban))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.trangThaiGiaoDich").value("thanh_cong"))
                    .andExpect(jsonPath("$.hanhDong").value("GIU_NGUYEN_THANH_CONG"));
        }
        assertThat(wallets.findById(wallet.id()).orElseThrow().soDuVnd()).isEqualByComparingTo("10000");
        assertThat(ledger.findByViId(wallet.id())).singleElement()
                .satisfies(gd -> assertThat(gd.maThuTienCong()).isNotBlank());
    }

    private void configureMvc(NapViApplicationService service) {
        mvc = MockMvcBuilders.standaloneSetup(new NapViController(service, cookies))
                .setControllerAdvice(new WalletPackageExceptionHandler(), new AuthSessionSecurityExceptionHandler(),
                        new AuthExceptionHandler(), new GlobalApiExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(permissions, cookies))
                .build();
    }

    private String taoPhien(UUID id) {
        accounts.save(TaiKhoan.taoNguoiDungDaXacMinh(id, UUID.randomUUID(), id + "@wallet.test", "Chủ ví",
                "0901234567", now));
        String cookie = lifecycle.generateRawSessionCookie();
        sessions.save(PhienXacThuc.taoPhienMoi(UUID.randomUUID(), id, lifecycle.hashSessionCookie(cookie), 0L,
                now, UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1"));
        return cookie;
    }

    private ResultActions guiKhach(String body) throws Exception {
        String csrfKhach = permissions.phatHanhHoacTaiSuDungCsrfToken(null, null).csrfToken();
        return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfKhach)
                .cookie(new Cookie(CSRF_COOKIE, csrfKhach)));
    }

    private void xoaUrlThanhToan(UUID id) {
        YeuCauNapVi y = deposits.findByIdForUpdate(id).orElseThrow();
        YeuCauNapVi.Phien p = y.phien();
        assertThat(p.maPhienCong()).isNotNull();
        deposits.capNhat(y.voiPhien(
                new YeuCauNapVi.Phien(p.maNhaCungCap(), p.maPhienCong(), null, p.laMoPhong(), p.nhanHienThi()), null));
    }

    private String phienCho(UUID id) {
        String cookie = lifecycle.generateRawSessionCookie();
        sessions.save(PhienXacThuc.taoPhienMoi(UUID.randomUUID(), id, lifecycle.hashSessionCookie(cookie), 0L,
                now, UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1"));
        return cookie;
    }

    /** Gửi bằng phiên khác, không kèm Idempotency-Key và body sai: phải bị chặn ở bước kiểm phiên/quyền. */
    private ResultActions yeuCauKhongKhoa(String phien, String body) throws Exception {
        String csrfPhien = permissions.phatHanhHoacTaiSuDungCsrfToken(phien, null).csrfToken();
        return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfPhien)
                .cookie(new Cookie(SESSION_COOKIE, phien), new Cookie(CSRF_COOKIE, csrfPhien)));
    }

    private MockHttpServletRequestBuilder yeuCauTao(String soTienJson) {
        return yeuCauTaoVoiBody("{\"soTienVnd\":" + soTienJson + "}");
    }

    private MockHttpServletRequestBuilder yeuCauTaoVoiBody(String body) {
        return post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .cookie(new Cookie(SESSION_COOKIE, session), new Cookie(CSRF_COOKIE, csrf));
    }

    private ResultActions tao(String key, String soTienJson) throws Exception {
        return mvc.perform(yeuCauTao(soTienJson).header("Idempotency-Key", key));
    }

    private static MockHttpServletRequestBuilder webhook(ThongBaoCallbackTho callback) {
        return post("/api/payments/webhook/{providerCode}", callback.maNhaCungCapHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .content(callback.rawPayload())
                .header("X-Payment-Signature", callback.chuKyHeader())
                .header("X-Payment-Timestamp", callback.thoiDiemKyHeader())
                .header("X-Payment-Event-Id", callback.maSuKienWebhook())
                .header("X-Payment-Provider", callback.maNhaCungCapHeader());
    }

    private ResultActions gui(ThongBaoCallbackTho callback) throws Exception {
        return mvc.perform(webhook(callback));
    }

    private static JsonNode doc(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }
}
