package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import com.realestates.backend.BackendApplication;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.wallet.application.NapViApplicationService;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.domain.YeuCauNapViRepository;
import com.realestates.backend.wallet.dto.KetQuaWebhookThanhToanResponse;
import com.realestates.backend.wallet.dto.TaoYeuCauNapViRequest;
import com.realestates.backend.wallet.exception.NapViException;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlYeuCauNapViRepository;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanProperties;
import com.realestates.backend.wallet.infrastructure.payment.KichBanGiaLapCallback;
import com.realestates.backend.wallet.infrastructure.payment.TuyChonGiaLapCallback;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(classes = BackendApplication.class, properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlNapViIntegrationTests {
    private static final String KEY = "integration-deposit-intent";

    @TempDir
    Path tempDir;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TaiKhoanRepository accounts;

    @Autowired
    private PhienXacThucRepository sessions;

    @Autowired
    private ViDienTuRepository wallets;

    @Autowired
    private GiaoDichViRepository ledger;

    @Autowired
    private YeuCauNapViRepository deposits;

    @Autowired
    private NapViApplicationService configuredService;

    private final UUID owner = UUID.randomUUID();
    private Instant now;
    private String cookie;
    private CurrentPermissionAndCsrfService permissions;
    private CongThanhToanMoPhongAdapter gateway;

    @BeforeEach
    void setup() {
        assertThat(configuredService).isNotNull();
        assertThat(deposits).isInstanceOf(PostgreSqlYeuCauNapViRepository.class);
        now = Instant.now();
        var lifecycle = new DefaultAuthBrowserSessionLifecycleAdapter("s305-csrf-test-only-secret-of-32-bytes", sessions);
        permissions = new CurrentPermissionAndCsrfService(accounts, sessions, lifecycle, List.of("https://localhost"));
        accounts.save(TaiKhoan.taoNguoiDungDaXacMinh(owner, UUID.randomUUID(), owner + "@wallet.test", "Chủ ví",
                "0901234567", now));
        cookie = lifecycle.generateRawSessionCookie();
        sessions.save(PhienXacThuc.taoPhienMoi(UUID.randomUUID(), owner, lifecycle.hashSessionCookie(cookie), 0L,
                now, UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1"));
        var properties = new CongThanhToanProperties();
        properties.setWebhookSecret("s305-simulator-webhook-test-secret");
        properties.setSimulatorStorePath(tempDir.resolve("simulator.json").toString());
        gateway = spy(new CongThanhToanMoPhongAdapter(properties, Clock.fixed(now, ZoneOffset.UTC)));
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return invocation.callRealMethod();
        }).when(gateway).taoHoacTraCuuPhienThanhToan(any());
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return invocation.callRealMethod();
        }).when(gateway).xacMinhNguonVaTraCuuKhoanThu(any());
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return invocation.callRealMethod();
        }).when(gateway).traCuuBangChungThuTien(any(), isNull());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void khoiTaoWorkerMoiDongBanGhiBenVungVaVanNhanThuTien(boolean thuQuaHan) {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        assertThat(api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau()).isEqualTo(tao);
        var workerMoi = service(new PostgreSqlYeuCauNapViRepository(new JdbcTemplate(dataSource)), tao.hanThanhToan());
        workerMoi.dongYeuCauHetHan();
        var daHuy = workerMoi.chiTiet(cookie, tao.id());
        assertThat(daHuy.trangThai()).isEqualTo("da_huy");
        assertThat(daHuy.lyDoDongPhien()).isEqualTo("het_han");

        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), thuQuaHan
                ? KichBanGiaLapCallback.THANH_TOAN_QUA_HAN
                : KichBanGiaLapCallback.THANH_TOAN_TRONG_HAN_CALLBACK_MUON);
        var apiSauHan = service(deposits, callback.thoiDiemTiepNhan());
        assertThat(gui(apiSauHan, callback).thanhToanQuaHan()).isEqualTo(thuQuaHan);
        assertThat(gui(apiSauHan, callback).daGhiNhanTruocDo()).isTrue();
        workerMoi.dongYeuCauHetHan();

        var ghiNhan = apiSauHan.chiTiet(cookie, tao.id());
        assertThat(ghiNhan.trangThai()).isEqualTo("thanh_cong");
        assertThat(ghiNhan.thanhToanQuaHan()).isEqualTo(thuQuaHan);
        assertThat(ghiNhan.lyDoDongPhien()).isEqualTo("het_han");
        assertThat(ghiNhan.soDuViHienTaiVnd()).isEqualTo(10000L);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM se214.su_kien_thanh_toan WHERE yeu_cau_nap_vi_id = ? AND ma_su_kien_webhook = ?
                """, Integer.class, tao.id(), callback.maSuKienWebhook())).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void workerPhucHoiMatWebhookVaCongViMotLan(boolean thuQuaHan) {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), thuQuaHan
                ? KichBanGiaLapCallback.THANH_TOAN_QUA_HAN
                : KichBanGiaLapCallback.THANH_TOAN_TRONG_HAN_CALLBACK_MUON);
        var worker = service(deposits, callback.thoiDiemTiepNhan());
        worker.dongYeuCauHetHan();
        worker.dongYeuCauHetHan();

        var ghiNhan = worker.chiTiet(cookie, tao.id());
        assertThat(ghiNhan.trangThai()).isEqualTo("thanh_cong");
        assertThat(ghiNhan.thanhToanQuaHan()).isEqualTo(thuQuaHan);
        assertThat(ghiNhan.lyDoDongPhien()).isNull();
        assertThat(ghiNhan.soDuViHienTaiVnd()).isEqualTo(10000L);
        var yeuCau = deposits.findByIdAndTaiKhoanId(tao.id(), owner).orElseThrow();
        assertThat(ledger.findByViId(yeuCau.viId())).singleElement()
                .satisfies(gd -> assertThat(gd.id()).isEqualTo(yeuCau.ketQua().giaoDichViId()));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM se214.su_kien_thanh_toan
                WHERE yeu_cau_nap_vi_id = ? AND hanh_dong = 'CONG_VI_MOT_LAN' AND ma_su_kien_webhook IS NULL
                """, Integer.class, tao.id())).isEqualTo(1);
        assertThat(gui(worker, callback).daGhiNhanTruocDo()).isTrue();
    }

    @Test
    void workerVaWebhookChayDongThoiChiCongMotLan() throws Exception {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), KichBanGiaLapCallback.THANH_TOAN_QUA_HAN);
        var sauHan = service(deposits, callback.thoiDiemTiepNhan());
        var daTraCuu = new CyclicBarrier(2);
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            var bangChung = invocation.callRealMethod();
            daTraCuu.await(5, TimeUnit.SECONDS);
            return bangChung;
        }).when(gateway).traCuuBangChungThuTien(eq(tao.maYeuCauNap()), isNull());
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            var ketQua = invocation.callRealMethod();
            daTraCuu.await(5, TimeUnit.SECONDS);
            return ketQua;
        }).when(gateway).xacMinhNguonVaTraCuuKhoanThu(any());

        try (var executor = Executors.newFixedThreadPool(2)) {
            var worker = executor.submit(sauHan::dongYeuCauHetHan);
            var webhook = executor.submit(() -> gui(sauHan, callback));
            assertThat(webhook.get(10, TimeUnit.SECONDS).trangThaiGiaoDich()).isEqualTo("thanh_cong");
            worker.get(10, TimeUnit.SECONDS);
        }
        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallet.soDuVnd()).isEqualByComparingTo("10000");
        assertThat(ledger.findByViId(wallet.id())).hasSize(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM se214.su_kien_thanh_toan
                WHERE yeu_cau_nap_vi_id = ? AND hanh_dong = 'CONG_VI_MOT_LAN'
                """, Integer.class, tao.id())).isEqualTo(1);
    }

    @Test
    void workerGiuYeuCauChoKhiCongLoiVaTraCuuLai() {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var worker = service(deposits, tao.hanThanhToan());
        doThrow(new IllegalStateException("Lỗi kết nối thử nghiệm")).doCallRealMethod()
                .when(gateway).traCuuBangChungThuTien(eq(tao.maYeuCauNap()), isNull());

        worker.dongYeuCauHetHan();
        assertThat(worker.chiTiet(cookie, tao.id()).trangThai()).isEqualTo("cho_thanh_toan");
        Instant thuLaiSau = tao.hanThanhToan().plusSeconds(60);
        assertThat(deposits.findByIdAndTaiKhoanId(tao.id(), owner).orElseThrow().thuLaiSau()).isEqualTo(thuLaiSau);
        worker.dongYeuCauHetHan();
        assertThat(worker.chiTiet(cookie, tao.id()).trangThai()).isEqualTo("cho_thanh_toan");
        service(deposits, thuLaiSau).dongYeuCauHetHan();
        assertThat(worker.chiTiet(cookie, tao.id()).trangThai()).isEqualTo("da_huy");
        assertThat(deposits.findByIdAndTaiKhoanId(tao.id(), owner).orElseThrow().thuLaiSau()).isNull();
    }

    @Test
    void workerGapLoiBatNgoVanXuLyYeuCauTiepTheo() {
        var api = service(deposits, now);
        var dau = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var sau = api.taoYeuCau(cookie, KEY + "-sau", new TaoYeuCauNapViRequest(20000L, null)).yeuCau();
        var uyQuyen = org.mockito.AdditionalAnswers.delegatesTo(deposits);
        var khoLoi = org.mockito.Mockito.mock(YeuCauNapViRepository.class, uyQuyen);
        // Chỉ làm hỏng đúng yêu cầu đầu: kho dùng chung còn dòng của ca khác.
        doAnswer(invocation -> {
            if (invocation.<com.realestates.backend.wallet.domain.YeuCauNapVi>getArgument(0).id().equals(dau.id())) {
                throw new NullPointerException("Lỗi dữ liệu thử nghiệm");
            }
            return uyQuyen.answer(invocation);
        }).when(khoLoi).capNhat(any());
        var worker = service(khoLoi, sau.hanThanhToan().plusSeconds(1));

        worker.dongYeuCauHetHan();

        // Đọc thẳng kho: chiTiet() có thể tự xử lý yêu cầu quá hạn và che mất kết quả của worker.
        var dangCho = java.util.stream.Stream.of(dau.id(), sau.id())
                .map(id -> deposits.findByIdAndTaiKhoanId(id, owner).orElseThrow())
                .filter(y -> y.dangCho())
                .toList();
        assertThat(dangCho).singleElement()
                .satisfies(y -> {
                    assertThat(y.id()).isEqualTo(dau.id());
                    assertThat(y.thuLaiSau()).isNotNull();
                });
    }

    @Test
    void workerBoQuaMotBatchDangChoThuLaiVaCongViChoYeuCauTiepTheo() {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        UUID viId = wallets.findByTaiKhoanId(owner).orElseThrow().id();
        jdbc.update("""
                INSERT INTO se214.yeu_cau_nap_vi
                    (id, vi_id, ma_yeu_cau_nap, ma_y_dinh, du_lieu_bam, ma_nha_cung_cap,
                     la_mo_phong, so_tien_vnd, tao_luc, han_thanh_toan)
                SELECT gen_random_uuid(), ?, ? || n, 'y-dinh-cu-' || n, 'bam', 'cong_cu', false, 10000, ?, ?
                FROM generate_series(1, 100) AS n
                """, viId, tao.maYeuCauNap() + "-cu-", Timestamp.from(tao.taoLuc().minusSeconds(1)),
                Timestamp.from(tao.hanThanhToan().minusSeconds(1)));
        try {
            gateway.ghiNhanThuTienDocLapKhongGuiCallback(tao.maYeuCauNap(), tao.hanThanhToan().minusSeconds(30), null);
            var worker = service(deposits, tao.hanThanhToan());
            worker.dongYeuCauHetHan();
            assertThat(worker.chiTiet(cookie, tao.id()).trangThai()).isEqualTo("cho_thanh_toan");

            worker.dongYeuCauHetHan();
            var ghiNhan = worker.chiTiet(cookie, tao.id());
            assertThat(ghiNhan.trangThai()).isEqualTo("thanh_cong");
            assertThat(ghiNhan.soDuViHienTaiVnd()).isEqualTo(10000L);
        } finally {
            jdbc.update("DELETE FROM se214.yeu_cau_nap_vi WHERE vi_id = ? AND ma_nha_cung_cap = 'cong_cu'", viId);
        }
    }

    @Test
    void webhookThanhToanDungMocHetHanVanTrongHan() {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), KichBanGiaLapCallback.DUNG_HAN,
                new TuyChonGiaLapCallback(tao.hanThanhToan(), null, null, null, null, null, null, null));
        var sauHan = service(deposits, callback.thoiDiemTiepNhan());
        Instant thuLaiSau = tao.hanThanhToan().plusSeconds(60);
        deposits.capNhatThuLaiSau(tao.id(), thuLaiSau);

        var ketQua = gui(sauHan, callback);
        assertThat(ketQua.trangThaiGiaoDich()).isEqualTo("thanh_cong");
        assertThat(ketQua.thanhToanQuaHan()).isFalse();
        var chiTiet = sauHan.chiTiet(cookie, tao.id());
        assertThat(chiTiet.thoiDiemThanhToanTaiCong()).isEqualTo(tao.hanThanhToan());
        assertThat(chiTiet.thanhToanQuaHan()).isFalse();
        assertThat(jdbc.queryForObject("SELECT thanh_toan_qua_han FROM se214.yeu_cau_nap_vi WHERE id = ?",
                Boolean.class, tao.id())).isFalse();
        assertThat(deposits.findByIdAndTaiKhoanId(tao.id(), owner).orElseThrow().thuLaiSau()).isNull();
        deposits.capNhatThuLaiSau(tao.id(), thuLaiSau);
        assertThat(deposits.findByIdAndTaiKhoanId(tao.id(), owner).orElseThrow().thuLaiSau()).isNull();
    }

    @Test
    void webhookChayDongThoiChiCongMotLan() throws Exception {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), KichBanGiaLapCallback.DUNG_HAN);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                start.await();
                return gui(api, callback);
            });
            var b = executor.submit(() -> {
                start.await();
                return gui(api, callback);
            });
            start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS).hanhDong(), b.get(10, TimeUnit.SECONDS).hanhDong()))
                    .containsExactlyInAnyOrder("CONG_VI_MOT_LAN", "DA_GHI_NHAN_BO_QUA_LAP");
        }
        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallet.soDuVnd()).isEqualByComparingTo("10000000");
        assertThat(ledger.findByViId(wallet.id())).singleElement().satisfies(gd -> {
            assertThat(gd.loai()).isEqualTo("nap_tien");
            assertThat(gd.trangThai()).isEqualTo("thanh_cong");
            assertThat(gd.chieuBienDong()).isEqualTo("cong");
        });
        var tiep = api.taoYeuCau(cookie, KEY + "-2", new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        gui(api, gateway.taoCallbackGiaLap(tiep.maYeuCauNap(), KichBanGiaLapCallback.DUNG_HAN));
        assertThat(wallets.findById(wallet.id()).orElseThrow().soDuVnd()).isEqualByComparingTo("10010000");
    }

    @Test
    void loiGhiSuKienRollbackSoDuSoCaiVaTrangThaiTruocKhiRetry() {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), KichBanGiaLapCallback.DUNG_HAN);
        var khoLoi = spy(new PostgreSqlYeuCauNapViRepository(jdbc));
        doThrow(new DataAccessResourceFailureException("Lỗi ghi sự kiện kiểm thử")).when(khoLoi).ghiSuKien(any());
        assertThatThrownBy(() -> gui(service(khoLoi, now), callback)).isInstanceOf(DataAccessResourceFailureException.class);
        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallet.soDuVnd()).isZero();
        assertThat(ledger.findByViId(wallet.id())).isEmpty();
        assertThat(api.chiTiet(cookie, tao.id()).trangThai()).isEqualTo("cho_thanh_toan");
        assertThat(gui(api, callback).hanhDong()).isEqualTo("CONG_VI_MOT_LAN");
        assertThat(gui(api, callback).hanhDong()).isEqualTo("DA_GHI_NHAN_BO_QUA_LAP");
    }

    @Test
    void maYeuCauSaiKhongDuocGhiNhan() {
        var api = service(deposits, now);
        var tao = api.taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        var callback = gateway.taoCallbackGiaLap(tao.maYeuCauNap(), KichBanGiaLapCallback.SAI_MA_YEU_CAU);
        assertThatThrownBy(() -> gui(api, callback)).isInstanceOf(NapViException.class);
        assertThat(api.chiTiet(cookie, tao.id()).soDuViHienTaiVnd()).isZero();
    }

    @Test
    void taoNapWebhookVaWorkerChayDuoiQuyenSe214Runtime() {
        QuanTriRuntimeRole.apQuyen(jdbc);
        // Khớp khối tài chính Sprint 3 và khối $nap_vi$ của cap-quyen-runtime.sql.
        jdbc.execute("GRANT SELECT, INSERT, UPDATE ON se214.yeu_cau_nap_vi TO se214_runtime");
        jdbc.execute("GRANT SELECT, INSERT ON se214.su_kien_thanh_toan TO se214_runtime");
        DataSource runtimeDs = QuanTriRuntimeRole.dataSource(dataSource);
        var runtime = new JdbcTemplate(runtimeDs);
        assertThat(runtime.queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");

        var taiKhoanRuntime = new PostgreSqlTaiKhoanRepository(runtimeDs);
        var phienRuntime = new PostgreSqlPhienXacThucRepository(runtimeDs);
        var quyenRuntime = new CurrentPermissionAndCsrfService(taiKhoanRuntime, phienRuntime,
                new DefaultAuthBrowserSessionLifecycleAdapter("s305-csrf-test-only-secret-of-32-bytes", phienRuntime),
                List.of("https://localhost"));
        var khoRuntime = new PostgreSqlYeuCauNapViRepository(runtime);
        Function<Instant, NapViApplicationService> api = taiLuc -> new NapViApplicationService(
                quyenRuntime, taiKhoanRuntime, new PostgreSqlViDienTuRepository(runtimeDs),
                new PostgreSqlGiaoDichViRepository(runtimeDs), khoRuntime, gateway, runtimeDs,
                Clock.fixed(taiLuc, ZoneOffset.UTC));

        var daTra = api.apply(now).taoYeuCau(cookie, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau();
        assertThat(gui(api.apply(now), gateway.taoCallbackGiaLap(daTra.maYeuCauNap(), KichBanGiaLapCallback.DUNG_HAN))
                .hanhDong()).isEqualTo("CONG_VI_MOT_LAN");
        var boDo = api.apply(now).taoYeuCau(cookie, KEY + "-bo-do", new TaoYeuCauNapViRequest(20000L, null)).yeuCau();
        // Worker nuốt lỗi từng dòng, nên phải kiểm trạng thái cuối để bắt lỗi thiếu quyền (42501).
        api.apply(now.plusSeconds(301)).dongYeuCauHetHan();

        assertThat(api.apply(now).chiTiet(cookie, daTra.id()).trangThai()).isEqualTo("thanh_cong");
        assertThat(api.apply(now).chiTiet(cookie, boDo.id()).trangThai()).isEqualTo("da_huy");
        var wallet = wallets.findByTaiKhoanId(owner).orElseThrow();
        assertThat(wallet.soDuVnd()).isEqualByComparingTo("10000");
        assertThat(ledger.findByViId(wallet.id())).singleElement();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM se214.su_kien_thanh_toan WHERE yeu_cau_nap_vi_id = ?",
                Integer.class, daTra.id())).isEqualTo(1);
    }

    private NapViApplicationService service(YeuCauNapViRepository repo, Instant taiLuc) {
        return new NapViApplicationService(permissions, accounts, wallets, ledger, repo, gateway,
                dataSource, Clock.fixed(taiLuc, ZoneOffset.UTC));
    }

    private static KetQuaWebhookThanhToanResponse gui(NapViApplicationService api, ThongBaoCallbackTho cb) {
        return api.nhanWebhook(cb.maNhaCungCapHeader(), cb.rawPayload(), cb.chuKyHeader(), cb.thoiDiemKyHeader(),
                cb.maSuKienWebhook(), cb.maNhaCungCapHeader());
    }
}
