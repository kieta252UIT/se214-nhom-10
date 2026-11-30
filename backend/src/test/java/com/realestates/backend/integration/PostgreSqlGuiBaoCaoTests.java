package com.realestates.backend.integration;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.BanDoPort;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.TinDangRepository;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.notification.application.ThongBaoService;
import com.realestates.backend.notification.dto.ThongBao;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import com.realestates.backend.report.exception.ReportConflictException;
import com.realestates.backend.report.exception.ReportRateLimitExceededException;
import com.realestates.backend.report.infrastructure.PostgreSqlBaoCaoViPhamRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.report.application.AnhBangChungService;
import com.realestates.backend.report.application.AnhBangChungService.TepTaiLen;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import org.springframework.test.context.ContextConfiguration;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlGuiBaoCaoTests {

    private static final Instant T0 = Instant.parse("2026-11-09T03:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TaiKhoanRepository taiKhoanRepository;

    @Autowired
    private PhienXacThucRepository phienXacThucRepository;

    @Autowired
    private AnhTinRepository anhTinRepository;

    @Autowired
    private TinDangRepository tinDangRepository;

    @Autowired
    private TinDangService tinDangService;

    @Autowired
    private CurrentPermissionAndCsrfService permissionAndCsrfService;

    @Autowired
    private AuthBrowserSessionLifecyclePort sessionLifecyclePort;

    @Autowired
    private BanDoPort banDoPort;

    @Autowired
    private BaoCaoViPhamRepository baoCaoViPhamRepository;

    @Autowired
    private AnhBangChungRepository anhBangChungRepository;

    @Autowired
    private ThongBaoService thongBaoService;

    @Test
    void docThongBaoPostgresTheoNguoiNhanTrongPhien() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession a = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession b = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-thong-bao");
        GuiBaoCaoViPhamService service = reportService(T0);
        var baoCaoA = service.guiBaoCao(a.rawCookie(), tin.tinId(), "pg-tb-a", Map.of("lyDo", "Báo cáo A"));
        var baoCaoB = service.guiBaoCao(b.rawCookie(), tin.tinId(), "pg-tb-b", Map.of("lyDo", "Báo cáo B"));
        String insert = """
                INSERT INTO se214.thong_bao(id, nguoi_nhan_id, bao_cao_id, loai_thong_bao, tieu_de, noi_dung, tao_luc)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(insert, UUID.randomUUID(), a.taiKhoan().getId(), baoCaoA.baoCaoId(),
                "bao_cao_bac_bo", "Cũ của A", "Riêng tư", Timestamp.from(T0));
        jdbcTemplate.update(insert, UUID.randomUUID(), a.taiKhoan().getId(), baoCaoA.baoCaoId(),
                "bao_cao_xac_nhan", "Mới của A", "Riêng tư", Timestamp.from(T0.plusSeconds(1)));
        jdbcTemplate.update(insert, UUID.randomUUID(), b.taiKhoan().getId(), baoCaoB.baoCaoId(),
                "bao_cao_dong_tin_xoa", "Riêng B", "Riêng tư", Timestamp.from(T0.plusSeconds(2)));

        var trangDau = thongBaoService.danhSach(a.rawCookie(), null, "1");
        assertThat(trangDau.noiDung()).extracting(ThongBao::tieuDe).containsExactly("Mới của A");
        assertThat(trangDau.coTrangTiep()).isTrue();
        var trangTiep = thongBaoService.danhSach(a.rawCookie(), "1", "1");
        assertThat(trangTiep.noiDung()).extracting(ThongBao::tieuDe).containsExactly("Cũ của A");
        assertThat(trangTiep.coTrangTiep()).isFalse();
        assertThat(thongBaoService.danhSach(b.rawCookie(), null, null).noiDung())
                .extracting(ThongBao::tieuDe).containsExactly("Riêng B");
        assertThat(thongBaoService.danhSach(chu.rawCookie(), null, null).noiDung()).isEmpty();
    }

    @Test
    void docAnhDaGanTheoCanCuPhieuKhoaVaChanChuTinOMoiVaiTro() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        TaiKhoanSession nguoiKhac = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-anh-bang-chung");
        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(new InMemoryAnhStorageAdapter()));
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        UUID anhId = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        assertThat(service.docAnh(anhId, gui.rawCookie())).isPresent();
        assertThat(service.docAnh(anhId, kdv.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        var baoCao = reportService(T0).guiBaoCao(gui.rawCookie(), tin.tinId(), "pg-report-with-image",
                Map.of("lyDo", "Thông tin sai lệch", "anhIds", List.of(anhId.toString())));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT bao_cao_id FROM se214.anh_bang_chung WHERE id = ? AND trang_thai = 'da_gan'",
                UUID.class, anhId)).isEqualTo(baoCao.baoCaoId());
        assertThat(service.docAnh(anhId, gui.rawCookie()).orElseThrow().noiDung()).containsExactly(webp);
        assertThat(service.docAnh(anhId, kdv.rawCookie())).isPresent();
        assertThat(service.docAnh(anhId, null)).isEmpty();
        assertThat(service.docAnh(anhId, nguoiKhac.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, chu.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        UUID phieuId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO se214.yeu_cau_khoa_tai_khoan
                    (id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, ly_do_de_xuat, snapshot_can_cu)
                VALUES (?, ?, ?, 'Căn cứ kiểm thử', CAST(? AS jsonb))
                """, phieuId, chu.taiKhoan().getId(), kdv.taiKhoan().getId(),
                "{\"baoCaoIds\":[\"" + baoCao.baoCaoId() + "\"]}");
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();
        jdbcTemplate.update("""
                UPDATE se214.bao_cao_vi_pham
                SET trang_thai = 'da_xac_nhan', nguoi_xu_ly_id = ?, phien_ban_ket_luan_id = ?,
                    xu_ly_luc = CURRENT_TIMESTAMP, ly_do_quyet_dinh = 'Vi phạm'
                WHERE id = ?
                """, kdv.taiKhoan().getId(), tin.phienBanId(), baoCao.baoCaoId());
        assertThat(service.docAnh(anhId, admin.rawCookie())).isPresent();

        for (String vaiTro : List.of("kiem_duyet_vien", "quan_tri_vien")) {
            jdbcTemplate.update("UPDATE se214.tai_khoan SET vai_tro = ? WHERE id = ?", vaiTro, chu.taiKhoan().getId());
            assertThat(service.docAnh(anhId, chu.rawCookie())).isEmpty();
        }
        jdbcTemplate.update("""
                UPDATE se214.yeu_cau_khoa_tai_khoan SET tai_khoan_bi_de_xuat_id = ? WHERE id = ?
                """, nguoiKhac.taiKhoan().getId(), phieuId);
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        UUID anhChoDon = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        baoCaoViPhamRepository.danhDauAnhBangChungTamChoDon(gui.taiKhoan().getId(), List.of(anhChoDon));
        assertThat(service.docAnh(anhChoDon, gui.rawCookie())).isEmpty();
    }

    private GuiBaoCaoViPhamService reportService(Instant moc) {
        return new GuiBaoCaoViPhamService(
                permissionAndCsrfService,
                baoCaoViPhamRepository,
                Clock.fixed(moc, ZoneOffset.UTC)
        );
    }

    private QuanLyTinService quanLyTinService(Instant moc) {
        return new QuanLyTinService(
                permissionAndCsrfService,
                tinDangRepository,
                banDoPort,
                Clock.fixed(moc, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-02): 6 yêu cầu báo cáo đồng thời khi chưa có báo cáo nào -> đúng 5 thành công, 1 bị 429")
    void gui6BaoCaoDongThoiKhiChuaCoBaoCaoNao() throws Exception {
        assertThat(baoCaoViPhamRepository).isInstanceOf(PostgreSqlBaoCaoViPhamRepository.class);
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct02");

        int total = 6;
        ExecutorService pool = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        List<BaoCaoGhiKetQua> thanhCong = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> loi = Collections.synchronizedList(new ArrayList<>());

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        BaoCaoGhiKetQua kq = reportService(T0).guiBaoCao(
                                r1.rawCookie(),
                                tin.tinId(),
                                "pg-ct02-key-" + idx,
                                Map.of("lyDo", "Báo cáo đồng thời #" + idx)
                        );
                        thanhCong.add(kq);
                    } catch (Throwable ex) {
                        loi.add(ex);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(thanhCong).hasSize(5);
        assertThat(loi).hasSize(1);
        assertThat(loi.get(0)).isInstanceOf(ReportRateLimitExceededException.class);
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(countDb).isEqualTo(5);
    }

    @Test
    void demLaiBien24GioSauKhiChoKhoaTin() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-cho-khoa");
        String insert = """
                INSERT INTO se214.bao_cao_vi_pham
                    (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, 'Báo cáo đã nhận', ?)
                """;
        for (int i = 0; i < 5; i++) {
            Instant guiLuc = i == 0 ? T0.minus(Duration.ofHours(24)) : T0;
            jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGui.taiKhoan().getId(),
                    tin.phienBanId(), Timestamp.from(guiLuc));
        }

        Clock clock = mock(Clock.class);
        AtomicReference<Instant> moc = new AtomicReference<>(T0);
        when(clock.instant()).thenAnswer(invocation -> moc.get());
        GuiBaoCaoViPhamService service = new GuiBaoCaoViPhamService(
                permissionAndCsrfService, baoCaoViPhamRepository, clock);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (var connection = jdbcTemplate.getDataSource().getConnection();
             var lockTin = connection.prepareStatement(
                     "SELECT id FROM se214.tin_bat_dong_san WHERE id = ? FOR UPDATE")) {
            connection.setAutoCommit(false);
            lockTin.setObject(1, tin.tinId());
            try (var row = lockTin.executeQuery()) {
                assertThat(row.next()).isTrue();
            }

            Future<BaoCaoGhiKetQua> request = executor.submit(() -> service.guiBaoCao(
                    nguoiGui.rawCookie(), tin.tinId(), "qua-bien-24h", Map.of("lyDo", "Gửi sau khi nhả khóa")));
            long hanCho = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Boolean dangChoKhoa;
            do {
                dangChoKhoa = jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity
                            WHERE datname = current_database() AND wait_event_type = 'Lock'
                              AND query LIKE '%FROM se214.tin_bat_dong_san%FOR UPDATE%'
                        )
                        """, Boolean.class);
                if (Boolean.TRUE.equals(dangChoKhoa)) {
                    break;
                }
                Thread.sleep(20);
            } while (System.nanoTime() < hanCho);
            assertThat(dangChoKhoa).isTrue();
            verifyNoInteractions(clock);
            Instant sauKhiQuaBien = T0.plusSeconds(1);
            moc.set(sauKhiQuaBien);
            connection.commit();

            BaoCaoGhiKetQua ketQua = request.get(10, TimeUnit.SECONDS);
            assertThat(ketQua.guiLuc()).isEqualTo(sauKhiQuaBien);
            assertThat(jdbcTemplate.queryForObject("SELECT gui_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                    Timestamp.class, ketQua.baoCaoId()).toInstant()).isEqualTo(sauKhiQuaBien);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-03 & KV-BC-10): Cùng Idempotency-Key gửi đồng thời chỉ tạo 1 báo cáo và phát lại kể cả sau khi tin xóa")
    void cungIdempotencyKeyDongThoiVaReplaySauKhiXoaTin() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct03");
        UUID anhTamId = taoAnhBangChungTam(r1.taiKhoan().getId());

        Map<String, Object> body = Map.of(
                "lyDo", "Thông tin sai lệch",
                "moTa", "Ảnh không đúng thực tế",
                "anhIds", List.of(anhTamId.toString())
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<BaoCaoGhiKetQua> results = Collections.synchronizedList(new ArrayList<>());

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    results.add(reportService(T0).guiBaoCao(r1.rawCookie(), tin.tinId(), "pg-same-key", body));
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).hasSize(2);
        assertThat(results.get(0).baoCaoId()).isEqualTo(results.get(1).baoCaoId());
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(countDb).isEqualTo(1);
        String trangThaiAnh = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.anh_bang_chung WHERE id = ?",
                String.class,
                anhTamId
        );
        assertThat(trangThaiAnh).isEqualTo("da_gan");

        // Chủ xóa tin -> retry cùng Idempotency-Key vẫn trả đúng báo cáo cũ (AC-06.4)
        quanLyTinService(T0.plusSeconds(10)).xoaTin(chu.rawCookie(), tin.tinId(), "xoa-sau-bao-cao", "\"0\"");
        BaoCaoGhiKetQua replayAfterDelete = reportService(T0.plusSeconds(20))
                .guiBaoCao(r1.rawCookie(), tin.tinId(), "pg-same-key", body);
        assertThat(replayAfterDelete.baoCaoId()).isEqualTo(results.get(0).baoCaoId());

        // Ý định mới trên tin đã xóa bị chặn 404 và dọn ảnh tạm
        UUID anhTamBiChan = taoAnhBangChungTam(r1.taiKhoan().getId());
        assertThatThrownBy(() -> reportService(T0.plusSeconds(30)).guiBaoCao(
                r1.rawCookie(),
                tin.tinId(),
                "pg-new-after-delete",
                Map.of("lyDo", "Báo cáo mới", "anhIds", List.of(anhTamBiChan.toString()))
        )).isInstanceOf(ListingNotFoundException.class);
        String trangThaiAnhBiChan = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.anh_bang_chung WHERE id = ?",
                String.class,
                anhTamBiChan
        );
        assertThat(trangThaiAnhBiChan).isEqualTo("cho_don");
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-04): Gửi báo cáo đồng thời với chủ sửa tin không deadlock và giữ bất biến trạng thái")
    void guiBaoCaoDongThoiVoiChuSuaTin() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct04");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Object> ketQuaBaoCao = Collections.synchronizedList(new ArrayList<>());

        try {
            Future<?> suaFuture = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                quanLyTinService(T0.plusSeconds(1)).suaTin(
                        chu.rawCookie(),
                        tin.tinId(),
                        "pg-sua-ct04",
                        "\"0\"",
                        payloadSua(tin, "Tiêu đề sửa mới")
                );
                return null;
            });
            Future<?> baoCaoFuture = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    ketQuaBaoCao.add(reportService(T0.plusSeconds(1)).guiBaoCao(
                            r1.rawCookie(),
                            tin.tinId(),
                            "pg-bc-ct04-key",
                            Map.of("lyDo", "Báo cáo đua với sửa tin")
                    ));
                } catch (Throwable ex) {
                    ketQuaBaoCao.add(ex);
                }
                return null;
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            suaFuture.get(15, TimeUnit.SECONDS);
            baoCaoFuture.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(ketQuaBaoCao).hasSize(1);
        Object kq = ketQuaBaoCao.get(0);
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        if (kq instanceof BaoCaoGhiKetQua ok) {
            // Lịch B: Báo cáo commit trước -> giữ nguyên cho_xu_ly với phien_ban_tham_chieu_id = V1
            assertThat(ok.phienBanThamChieuId()).isEqualTo(tin.phienBanId());
            assertThat(countDb).isEqualTo(1);
        } else {
            // Lịch A: Sửa tin commit trước -> báo cáo bị chặn 409 TRANG_THAI_KHONG_HOP_LE, không có bản ghi
            assertThat(kq).isInstanceOf(ReportConflictException.class);
            assertThat(((ReportConflictException) kq).getMaLoi())
                    .isEqualTo(ReportConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE);
            assertThat(countDb).isEqualTo(0);
        }
    }

    private UUID taoAnhBangChungTam(UUID nguoiTaiId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO se214.anh_bang_chung (id, nguoi_tai_id, khoa_tep_goc, mime_type, kich_thuoc_byte, trang_thai, tao_luc) "
                        + "VALUES (?, ?, ?, 'image/jpeg', 2048, 'tam', ?)",
                id,
                nguoiTaiId,
                "ev-" + id + ".jpg",
                Timestamp.from(T0)
        );
        return id;
    }

    private TaiKhoanSession taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID taiKhoanId = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                taiKhoanId,
                UUID.randomUUID(),
                "pg-bc-" + taiKhoanId + "@example.test",
                "Người thử PG",
                "0901234567",
                vaiTro,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L,
                "san_sang",
                null,
                T0,
                T0,
                T0
        ));
        String rawCookie = "pg-sess-" + UUID.randomUUID();
        String hash = sessionLifecyclePort.hashSessionCookie(rawCookie);
        Instant phienTaoLuc = Instant.now();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(),
                taiKhoanId,
                hash,
                0L,
                phienTaoLuc,
                null,
                null,
                UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8),
                "refresh".getBytes(StandardCharsets.UTF_8),
                phienTaoLuc.plusSeconds(3600),
                "v1",
                0L,
                null,
                null,
                false
        ));
        return new TaiKhoanSession(tk, rawCookie);
    }

    private TinDaTao taoTinDaDuyet(TaiKhoanSession chu, TaiKhoanSession kdv, String idempotencyKey) {
        UUID anhId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(anhId, chu.taiKhoan().getId(), anhId + ".jpg", anhId + "-d.jpg", DinhDangAnh.JPEG, 1024);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tieuDe", "Tin công khai PG " + idempotencyKey);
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
        TinGhiKetQua kq = tinDangService.dangTin(chu.rawCookie(), idempotencyKey, payload);
        jdbcTemplate.update(
                "UPDATE se214.phien_ban_tin SET ket_qua_kiem_duyet = 'da_duyet', nguoi_duyet_id = ?, thoi_diem_quyet_dinh = ? WHERE id = ?",
                kdv.taiKhoan().getId(),
                Timestamp.from(T0),
                kq.phienBanHienTaiId()
        );
        jdbcTemplate.update(
                "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet', phien_ban_da_duyet_id = ? WHERE id = ?",
                kq.phienBanHienTaiId(),
                kq.tinId()
        );
        return new TinDaTao(kq.tinId(), kq.phienBanHienTaiId(), anhId);
    }

    private static Map<String, Object> payloadSua(TinDaTao tin, String tieuDeMoi) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("phienBanDaXemId", tin.phienBanId().toString());
        payload.put("tieuDe", tieuDeMoi);
        payload.put("moTa", "Mô tả cập nhật mới của căn hộ quận 1");
        payload.put("loaiGiaoDich", "ban");
        payload.put("loaiBds", "can_ho");
        payload.put("giaGoc", "2600000000");
        payload.put("donViGia", "vnd_tong");
        payload.put("dienTichM2", "65");
        payload.put("diaChi", "123 Lê Lợi, Quận 1");
        payload.put("khuVuc", "quan_1");
        payload.put("viDo", "10.7769");
        payload.put("kinhDo", "106.7009");
        payload.put("anhIds", List.of(tin.anhId().toString()));
        return payload;
    }

    private record TaiKhoanSession(TaiKhoan taiKhoan, String rawCookie) {
    }

    private record TinDaTao(UUID tinId, UUID phienBanId, UUID anhId) {
    }
}
