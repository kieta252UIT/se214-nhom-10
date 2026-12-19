package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AccountLockedException;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TaiKhoanSession;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TinCho;
import com.realestates.backend.moderation.application.KiemDuyetService;
import com.realestates.backend.wallet.application.KiemTraTinChoGoiPort;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.application.ViDienTuApplicationService;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.GoiDayTinRepository;
import com.realestates.backend.wallet.domain.LanMuaGoiRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.dto.KetQuaMuaGoiResponse;
import com.realestates.backend.wallet.dto.YeuCauMuaGoiRequest;
import com.realestates.backend.wallet.exception.InsufficientBalanceException;
import com.realestates.backend.wallet.exception.PackageAccumulationRequiredException;
import com.realestates.backend.wallet.exception.PurchaseIntentConflictException;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.KichBanGiaLapCallback;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "app.repository.type=postgres",
        "app.wallet.allow-test-balance-seed=true",
        "app.security.allowed-origins=https://localhost",
        "app.payment.mode=mo_phong",
        "app.payment.webhook-secret=ts3-025-simulator-only-test-secret"
})
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
@Import(PostgreSqlMuaGoiDongThoiVaLoiTests.DongHoMuaGoi.class)
class PostgreSqlMuaGoiDongThoiVaLoiTests {

    private static final Instant T0 = Instant.parse("2026-11-29T10:00:00Z");
    private static final String GOI_7_NGAY = "7_ngay";
    private static final String GOI_30_NGAY = "30_ngay";
    private static final String ORIGIN = "https://localhost";

    @TestConfiguration
    static class DongHoMuaGoi {
        @Bean
        @Primary
        QuanLyGoiDayTinApplicationService goiServiceDongHoCoDinh(
                CurrentPermissionAndCsrfService permissionAndCsrfService,
                TaiKhoanRepository taiKhoanRepository,
                KiemTraTinChoGoiPort kiemTraTinPort,
                ViDienTuRepository viDienTuRepository,
                GiaoDichViRepository giaoDichViRepository,
                GoiDayTinRepository goiDayTinRepository,
                LanMuaGoiRepository lanMuaGoiRepository
        ) {
            return new QuanLyGoiDayTinApplicationService(
                    permissionAndCsrfService, taiKhoanRepository, kiemTraTinPort, viDienTuRepository,
                    giaoDichViRepository, goiDayTinRepository, lanMuaGoiRepository, Clock.fixed(T0, ZoneOffset.UTC)
            );
        }
    }

    @TempDir static Path thuMucCong;

    @DynamicPropertySource
    static void cauHinhCong(DynamicPropertyRegistry registry) {
        registry.add("app.payment.simulator-store-path", () -> thuMucCong.resolve("cong.json").toString());
    }

    @Autowired private CongThanhToanMoPhongAdapter cong;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AnhTinRepository anhTinRepository;
    @Autowired private TinDangService tinDangService;
    @Autowired private QuanLyTinService quanLyTinService;
    @Autowired private KiemDuyetService kiemDuyetService;
    @Autowired private AuthBrowserSessionLifecyclePort phien;
    @Autowired private ViDienTuApplicationService viService;
    @Autowired private QuanLyGoiDayTinApplicationService goiService;
    @MockitoSpyBean private LanMuaGoiRepository lanMuaGoiRepository;

    private KiemDuyetPgTestSupport ht;
    private TaiKhoanSession chu;
    private TaiKhoanSession kdv;
    private String csrf;
    private UUID viId;

    @BeforeEach
    void setUp() throws Exception {
        ht = new KiemDuyetPgTestSupport(
                db, transactionManager, taiKhoanRepository, phienXacThucRepository, anhTinRepository,
                tinDangService, quanLyTinService, kiemDuyetService, phien
        );
        chu = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        kdv = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        MvcResult res = mvc.perform(get("/api/csrf").cookie(cookiePhien()))
                .andExpect(status().isOk())
                .andReturn();
        csrf = noiDung(res).get("csrfToken").asString();
    }

    @AfterEach
    void tearDown() {
        if (viId != null) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                db.update("""
                        DELETE FROM se214.su_kien_thanh_toan WHERE yeu_cau_nap_vi_id IN
                        (SELECT id FROM se214.yeu_cau_nap_vi WHERE vi_id = ?)
                        """, viId);
                db.update("DELETE FROM se214.yeu_cau_nap_vi WHERE vi_id = ?", viId);
                db.update("DELETE FROM se214.boi_hoan_dieu_chinh_vi WHERE vi_id = ?", viId);
                db.update("DELETE FROM se214.lan_mua_goi WHERE giao_dich_vi_id IN "
                        + "(SELECT id FROM se214.giao_dich_vi WHERE vi_id = ?)", viId);
                db.update("DELETE FROM se214.giao_dich_vi WHERE vi_id = ?", viId);
                db.update("DELETE FROM se214.vi_dien_tu WHERE id = ?", viId);
            });
        }
        ht.donDep();
    }

    @Test
    void muaDongThoiKhacYDinhChiMotThanhCongVaSoDuNhatQuan() throws Exception {
        TinCho tin1 = ht.taoTinDaDuyet(chu, kdv);
        TinCho tin2 = ht.taoTinDaDuyet(chu, kdv);
        napThu("50000");

        List<MvcResult> ketQua = muaDongThoi(
                () -> mua(tin1, "concurrent-diff-1", GOI_7_NGAY, false).andReturn(),
                () -> mua(tin2, "concurrent-diff-2", GOI_7_NGAY, false).andReturn()
        );

        assertThat(ketQua).extracting(r -> r.getResponse().getStatus()).containsExactlyInAnyOrder(200, 409);
        MvcResult thanhCong = ketQua.stream().filter(r -> r.getResponse().getStatus() == 200).findFirst().orElseThrow();
        MvcResult hetTien = ketQua.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
        assertThat(noiDung(thanhCong).get("soDuConLaiVnd").decimalValue()).isEqualByComparingTo("1000");
        kiemTraLoi(hetTien, InsufficientBalanceException.class, "SO_DU_KHONG_DU");
        kiemTraVi("1000", 1);
    }

    @Test
    void cungYDinhDongThoiChiTruMotLanVaXungDotKhiKhacPayload() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        napThu("500000");
        String key = "same-intent-" + UUID.randomUUID();

        Callable<MvcResult> muaCungYDinh = () -> mua(tin, key, GOI_7_NGAY, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maGiaoDich").isNotEmpty())
                .andExpect(jsonPath("$.goi.id").isNotEmpty())
                .andReturn();
        List<MvcResult> ketQua = muaDongThoi(muaCungYDinh, muaCungYDinh);
        assertThat(noiDung(ketQua.get(0))).isEqualTo(noiDung(ketQua.get(1)));
        kiemTraVi("451000", 1);

        MvcResult xungDot = mua(tin, key, GOI_30_NGAY, false)
                .andExpect(status().isConflict())
                .andReturn();
        kiemTraLoi(xungDot, PurchaseIntentConflictException.class, "XUNG_DOT_MA_Y_DINH");
        kiemTraVi("451000", 1);
    }

    @Test
    void congDonGoiConHanVaTuDongDongGoiHetHanThucTe() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        napThu("500000");
        UUID goiHetHanId = ht.taoGoi(tin.tinId(), "dang_hoat_dong", T0, "1 hour");

        MvcResult muaSauHetHan = mua(tin, "buy-after-expired", GOI_7_NGAY, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goi.trangThai").value("dang_hoat_dong"))
                .andReturn();
        UUID goiMoiId = UUID.fromString(noiDung(muaSauHetHan).at("/goi/id").asString());
        assertThat(goiMoiId).isNotEqualTo(goiHetHanId);
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.goi_day_tin WHERE id = ?", String.class, goiHetHanId))
                .isEqualTo("het_han");
        assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_goi WHERE goi_id = ? AND loai = 'het_han'", goiHetHanId))
                .isEqualTo(1);

        MvcResult canXacNhan = mua(tin, "need-confirm-accum", GOI_30_NGAY, false)
                .andExpect(status().isConflict())
                .andReturn();
        kiemTraLoi(canXacNhan, PackageAccumulationRequiredException.class, "CAN_XAC_NHAN_CONG_DON");
        kiemTraVi("451000", 1);

        mua(tin, "confirm-accum", GOI_30_NGAY, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goi.id").value(goiMoiId.toString()))
                .andExpect(jsonPath("$.goi.thoiLuongConLaiGiay").value(Duration.ofDays(37).getSeconds()))
                .andExpect(jsonPath("$.goi.hetHanLuc").value(T0.plus(Duration.ofDays(37)).toString()));
        assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_goi WHERE goi_id = ? AND loai = 'cong_don'", goiMoiId))
                .isEqualTo(1);
        kiemTraVi("272000", 2);
    }

    @Test
    void khoaTaiKhoanXenVaoGiaoDichMuaVaChanReplaySauKhiKhoa() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        napThu("500000");
        mua(tin, "before-lock", GOI_7_NGAY, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000));

        UUID chuId = chu.taiKhoan().getId();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<MvcResult> muaXenKhoa = new TransactionTemplate(transactionManager).execute(status -> {
                assertThat(db.queryForObject(
                        "SELECT id FROM se214.tai_khoan WHERE id = ? FOR UPDATE", UUID.class, chuId
                )).isEqualTo(chuId);
                int pidGiuKhoa = db.queryForObject("SELECT pg_backend_pid()", Integer.class);
                Future<MvcResult> yeuCauMua = pool.submit(
                        () -> mua(tin, "during-lock", GOI_30_NGAY, true).andExpect(status().isForbidden()).andReturn()
                );
                choDenKhiYeuCauBiChanBoiKhoa(pidGiuKhoa);
                db.update("UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa', moc_thu_hoi = moc_thu_hoi + 1 WHERE id = ?",
                        chuId);
                return yeuCauMua;
            });
            kiemTraLoi(muaXenKhoa.get(15, TimeUnit.SECONDS), AccountLockedException.class, "TAI_KHOAN_BI_KHOA");
            MvcResult replay = mua(tin, "before-lock", GOI_7_NGAY, false)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maGiaoDich").doesNotExist())
                    .andReturn();
            kiemTraLoi(replay, AccountLockedException.class, "TAI_KHOAN_BI_KHOA");
            kiemTraVi("451000", 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void loiTruocCommitRollbackSachVaLoiSauCommitReplayKhongTruLanHai() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        napThu("50000");
        String key = "fail-before-commit";
        doThrow(new IllegalStateException("Loi ghi lan mua truoc commit"))
                .doCallRealMethod().when(lanMuaGoiRepository).save(any());

        assertThatThrownBy(() -> goiService.muaGoi(
                chu.rawCookie(), tin.tinId(), key, new YeuCauMuaGoiRequest(GOI_7_NGAY, null, false)
        )).isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasRootCauseExactlyInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Loi ghi lan mua truoc commit");
        kiemTraVi("50000", 0);
        assertThat(ht.dem("SELECT count(*) FROM se214.goi_day_tin WHERE tin_id = ?", tin.tinId())).isZero();

        // Mô phỏng mất phản hồi bằng cách bỏ nội dung trả về của lần mua đã commit.
        mua(tin, key, GOI_7_NGAY, false).andExpect(status().isOk());
        kiemTraVi("1000", 1);
        JsonNode snapshot = json.readTree(db.queryForObject("""
                SELECT ket_qua_json::text FROM se214.giao_dich_vi
                WHERE vi_id = ? AND loai = 'mua_goi' AND ma_y_dinh = ?
                """, String.class, viId, key));

        KetQuaMuaGoiResponse mongDoi = new KetQuaMuaGoiResponse(
                snapshot.get("thanhCong").asBoolean(),
                snapshot.get("thongDiep").asString(),
                UUID.fromString(snapshot.get("giaoDichId").asString()),
                UUID.fromString(snapshot.get("lanMuaId").asString()),
                new BigDecimal(snapshot.get("soDuSauVnd").asString()),
                new KetQuaMuaGoiResponse.ThongTinGoiKetQua(
                        UUID.fromString(snapshot.get("goiId").asString()),
                        snapshot.get("trangThaiGoi").asString(),
                        Instant.parse(snapshot.get("hetHanLuc").asString()),
                        snapshot.get("thoiLuongConLaiGiay").asLong()
                )
        );
        MvcResult retry = mua(tin, key, GOI_7_NGAY, false).andExpect(status().isOk()).andReturn();
        assertThat(noiDung(retry)).isEqualTo(json.readTree(json.writeValueAsBytes(mongDoi)));
        kiemTraVi("1000", 1);
    }


    @ParameterizedTest(name = "TS3-025 / LO-04: điều chỉnh trước = {0}, chiều = {1}")
    @CsvSource({"true,cong,200000", "false,cong,200000", "true,tru,-200000", "false,tru,-200000"})
    void dieuChinhXenMuaGoiVaPhatLai(boolean dieuChinhTruoc, String chieu, long bienDong) throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        napThu("500000");
        TaiKhoanSession admin = ht.taoTaiKhoan(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Cookie phienAdmin = new Cookie(cookieConfig.getSessionCookieName(), admin.rawCookie());
        String csrfAdmin = noiDung(mvc.perform(get("/api/csrf").cookie(phienAdmin))
                .andExpect(status().isOk()).andReturn()).get("csrfToken").asString();

        Callable<MvcResult> dieuChinh = () -> dieuChinhVi(phienAdmin, csrfAdmin, chieu, Math.abs(bienDong))
                .andExpect(status().isCreated()).andReturn();
        Callable<MvcResult> muaGoi = () -> mua(tin, "ts3-025-mua", GOI_30_NGAY, false)
                .andExpect(status().isOk()).andReturn();

        List<MvcResult> ketQua = thucThiTheoThuTuKhoa(
                dieuChinhTruoc ? dieuChinh : muaGoi,
                dieuChinhTruoc ? muaGoi : dieuChinh);
        JsonNode ketQuaDieuChinh = noiDung(ketQua.get(dieuChinhTruoc ? 0 : 1));
        JsonNode ketQuaMua = noiDung(ketQua.get(dieuChinhTruoc ? 1 : 0));
        long truoc = dieuChinhTruoc ? 500000 : 321000;
        assertThat(ketQuaDieuChinh.get("soDuTruocVnd").asLong()).isEqualTo(truoc);
        assertThat(ketQuaDieuChinh.get("soDuSauVnd").asLong())
                .isEqualTo(truoc + bienDong);
        assertThat(ketQuaMua.get("soDuConLaiVnd").asLong())
                .isEqualTo(dieuChinhTruoc ? 321000L + bienDong : 321000L);

        assertThat(noiDung(dieuChinhVi(phienAdmin, csrfAdmin, chieu, Math.abs(bienDong)).andExpect(status().isOk()).andReturn()))
                .isEqualTo(ketQuaDieuChinh);
        assertThat(noiDung(muaGoi.call())).isEqualTo(ketQuaMua);
        kiemTraVi(Long.toString(321000L + bienDong), 1);
        assertThat(db.queryForList("""
                SELECT so_tien::bigint FROM se214.giao_dich_vi
                WHERE vi_id = ? AND loai = 'dieu_chinh_admin' AND chieu_bien_dong = ?
                """, Long.class, viId, chieu)).containsExactly(200000L);
        kiemTraAuditDieuChinh(truoc, truoc + bienDong);
    }

    @ParameterizedTest(name = "TS3-025: nạp trước = {0}")
    @CsvSource({"true,cong,200000", "false,cong,200000", "true,tru,-550000", "false,tru,-550000"})
    void dieuChinhXenNapVaPhatLai(boolean napTruoc, String chieu, long bienDong) throws Exception {
        napThu("500000");
        TaiKhoanSession admin = ht.taoTaiKhoan(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Cookie phienAdmin = new Cookie(cookieConfig.getSessionCookieName(), admin.rawCookie());
        String csrfAdmin = noiDung(mvc.perform(get("/api/csrf").cookie(phienAdmin))
                .andExpect(status().isOk()).andReturn()).get("csrfToken").asString();
        var tao = mvc.perform(post("/api/me/wallet/deposits")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .header("Idempotency-Key", "ts3-025-nap")
                .cookie(cookiePhien(), new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"soTienVnd":100000}
                        """)).andExpect(status().isCreated()).andReturn();
        String maNap = noiDung(tao).get("maYeuCauNap").asString();
        var callback = cong.taoCallbackGiaLap(maNap, KichBanGiaLapCallback.DUNG_HAN);
        Callable<MvcResult> nap = () -> nhanTien(callback)
                .andExpect(jsonPath("$.hanhDong").value("CONG_VI_MOT_LAN")).andReturn();
        long truoc = napTruoc ? 600000 : 500000;
        long soTien = Math.abs(bienDong);
        boolean thieuTien = truoc + bienDong < 0;
        Callable<MvcResult> dieuChinh = () -> {
            var response = dieuChinhVi(phienAdmin, csrfAdmin, chieu, soTien);
            return thieuTien
                    ? response.andExpect(status().isConflict())
                            .andExpect(jsonPath("$.maLoi").value("SO_DU_KHONG_DU")).andReturn()
                    : response.andExpect(status().isCreated()).andReturn();
        };
        var ketQua = thucThiTheoThuTuKhoa(napTruoc ? nap : dieuChinh, napTruoc ? dieuChinh : nap);
        String soDuSauWebhook = Long.toString(600000 + (thieuTien ? 0 : bienDong));
        kiemTraVi(soDuSauWebhook, 0);
        nhanTien(callback).andExpect(jsonPath("$.hanhDong").value("DA_GHI_NHAN_BO_QUA_LAP"));
        kiemTraVi(soDuSauWebhook, 0);
        if (thieuTien) {
            assertThat(ht.dem("""
                    SELECT count(*) FROM se214.giao_dich_vi
                    WHERE vi_id = ? AND loai = 'nap_tien' AND trang_thai = 'thanh_cong'
                    """, viId)).isOne();
            assertThat(ht.dem("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ? AND loai = 'dieu_chinh_admin'",
                    viId)).isZero();
            assertThat(ht.dem("""
                    SELECT count(*) FROM se214.nhat_ky_kiem_toan
                    WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                    """, chu.taiKhoan().getId())).isZero();
        }

        // HTTP 409 không ghi nhận khóa. Sau khi nạp đủ, thử lại đúng yêu cầu và khóa cũ.
        var dieuChinhThanhCong = thieuTien
                ? dieuChinhVi(phienAdmin, csrfAdmin, chieu, soTien).andExpect(status().isCreated()).andReturn()
                : ketQua.get(napTruoc ? 1 : 0);
        var dieuChinhLanDau = noiDung(dieuChinhThanhCong);
        long truocKhiGhi = thieuTien ? 600000 : truoc;
        String soDuCuoi = Long.toString(600000 + bienDong);
        kiemTraVi(soDuCuoi, 0);
        assertThat(dieuChinhLanDau.get("soDuTruocVnd").asLong()).isEqualTo(truocKhiGhi);
        assertThat(dieuChinhLanDau.get("soDuSauVnd").asLong()).isEqualTo(truocKhiGhi + bienDong);
        assertThat(noiDung(dieuChinhVi(phienAdmin, csrfAdmin, chieu, soTien)
                .andExpect(status().isOk()).andReturn())).isEqualTo(dieuChinhLanDau);
        kiemTraVi(soDuCuoi, 0);
        assertThat(db.queryForList("""
                SELECT loai FROM se214.giao_dich_vi WHERE vi_id = ?
                AND loai IN ('nap_tien','dieu_chinh_admin') AND trang_thai = 'thanh_cong'
                """, String.class, viId)).containsExactlyInAnyOrder("nap_tien", "dieu_chinh_admin");
        kiemTraAuditDieuChinh(truocKhiGhi, truocKhiGhi + bienDong);
    }

    private void kiemTraAuditDieuChinh(long truoc, long sau) {
        var audit = db.queryForMap("""
                SELECT (du_lieu_truoc_sau -> 'truoc' ->> 'soDuVnd')::bigint AS truoc,
                       (du_lieu_truoc_sau -> 'sau' ->> 'soDuSauVnd')::bigint AS sau
                FROM se214.nhat_ky_kiem_toan
                WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                """, chu.taiKhoan().getId());
        assertThat(audit).containsEntry("truoc", truoc).containsEntry("sau", sau);
    }

    private ResultActions nhanTien(ThongBaoCallbackTho callback) throws Exception {
        return mvc.perform(post("/api/payments/webhook/{providerCode}", callback.maNhaCungCapHeader())
                .contentType(MediaType.APPLICATION_JSON).content(callback.rawPayload())
                .header("X-Payment-Signature", callback.chuKyHeader())
                .header("X-Payment-Timestamp", callback.thoiDiemKyHeader())
                .header("X-Payment-Event-Id", callback.maSuKienWebhook())
                .header("X-Payment-Provider", callback.maNhaCungCapHeader())).andExpect(status().isOk());
    }

    private ResultActions dieuChinhVi(Cookie phienAdmin, String csrfAdmin, String chieu, long soTien) throws Exception {
        return mvc.perform(post("/api/admin/wallets/{id}/adjustments", chu.taiKhoan().getId())
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfAdmin)
                .header("Idempotency-Key", "ts3-025-dieu-chinh")
                .cookie(phienAdmin, new Cookie(cookieConfig.getCsrfCookieName(), csrfAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"chieuBienDong":"%s","soTienVnd":%d,"lyDo":"Điều chỉnh đối soát"}
                        """.formatted(chieu, soTien)));
    }

    private List<MvcResult> thucThiTheoThuTuKhoa(Callable<MvcResult> truoc, Callable<MvcResult> sau)
            throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            KetQuaDangCho ketQua = new TransactionTemplate(transactionManager).execute(status -> {
                try {
                    MvcResult dau = truoc.call();
                    // Lỗi nghiệp vụ 409 đánh dấu rollback cho transaction bên ngoài.
                    // Chủ động rollback sau khi quan sát luồng nạp chờ khóa.
                    if (dau.getResponse().getStatus() == 409) {
                        status.setRollbackOnly();
                    }
                    // Giữ khóa ví trên chính kết nối dùng để xác minh PostgreSQL đang chặn luồng sau.
                    assertThat(db.queryForObject(
                            "SELECT id FROM se214.vi_dien_tu WHERE id = ? FOR UPDATE", UUID.class, viId))
                            .isEqualTo(viId);
                    int pid = db.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    Future<MvcResult> dangCho = pool.submit(sau);
                    choDenKhiYeuCauBiChanBoiKhoa(pid);
                    return new KetQuaDangCho(dau, dangCho);
                } catch (Exception ex) {
                    throw new IllegalStateException("Không chạy được thao tác giữ khóa", ex);
                }
            });
            return List.of(ketQua.dau(), ketQua.dangCho().get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private record KetQuaDangCho(MvcResult dau, Future<MvcResult> dangCho) {
    }

    private void napThu(String soTien) {
        viId = viService.khoiTaoSoDuThu(chu.rawCookie(), new BigDecimal(soTien), "Nap thu").viId();
    }

    private ResultActions mua(TinCho tin, String key, String maGoi, boolean dongYCongDon) throws Exception {
        String body = json.writeValueAsString(new YeuCauMuaGoiRequest(maGoi, null, dongYCongDon));
        return mvc.perform(post("/api/listings/{id}/boost-purchases", tin.tinId())
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .header("Idempotency-Key", key)
                .cookie(cookiePhien(), new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private Cookie cookiePhien() {
        return new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie());
    }

    private JsonNode noiDung(MvcResult res) throws Exception {
        return json.readTree(res.getResponse().getContentAsByteArray());
    }

    private void kiemTraLoi(MvcResult res, Class<? extends Exception> loaiLoi, String maLoi) throws Exception {
        assertThat(res.getResolvedException()).isInstanceOf(loaiLoi);
        assertThat(noiDung(res).get("maLoi").asString()).isEqualTo(maLoi);
    }

    private void kiemTraVi(String soDu, int soLuotMua) {
        assertThat(db.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id = ?", BigDecimal.class, viId))
                .isEqualByComparingTo(soDu);
        assertThat(ht.dem("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ? AND loai = 'mua_goi'", viId))
                .isEqualTo(soLuotMua);
        assertThat(ht.dem("""
                SELECT count(*) FROM se214.lan_mua_goi l
                JOIN se214.giao_dich_vi g ON g.id = l.giao_dich_vi_id WHERE g.vi_id = ?
                """, viId)).isEqualTo(soLuotMua);
        assertThat(viService.kiemToanNhatQuanSoDu(viId)).isTrue();
    }

    private void choDenKhiYeuCauBiChanBoiKhoa(int pidGiuKhoa) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Boolean dangCho = db.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid)))
                    """, Boolean.class, pidGiuKhoa);
            if (Boolean.TRUE.equals(dangCho)) {
                return;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Bi gian doan khi cho khoa tai khoan", ex);
            }
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Yêu cầu thứ hai không chờ khóa trên PostgreSQL");
    }

    private List<MvcResult> muaDongThoi(Callable<MvcResult> lan1, Callable<MvcResult> lan2) throws Exception {
        CountDownLatch sanSang = new CountDownLatch(2);
        CountDownLatch batDau = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MvcResult>> cuocMua = List.of(lan1, lan2).stream()
                    .map(lan -> pool.submit(() -> {
                        sanSang.countDown();
                        assertThat(batDau.await(5, TimeUnit.SECONDS)).isTrue();
                        return lan.call();
                    }))
                    .toList();
            assertThat(sanSang.await(5, TimeUnit.SECONDS)).isTrue();
            batDau.countDown();
            return List.of(cuocMua.get(0).get(15, TimeUnit.SECONDS), cuocMua.get(1).get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }
}
