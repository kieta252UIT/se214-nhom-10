package com.realestates.backend.recommendation.application;

import static org.junit.jupiter.api.Assertions.*;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.dto.GoiYResponse;
import com.realestates.backend.recommendation.infrastructure.InMemoryDiemGoiYRepository;
import com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository;
import com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class JobTinhDiemGoiYNenServiceTest {

    private InMemoryJobLeaseRepository leaseRepository;
    private InMemoryLichSuXemRepository lichSuXemRepository;
    private InMemoryDiemGoiYRepository diemGoiYRepository;
    private InMemoryKiemTraTinChoGoiYAdapter kiemTraTinAdapter;
    private ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private Clock fixedClock;

    private final Instant now = Instant.parse("2026-11-24T10:00:00Z");

    @BeforeEach
    void setUp() {
        leaseRepository = new InMemoryJobLeaseRepository();
        lichSuXemRepository = new InMemoryLichSuXemRepository();
        diemGoiYRepository = new InMemoryDiemGoiYRepository();
        kiemTraTinAdapter = new InMemoryKiemTraTinChoGoiYAdapter();
        kiemTraTinAdapter.clear();
        thuatToanTinhDiem = new ThuatToanTinhDiemGoiY();
        fixedClock = Clock.fixed(now, ZoneOffset.UTC);
    }

    // =========================================================================
    // 1. NHÓM TEST: JOB MỖI PHÚT & CẬP NHẬT PHẦN THAY ĐỔI ("CHỈ TÍNH NGƯỜI CÓ THAY ĐỔI")
    // =========================================================================

    @Test
    @DisplayName("Task S2-10: Job mỗi phút - Chỉ tính người có thay đổi tương tác trong 1 phút, bỏ qua người không thay đổi")
    void testJobMoiPhut_ChiTinhNguoiCoThayDoi_BoQuaNguoiKhongThayDoi() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-1-min"
        );

        UUID userCoThayDoi = UUID.randomUUID();
        UUID userKhongThayDoi = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Phú Nhuận", "Mô tả", "ban", "can_ho",
                new BigDecimal("3000000000"), "vnd_tong", new BigDecimal("3000000000"),
                BigDecimal.ZERO, new BigDecimal("65"), "Địa chỉ", "Phu Nhuan",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // 1. userKhongThayDoi xem tin cách đây 5 phút (ngoài cửa sổ 1 phút) và đã được tính trước đó
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userKhongThayDoi, tinId, now.minus(5, ChronoUnit.MINUTES)));
        lichSuXemRepository.xacNhanDaTinhDiem(lichSuXemRepository.findTaiKhoanCanTinhDiem());

        // 2. userCoThayDoi xem tin cách đây 30 giây (nằm trong cửa sổ 1 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userCoThayDoi, tinId, now.minus(30, ChronoUnit.SECONDS)));

        // 3. userKhongThayDoi đã có sẵn điểm nền từ trước đó
        diemGoiYRepository.saveAll(List.of(new DiemGoiY(userKhongThayDoi, tinId, new BigDecimal("75.00"), now.minus(5, ChronoUnit.MINUTES))));

        // Chạy job mỗi phút
        var ketQua = jobService.chayJobMoiPhut();

        assertTrue(ketQua.thanhCong());
        // "Chỉ tính người có thay đổi": chỉ có 1 user được tính
        assertEquals(1, ketQua.soUserDaTinh(), "Chỉ có user có thay đổi trong 1 phút được tính");
        assertEquals(1, ketQua.soDiemDaLuu());

        // Kiểm tra kết quả: userCoThayDoi có điểm nền mới
        List<DiemGoiY> diemUserMoi = diemGoiYRepository.findByTaiKhoanId(userCoThayDoi);
        assertEquals(1, diemUserMoi.size());

        // Điểm cũ của userKhongThayDoi vẫn nguyên giá trị 75.00, không bị tính lại hay ghi đè
        var diemUserCuOpt = diemGoiYRepository.findByTaiKhoanIdAndTinId(userKhongThayDoi, tinId);
        assertTrue(diemUserCuOpt.isPresent());
        assertEquals(new BigDecimal("75.00"), diemUserCuOpt.get().diem());
        assertEquals(now.minus(5, ChronoUnit.MINUTES), diemUserCuOpt.get().capNhatLuc());
    }

    @Test
    @DisplayName("Task S2-10: Cập nhật phần thay đổi liên tục theo Watermark qua nhiều nhịp chạy")
    void testJobCapNhatPhanThayDoi_TheoWatermarkLienTiep() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-delta"
        );

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID tin1 = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tin1, UUID.randomUUID(), "Nhà Quận 3", "Mô tả", "ban", "nha_pho",
                new BigDecimal("4000000000"), "vnd_tong", new BigDecimal("4000000000"),
                BigDecimal.ZERO, new BigDecimal("70"), "Địa chỉ", "Quan 3",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // Nhịp 1 (tại now): userA có tương tác cách đây 20s
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tin1, now.minus(20, ChronoUnit.SECONDS)));

        var ketQuaNhip1 = jobService.chayJobCapNhatPhanThayDoi();
        assertTrue(ketQuaNhip1.thanhCong());
        assertEquals(1, ketQuaNhip1.soUserDaTinh(), "Nhịp 1: userA được tính");
        assertEquals(now, jobService.getThoiDiemChayLanTruoc(), "Watermark được cập nhật thành công");

        // Nhịp 2 (tại now + 1 phút): userA KHÔNG có tương tác mới, userB phát sinh tương tác
        Instant nowCong1Phut = now.plus(1, ChronoUnit.MINUTES);
        Clock clockNhip2 = Clock.fixed(nowCong1Phut, ZoneOffset.UTC);
        JobTinhDiemGoiYNenService jobServiceNhip2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, clockNhip2, "worker-delta"
        );
        // Kế thừa watermark của lần chạy trước
        jobServiceNhip2.setThoiDiemChayLanTruoc(now);

        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userB, tin1, now.plus(30, ChronoUnit.SECONDS)));

        var ketQuaNhip2 = jobServiceNhip2.chayJobCapNhatPhanThayDoi();
        assertTrue(ketQuaNhip2.thanhCong());
        assertEquals(1, ketQuaNhip2.soUserDaTinh(), "Nhịp 2: Chỉ userB được tính vì userA không có thay đổi mới");

        // Nhịp 3 (tại now + 2 phút): Không có user nào tương tác mới
        Instant nowCong2Phut = now.plus(2, ChronoUnit.MINUTES);
        JobTinhDiemGoiYNenService jobServiceNhip3 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(nowCong2Phut, ZoneOffset.UTC), "worker-delta"
        );
        jobServiceNhip3.setThoiDiemChayLanTruoc(nowCong1Phut);

        var ketQuaNhip3 = jobServiceNhip3.chayJobCapNhatPhanThayDoi();
        assertTrue(ketQuaNhip3.thanhCong());
        assertEquals(0, ketQuaNhip3.soUserDaTinh(), "Nhịp 3: Không ai thay đổi nên không tính toán người nào");
    }

    // =========================================================================
    // 2. NHÓM TEST: DISTRIBUTED LEASE & KIỂM HAI TIẾN TRÌNH (SDD-23)
    // =========================================================================

    @Test
    void matLeaseKhiChotKhongRetryHayBatFallbackKeCaKhiHangDoiRong() {
        var lease = new InMemoryJobLeaseRepository() {
            @Override
            public boolean renewLeaseWithToken(String job, String token, Duration ttl, Instant time) {
                return false;
            }
        };
        var service = new JobTinhDiemGoiYNenService(lease, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-a", Duration.ofMinutes(2), 1, 0L);
        UUID id = UUID.randomUUID();
        var diemCu = new DiemGoiY(id, UUID.randomUUID(), BigDecimal.TEN, now.minusSeconds(60));
        for (boolean coDuLieu : List.of(false, true)) {
            if (coDuLieu) {
                diemGoiYRepository.save(diemCu);
                diemGoiYRepository.danhDauCanTinhLai(id, now.minusSeconds(1));
                lichSuXemRepository.save(LichSuXem.taoMoi(id, diemCu.tinId(), now.minusSeconds(1)));
            }
            var ketQua = service.chayJobTinhDiemNen();
            assertFalse(ketQua.thanhCong());
            assertEquals(0, ketQua.soLanRetry());
            assertFalse(ketQua.daKichHoatFallback());
            assertFalse(service.isDangKichHoatFallback());
            assertTrue(lease.findLastFailedAt(JobTinhDiemGoiYNenService.TEN_JOB).isEmpty());
            assertTrue(lease.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB).isEmpty());
        }
        assertEquals(List.of(diemCu), diemGoiYRepository.findByTaiKhoanId(id));
        assertEquals(1L, diemGoiYRepository.findTaiKhoanCanTinhLai().get(id));
        assertEquals(1L, lichSuXemRepository.findTaiKhoanCanTinhDiem().get(id));
    }

    @Test
    void ghiBaoMatLeaseThiBoQuaChotNhungLoiThatVanNemVaRetry() {
        String job = JobTinhDiemGoiYNenService.TEN_JOB;
        String token = leaseRepository.acquireLeaseToken(job, "worker-a", Duration.ofMinutes(2), now).orElseThrow();
        assertFalse(leaseRepository.executeWithRenewableLease(job, token, fixedClock,
                () -> false, () -> fail("Không được chốt khi ghi báo mất lease")));
        var loi = new IllegalStateException("Lỗi ghi lô");
        assertSame(loi, assertThrows(IllegalStateException.class, () -> leaseRepository.executeWithRenewableLease(
                job, token, fixedClock, () -> { throw loi; }, () -> true)));

        var diem = Mockito.spy(diemGoiYRepository);
        diem.danhDauCanTinhLai(UUID.randomUUID(), now.minusSeconds(1));
        Mockito.doThrow(loi).when(diem).saveAll(Mockito.anyList());
        var service = new JobTinhDiemGoiYNenService(leaseRepository, lichSuXemRepository, diem, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-a", Duration.ofMinutes(2), 2, 0L);
        var ketQua = service.chayJobTinhDiemNen();
        assertEquals(2, ketQua.soLanRetry());
        assertTrue(ketQua.daKichHoatFallback());
        assertEquals(Optional.of(now), leaseRepository.findLastFailedAt(job));
        Mockito.verify(diem, Mockito.times(2)).saveAll(Mockito.anyList());
    }

    @Test
    void ghiDiemVaXacNhanHaiHangDoiCungThuTuUuidPostgres() {
        UUID dau = new UUID(1, 0);
        UUID cuoi = new UUID(-1, 0);
        var nguoc = new LinkedHashMap<UUID, Long>();
        nguoc.put(cuoi, 2L);
        nguoc.put(dau, 1L);
        var diem = Mockito.spy(diemGoiYRepository);
        var xem = Mockito.spy(lichSuXemRepository);
        Mockito.doReturn(nguoc).when(diem).findTaiKhoanCanTinhLai();
        Mockito.doReturn(nguoc).when(xem).findTaiKhoanCanTinhDiem();
        var service = new JobTinhDiemGoiYNenService(leaseRepository, xem, diem, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-a");

        assertTrue(service.chayJobTinhDiemNen().thanhCong());
        var thuTu = Mockito.inOrder(diem, xem);
        thuTu.verify(diem).deleteByTaiKhoanId(dau);
        thuTu.verify(diem).deleteByTaiKhoanId(cuoi);
        var tang = List.of(dau, cuoi);
        thuTu.verify(diem).xacNhanDaTinhLai(Mockito.argThat(m -> List.copyOf(m.keySet()).equals(tang)));
        thuTu.verify(xem).xacNhanDaTinhDiem(Mockito.argThat(m -> List.copyOf(m.keySet()).equals(tang)));
    }

    @Test
    @DisplayName("SDD-23 & Ghi chú S2-10: Kiểm hai tiến trình cùng tick - Chỉ 1 tiến trình giành lease, tiến trình 2 bỏ qua")
    void testKiemHaiTienTrinh_CungTick_ChongDungDo() {
        JobTinhDiemGoiYNenService proc1 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "proc-01"
        );

        JobTinhDiemGoiYNenService proc2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "proc-02"
        );

        // Tiến trình 1 giành lease trước
        boolean p1GianhLease = leaseRepository.acquireOrRenewLease(
                JobTinhDiemGoiYNenService.TEN_JOB,
                proc1.getInstanceId(),
                Duration.ofMinutes(2),
                now
        );
        assertTrue(p1GianhLease);

        // Tiến trình 2 chạy đồng thời
        var ketQuaP2 = proc2.chayJobTinhDiemNen();
        assertFalse(ketQuaP2.thanhCong(), "Tiến trình 2 phải bị chặn vì lease thuộc tiến trình 1");
        assertTrue(ketQuaP2.thongDiep().contains("Lease đang được giữ bởi tiến trình khác"));

        // Tiến trình 1 giải phóng lease sau khi hoàn tất
        leaseRepository.releaseLease(JobTinhDiemGoiYNenService.TEN_JOB, proc1.getInstanceId(), now);

        // Sau đó tiến trình 2 chạy lại thành công
        var ketQuaP2Sau = proc2.chayJobTinhDiemNen();
        assertTrue(ketQuaP2Sau.thanhCong());
    }

    @Test
    @DisplayName("SDD-23 & Ghi chú S2-10: Kiểm hai tiến trình - Tiến trình 1 crash không nhả lease, tiến trình 2 tiếp quản sau khi lease hết hạn")
    void testKiemHaiTienTrinh_TienTrinh1CrashLeaseHetHan_TienTrinh2TiepQuan() {
        Duration leaseDuration = Duration.ofMinutes(2);

        JobTinhDiemGoiYNenService proc1 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "proc-crash-1", leaseDuration, 3, 0L
        );

        // Tiến trình 1 giành lease tại thời điểm now (hết hạn lúc now + 2 phút)
        boolean p1Lease = leaseRepository.acquireOrRenewLease(
                JobTinhDiemGoiYNenService.TEN_JOB,
                proc1.getInstanceId(),
                leaseDuration,
                now
        );
        assertTrue(p1Lease);
        // Tiến trình 1 giả lập crash: KHÔNG gọi releaseLease()!

        // Tiến trình 2 thử chạy tại thời điểm now + 1 phút (lease của proc1 vẫn còn hiệu lực)
        Instant nowCong1Phut = now.plus(1, ChronoUnit.MINUTES);
        JobTinhDiemGoiYNenService proc2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(nowCong1Phut, ZoneOffset.UTC), "proc-worker-2", leaseDuration, 3, 0L
        );
        var ketQua1Phut = proc2.chayJobTinhDiemNen();
        assertFalse(ketQua1Phut.thanhCong(), "Lease proc1 còn hiệu lực nên proc2 chưa được nhận việc");

        // Thời gian trôi qua đến now + 2 phút 1 giây (lease proc1 đã hết hạn)
        Instant nowCong2Phut1s = now.plus(121, ChronoUnit.SECONDS);
        JobTinhDiemGoiYNenService proc2SauHetHan = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(nowCong2Phut1s, ZoneOffset.UTC), "proc-worker-2", leaseDuration, 3, 0L
        );

        // Tiến trình 2 tiếp quản thành công
        var ketQuaTiepQuan = proc2SauHetHan.chayJobTinhDiemNen();
        assertTrue(ketQuaTiepQuan.thanhCong(), "Tiến trình 2 phải tiếp quản thành công sau khi lease của tiến trình 1 hết hạn");
    }

    @Test
    @DisplayName("SDD-23: Tính bất biến / Idempotency khi chạy lại job không tạo bản ghi trùng lặp")
    void testIdempotency_ChayLaiDungMotLanTacDong() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-idempotent"
        );

        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Bình Thạnh", "Mô tả", "ban", "can_ho",
                new BigDecimal("2500000000"), "vnd_tong", new BigDecimal("2500000000"),
                BigDecimal.ZERO, new BigDecimal("55"), "Địa chỉ", "Binh Thanh",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(10, ChronoUnit.SECONDS)));

        // Chạy lần 1
        var ketQua1 = jobService.chayJobMoiPhut();
        assertTrue(ketQua1.thanhCong());
        assertEquals(1, ketQua1.soUserDaTinh());
        assertEquals(1, ketQua1.soDiemDaLuu());

        // Chạy lại lần 2 với cùng cửa sổ
        var ketQua2 = jobService.chayJobMoiPhut();
        assertTrue(ketQua2.thanhCong());

        // Số bản ghi điểm nền của user vẫn duy nhất 1 bản ghi (idempotent overwrite)
        List<DiemGoiY> danhSachDiem = diemGoiYRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSachDiem.size());
    }

    // =========================================================================
    // 3. NHÓM TEST: RETRY KHI GẶP LỖI TẠM THỜI
    // =========================================================================

    @Test
    @DisplayName("Task S2-10: Retry - Lỗi tạm thời ở lần 1, thử lại và thành công ở lần 2")
    void testRetry_LoiTamThoiLan1_ThanhCongLan2() {
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(20, ChronoUnit.SECONDS)));

        // Mock port kiểm tra tin bị lỗi ở lần gọi đầu tiên, lần thứ hai thành công
        AtomicInteger callCount = new AtomicInteger(0);
        KiemTraTinChoGoiYPort mockPort = Mockito.mock(KiemTraTinChoGoiYPort.class);
        Mockito.when(mockPort.layDanhSachTinCongKhaiHopLe(Mockito.any(), Mockito.any()))
                .thenAnswer(inv -> {
                    if (callCount.incrementAndGet() == 1) {
                        throw new RuntimeException("Lỗi kết nối CSDL tạm thời (Network glitch)");
                    }
                    return kiemTraTinAdapter.layDanhSachTinCongKhaiHopLe(null, now);
                });

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, mockPort,
                thuatToanTinhDiem, fixedClock, "worker-retry",
                Duration.ofMinutes(2), 3, 0L
        );

        var ketQua = jobService.chayJobMoiPhut();

        assertTrue(ketQua.thanhCong(), "Job phải thành công sau khi retry");
        assertEquals(1, ketQua.soLanRetry(), "Số lần retry phải là 1");
        assertFalse(ketQua.daKichHoatFallback(), "Fallback không được kích hoạt khi retry thành công");
        assertFalse(jobService.isDangKichHoatFallback());
        assertEquals(2, callCount.get());
    }

    @Test
    @DisplayName("Task S2-10: Retry thất bại cả 3 lần -> Chuyển sang trạng thái Fallback")
    void testRetry_HetSoLanThu_KichHoatFallback() {
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(20, ChronoUnit.SECONDS)));

        // Mock port luôn ném ngoại lệ cả 3 lần
        KiemTraTinChoGoiYPort mockPort = Mockito.mock(KiemTraTinChoGoiYPort.class);
        Mockito.when(mockPort.layDanhSachTinCongKhaiHopLe(Mockito.any(), Mockito.any()))
                .thenThrow(new RuntimeException("CSDL hoàn toàn bị gián đoạn"));

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, mockPort,
                thuatToanTinhDiem, fixedClock, "worker-fail",
                Duration.ofMinutes(2), 3, 0L
        );

        var ketQua = jobService.chayJobMoiPhut();

        assertFalse(ketQua.thanhCong(), "Job phải báo thất bại khi hết lần thử");
        assertEquals(3, ketQua.soLanRetry());
        assertTrue(ketQua.daKichHoatFallback(), "Cờ Fallback phải được kích hoạt");
        assertTrue(jobService.isDangKichHoatFallback());
        assertNotNull(jobService.getThoiDiemLoiGanNhat());
        assertTrue(jobService.getThongDiepLoiGanNhat().contains("CSDL hoàn toàn bị gián đoạn"));

        // Lease phải được giải phóng để không chiếm dụng
        var lease = leaseRepository.findByName(JobTinhDiemGoiYNenService.TEN_JOB);
        assertTrue(lease.isEmpty() || !lease.get().conHieuLuc(now.plusSeconds(1)));
    }

    // =========================================================================
    // 4. NHÓM TEST: FALLBACK HỢP LỆ VỚI GOIY APPLICATION SERVICE (AC-03.2 & AC-03.3)
    // =========================================================================

    @Test
    @DisplayName("AC-03.3 & Task S2-10: Khi Job nền lỗi và kích hoạt Fallback -> GoiYApplicationService tự động áp dụng 'Gần trước, mới sau'")
    void testFallback_GoiYApplicationServiceDungGanTruocMoiSauKhiJobLoi() {
        UUID userId = UUID.randomUUID();
        PrincipalPhienHienTai principal = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                userId,
                "cookie_hash",
                "user@example.com",
                "User Name",
                "0900000000",
                VaiTroTaiKhoan.NGUOI_DUNG,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );
        CurrentPermissionAndCsrfService mockPermissionService = Mockito.mock(CurrentPermissionAndCsrfService.class);
        Mockito.when(mockPermissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();

        // Tin 1: Gần (Quận 1, cách 0 km)
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(5, ChronoUnit.DAYS),
                null, "da_duyet", "hoat_dong", false
        ));

        // Tin 2: Xa hơn (Quận 7, cách ~6 km), nhưng có điểm nền cũ cao
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Căn hộ Q7", "Mô tả", "ban", "can_ho",
                new BigDecimal("2200000000"), "vnd_tong", new BigDecimal("2200000000"),
                BigDecimal.ZERO, new BigDecimal("55"), "Địa chỉ", "Quan 7",
                new ViTriToaDo(new BigDecimal("10.7300"), new BigDecimal("106.7200")), now.minus(2, ChronoUnit.DAYS),
                null, "da_duyet", "hoat_dong", false
        ));

        // Giả sử trước đó user có điểm nền (tin xa có điểm 99đ, tin gần chỉ có điểm 10đ)
        diemGoiYRepository.saveAll(List.of(
                new DiemGoiY(userId, tinGan, new BigDecimal("10.00"), now.minus(1, ChronoUnit.DAYS)),
                new DiemGoiY(userId, tinXa, new BigDecimal("99.00"), now.minus(1, ChronoUnit.DAYS))
        ));

        // Tạo Job nền và kích hoạt trạng thái lỗi / Fallback
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-test"
        );

        // Nối GoiYApplicationService với TrangThaiJobGoiYPort của Job nền
        GoiYApplicationService goiYService = new GoiYApplicationService(
                mockPermissionService,
                kiemTraTinAdapter,
                diemGoiYRepository,
                jobService, // TrangThaiJobGoiYPort
                thuatToanTinhDiem,
                fixedClock,
                new Random(42)
        );

        // Khi job bình thường (chưa lỗi): tinXa có điểm 99đ sẽ xếp trước
        GoiYResponse resBinhThuong = goiYService.layGoiY("valid-cookie", null);
        assertEquals(tinXa, resBinhThuong.goiYTuNhien().getFirst().tinId(),
                "Khi chưa kích hoạt fallback, xếp hạng theo điểm nền (tin xa điểm cao hơn)");

        // KHI JOB GẶP LỖI: Mock gây lỗi khiến job thất bại cả 3 lần retry
        KiemTraTinChoGoiYPort mockPortLoi = Mockito.mock(KiemTraTinChoGoiYPort.class);
        Mockito.when(mockPortLoi.layDanhSachTinCongKhaiHopLe(Mockito.any(), Mockito.any()))
                .thenThrow(new RuntimeException("Job nền bị lỗi"));

        JobTinhDiemGoiYNenService jobServiceLoi = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, mockPortLoi,
                thuatToanTinhDiem, fixedClock, "worker-err", Duration.ofMinutes(2), 3, 0L
        );
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinGan, now.minus(10, ChronoUnit.SECONDS)));
        jobServiceLoi.chayJobMoiPhut();
        assertTrue(jobServiceLoi.isDangKichHoatFallback(), "Job phải ở trạng thái Fallback");

        // Gọi lại GoiYApplicationService với jobServiceLoi
        GoiYApplicationService goiYServiceFallback = new GoiYApplicationService(
                mockPermissionService,
                kiemTraTinAdapter,
                diemGoiYRepository,
                jobServiceLoi,
                thuatToanTinhDiem,
                fixedClock,
                new Random(42)
        );

        GoiYResponse resFallback = goiYServiceFallback.layGoiY("valid-cookie", null);
        assertNotNull(resFallback);
        // AC-03.3: Job lỗi dùng fallback hợp lệ -> "Gần trước, mới sau"
        // Tin gần xếp trước tin xa dù điểm nền cũ của tin xa cao hơn
        assertEquals(tinGan, resFallback.goiYTuNhien().getFirst().tinId(),
                "Khi Fallback kích hoạt, phải sắp xếp theo 'Gần trước, mới sau' (tin gần xếp đầu)");
    }

    @Test
    @DisplayName("Task S2-10: Tự động phục hồi xóa Fallback khi Job chạy lại thành công")
    void testFallback_TuDongPhucHoiKhiJobChayLaiThanhCong() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-recovery"
        );

        // Kích hoạt thủ công hoặc giả lập lỗi
        KiemTraTinChoGoiYPort mockPortLoi = Mockito.mock(KiemTraTinChoGoiYPort.class);
        Mockito.when(mockPortLoi.layDanhSachTinCongKhaiHopLe(Mockito.any(), Mockito.any()))
                .thenThrow(new RuntimeException("Lỗi"));

        UUID user = UUID.randomUUID();
        UUID tin = UUID.randomUUID();
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user, tin, now.minus(10, ChronoUnit.SECONDS)));

        JobTinhDiemGoiYNenService jobLoi = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, mockPortLoi,
                thuatToanTinhDiem, fixedClock, "worker-recovery", Duration.ofMinutes(2), 1, 0L
        );
        jobLoi.chayJobMoiPhut();
        assertTrue(jobLoi.isDangKichHoatFallback());

        // Chu kỳ tiếp theo dùng port bình thường
        JobTinhDiemGoiYNenService jobPhucHoi = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-recovery", Duration.ofMinutes(2), 1, 0L
        );
        var ketQuaPhucHoi = jobPhucHoi.chayJobMoiPhut();

        assertTrue(ketQuaPhucHoi.thanhCong());
        assertFalse(jobPhucHoi.isDangKichHoatFallback(), "Fallback phải được tự động tắt khi job thành công");
    }

    // =========================================================================
    // 5. TEST KẾ THỪA TỪ SPRINT TRƯỚC (BẢO TOÀN TÍNH TƯƠNG THÍCH)
    // =========================================================================

    @Test
    @DisplayName("AC-03.2 & Q28: Cửa sổ 5 phút - Quét và cập nhật điểm nền cho người dùng có tương tác mới")
    void testCapNhatDiemTrongCuaSo5Phut() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-node-1"
        );

        UUID user1Id = UUID.randomUUID();
        UUID user2Id = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // User 2 có tương tác cũ cách đây 10 phút (ngoài cửa sổ 5 phút, không nằm trong hàng đợi chờ tính)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user2Id, tinId, now.minus(10, ChronoUnit.MINUTES)));
        lichSuXemRepository.xacNhanDaTinhDiem(lichSuXemRepository.findTaiKhoanCanTinhDiem());

        // User 1 có tương tác xem tin cách đây 2 phút (nằm trong cửa sổ 5 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user1Id, tinId, now.minus(2, ChronoUnit.MINUTES)));

        // Chạy job với cửa sổ 5 phút
        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));

        assertTrue(ketQua.thanhCong());
        assertEquals(1, ketQua.soUserDaTinh());
        assertEquals(1, ketQua.soDiemDaLuu());

        List<DiemGoiY> diemUser1 = diemGoiYRepository.findByTaiKhoanId(user1Id);
        assertEquals(1, diemUser1.size());
        assertEquals(tinId, diemUser1.getFirst().tinId());

        List<DiemGoiY> diemUser2 = diemGoiYRepository.findByTaiKhoanId(user2Id);
        assertTrue(diemUser2.isEmpty());
    }

    @Test
    @DisplayName("Duy trì cập nhật 5 phút kết hợp cửa sổ 30 ngày: Chỉ user có tương tác trong 5 phút được tính, và chỉ tương tác trong 30 ngày được xét")
    void testDuyTriCapNhat5Phut_VaTinhDiemTrongCuaSo30Ngay() {
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-node-2"
        );

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();

        UUID tinCanHoQ1 = UUID.randomUUID();
        UUID tinBietThuCuChi = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHoQ1, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinBietThuCuChi, UUID.randomUUID(), "Biệt thự Củ Chi", "Mô tả", "ban", "biet_thu",
                new BigDecimal("5000000000"), "vnd_tong", new BigDecimal("5000000000"),
                BigDecimal.ZERO, new BigDecimal("200"), "Địa chỉ", "Cu Chi",
                new ViTriToaDo(new BigDecimal("11.0000"), new BigDecimal("106.5000")), now, null, "da_duyet", "hoat_dong", false
        ));

        // User B:
        // Chỉ có tương tác cách đây 20 phút (ngoài cửa sổ 5 phút, không nằm trong hàng đợi chờ tính)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userB, tinCanHoQ1, now.minus(20, ChronoUnit.MINUTES)));
        lichSuXemRepository.xacNhanDaTinhDiem(lichSuXemRepository.findTaiKhoanCanTinhDiem());

        // User A:
        // 1. Tương tác mới: Xem Căn hộ Q1 cách đây 3 phút (trong cửa sổ 5 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinCanHoQ1, now.minus(3, ChronoUnit.MINUTES)));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinBietThuCuChi, now.minus(45, ChronoUnit.DAYS)));

        // Kích hoạt chu kỳ chạy job không tham số (mặc định 5 phút & 30 ngày)
        var ketQua = jobService.chayJobTinhDiemNen();

        assertTrue(ketQua.thanhCong());
        assertEquals(1, ketQua.soUserDaTinh());
        assertEquals(2, ketQua.soDiemDaLuu());

        var diemTinCanHoQ1 = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHoQ1);
        var diemTinBietThuCuChi = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinBietThuCuChi);

        assertTrue(diemTinCanHoQ1.isPresent());
        assertTrue(diemTinBietThuCuChi.isPresent());
        assertTrue(diemTinCanHoQ1.get().diem().compareTo(diemTinBietThuCuChi.get().diem()) > 0);

        List<DiemGoiY> diemUserB = diemGoiYRepository.findByTaiKhoanId(userB);
        assertTrue(diemUserB.isEmpty());
    }

    @Test
    @DisplayName("Task S2-10: Kiểm tra scheduledRun, resetTrangThaiFallback và các constructor phụ")
    void testPhuongThucBoSungVaConstructor() {
        // Test constructor 4 tham số
        JobTinhDiemGoiYNenService service4Args = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter
        );
        assertNotNull(service4Args.getInstanceId());

        // Test constructor với retry config
        JobTinhDiemGoiYNenService serviceConfig = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter, 5, 10L
        );
        assertNotNull(serviceConfig.getInstanceId());

        // Test scheduledRun()
        service4Args.scheduledRun();

        // Test resetTrangThaiFallback()
        service4Args.resetTrangThaiFallback();
        assertFalse(service4Args.isDangKichHoatFallback());
        assertNull(service4Args.getThoiDiemLoiGanNhat());
        assertNull(service4Args.getThongDiepLoiGanNhat());

        // Test constructor 4 tham số của KetQuaChayJob
        var ketQua4 = new JobTinhDiemGoiYNenService.KetQuaChayJob(true, 1, 1, "Thành công");
        assertTrue(ketQua4.thanhCong());
        assertEquals(0, ketQua4.soLanRetry());
        assertFalse(ketQua4.daKichHoatFallback());
    }

    @Test
    @DisplayName("Review 1: Tính điểm nhóm từ đủ > 100 lượt xem trong 30 ngày kể cả khi tin đã xem nằm ngoài tập ứng viên")
    void testTinhDiemNhomTuDu101LuotXemVaTinNgoaiTapUngVien() {
        UUID userId = UUID.randomUUID();
        UUID tinUngVienCanHo = UUID.randomUUID();
        UUID tinUngVienDatNen = UUID.randomUUID();
        UUID tinCuNgoaiTap = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinUngVienCanHo, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinUngVienDatNen, UUID.randomUUID(), "Đất nền Thủ Đức", "Mô tả", "ban", "dat_nen",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Thu Duc",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        ThongTinTinGoiY tinNgoaiTap = new ThongTinTinGoiY(
                tinCuNgoaiTap, UUID.randomUUID(), "Căn hộ cũ ngoài tập 200", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(60, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
        );

        java.util.Map<UUID, ThongTinTinGoiY> tinNgoaiTapMap = new java.util.LinkedHashMap<>();
        java.util.List<UUID> datNenIds = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) {
            UUID id = UUID.randomUUID();
            datNenIds.add(id);
            tinNgoaiTapMap.put(id, new ThongTinTinGoiY(
                    id, UUID.randomUUID(), "Đất nền ngoài tập " + i, "Mô tả", "ban", "dat_nen",
                    new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"),
                    BigDecimal.ZERO, new BigDecimal("100"), "Địa chỉ", "Thu Duc",
                    ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(60, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
            ));
        }
        java.util.List<UUID> canHoNgoaiTapIds = new java.util.ArrayList<>();
        for (int i = 0; i < 105; i++) {
            UUID id = i == 0 ? tinCuNgoaiTap : UUID.randomUUID();
            canHoNgoaiTapIds.add(id);
            tinNgoaiTapMap.put(id, new ThongTinTinGoiY(
                    id, UUID.randomUUID(), "Căn hộ ngoài tập " + i, "Mô tả", "ban", "can_ho",
                    new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                    BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                    ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(60, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
            ));
        }

        var portCoTinNgoaiTap = new KiemTraTinChoGoiYPort() {
            @Override
            public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                return kiemTraTinAdapter.layDanhSachTinCongKhaiHopLe(tc, n);
            }
            @Override
            public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                return kiemTraTinAdapter.layDanhSachTinTaiTroHopLe(tc, n);
            }
            @Override
            public boolean kiemTraTinHopLeCongKhai(UUID tinId, Instant n) {
                return kiemTraTinAdapter.kiemTraTinHopLeCongKhai(tinId, n);
            }
            @Override
            public java.util.Map<UUID, ThongTinTinGoiY> layThongTinTinTheoIds(java.util.Collection<UUID> tinIds) {
                var map = new java.util.LinkedHashMap<UUID, ThongTinTinGoiY>();
                for (UUID id : tinIds) {
                    ThongTinTinGoiY info = tinNgoaiTapMap.get(id);
                    if (info != null) {
                        map.put(id, info);
                    }
                }
                return map;
            }
        };

        // 100 lượt xem mới hơn ở dat_nen/Thu Duc và 105 lượt xem cách đây 29 ngày ở can_ho/Quan 1 (ngoài tập ứng viên)
        for (int i = 0; i < 100; i++) {
            lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, datNenIds.get(i), now.minusSeconds(120 + i)));
        }
        for (int i = 0; i < 105; i++) {
            lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, canHoNgoaiTapIds.get(i), now.minus(29, ChronoUnit.DAYS).minusSeconds(i)));
        }

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, portCoTinNgoaiTap,
                thuatToanTinhDiem, fixedClock, "worker-full-history"
        );
        var res = jobService.chayJobTinhDiemNen();
        assertTrue(res.thanhCong());

        // 105 lượt xem can_ho/Quan 1 > 100 lượt xem dat_nen/Thu Duc -> điểm can_ho phải cao hơn dat_nen
        BigDecimal diemCanHo = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinUngVienCanHo).orElseThrow().diem();
        BigDecimal diemDatNen = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinUngVienDatNen).orElseThrow().diem();
        assertTrue(diemCanHo.compareTo(diemDatNen) > 0,
                "Phải tính đủ > 100 lượt xem trong 30 ngày kể cả tin nằm ngoài tập ứng viên");
    }

    @Test
    @DisplayName("Review 2: Tương tác vừa rời khỏi cửa sổ 30 ngày tự kích hoạt tính lại dù không có lượt xem mới")
    void testTuongTacRoiCuaSo30Ngay_TuTinhLaiDuKhongCoLuotXemMoi() {
        UUID userId = UUID.randomUUID();
        UUID tinCanHo = UUID.randomUUID();
        UUID tinDatNen = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHo, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinDatNen, UUID.randomUUID(), "Đất nền Thủ Đức", "Mô tả", "ban", "dat_nen",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Thu Duc",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // Lượt xem lúc now - 30 ngày + 30 giây (còn hiệu lực tại now)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinCanHo,
                now.minus(30, ChronoUnit.DAYS).plusSeconds(30)));
        JobTinhDiemGoiYNenService jobAtNow = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-1"
        );
        assertTrue(jobAtNow.chayJobTinhDiemNen().thanhCong());
        BigDecimal diemKhiConHieuLuc = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinCanHo).orElseThrow().diem();

        // Tiến đồng hồ thêm 2 phút -> lượt xem rơi khỏi cửa sổ 30 ngày, không có lượt xem mới
        Instant sauKhiHetHan = now.plus(2, ChronoUnit.MINUTES);
        JobTinhDiemGoiYNenService jobSauHetHan = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(sauKhiHetHan, ZoneOffset.UTC), "worker-2"
        );
        var res2 = jobSauHetHan.chayJobTinhDiemNen();
        assertTrue(res2.thanhCong());
        assertEquals(1, res2.soUserDaTinh(), "Phải tính lại khi tương tác vừa rời khỏi cửa sổ 30 ngày");
        BigDecimal diemSauHetHan = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinCanHo).orElseThrow().diem();
        assertTrue(diemSauHetHan.compareTo(diemKhiConHieuLuc) < 0,
                "Điểm sở thích phải giảm về mức trung tính khi tín hiệu 30 ngày hết hạn");
    }

    @Test
    @DisplayName("Review 3: scheduledRun() khi lượt trước mất thời gian vẫn không bỏ sót tương tác giữa hai nhịp")
    void testScheduledRunKhongBoSotTuongTacKhiLuotTruocTre() {
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        var mutableNow = new java.util.concurrent.atomic.AtomicReference<>(now);
        Clock movingClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return mutableNow.get(); }
        };
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, movingClock, "worker-sched"
        );

        // Nhịp 1 chạy lúc T0
        jobService.scheduledRun();
        // Tương tác xảy ra ở giây thứ 10 sau khi lượt đầu bắt đầu
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.plusSeconds(10)));
        // Nhịp 2 chạy trễ sau 5 phút 20 giây
        mutableNow.set(now.plusSeconds(320));
        jobService.scheduledRun();

        assertFalse(diemGoiYRepository.findByTaiKhoanId(userId).isEmpty(),
                "Tương tác ở giây thứ 10 không được bị bỏ sót dù nhịp 2 chạy sau 5 phút 20 giây");
    }

    @Test
    @DisplayName("Review 1: Có checkpoint sẵn và tương tác đã hết hạn 31 ngày trước khi nâng cấp vẫn phải tính lại điểm cũ 99")
    void testNangCapCoCheckpointSanVaTuongTacHetHanTruocCheckpoint_VanTinhLaiDiem() {
        UUID userId = UUID.randomUUID();
        UUID tinCanHo = UUID.randomUUID();
        UUID tinDatNen = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHo, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(40, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinDatNen, UUID.randomUUID(), "Đất nền Q9", "Mô tả", "ban", "dat_nen",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Thu Duc",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(40, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
        ));

        // Lượt xem cách đây 31 ngày, điểm cũ 99 lưu từ 2 ngày trước, V11 đưa vào hàng đợi và có checkpoint từ 1 phút trước
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinCanHo, now.minus(31, ChronoUnit.DAYS)));
        lichSuXemRepository.xacNhanDaTinhDiem(java.util.Map.of(userId, 1L));
        diemGoiYRepository.save(new DiemGoiY(userId, tinCanHo, new BigDecimal("99.00"), now.minus(2, ChronoUnit.DAYS)));
        diemGoiYRepository.danhDauCanTinhLai(userId, now.minusSeconds(60));
        String token = leaseRepository.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "old-worker", Duration.ofMinutes(2), now.minusSeconds(120)).orElseThrow();
        leaseRepository.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now.minusSeconds(60));
        leaseRepository.releaseLeaseWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now.minusSeconds(60));

        var spyLichSu = org.mockito.Mockito.spy(lichSuXemRepository);
        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, spyLichSu, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-upgrade"
        );
        var res = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(res.thanhCong());
        assertEquals(1, res.soUserDaTinh());
        BigDecimal diemMoi = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinCanHo).orElseThrow().diem();
        assertTrue(diemMoi.compareTo(new BigDecimal("99.00")) < 0,
                "Điểm cũ 99 phải được tính lại khi nâng cấp V11 đưa tài khoản vào hàng đợi");
        org.mockito.Mockito.verify(spyLichSu, org.mockito.Mockito.never()).findMaxThoiDiemXemTruoc(org.mockito.Mockito.any());

        // Lượt chạy sau với hàng đợi trống không quét lại toàn bộ lịch sử > 30 ngày
        var res2 = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(res2.thanhCong());
        assertEquals(0, res2.soUserDaTinh());
    }

    @Test
    @DisplayName("Review Điểm 2: Người dùng chỉ có yêu thích (chưa có lượt xem) vẫn được đánh dấu tính lại và tính điểm theo sở thích")
    void testNguoiDungChiCoYeuThichChuaCoLuotXemVanDuocTinhDiem() {
        var yeuThichRepo = new com.realestates.backend.favorite.infrastructure.InMemoryYeuThichRepository();
        var diemRepo = new InMemoryDiemGoiYRepository(yeuThichRepo);

        UUID userId = UUID.randomUUID();
        UUID tinCanHoQ1 = UUID.randomUUID();
        UUID tinCanHoQ1Khac = UUID.randomUUID();
        UUID tinDatNenCanGio = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHoQ1, UUID.randomUUID(), "Căn hộ Q1 A", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHoQ1Khac, UUID.randomUUID(), "Căn hộ Q1 B", "Mô tả", "ban", "can_ho",
                new BigDecimal("2200000000"), "vnd_tong", new BigDecimal("2200000000"),
                BigDecimal.ZERO, new BigDecimal("55"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinDatNenCanGio, UUID.randomUUID(), "Đất Cần Giờ", "Mô tả", "ban", "dat_nen",
                new BigDecimal("1500000000"), "vnd_tong", new BigDecimal("1500000000"),
                BigDecimal.ZERO, new BigDecimal("120"), "Địa chỉ", "Can Gio",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false));

        // Người dùng lưu yêu thích căn hộ Q1 (không có lượt xem nào) và được đánh dấu tính lại
        yeuThichRepo.luu(userId, tinCanHoQ1);
        diemRepo.danhDauCanTinhLai(userId, now.minus(1, ChronoUnit.MINUTES));

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemRepo, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-fav");
        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));

        assertTrue(ketQua.thanhCong());
        assertEquals(1, ketQua.soUserDaTinh());
        BigDecimal diemCanHo = diemRepo.findByTaiKhoanIdAndTinId(userId, tinCanHoQ1Khac).orElseThrow().diem();
        BigDecimal diemDatNen = diemRepo.findByTaiKhoanIdAndTinId(userId, tinDatNenCanGio).orElseThrow().diem();
        assertTrue(diemCanHo.compareTo(diemDatNen) > 0, "Tin cùng loại/khu vực với tin yêu thích phải có điểm cao hơn");
    }

    @Test
    @DisplayName("Review Điểm 9: Mốc last_processed_at không bỏ sót tương tác xảy ra giữa hai lượt chạy (> 5 phút)")
    void testLuuMocXuLyThanhCongVaKhongBoSotTuongTacGiuaHaiLuot() {
        JobTinhDiemGoiYNenService job1 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-1");
        UUID user1 = UUID.randomUUID();
        UUID user2 = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Landmark", "Mô tả", "ban", "can_ho",
                new BigDecimal("4000000000"), "vnd_tong", new BigDecimal("4000000000"),
                BigDecimal.ZERO, new BigDecimal("70"), "Địa chỉ", "Binh Thanh",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false));

        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user1, tinId, now.minus(2, ChronoUnit.MINUTES)));
        assertTrue(job1.chayJobTinhDiemNen(Duration.ofMinutes(5)).thanhCong());
        assertEquals(Optional.of(now), leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB));

        // Tương tác phát sinh 30s sau lượt 1, lượt 2 chạy sau 6 phút
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user2, tinId, now.plusSeconds(30)));
        Instant now2 = now.plus(6, ChronoUnit.MINUTES);
        JobTinhDiemGoiYNenService job2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(now2, ZoneOffset.UTC), "worker-2");
        var ketQua2 = job2.chayJobTinhDiemNen(Duration.ofMinutes(5));

        assertTrue(ketQua2.thanhCong());
        assertEquals(1, ketQua2.soUserDaTinh());
        assertEquals(Optional.of(now2), leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB));
    }

    @Test
    @DisplayName("Review 2a: Lượt đầu chưa có checkpoint vẫn tính tài khoản A chờ > 5 phút và B chờ < 5 phút")
    void testLuotDauVanTinhTaiKhoanChoTrongHangDoiQuaMoc5Phut() {
        JobTinhDiemGoiYNenService job = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-1");
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ trung tâm", "Mô tả", "ban", "can_ho",
                new BigDecimal("3500000000"), "vnd_tong", new BigDecimal("3500000000"),
                BigDecimal.ZERO, new BigDecimal("65"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false));

        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinId, now.minus(8, ChronoUnit.MINUTES)));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userB, tinId, now.minus(1, ChronoUnit.MINUTES)));

        var ketQua = job.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(ketQua.thanhCong());
        assertEquals(2, ketQua.soUserDaTinh());
        assertFalse(diemGoiYRepository.findByTaiKhoanId(userA).isEmpty());
        assertFalse(diemGoiYRepository.findByTaiKhoanId(userB).isEmpty());
        assertTrue(lichSuXemRepository.findTaiKhoanCanTinhDiem().isEmpty());
    }

    @Test
    @DisplayName("PR28 P1: Lượt xem sau mốc now không bị xóa dấu chờ ở nhịp 1 và được tính ở nhịp 2 cùng user B")
    void testNhipSauKhongMatDauChoKhiLuotXemPhatSinhSauMocNow() {
        Instant moc1000 = Instant.parse("2026-11-24T10:00:00Z");
        Instant moc1001 = Instant.parse("2026-11-24T10:00:01Z");
        Instant moc1005 = Instant.parse("2026-11-24T10:05:00Z");

        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID tinCanHo = UUID.randomUUID();
        UUID tinNhaPho = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHo, UUID.randomUUID(), "Căn hộ A", "Mô tả", "ban", "can_ho",
                new BigDecimal("2500000000"), "vnd_tong", new BigDecimal("2500000000"),
                BigDecimal.ZERO, new BigDecimal("60"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, moc1000.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinNhaPho, UUID.randomUUID(), "Nhà phố B", "Mô tả", "ban", "nha_rieng",
                new BigDecimal("4500000000"), "vnd_tong", new BigDecimal("4500000000"),
                BigDecimal.ZERO, new BigDecimal("80"), "Địa chỉ", "Quan 7",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, moc1000.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));

        // User A có lượt xem lúc 10:00:01 trong khi nhịp 1 chạy tại mốc 10:00:00
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinCanHo, moc1001));

        JobTinhDiemGoiYNenService jobNhip1 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(moc1000, ZoneOffset.UTC), "worker-1");
        var res1 = jobNhip1.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(res1.thanhCong());
        // Dấu chờ của A chưa được xóa vì lượt xem 10:00:01 > mốc 10:00:00
        assertTrue(lichSuXemRepository.findTaiKhoanCanTinhDiem().containsKey(userA));
        BigDecimal diemTruocCuaA = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHo)
                .map(DiemGoiY::diem).orElse(BigDecimal.ZERO);

        // Nhịp 2 tại 10:05:00 có thêm B trong hàng đợi: cả A và B đều được tính đủ và xóa dấu chờ
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userB, tinNhaPho, moc1005.minusSeconds(60)));
        JobTinhDiemGoiYNenService jobNhip2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, Clock.fixed(moc1005, ZoneOffset.UTC), "worker-2");
        var res2 = jobNhip2.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(res2.thanhCong());
        assertEquals(2, res2.soUserDaTinh());
        BigDecimal diemSauCuaA = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHo)
                .map(DiemGoiY::diem).orElseThrow();
        assertTrue(diemSauCuaA.compareTo(diemTruocCuaA) > 0, "Điểm của A phải phản ánh lượt xem 10:00:01 ở nhịp 2");
        assertTrue(lichSuXemRepository.findTaiKhoanCanTinhDiem().isEmpty());
    }

    @Test
    @DisplayName("PR28 P1: Một lần đọc lịch sử chậm 3 phút (> thời hạn lease 2 phút) vẫn được gia hạn nền và ghi điểm thành công")
    void testDocLichSuChamVuotThoiHanLeaseVanGiuLeaseVaLuuDiem() {
        var controllableNow = new java.util.concurrent.atomic.AtomicReference<>(now);
        Clock controllableClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return controllableNow.get(); }
        };

        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(1, ChronoUnit.MINUTES)));

        com.realestates.backend.recommendation.domain.LichSuXemRepository slowLichSuRepo =
                new com.realestates.backend.recommendation.domain.LichSuXemRepository() {
                    @Override public void save(LichSuXem lichSu) { lichSuXemRepository.save(lichSu); }
                    @Override public List<LichSuXem> findByTaiKhoanId(UUID id) { return lichSuXemRepository.findByTaiKhoanId(id); }
                    @Override public List<LichSuXem> findByTaiKhoanIdTrongKhoang(UUID id, Instant tu, Instant den) {
                        // Mô phỏng một lần đọc chậm kéo dài 3 phút (vượt lease 2 phút)
                        for (int i = 0; i < 3; i++) {
                            try {
                                Thread.sleep(40);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(ex);
                            }
                            controllableNow.updateAndGet(t -> t.plusSeconds(60));
                        }
                        return lichSuXemRepository.findByTaiKhoanIdTrongKhoang(id, tu, den);
                    }
                    @Override public List<UUID> findTaiKhoanCoTuongTacTrongKhoang(Instant tu, Instant den) {
                        return lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(tu, den);
                    }
                    @Override public List<UUID> findTaiKhoanCoTuongTacHetHan30Ngay(Instant tu, Instant den) {
                        return lichSuXemRepository.findTaiKhoanCoTuongTacHetHan30Ngay(tu, den);
                    }
                    @Override public java.util.Map<UUID, Long> findTaiKhoanCanTinhDiem() {
                        return lichSuXemRepository.findTaiKhoanCanTinhDiem();
                    }
                    @Override public void xacNhanDaTinhDiem(java.util.Map<UUID, Long> daXuLyTheoPhienBan) {
                        lichSuXemRepository.xacNhanDaTinhDiem(daXuLyTheoPhienBan);
                    }
                };

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository,
                slowLichSuRepo,
                diemGoiYRepository,
                kiemTraTinAdapter,
                thuatToanTinhDiem,
                controllableClock,
                "worker-slow-read",
                Duration.ofMillis(10)
        );

        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(ketQua.thanhCong(), "Job phải thành công nhờ gia hạn lease nền trong lúc chờ truy vấn chậm");
        assertEquals(1, ketQua.soUserDaTinh());
        assertFalse(diemGoiYRepository.findByTaiKhoanId(userId).isEmpty(), "Điểm gợi ý phải được lưu");
        assertEquals(Optional.of(now), leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB));
    }

    @Test
    @DisplayName("PR28 P2: Nhả lease vô hiệu hóa token, giữ checkpoint và chặn heartbeat mang mốc trước lúc nhả")
    void testLateRenewAfterReleaseWithTimestampBeforeReleaseIsRejectedAndPreservesCheckpoint() {
        Instant t100000 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t100030 = Instant.parse("2026-11-24T10:00:30Z");
        Instant t100035 = Instant.parse("2026-11-24T10:00:35Z");
        Instant t100040 = Instant.parse("2026-11-24T10:00:40Z");
        Instant t100041 = Instant.parse("2026-11-24T10:00:41Z");
        Duration twoMinutes = Duration.ofMinutes(2);

        String tokenA = leaseRepository.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "worker-a", twoMinutes, t100000).orElseThrow();
        assertTrue(leaseRepository.updateLastProcessedAtWithToken(
                JobTinhDiemGoiYNenService.TEN_JOB, tokenA, t100035));

        assertTrue(leaseRepository.releaseLeaseWithToken(
                JobTinhDiemGoiYNenService.TEN_JOB, tokenA, t100040));
        assertFalse(leaseRepository.renewLeaseWithToken(
                JobTinhDiemGoiYNenService.TEN_JOB, tokenA, twoMinutes, t100030));

        assertEquals(t100040, leaseRepository.findByName(JobTinhDiemGoiYNenService.TEN_JOB).orElseThrow().leaseUntil());
        assertEquals(Optional.of(t100035), leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB));
        assertTrue(leaseRepository.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "worker-b", twoMinutes, t100041).isPresent());
    }

    @Test
    @DisplayName("PR30 P2-3: Lỗi khi nhả lease sau khi đã commit điểm và checkpoint không khiến job retry lại hay bật fallback")
    void testLoiNhaLeaseSauCommitKhongChayLaiTinhDiemVaKhongBatFallback() {
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(1, ChronoUnit.MINUTES)));

        AtomicInteger soLanTinhDiem = new AtomicInteger(0);
        KiemTraTinChoGoiYPort countingPort = new KiemTraTinChoGoiYPort() {
            @Override public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                soLanTinhDiem.incrementAndGet();
                return kiemTraTinAdapter.layDanhSachTinCongKhaiHopLe(tc, n);
            }
            @Override public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                return kiemTraTinAdapter.layDanhSachTinTaiTroHopLe(tc, n);
            }
            @Override public boolean kiemTraTinHopLeCongKhai(UUID id, Instant n) {
                return kiemTraTinAdapter.kiemTraTinHopLeCongKhai(id, n);
            }
        };

        com.realestates.backend.recommendation.domain.JobLeaseRepository leaseRepoLoiKhiNha =
                new com.realestates.backend.recommendation.domain.JobLeaseRepository() {
                    @Override public boolean acquireOrRenewLease(String j, String i, Duration d, Instant n) { return leaseRepository.acquireOrRenewLease(j, i, d, n); }
                    @Override public Optional<String> acquireLeaseToken(String j, String i, Duration d, Instant n) { return leaseRepository.acquireLeaseToken(j, i, d, n); }
                    @Override public boolean isLeaseHeldBy(String j, String i, Instant n) { return leaseRepository.isLeaseHeldBy(j, i, n); }
                    @Override public boolean updateLastProcessedAt(String j, String i, Instant l) { return leaseRepository.updateLastProcessedAt(j, i, l); }
                    @Override public boolean updateLastProcessedAtWithToken(String j, String t, Instant l) { return leaseRepository.updateLastProcessedAtWithToken(j, t, l); }
                    @Override public boolean executeWithValidLeaseChecked(String j, String t, Instant n, BooleanSupplier a) { return leaseRepository.executeWithValidLeaseChecked(j, t, n, a); }
                    @Override public Optional<Instant> findLastProcessedAt(String j) { return leaseRepository.findLastProcessedAt(j); }
                    @Override public Optional<Instant> findLastFailedAt(String j) { return leaseRepository.findLastFailedAt(j); }
                    @Override public boolean recordFailure(String j, String t, Instant f) { return leaseRepository.recordFailure(j, t, f); }
                    @Override public boolean recordAcquireFailure(String j, String i, Instant f) { return leaseRepository.recordAcquireFailure(j, i, f); }
                    @Override public boolean releaseLease(String j, String i, Instant n) { return leaseRepository.releaseLease(j, i, n); }
                    @Override public boolean releaseLeaseWithToken(String j, String t, Instant n) {
                        throw new RuntimeException("Lỗi kết nối khi nhả lease sau commit");
                    }
                    @Override public Optional<com.realestates.backend.recommendation.domain.JobLease> findByName(String j) { return leaseRepository.findByName(j); }
                    @Override public boolean renewLeaseWithToken(String j, String t, Duration d, Instant n) { return leaseRepository.renewLeaseWithToken(j, t, d, n); }
                };

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepoLoiKhiNha, lichSuXemRepository, diemGoiYRepository, countingPort,
                thuatToanTinhDiem, fixedClock, "worker-release-err", Duration.ofMinutes(2), 3, 0L
        );

        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(ketQua.thanhCong(), "Job phải báo thành công vì điểm và checkpoint đã commit");
        assertEquals(0, ketQua.soLanRetry(), "Không được retry lại phần tính điểm khi chỉ bước nhả lease lỗi");
        assertEquals(1, soLanTinhDiem.get(), "Phần tính điểm chỉ được chạy đúng 1 lần");
        assertFalse(ketQua.daKichHoatFallback());
        assertFalse(jobService.isDangKichHoatFallback());
        assertFalse(diemGoiYRepository.findByTaiKhoanId(userId).isEmpty());
        assertEquals(Optional.of(now), leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB));
    }

    @Test
    @DisplayName("PR30 P2: Chốt thời điểm lỗi trước khi nhả lease để checkpoint mới hơn của worker B thắng lỗi cục bộ của A")
    void testChotThoiDiemLoiTruocKhiNhaLeaseDeWorkerBPhucHoiKhongBiFallbackDeLen() {
        var controllableNow = new java.util.concurrent.atomic.AtomicReference<>(now);
        Clock controllableClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return controllableNow.get(); }
        };

        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(1, ChronoUnit.MINUTES)));

        KiemTraTinChoGoiYPort failingPort = Mockito.mock(KiemTraTinChoGoiYPort.class);
        Mockito.when(failingPort.layDanhSachTinCongKhaiHopLe(Mockito.any(), Mockito.any()))
                .thenThrow(new RuntimeException("Worker A lỗi"));

        // Khi A nhả lease lúc now, đồng hồ nhảy +5s mô phỏng worker B tiếp quản và ghi checkpoint tại now+5s
        com.realestates.backend.recommendation.domain.JobLeaseRepository repoWithClockAdvanceOnRelease =
                new com.realestates.backend.recommendation.domain.JobLeaseRepository() {
                    @Override public boolean acquireOrRenewLease(String j, String i, Duration d, Instant n) { return leaseRepository.acquireOrRenewLease(j, i, d, n); }
                    @Override public Optional<String> acquireLeaseToken(String j, String i, Duration d, Instant n) { return leaseRepository.acquireLeaseToken(j, i, d, n); }
                    @Override public boolean isLeaseHeldBy(String j, String i, Instant n) { return leaseRepository.isLeaseHeldBy(j, i, n); }
                    @Override public boolean updateLastProcessedAt(String j, String i, Instant l) { return leaseRepository.updateLastProcessedAt(j, i, l); }
                    @Override public boolean updateLastProcessedAtWithToken(String j, String t, Instant l) { return leaseRepository.updateLastProcessedAtWithToken(j, t, l); }
                    @Override public boolean executeWithValidLeaseChecked(String j, String t, Instant n, BooleanSupplier a) { return leaseRepository.executeWithValidLeaseChecked(j, t, n, a); }
                    @Override public Optional<Instant> findLastProcessedAt(String j) { return leaseRepository.findLastProcessedAt(j); }
                    @Override public Optional<Instant> findLastFailedAt(String j) { return leaseRepository.findLastFailedAt(j); }
                    @Override public boolean recordFailure(String j, String t, Instant f) { return leaseRepository.recordFailure(j, t, f); }
                    @Override public boolean recordAcquireFailure(String j, String i, Instant f) { return leaseRepository.recordAcquireFailure(j, i, f); }
                    @Override public boolean releaseLease(String j, String i, Instant n) { return leaseRepository.releaseLease(j, i, n); }
                    @Override public boolean releaseLeaseWithToken(String j, String t, Instant n) {
                        boolean released = leaseRepository.releaseLeaseWithToken(j, t, n);
                        controllableNow.set(now.plusSeconds(5));
                        return released;
                    }
                    @Override public Optional<com.realestates.backend.recommendation.domain.JobLease> findByName(String j) { return leaseRepository.findByName(j); }
                    @Override public boolean renewLeaseWithToken(String j, String t, Duration d, Instant n) { return leaseRepository.renewLeaseWithToken(j, t, d, n); }
                };

        JobTinhDiemGoiYNenService jobA = new JobTinhDiemGoiYNenService(
                repoWithClockAdvanceOnRelease, lichSuXemRepository, diemGoiYRepository, failingPort,
                thuatToanTinhDiem, controllableClock, "worker-a", Duration.ofMinutes(2), 1, 0L
        );

        var resA = jobA.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertFalse(resA.thanhCong());
        assertTrue(jobA.isDangKichHoatFallback());
        assertEquals(now, jobA.getThoiDiemLoiGanNhat(),
                "Thời điểm lỗi cục bộ phải được chốt trước khi nhả lease, không lấy mốc sau khi nhả");
        assertTrue(now.plusSeconds(5).isAfter(jobA.getThoiDiemLoiGanNhat()));
    }

    @Test
    @DisplayName("PR30 P3: Lỗi tạm thời ở lần thử đầu không ghi last_failed_at hay bật fallback dùng chung khi đang retry")
    void testLoiTamThoiKhiDangRetryKhongGhiLastFailedAtHayBatFallback() {
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minusSeconds(3600), null, "da_duyet", "hoat_dong", false));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, now.minus(1, ChronoUnit.MINUTES)));

        // Có sẵn checkpoint hợp lệ trước đó
        String initToken = leaseRepository.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "init-worker", Duration.ofMinutes(2), now.minusSeconds(60)).orElseThrow();
        leaseRepository.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, initToken, now.minusSeconds(60));
        leaseRepository.releaseLeaseWithToken(JobTinhDiemGoiYNenService.TEN_JOB, initToken, now.minusSeconds(60));

        AtomicInteger attempt = new AtomicInteger(0);
        KiemTraTinChoGoiYPort flakyPort = new KiemTraTinChoGoiYPort() {
            @Override public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                if (attempt.incrementAndGet() == 1) {
                    throw new RuntimeException("Lỗi tạm thời lần 1");
                }
                // Tại lần thử thứ 2, kiểm tra last_failed_at và isFallbackActive vẫn chưa bị bật bởi lỗi lần 1
                assertTrue(leaseRepository.findLastFailedAt(JobTinhDiemGoiYNenService.TEN_JOB).isEmpty(),
                        "Lỗi tạm thời đầu tiên không được ghi last_failed_at");
                assertFalse(leaseRepository.isFallbackActive(JobTinhDiemGoiYNenService.TEN_JOB),
                        "Không được bật fallback dùng chung khi job vẫn đang retry");
                return kiemTraTinAdapter.layDanhSachTinCongKhaiHopLe(tc, n);
            }
            @Override public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(com.realestates.backend.recommendation.domain.TieuChiGoiY tc, Instant n) {
                return kiemTraTinAdapter.layDanhSachTinTaiTroHopLe(tc, n);
            }
            @Override public boolean kiemTraTinHopLeCongKhai(UUID id, Instant n) {
                return kiemTraTinAdapter.kiemTraTinHopLeCongKhai(id, n);
            }
        };

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, flakyPort,
                thuatToanTinhDiem, fixedClock, "worker-retry", Duration.ofMinutes(2), 3, 0L
        );

        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(ketQua.thanhCong());
        assertEquals(1, ketQua.soLanRetry());
        assertFalse(ketQua.daKichHoatFallback());
        assertTrue(leaseRepository.findLastFailedAt(JobTinhDiemGoiYNenService.TEN_JOB).isEmpty());
    }

    @Test
    @DisplayName("PR30 P2-2: Lỗi cũ đến muộn sau khi bị ngắt retry không ghi đè last_failed_at mới hơn của worker khác")
    void testRecordAcquireFailureKhongGhiDeMocLoiMoiHonSauKhiNgatRetry() {
        Instant tCheckpoint = now.plusSeconds(10);
        Instant tNewerFailure = now.plusSeconds(30);
        Instant tOlderFailure = now;

        String tokenB = leaseRepository.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "worker-b", Duration.ofMinutes(2), tCheckpoint).orElseThrow();
        assertTrue(leaseRepository.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, tokenB, tCheckpoint));
        assertTrue(leaseRepository.recordFailure(JobTinhDiemGoiYNenService.TEN_JOB, tokenB, tNewerFailure));

        // Worker A bị ngắt retry và gọi recordAcquireFailure với mốc cũ hơn (tOlderFailure < tCheckpoint < tNewerFailure)
        assertTrue(leaseRepository.recordAcquireFailure(JobTinhDiemGoiYNenService.TEN_JOB, "worker-a", tOlderFailure));

        assertEquals(Optional.of(tNewerFailure), leaseRepository.findLastFailedAt(JobTinhDiemGoiYNenService.TEN_JOB),
                "Không được kéo lùi last_failed_at về mốc cũ hơn của worker khác");
        assertTrue(leaseRepository.isFallbackActive(JobTinhDiemGoiYNenService.TEN_JOB),
                "Fallback phải vẫn đang bật vì lỗi mới hơn vẫn còn hiệu lực");
    }

    @Test
    void executeWithValidLeaseVanNhanRunnable() {
        var lease = new InMemoryJobLeaseRepository();
        Instant now = Instant.parse("2026-12-18T00:00:00Z");
        String token = lease.acquireLeaseToken("job-runnable", "worker-a", Duration.ofMinutes(2), now).orElseThrow();
        var chay = new java.util.concurrent.atomic.AtomicInteger();

        assertTrue(lease.executeWithValidLease("job-runnable", token, now, () -> chay.incrementAndGet()));
        assertFalse(lease.executeWithValidLease("job-runnable", "token-khac", now, () -> chay.incrementAndGet()));
        assertEquals(1, chay.get());
    }
}
