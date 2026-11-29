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
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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

        // 1. userCoThayDoi xem tin cách đây 30 giây (nằm trong cửa sổ 1 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userCoThayDoi, tinId, now.minus(30, ChronoUnit.SECONDS)));

        // 2. userKhongThayDoi xem tin cách đây 5 phút (ngoài cửa sổ 1 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userKhongThayDoi, tinId, now.minus(5, ChronoUnit.MINUTES)));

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

        // User 1 có tương tác xem tin cách đây 2 phút (nằm trong cửa sổ 5 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user1Id, tinId, now.minus(2, ChronoUnit.MINUTES)));

        // User 2 có tương tác cách đây 10 phút (ngoài cửa sổ 5 phút)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), user2Id, tinId, now.minus(10, ChronoUnit.MINUTES)));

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

        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinCanHoQ1, now.minus(3, ChronoUnit.MINUTES)));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinBietThuCuChi, now.minus(45, ChronoUnit.DAYS)));
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userB, tinCanHoQ1, now.minus(20, ChronoUnit.MINUTES)));

        var ketQua = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));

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
}
