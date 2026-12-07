package com.realestates.backend.recommendation.application;

import static org.junit.jupiter.api.Assertions.*;

import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

    @Test
    @DisplayName("SDD-23: Distributed Lease chống đụng độ - Chỉ 1 tiến trình được chạy, tiến trình thứ 2 bị chặn")
    void testDistributedLease_ChongDungDoDaTienTrinh() {
        JobTinhDiemGoiYNenService instance1 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "instance-pod-01"
        );

        JobTinhDiemGoiYNenService instance2 = new JobTinhDiemGoiYNenService(
                leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "instance-pod-02"
        );

        // Instance 1 chủ động giành lease trong 2 phút
        boolean gianhLease1 = leaseRepository.acquireOrRenewLease(
                JobTinhDiemGoiYNenService.TEN_JOB,
                instance1.getInstanceId(),
                Duration.ofMinutes(2),
                now
        );
        assertTrue(gianhLease1, "Instance 1 phải giành được lease ban đầu");

        // Instance 2 cố gắng chạy cùng lúc
        var ketQua2 = instance2.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertFalse(ketQua2.thanhCong(), "Instance 2 phải bị từ chối do lease đang bận");
        assertTrue(ketQua2.thongDiep().contains("Lease đang được giữ bởi tiến trình khác"));

        // Instance 1 giải phóng lease
        leaseRepository.releaseLease(JobTinhDiemGoiYNenService.TEN_JOB, instance1.getInstanceId(), now);

        // Sau khi instance 1 nhả lease, instance 2 chạy lại sẽ thành công
        var ketQua2Sau = instance2.chayJobTinhDiemNen(Duration.ofMinutes(5));
        assertTrue(ketQua2Sau.thanhCong(), "Instance 2 phải chạy thành công sau khi lease được giải phóng");
    }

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
        // Chỉ có User 1 được tính toán
        assertEquals(1, ketQua.soUserDaTinh());
        assertEquals(1, ketQua.soDiemDaLuu());

        // Kiểm tra trong kho điểm nền
        List<DiemGoiY> diemUser1 = diemGoiYRepository.findByTaiKhoanId(user1Id);
        assertEquals(1, diemUser1.size());
        assertEquals(tinId, diemUser1.getFirst().tinId());

        // User 2 không có điểm nền mới do tương tác cũ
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

        // Tin 1: Căn hộ Quận 1 (hợp lệ công khai)
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinCanHoQ1, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // Tin 2: Biệt thự Củ Chi (hợp lệ công khai)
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
        // 2. Tương tác cũ: Xem Biệt thự Củ Chi cách đây 45 ngày (quá hạn cửa sổ 30 ngày)
        lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userA, tinBietThuCuChi, now.minus(45, ChronoUnit.DAYS)));

        // Kích hoạt chu kỳ chạy job không tham số (mặc định 5 phút & 30 ngày)
        var ketQua = jobService.chayJobTinhDiemNen();

        assertTrue(ketQua.thanhCong());
        assertEquals(1, ketQua.soUserDaTinh(), "Chỉ có userA được tính vì có tương tác mới trong 5 phút");
        assertEquals(2, ketQua.soDiemDaLuu(), "Đã lưu 2 điểm gợi ý nền cho 2 tin của userA");

        // Lấy điểm nền của userA
        var diemTinCanHoQ1 = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHoQ1);
        var diemTinBietThuCuChi = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinBietThuCuChi);

        assertTrue(diemTinCanHoQ1.isPresent());
        assertTrue(diemTinBietThuCuChi.isPresent());

        // Do tương tác 45 ngày trước của Biệt thự Củ Chi bị loại khỏi cửa sổ 30 ngày,
        // hồ sơ sở thích của userA là 100% can_ho tại Quan 1 -> Tin Căn hộ Q1 phải có điểm cao hơn nhiều
        assertTrue(diemTinCanHoQ1.get().diem().compareTo(diemTinBietThuCuChi.get().diem()) > 0);

        // User B không có tương tác mới trong 5 phút nên không phát sinh điểm nền mới
        List<DiemGoiY> diemUserB = diemGoiYRepository.findByTaiKhoanId(userB);
        assertTrue(diemUserB.isEmpty());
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
}
