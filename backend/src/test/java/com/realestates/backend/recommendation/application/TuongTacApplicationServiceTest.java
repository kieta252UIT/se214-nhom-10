package com.realestates.backend.recommendation.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.auth.exception.UnauthenticatedSessionException;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TuongTacApplicationServiceTest {

    private CurrentPermissionAndCsrfService permissionService;
    private LichSuXemRepository lichSuXemRepository;
    private KiemTraTinChoGoiYPort kiemTraTinPort;

    private final Instant now = Instant.parse("2026-11-24T10:00:00Z");
    private UUID userId;
    private PrincipalPhienHienTai principalUser;

    @BeforeEach
    void setUp() {
        permissionService = mock(CurrentPermissionAndCsrfService.class);
        kiemTraTinPort = mock(KiemTraTinChoGoiYPort.class);
        lichSuXemRepository = new InMemoryLichSuXemRepository(kiemTraTinPort);

        userId = UUID.randomUUID();
        principalUser = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                userId,
                "cookie_hash",
                "user@example.com",
                "Nguyen Van A",
                "0901234567",
                VaiTroTaiKhoan.NGUOI_DUNG,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );
    }

    private TuongTacApplicationService createService(Instant instant) {
        return new TuongTacApplicationService(
                permissionService,
                lichSuXemRepository,
                kiemTraTinPort,
                Clock.fixed(instant, ZoneOffset.UTC)
        );
    }

    private void stubUserTx(String cookie) {
        when(permissionService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                eq(cookie), eq(ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    @SuppressWarnings("unchecked")
                    java.util.function.BiFunction<PrincipalPhienHienTai, java.util.Map<UUID, com.realestates.backend.auth.domain.TaiKhoan>, Boolean> fn =
                            inv.getArgument(7);
                    return fn.apply(principalUser, java.util.Map.of());
                });
    }

    @Test
    @DisplayName("Quyền Khách: Chưa đăng nhập khi xem tin -> ném UnauthenticatedSessionException (401)")
    void testGhiNhanLuotXem_KhachChuaDangNhap_Nem401() {
        UUID tinId = UUID.randomUUID();
        when(permissionService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                isNull(), eq(ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN), any(), any(), any(), any(), any(), any()))
                .thenThrow(new UnauthenticatedSessionException());

        TuongTacApplicationService service = createService(now);

        assertThrows(UnauthenticatedSessionException.class, () ->
                service.ghiNhanLuotXem(null, tinId)
        );

        assertTrue(lichSuXemRepository.findByTaiKhoanId(userId).isEmpty(), "Không được ghi vào CSDL khi chưa đăng nhập");
    }

    @Test
    @DisplayName("Quyền KDV: Phiên Kiểm duyệt viên không được ghi lịch sử xem -> ném InsufficientPermissionException (403)")
    void testGhiNhanLuotXem_KiemDuyetVien_Nem403() {
        UUID tinId = UUID.randomUUID();
        when(permissionService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                eq("kdv-cookie"), eq(ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN), any(), any(), any(), any(), any(), any()))
                .thenThrow(new InsufficientPermissionException("Vai trò kiem_duyet_vien không được phép thực hiện thao tác GHI_NHAN_LUOT_XEM_TIN."));

        TuongTacApplicationService service = createService(now);

        assertThrows(InsufficientPermissionException.class, () ->
                service.ghiNhanLuotXem("kdv-cookie", tinId)
        );

        assertTrue(lichSuXemRepository.findByTaiKhoanId(userId).isEmpty(), "KDV không được ghi lịch sử xem tin");
    }

    @Test
    @DisplayName("Quyền QTV: Phiên Quản trị viên không được ghi lịch sử xem -> ném InsufficientPermissionException (403)")
    void testGhiNhanLuotXem_QuanTriVien_Nem403() {
        UUID tinId = UUID.randomUUID();
        when(permissionService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                eq("qtv-cookie"), eq(ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN), any(), any(), any(), any(), any(), any()))
                .thenThrow(new InsufficientPermissionException("Vai trò quan_tri_vien không được phép thực hiện thao tác GHI_NHAN_LUOT_XEM_TIN."));

        TuongTacApplicationService service = createService(now);

        assertThrows(InsufficientPermissionException.class, () ->
                service.ghiNhanLuotXem("qtv-cookie", tinId)
        );

        assertTrue(lichSuXemRepository.findByTaiKhoanId(userId).isEmpty(), "QTV không được ghi lịch sử xem tin");
    }

    @Test
    @DisplayName("Quyền Người dùng: Người dùng hợp lệ xem tin công khai -> ghi nhận thành công vào CSDL (200)")
    void testGhiNhanLuotXem_NguoiDung_ThanhCong() {
        UUID tinId = UUID.randomUUID();
        stubUserTx("user-cookie");
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);

        TuongTacApplicationService service = createService(now);
        boolean ketQua = service.ghiNhanLuotXem("user-cookie", tinId);

        assertTrue(ketQua);
        List<LichSuXem> danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSach.size());
        assertEquals(tinId, danhSach.getFirst().tinId());
        assertEquals(userId, danhSach.getFirst().taiKhoanId());
        assertEquals(now, danhSach.getFirst().thoiDiemXem());
    }

    @Test
    @DisplayName("BR-01: Tin không công khai hoặc không tồn tại -> ném ListingNotFoundException (404)")
    void testGhiNhanLuotXem_TinKhongCongKhai_Nem404() {
        UUID tinId = UUID.randomUUID();
        stubUserTx("user-cookie");
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(false);

        TuongTacApplicationService service = createService(now);

        assertThrows(ListingNotFoundException.class, () ->
                service.ghiNhanLuotXem("user-cookie", tinId)
        );

        assertTrue(lichSuXemRepository.findByTaiKhoanId(userId).isEmpty());
    }

    @Test
    @DisplayName("TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong 1 ngày theo giờ VN -> chỉ ghi 1 dòng")
    void testTS209_CungTaiKhoanXemCungTinNhieuLanTrongNgay_ChiGhiMotDong() {
        UUID tinId = UUID.randomUUID();
        stubUserTx("user-cookie");
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any())).thenReturn(true);

        // 3 thời điểm trong cùng ngày 2026-11-24 theo giờ Việt Nam (UTC+7):
        // 09:00 VN = 02:00 UTC
        Instant sang = Instant.parse("2026-11-24T02:00:00Z");
        createService(sang).ghiNhanLuotXem("user-cookie", tinId);

        // 15:00 VN = 08:00 UTC
        Instant chieu = Instant.parse("2026-11-24T08:00:00Z");
        createService(chieu).ghiNhanLuotXem("user-cookie", tinId);

        // 22:00 VN = 15:00 UTC
        Instant toi = Instant.parse("2026-11-24T15:00:00Z");
        createService(toi).ghiNhanLuotXem("user-cookie", tinId);

        List<LichSuXem> danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSach.size(), "Cùng tài khoản xem cùng tin nhiều lần trong ngày VN chỉ được ghi 1 dòng");
        assertEquals(LocalDate.of(2026, 11, 24), danhSach.getFirst().ngayXem());
        assertEquals(1L, lichSuXemRepository.findTaiKhoanCanTinhDiem().get(userId),
                "Lượt xem trùng cùng ngày không được làm tăng phiên bản hàng đợi");

        lichSuXemRepository.xacNhanDaTinhDiem(java.util.Map.of(userId, 1L));
        assertTrue(lichSuXemRepository.findTaiKhoanCanTinhDiem().isEmpty());

        createService(toi.plusSeconds(60)).ghiNhanLuotXem("user-cookie", tinId);
        assertTrue(lichSuXemRepository.findTaiKhoanCanTinhDiem().isEmpty(),
                "Lượt xem trùng sau khi job đã xử lý không được tạo lại dấu trong hàng đợi");
    }

    @Test
    @DisplayName("TS2-09: Hai lượt xem qua nửa đêm theo giờ VN (23:59:50 vs 00:00:10) -> ghi nhận 2 dòng")
    void testTS209_HaiLuotQuaNuaDemTheoGioVN_GhiHaiDong() {
        UUID tinId = UUID.randomUUID();
        stubUserTx("user-cookie");
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any())).thenReturn(true);

        // Lượt 1: 23:59:50 ngày 24/11/2026 giờ VN = 16:59:50 UTC ngày 24/11/2026
        Instant truocNuaDem = Instant.parse("2026-11-24T16:59:50Z");
        createService(truocNuaDem).ghiNhanLuotXem("user-cookie", tinId);

        // Lượt 2: 00:00:10 ngày 25/11/2026 giờ VN = 17:00:10 UTC ngày 24/11/2026
        Instant sauNuaDem = Instant.parse("2026-11-24T17:00:10Z");
        createService(sauNuaDem).ghiNhanLuotXem("user-cookie", tinId);

        List<LichSuXem> danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(2, danhSach.size(), "Hai lượt xem qua nửa đêm theo giờ VN phải ghi nhận 2 dòng riêng biệt");
        assertEquals(LocalDate.of(2026, 11, 24), danhSach.get(0).ngayXem());
        assertEquals(LocalDate.of(2026, 11, 25), danhSach.get(1).ngayXem());
    }

    @Test
    @DisplayName("TS2-09: Hai hoặc nhiều request đồng thời cùng tài khoản, cùng tin -> chỉ ghi 1 dòng")
    void testTS209_NhieuRequestDongThoi_ChiGhiMotDong() throws Exception {
        UUID tinId = UUID.randomUUID();
        stubUserTx("user-cookie");
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any())).thenReturn(true);

        TuongTacApplicationService service = createService(now);

        int soLuongThreads = 20;
        ExecutorService executor = Executors.newFixedThreadPool(soLuongThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(soLuongThreads);
        AtomicInteger thanhCongCount = new AtomicInteger(0);

        for (int i = 0; i < soLuongThreads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    boolean ketQua = service.ghiNhanLuotXem("user-cookie", tinId);
                    if (ketQua) {
                        thanhCongCount.incrementAndGet();
                    }
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        // Kích hoạt đồng loạt các thread
        startLatch.countDown();
        boolean finished = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(finished, "Toàn bộ luồng đồng thời phải kết thúc trong 5 giây");
        assertEquals(soLuongThreads, thanhCongCount.get(), "Mọi request đều thành công không ném lỗi");

        List<LichSuXem> danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSach.size(), "Dù có 20 request đồng thời trong ngày, CSDL chỉ lưu đúng 1 dòng lịch sử");
    }

    @Test
    @DisplayName("Review Điểm 3: In-memory khóa cả chủ tin khi ghi lượt xem và trả 404 khi chủ tin bị khóa đồng thời")
    void testInMemoryKhoaCaChuTinKhiGhiLuotXemVaChanNeuChuTinBiKhoaDongThoi() throws Exception {
        var taiKhoanRepo = new com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository();
        var phienRepo = new com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository();
        var sessionLifecycle = new com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter(
                "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM", phienRepo);
        var realPermissionService = new CurrentPermissionAndCsrfService(
                taiKhoanRepo, phienRepo, sessionLifecycle, List.of("https://localhost"));

        var anhRepo = new com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository();
        var tinDangRepo = new com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository(anhRepo);
        var goiRepo = new com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository();
        var realAdapter = new com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter(
                tinDangRepo, taiKhoanRepo, goiRepo);
        var realLichSuRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository(realAdapter);

        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        taiKhoanRepo.save(com.realestates.backend.auth.domain.TaiKhoan.taoNguoiDungDaXacMinh(
                ownerId, UUID.randomUUID(), "owner@example.test", "Chủ tin", "0901234567", now));
        taiKhoanRepo.save(com.realestates.backend.auth.domain.TaiKhoan.taoNguoiDungDaXacMinh(
                viewerId, UUID.randomUUID(), "viewer@example.test", "Người xem", "0901234568", now));

        String viewerCookie = sessionLifecycle.generateRawSessionCookie();
        phienRepo.save(com.realestates.backend.auth.domain.PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(), viewerId, sessionLifecycle.hashSessionCookie(viewerCookie),
                0L, now, UUID.randomUUID(),
                "a".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "r".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                now.plusSeconds(3600), "v1"));

        UUID anhId = UUID.randomUUID();
        anhRepo.luuAnhTam(anhId, ownerId, "tmp/a.jpg", "pub/a.jpg",
                com.realestates.backend.listing.domain.DinhDangAnh.JPEG, 1024L);
        var noiDung = new com.realestates.backend.listing.domain.NoiDungTinDauVao(
                "Tin thật", "Mô tả tin thật",
                com.realestates.backend.listing.domain.LoaiGiaoDich.BAN,
                com.realestates.backend.listing.domain.LoaiBds.CAN_HO,
                new java.math.BigDecimal("2000000000"),
                com.realestates.backend.listing.domain.DonViGiaTin.VND_TONG,
                new java.math.BigDecimal("50"), "123 Lê Lợi", "quan_1", "10.77", "106.70");
        var taoTin = tinDangRepo.taoTinMoiTrongTransaction(
                new com.realestates.backend.listing.domain.TinDangRepository.DuLieuTaoTin(
                        ownerId, noiDung, List.of(anhId), "dat",
                        java.time.LocalDate.of(2026, 11, 24), now, "INTENT_VIEW_LOCK", "hash", "{}"));
        tinDangRepo.datTrangThaiTinChoTest(taoTin.tinId(), "da_duyet", taoTin.phienBanHienTaiId());

        // findChuTinId phải phân giải đúng chủ tin để transaction khóa cả chủ tin
        assertEquals(java.util.Optional.of(ownerId), realLichSuRepo.findChuTinId(taoTin.tinId()));

        CountDownLatch enteredBeforeSave = new CountDownLatch(1);
        CountDownLatch releaseBeforeSave = new CountDownLatch(1);
        var pauseOnFirstSave = new java.util.concurrent.atomic.AtomicBoolean(true);
        InMemoryLichSuXemRepository pausedLichSuRepo = new InMemoryLichSuXemRepository(realAdapter) {
            @Override
            public void save(LichSuXem lichSu) {
                if (pauseOnFirstSave.compareAndSet(true, false)) {
                    // Điểm dừng nằm sau khi kiểm BR-01 và trạng thái chủ tin đã qua, ngay trước khi lưu lịch sử
                    enteredBeforeSave.countDown();
                    try {
                        assertTrue(releaseBeforeSave.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                }
                super.save(lichSu);
            }
        };

        TuongTacApplicationService realService = new TuongTacApplicationService(
                realPermissionService, pausedLichSuRepo, realAdapter, Clock.fixed(now, ZoneOffset.UTC));

        // Luồng 1: ghi lượt xem và tạm dừng ngay trước save() (sau khi BR-01 đã qua và vẫn đang giữ khóa chủ tin)
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Thread lockThread = null;
        try {
            var viewFuture = executor.submit(() -> realService.ghiNhanLuotXem(viewerCookie, taoTin.tinId()));
            assertTrue(enteredBeforeSave.await(5, TimeUnit.SECONDS),
                    "Luồng ghi lượt xem phải qua BR-01 và dừng ngay trước save()");

            // Luồng 2: khóa chủ tin đồng thời -> xác nhận luồng 2 thực sự đang chờ khóa trước khi cho luồng 1 ghi tiếp
            CountDownLatch lockStarted = new CountDownLatch(1);
            CountDownLatch lockCompleted = new CountDownLatch(1);
            lockThread = new Thread(() -> {
                lockStarted.countDown();
                realPermissionService.khoaTaiKhoanNguyenTu(ownerId, now.plusSeconds(1));
                lockCompleted.countDown();
            }, "lock-owner-thread");
            lockThread.start();
            assertTrue(lockStarted.await(5, TimeUnit.SECONDS));

            long deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadlineNs) {
                Thread.State state = lockThread.getState();
                if (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING || state == Thread.State.BLOCKED) {
                    break;
                }
                Thread.yield();
            }
            Thread.State blockedState = lockThread.getState();
            assertTrue(blockedState == Thread.State.WAITING
                    || blockedState == Thread.State.TIMED_WAITING
                    || blockedState == Thread.State.BLOCKED,
                    "Luồng khóa chủ tin phải thực sự đang chờ khóa, trạng thái hiện tại: " + blockedState);
            assertEquals(1, lockCompleted.getCount(), "Luồng khóa chủ tin không được hoàn tất trước khi luồng ghi nhả khóa");

            // Cho phép luồng 1 hoàn tất save() và nhả khóa, sau đó luồng 2 mới khóa được chủ tin
            releaseBeforeSave.countDown();
            assertTrue(viewFuture.get(5, TimeUnit.SECONDS));
            lockThread.join(5000);
            assertEquals(0, lockCompleted.getCount());
            assertEquals(1, pausedLichSuRepo.findByTaiKhoanId(viewerId).size());

            // Sau khi chủ tin đã bị khóa, request ghi lượt xem mới phải bị từ chối 404
            assertThrows(ListingNotFoundException.class, () -> realService.ghiNhanLuotXem(viewerCookie, taoTin.tinId()));
            assertEquals(1, pausedLichSuRepo.findByTaiKhoanId(viewerId).size());
        } finally {
            releaseBeforeSave.countDown();
            if (lockThread != null) {
                lockThread.interrupt();
            }
            executor.shutdownNow();
        }
    }
}
