package com.realestates.backend.recommendation.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.dto.GoiYQueryRequest;
import com.realestates.backend.recommendation.dto.GoiYResponse;
import com.realestates.backend.recommendation.infrastructure.InMemoryDiemGoiYRepository;
import com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GoiYApplicationServiceTest {

    private CurrentPermissionAndCsrfService permissionService;
    private InMemoryKiemTraTinChoGoiYAdapter kiemTraTinAdapter;
    private InMemoryDiemGoiYRepository diemGoiYRepository;
    private ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private Clock fixedClock;
    private Random random;

    private GoiYApplicationService goiYApplicationService;

    private final Instant now = Instant.parse("2026-11-24T10:00:00Z");
    private UUID userId;
    private PrincipalPhienHienTai principal;

    @BeforeEach
    void setUp() {
        permissionService = mock(CurrentPermissionAndCsrfService.class);
        kiemTraTinAdapter = new InMemoryKiemTraTinChoGoiYAdapter();
        kiemTraTinAdapter.clear();
        diemGoiYRepository = new InMemoryDiemGoiYRepository();
        thuatToanTinhDiem = new ThuatToanTinhDiemGoiY();
        fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        random = new Random(42); // seed cố định để tái lập kiểm thử

        goiYApplicationService = new GoiYApplicationService(
                permissionService,
                kiemTraTinAdapter,
                diemGoiYRepository,
                thuatToanTinhDiem,
                fixedClock,
                random
        );

        userId = UUID.randomUUID();
        principal = new PrincipalPhienHienTai(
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

    @Test
    @DisplayName("AC-03.1: Ngữ cảnh C1 - Khách không có GPS dùng vị trí mặc định TP.HCM và xếp hạng gần trước mới sau")
    void testGoiY_NguCanhC1_KhachKhongGps() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(null)).thenReturn(Optional.empty());

        // Tin 1: Gần trung tâm TP.HCM (Quận 1)
        UUID tin1Id = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tin1Id, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                new ViTriToaDo(new BigDecimal("10.7800"), new BigDecimal("106.7020")),
                now, null, "da_duyet", "hoat_dong", false
        ));

        // Tin 2: Xa trung tâm TP.HCM (Cần Giờ)
        UUID tin2Id = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tin2Id, UUID.randomUUID(), "Đất Cần Giờ", "Mô tả", "ban", "dat_nen",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"),
                BigDecimal.ZERO, new BigDecimal("100"), "Địa chỉ", "Can Gio",
                new ViTriToaDo(new BigDecimal("10.4000"), new BigDecimal("106.9000")),
                now, null, "da_duyet", "hoat_dong", false
        ));

        GoiYResponse res = goiYApplicationService.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 10));

        assertNotNull(res);
        assertEquals(GoiYApplicationService.NGU_CANH_C1_KHACH_KHONG_GPS, res.nguCanh());
        assertTrue(res.dungViTriMacDinh());
        assertEquals(2, res.tongSoTuNhien());
        // Tin 1 gần hơn phải đứng đầu
        assertEquals(tin1Id, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("AC-03.1: Ngữ cảnh C2 - Khách có GPS dùng tọa độ thiết bị gửi lên")
    void testGoiY_NguCanhC2_KhachCoGps() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(null)).thenReturn(Optional.empty());

        // Thiết bị ở Thủ Đức: 10.8500, 106.7700
        BigDecimal viDoGps = new BigDecimal("10.8500");
        BigDecimal kinhDoGps = new BigDecimal("106.7700");

        UUID tinThuDucId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinThuDucId, UUID.randomUUID(), "Nhà Thủ Đức", "Mô tả", "ban", "nha_pho",
                new BigDecimal("4000000000"), "vnd_tong", new BigDecimal("4000000000"),
                BigDecimal.ZERO, new BigDecimal("80"), "Địa chỉ", "Thu Duc",
                new ViTriToaDo(new BigDecimal("10.8510"), new BigDecimal("106.7710")),
                now, null, "da_duyet", "hoat_dong", false
        ));

        UUID tinQ1Id = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinQ1Id, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("5000000000"), "vnd_tong", new BigDecimal("5000000000"),
                BigDecimal.ZERO, new BigDecimal("70"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false
        ));

        GoiYResponse res = goiYApplicationService.layGoiY(
                null,
                new GoiYQueryRequest(viDoGps, kinhDoGps, null, null, null, null, null, 10)
        );

        assertEquals(GoiYApplicationService.NGU_CANH_C2_KHACH_CO_GPS, res.nguCanh());
        assertFalse(res.dungViTriMacDinh());
        // Tin Thủ Đức gần GPS hơn phải xếp đầu
        assertEquals(tinThuDucId, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("AC-03.1 & AC-03.2: Ngữ cảnh C4 - Người dùng có GPS và có điểm nền tính sẵn")
    void testGoiY_NguCanhC4_NguoiDungCoGps_DungDiemNen() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        UUID tinAId = UUID.randomUUID();
        UUID tinBId = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinAId, UUID.randomUUID(), "Tin A", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinBId, UUID.randomUUID(), "Tin B", "Mô tả", "ban", "can_ho",
                new BigDecimal("3000000000"), "vnd_tong", new BigDecimal("3000000000"),
                BigDecimal.ZERO, new BigDecimal("60"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // Điểm nền tính sẵn: Tin B có điểm 95.5, Tin A có điểm 70.0
        diemGoiYRepository.save(new DiemGoiY(userId, tinAId, new BigDecimal("70.0000"), now));
        diemGoiYRepository.save(new DiemGoiY(userId, tinBId, new BigDecimal("95.5000"), now));

        GoiYResponse res = goiYApplicationService.layGoiY(
                "valid-cookie",
                new GoiYQueryRequest(new BigDecimal("10.7769"), new BigDecimal("106.7009"), null, null, null, null, null, 10)
        );

        assertEquals(GoiYApplicationService.NGU_CANH_C4_NGUOI_DUNG_CO_GPS, res.nguCanh());
        assertFalse(res.dungViTriMacDinh());
        // Tin B điểm cao hơn phải xếp đầu
        assertEquals(tinBId, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("BR-01: Điểm nền cũ không làm lộ tin đã bị gỡ vi phạm hoặc chủ bị khóa")
    void testBR01_LoaiBoTinKhongHopLeDuCoDiemNenCao() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        UUID tinViPhamId = UUID.randomUUID();
        // Tin bị gỡ do vi phạm: trangThaiTin = 'bi_go_vi_pham'
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinViPhamId, UUID.randomUUID(), "Tin vi phạm", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "bi_go_vi_pham", "hoat_dong", false
        ));

        // Dù có điểm nền rất cao 99.9đ
        diemGoiYRepository.save(new DiemGoiY(userId, tinViPhamId, new BigDecimal("99.9000"), now));

        GoiYResponse res = goiYApplicationService.layGoiY("valid-cookie", null);

        // Tin vi phạm tuyệt đối không được xuất hiện
        assertTrue(res.goiYTuNhien().stream().noneMatch(t -> t.tinId().equals(tinViPhamId)));
    }

    @Test
    @DisplayName("BR-06: Tin có gói tài trợ hiệu lực bị loại khỏi tự nhiên và chỉ xuất hiện ở khu vực Được tài trợ")
    void testBR06_PhanTachKhuVucTuNhienVaTaiTro() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(null)).thenReturn(Optional.empty());

        UUID tinThuongId = UUID.randomUUID();
        UUID tinTaiTroId = UUID.randomUUID();

        // Tin thường không có gói
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinThuongId, UUID.randomUUID(), "Tin thường", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        // Tin có gói tài trợ đang hiệu lực
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinTaiTroId, UUID.randomUUID(), "Tin VIP tài trợ", "Mô tả", "ban", "can_ho",
                new BigDecimal("5000000000"), "vnd_tong", new BigDecimal("5000000000"),
                BigDecimal.ZERO, new BigDecimal("90"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", true
        ));

        GoiYResponse res = goiYApplicationService.layGoiY(null, null);

        // Tự nhiên chỉ có tin thường, loại bỏ tin tài trợ
        assertEquals(1, res.tongSoTuNhien());
        assertEquals(tinThuongId, res.goiYTuNhien().getFirst().tinId());
        assertFalse(res.goiYTuNhien().getFirst().duocTaiTro());

        // Được tài trợ có tin tài trợ, gắn nhãn duocTaiTro = true
        assertEquals(1, res.tongSoTaiTro());
        assertEquals(tinTaiTroId, res.duocTaiTro().getFirst().tinId());
        assertTrue(res.duocTaiTro().getFirst().duocTaiTro());
    }

    @Test
    @DisplayName("AC-03.3 & BR-01: Chủ tin vừa bị khóa - Điểm nền cũ không được tái công khai tin khi đọc")
    void testBR01_ChuBiKhoa_LoaiBoNgayLucDoc() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        UUID tinChuBiKhoaId = UUID.randomUUID();
        // Tin da_duyet nhưng chủ tài khoản đã bị khóa (trang_thai = 'bi_khoa')
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinChuBiKhoaId, UUID.randomUUID(), "Căn hộ của chủ bị khóa", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "bi_khoa", false
        ));

        // Điểm nền có sẵn với điểm tuyệt đối 100đ
        diemGoiYRepository.save(new DiemGoiY(userId, tinChuBiKhoaId, new BigDecimal("100.0000"), now));

        GoiYResponse res = goiYApplicationService.layGoiY("valid-cookie", null);

        // Tin của chủ bị khóa tuyệt đối không lọt vào danh sách tự nhiên lẫn tài trợ
        assertTrue(res.goiYTuNhien().stream().noneMatch(t -> t.tinId().equals(tinChuBiKhoaId)));
        assertTrue(res.duocTaiTro().stream().noneMatch(t -> t.tinId().equals(tinChuBiKhoaId)));
    }

    @Test
    @DisplayName("AC-03.3: Job lỗi hoặc sự cố điểm nền - Hệ thống tự động fallback hợp lệ gần trước, mới sau")
    void testAC03_3_FallbackKhiJobLoiHoacSuCoDiemNen() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        // Tin 1: Gần (Quận 1)
        UUID tin1Id = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tin1Id, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                new ViTriToaDo(new BigDecimal("10.7800"), new BigDecimal("106.7020")),
                now, null, "da_duyet", "hoat_dong", false
        ));

        // Tin 2: Xa (Cần Giờ)
        UUID tin2Id = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tin2Id, UUID.randomUUID(), "Đất Cần Giờ", "Mô tả", "ban", "dat_nen",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"),
                BigDecimal.ZERO, new BigDecimal("100"), "Địa chỉ", "Can Gio",
                new ViTriToaDo(new BigDecimal("10.4000"), new BigDecimal("106.9000")),
                now, null, "da_duyet", "hoat_dong", false
        ));

        // Repository điểm nền ném ngoại lệ mô phỏng lỗi DB/Job nền
        var mockDiemRepo = mock(com.realestates.backend.recommendation.domain.DiemGoiYRepository.class);
        when(mockDiemRepo.findByTaiKhoanId(userId)).thenThrow(new RuntimeException("CSDL điểm nền bị gián đoạn"));

        GoiYApplicationService serviceFallback = new GoiYApplicationService(
                permissionService,
                kiemTraTinAdapter,
                mockDiemRepo,
                thuatToanTinhDiem,
                fixedClock,
                random
        );

        GoiYResponse res = serviceFallback.layGoiY("valid-cookie", null);

        assertNotNull(res);
        assertEquals(2, res.tongSoTuNhien());
        // Fallback gần trước: Tin 1 gần hơn xếp đầu
        assertEquals(tin1Id, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("AC-03.1: Ngữ cảnh C3 - Người dùng đăng nhập không gửi GPS -> Sử dụng tọa độ mặc định TP.HCM")
    void testGoiY_NguCanhC3_NguoiDungKhongGps() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        UUID tinId = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinId, UUID.randomUUID(), "Căn hộ Q1", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));

        GoiYResponse res = goiYApplicationService.layGoiY("valid-cookie", null);

        assertEquals(GoiYApplicationService.NGU_CANH_C3_NGUOI_DUNG_KHONG_GPS, res.nguCanh());
        assertTrue(res.dungViTriMacDinh());
        assertEquals(1, res.tongSoTuNhien());
    }

    @Test
    @DisplayName("Review 4: Khi job lỗi dùng chung dù kho điểm vẫn đọc được -> fallback gần trước mới sau và giữ BR-01/BR-06")
    void testJobLoiDungChungDuKhoDiemDocDuoc_DungFallbackVaGiuBR01BR06() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();
        UUID tinViPham = UUID.randomUUID();
        UUID tinTaiTro = UUID.randomUUID();

        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Tin gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now.minus(2, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Tin xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Can Gio",
                new ViTriToaDo(new BigDecimal("10.4000"), new BigDecimal("106.9000")),
                now.minus(1, ChronoUnit.HOURS), null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinViPham, UUID.randomUUID(), "Tin vi phạm", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "bi_go_vi_pham", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinTaiTro, UUID.randomUUID(), "Tin tài trợ", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", true
        ));

        // Kho điểm vẫn đọc được bình thường (tinXa có điểm nền cao hơn tinGan)
        diemGoiYRepository.save(new DiemGoiY(userId, tinGan, new BigDecimal("10"), now.minusSeconds(120)));
        diemGoiYRepository.save(new DiemGoiY(userId, tinXa, new BigDecimal("99"), now.minusSeconds(120)));

        var leaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        String tok = leaseRepo.acquireLeaseToken(JobTinhDiemGoiYNenService.TEN_JOB, "w1",
                java.time.Duration.ofMinutes(2), now.minusSeconds(60)).orElseThrow();
        leaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, tok, now.minusSeconds(60));
        leaseRepo.recordFailure(JobTinhDiemGoiYNenService.TEN_JOB, tok, now.minusSeconds(10));

        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository, leaseRepo, thuatToanTinhDiem, fixedClock, random
        );
        GoiYResponse res = service.layGoiY("valid-cookie", null);

        assertEquals(List.of(tinGan, tinXa), res.goiYTuNhien().stream().map(t -> t.tinId()).toList());
        assertTrue(res.goiYTuNhien().stream().noneMatch(t -> t.tinId().equals(tinViPham)));
        assertEquals(List.of(tinTaiTro), res.duocTaiTro().stream().map(t -> t.tinId()).toList());
    }

    @Test
    @DisplayName("Review 6: Adapter in-memory đọc trạng thái tin, chủ tin và gói thật ngay sau khi thay đổi")
    void testInMemoryAdapterDocTrangThaiThat_NgaySauKhiDuyetKhoaHoacHetHanGoi() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie")).thenReturn(Optional.of(principal));

        var taiKhoanRepo = new com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository();
        var anhRepo = new com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository();
        var tinRepo = new com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository(anhRepo);
        var goiRepo = new com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository();
        var realAdapter = new InMemoryKiemTraTinChoGoiYAdapter(tinRepo, taiKhoanRepo, goiRepo);

        UUID ownerId = UUID.randomUUID();
        taiKhoanRepo.save(com.realestates.backend.auth.domain.TaiKhoan.taoNguoiDungDaXacMinh(
                ownerId, UUID.randomUUID(), "owner@example.test", "Chủ tin", "0901234567", now));
        UUID anhId = UUID.randomUUID();
        anhRepo.luuAnhTam(anhId, ownerId, "tmp/a.jpg", "pub/a.jpg",
                com.realestates.backend.listing.domain.DinhDangAnh.JPEG, 1024L);
        var noiDung = new com.realestates.backend.listing.domain.NoiDungTinDauVao(
                "Tin thật", "Mô tả tin thật",
                com.realestates.backend.listing.domain.LoaiGiaoDich.BAN,
                com.realestates.backend.listing.domain.LoaiBds.CAN_HO,
                new BigDecimal("2000000000"),
                com.realestates.backend.listing.domain.DonViGiaTin.VND_TONG,
                new BigDecimal("50"), "123 Lê Lợi", "quan_1", "10.77", "106.70");
        var taoTin = tinRepo.taoTinMoiTrongTransaction(
                new com.realestates.backend.listing.domain.TinDangRepository.DuLieuTaoTin(
                        ownerId, noiDung, List.of(anhId), "dat",
                        java.time.LocalDate.of(2026, 11, 24), now, "INTENT_REC", "hash", "{}"));

        // Lưu sẵn điểm nền cũ cho tin
        diemGoiYRepository.save(new DiemGoiY(userId, taoTin.tinId(), new BigDecimal("95"), now));
        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, realAdapter, diemGoiYRepository, thuatToanTinhDiem, fixedClock, random);

        // 1. Khi tin chưa duyệt (cho_duyet) -> không xuất hiện dù có điểm nền cao
        assertTrue(service.layGoiY("valid-cookie", null).goiYTuNhien().isEmpty());

        // 2. Sau khi duyệt tin + gán gói đẩy tin còn hạn -> xuất hiện ở khu vực Được tài trợ
        tinRepo.datTrangThaiTinChoTest(taoTin.tinId(), "da_duyet", taoTin.phienBanHienTaiId());
        var goiActive = com.realestates.backend.wallet.domain.GoiDayTin.taoMoiDangHoatDong(
                taoTin.tinId(), java.time.Duration.ofHours(1), now);
        goiRepo.save(goiActive);
        assertEquals(1, service.layGoiY("valid-cookie", null).tongSoTaiTro());

        // 3. Khi gói hết hạn -> chuyển về danh sách Tự nhiên
        goiRepo.save(goiActive.chuyenHetHan());
        GoiYResponse afterExpire = service.layGoiY("valid-cookie", null);
        assertEquals(0, afterExpire.tongSoTaiTro());
        assertEquals(1, afterExpire.tongSoTuNhien());

        // 4. Khi chủ tin bị khóa -> biến mất khỏi gợi ý dù điểm nền cũ vẫn còn
        taiKhoanRepo.save(taiKhoanRepo.findById(ownerId).orElseThrow()
                .capNhatTrangThai(com.realestates.backend.auth.domain.TrangThaiTaiKhoan.BI_KHOA, now));
        assertEquals(0, service.layGoiY("valid-cookie", null).tongSoTuNhien());
    }

    @Test
    @DisplayName("Review 2: Chạy job rồi đổi GPS sang Hà Nội -> tin tại Hà Nội đứng đầu nhờ cộng điểm vị trí ở bước đọc")
    void testChayJobRoiDoiGpsSangHaNoi_DiemNenDocLapViTriCongVoiDiemViTriTaiThoiDiemDoc() {
        UUID userId = UUID.randomUUID();
        PrincipalPhienHienTai principal = new PrincipalPhienHienTai(
                UUID.randomUUID(), userId, "hash", "user@example.com", "User", "0900000000",
                VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true, 0L
        );
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinTphcm = UUID.randomUUID();
        UUID tinHaNoi = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinTphcm, UUID.randomUUID(), "Căn hộ TP.HCM", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Quận 1", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinHaNoi, UUID.randomUUID(), "Căn hộ Hà Nội", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Hoàn Kiếm", "Quan 1",
                new ViTriToaDo(new BigDecimal("21.0285"), new BigDecimal("105.8542")),
                now.minus(5, ChronoUnit.DAYS), null, "da_duyet", "hoat_dong", false
        ));

        var leaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        var lichSuRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository();
        lichSuRepo.save(new com.realestates.backend.recommendation.domain.LichSuXem(
                UUID.randomUUID(), userId, tinTphcm, now.minusSeconds(10)));

        JobTinhDiemGoiYNenService jobService = new JobTinhDiemGoiYNenService(
                leaseRepo, lichSuRepo, diemGoiYRepository, kiemTraTinAdapter,
                thuatToanTinhDiem, fixedClock, "worker-gps"
        );
        assertTrue(jobService.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5)).thanhCong());

        // Đổi GPS sang Hà Nội -> tin Hà Nội cùng nhóm phải đứng đầu dù tin TP.HCM mới hơn 5 ngày (điểm nền cao hơn nhẹ)
        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                leaseRepo, thuatToanTinhDiem, fixedClock, random
        );
        GoiYResponse res = service.layGoiY("valid-cookie",
                new GoiYQueryRequest(new BigDecimal("21.0285"), new BigDecimal("105.8542"),
                        null, null, null, null, null, null));
        assertEquals(2, res.tongSoTuNhien());
        assertEquals(tinHaNoi, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("Review 3: Kho điểm có dữ liệu nhưng chưa có checkpoint thành công -> dùng fallback gần trước, mới sau và giữ lọc BR-01/BR-06")
    void testThieuCheckpoint_DungFallbackGanTruocMoiSauVaGiuBR01BR06() {
        UUID userId = UUID.randomUUID();
        PrincipalPhienHienTai principal = new PrincipalPhienHienTai(
                UUID.randomUUID(), userId, "hash", "user@example.com", "User", "0900000000",
                VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true, 0L
        );
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();
        UUID tinBiGo = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Tin gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Tin xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Can Gio",
                new ViTriToaDo(new BigDecimal("10.4000"), new BigDecimal("106.9000")),
                now, null, "da_duyet", "hoat_dong", false
        ));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinBiGo, UUID.randomUUID(), "Tin bị gỡ", "Mô tả", "ban", "can_ho",
                new BigDecimal("2000000000"), "vnd_tong", new BigDecimal("2000000000"),
                BigDecimal.ZERO, new BigDecimal("50"), "Địa chỉ", "Quan 1",
                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM, now, null, "bi_go_vi_pham", "hoat_dong", false
        ));
        diemGoiYRepository.save(new DiemGoiY(userId, tinXa, new BigDecimal("99"), now));
        diemGoiYRepository.save(new DiemGoiY(userId, tinGan, new BigDecimal("10"), now));
        diemGoiYRepository.save(new DiemGoiY(userId, tinBiGo, new BigDecimal("100"), now));

        // Kho lease trống hoàn toàn (chưa có checkpoint thành công)
        var emptyLeaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                emptyLeaseRepo, thuatToanTinhDiem, fixedClock, random
        );

        GoiYResponse res = service.layGoiY("valid-cookie", null);
        assertEquals(2, res.tongSoTuNhien());
        assertEquals(tinGan, res.goiYTuNhien().getFirst().tinId());
        assertFalse(res.goiYTuNhien().stream().anyMatch(item -> item.tinId().equals(tinBiGo)));
    }

    @Test
    @DisplayName("Review Điểm 6: Cùng người dùng, điểm nền khác nhau nhưng đổi GPS đủ để đảo thứ tự")
    void testDiemNenLichSuKetHopGpsMoiDeDoiThuTu() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));
        UUID nearA = UUID.randomUUID();
        UUID nearB = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(nearA, UUID.randomUUID(), "A", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ A", "Quan 1", new ViTriToaDo(new BigDecimal("10.70"), new BigDecimal("106.60")),
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(nearB, UUID.randomUUID(), "B", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ B", "Quan 1", new ViTriToaDo(new BigDecimal("10.90"), new BigDecimal("106.80")),
                now, null, "da_duyet", "hoat_dong", false));
        diemGoiYRepository.save(new DiemGoiY(userId, nearA, new BigDecimal("70"), now));
        diemGoiYRepository.save(new DiemGoiY(userId, nearB, new BigDecimal("80"), now));

        var leaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        String token = leaseRepo.acquireLeaseToken(JobTinhDiemGoiYNenService.TEN_JOB, "worker",
                java.time.Duration.ofMinutes(2), now).orElseThrow();
        leaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now);
        leaseRepo.releaseLeaseWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now);

        GoiYApplicationService service = new GoiYApplicationService(permissionService, kiemTraTinAdapter,
                diemGoiYRepository, leaseRepo, thuatToanTinhDiem, fixedClock, random);
        var first = service.layGoiY("valid-cookie", new GoiYQueryRequest(
                new BigDecimal("10.70"), new BigDecimal("106.60"), null, null, null, null, null, 10));
        var second = service.layGoiY("valid-cookie", new GoiYQueryRequest(
                new BigDecimal("10.90"), new BigDecimal("106.80"), null, null, null, null, null, 10));

        assertEquals(nearA, first.goiYTuNhien().getFirst().tinId());
        assertEquals(nearB, second.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("Review Điểm 7: GPS ngoài miền, thiếu 1 trục tọa độ, hoặc khoảng giá âm/đảo cận trả 400 DU_LIEU_KHONG_HOP_LE")
    void testTieuChiSaiTra400DuLieuKhongHopLe() {
        var ex1 = assertThrows(com.realestates.backend.auth.exception.AuthValidationException.class,
                () -> goiYApplicationService.layGoiY(null, new GoiYQueryRequest(
                        new BigDecimal("1e1000"), new BigDecimal("106.7"), null, null, null, null, null, 10)));
        assertEquals("DU_LIEU_KHONG_HOP_LE", ex1.getMaLoi());

        var ex2 = assertThrows(com.realestates.backend.auth.exception.AuthValidationException.class,
                () -> goiYApplicationService.layGoiY(null, new GoiYQueryRequest(
                        new BigDecimal("10.7"), null, null, null, null, null, null, 10)));
        assertEquals("DU_LIEU_KHONG_HOP_LE", ex2.getMaLoi());

        var ex3 = assertThrows(com.realestates.backend.auth.exception.AuthValidationException.class,
                () -> goiYApplicationService.layGoiY(null, new GoiYQueryRequest(
                        null, null, null, null, new BigDecimal("5000000000"), new BigDecimal("1000000000"), null, 10)));
        assertEquals("DU_LIEU_KHONG_HOP_LE", ex3.getMaLoi());
    }

    @Test
    @DisplayName("Review Điểm 8: Có sẵn điểm nền, job lỗi vẫn kích hoạt fallback gần trước, mới sau")
    void testJobLoiVanDungFallbackDuCoDiemCu() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));
        UUID near = UUID.randomUUID();
        UUID far = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(near, UUID.randomUUID(), "Gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(far, UUID.randomUUID(), "Xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Can Gio", new ViTriToaDo(new BigDecimal("10.40"), new BigDecimal("106.90")),
                now, null, "da_duyet", "hoat_dong", false));

        // Kho điểm vẫn đọc được và tin xa có điểm cũ cao hơn
        diemGoiYRepository.save(new DiemGoiY(userId, near, new BigDecimal("20"), now.minusSeconds(120)));
        diemGoiYRepository.save(new DiemGoiY(userId, far, new BigDecimal("95"), now.minusSeconds(120)));

        var leaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        String t1 = leaseRepo.acquireLeaseToken(JobTinhDiemGoiYNenService.TEN_JOB, "w1",
                java.time.Duration.ofMinutes(2), now.minusSeconds(120)).orElseThrow();
        leaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, t1, now.minusSeconds(120));
        leaseRepo.recordFailure(JobTinhDiemGoiYNenService.TEN_JOB, t1, now.minusSeconds(30));

        GoiYApplicationService service = new GoiYApplicationService(permissionService, kiemTraTinAdapter,
                diemGoiYRepository, leaseRepo, thuatToanTinhDiem, fixedClock, random);
        GoiYResponse res = service.layGoiY("valid-cookie", new GoiYQueryRequest(null, null, null, null, null, null, null, 10));

        assertEquals(near, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("Review Điểm 4: Điểm công thức cũ (phienBanCongThuc=1) dùng fallback tự nhiên, không cộng GPS thêm lần nữa")
    void testDiemCongThucCuDungFallbackVaKhongCongGpsLanHai() {
        UUID near = UUID.randomUUID();
        UUID far = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(near, UUID.randomUUID(), "Gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", new ViTriToaDo(new BigDecimal("10.77"), new BigDecimal("106.70")),
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(far, UUID.randomUUID(), "Xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Can Gio", new ViTriToaDo(new BigDecimal("10.40"), new BigDecimal("106.90")),
                now, null, "da_duyet", "hoat_dong", false));

        // Điểm cũ (phienBanCongThuc=1) cho tin xa cao hơn tin gần
        diemGoiYRepository.save(new DiemGoiY(userId, near, new BigDecimal("20"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_CU));
        diemGoiYRepository.save(new DiemGoiY(userId, far, new BigDecimal("95"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_CU));

        GoiYResponse res = goiYApplicationService.layGoiY("valid-cookie", new GoiYQueryRequest(null, null, null, null, null, null, null, 10));

        assertEquals(near, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("Review 4: Một điểm công thức cũ của tin đã ẩn không kéo cả tài khoản về fallback")
    void testDiemCuCuaTinDaAnKhongKeoCaTaiKhoanVeFallback() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));
        UUID hidden = UUID.randomUUID();
        UUID near = UUID.randomUUID();
        UUID far = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(hidden, UUID.randomUUID(), "Tin đã ẩn", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_an", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(near, UUID.randomUUID(), "Gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", new ViTriToaDo(new BigDecimal("10.77"), new BigDecimal("106.70")),
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(far, UUID.randomUUID(), "Xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Can Gio", new ViTriToaDo(new BigDecimal("10.40"), new BigDecimal("106.90")),
                now, null, "da_duyet", "hoat_dong", false));

        // Tin đã ẩn vẫn còn điểm v1 cũ, nhưng các tin công khai đã có điểm v2 mới (far > near)
        diemGoiYRepository.save(new DiemGoiY(userId, hidden, new BigDecimal("88"), now.minusSeconds(300), DiemGoiY.PHIEN_BAN_CONG_THUC_CU));
        diemGoiYRepository.save(new DiemGoiY(userId, near, new BigDecimal("20"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_DOC_LAP_GPS));
        diemGoiYRepository.save(new DiemGoiY(userId, far, new BigDecimal("95"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_DOC_LAP_GPS));

        GoiYResponse res = goiYApplicationService.layGoiY("valid-cookie", new GoiYQueryRequest(null, null, null, null, null, null, null, 10));

        assertEquals(far, res.goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("PR28 P2: Một truy vấn BR-01 duy nhất kèm cờ tài trợ - đổi trạng thái sang có gói không trùng và không gọi truy vấn thứ 2")
    void testKhongGiaoNhauKhiTrangThaiGoiThayDoiGiuaHaiLanDoc() {
        UUID tinX = UUID.randomUUID();
        UUID ownerX = UUID.randomUUID();
        UUID tinThuong = UUID.randomUUID();
        ThongTinTinGoiY tinXTaiTro = new ThongTinTinGoiY(
                tinX, ownerX, "Tin X", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", true);
        ThongTinTinGoiY tinKhac = new ThongTinTinGoiY(
                tinThuong, UUID.randomUUID(), "Tin thường", "Mô tả", "ban", "can_ho",
                new BigDecimal("1200000000"), "vnd_tong", new BigDecimal("1200000000"), BigDecimal.ZERO,
                new BigDecimal("60"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now.minusSeconds(60), null, "da_duyet", "hoat_dong", false);

        var port = mock(com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.class);
        when(port.layDanhSachUngVienBR01KemCoTaiTro(any(), any())).thenReturn(List.of(tinXTaiTro, tinKhac));
        // Giả lập nếu code cũ gọi 2 truy vấn riêng thì kết quả sẽ lệch hoặc rỗng
        when(port.layDanhSachTinCongKhaiHopLe(any(), any())).thenReturn(List.of());
        when(port.layDanhSachTinTaiTroHopLe(any(), any())).thenReturn(List.of());

        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, port, diemGoiYRepository,
                thuatToanTinhDiem, fixedClock, new Random(1));

        GoiYResponse res = service.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 20));
        List<UUID> tuNhienIds = res.goiYTuNhien().stream()
                .map(com.realestates.backend.recommendation.dto.TinGoiYItemDto::tinId)
                .toList();
        List<UUID> taiTroIds = res.duocTaiTro().stream()
                .map(com.realestates.backend.recommendation.dto.TinGoiYItemDto::tinId)
                .toList();

        assertTrue(taiTroIds.contains(tinX));
        assertFalse(tuNhienIds.contains(tinX), "Tin đang tài trợ không được xuất hiện ở khu vực tự nhiên");
        assertTrue(tuNhienIds.contains(tinThuong));
        verify(port, times(1)).layDanhSachUngVienBR01KemCoTaiTro(any(), any());
        verify(port, never()).layDanhSachTinCongKhaiHopLe(any(), any());
        verify(port, never()).layDanhSachTinTaiTroHopLe(any(), any());
    }

    @Test
    @DisplayName("PR28 P2: Chiều ngược lại - tin hết hiệu lực tài trợ vẫn nằm ở gợi ý tự nhiên, không biến mất khỏi cả hai khu vực")
    void testKhongMatTinKhiGoiTaiTroHetHieuLucTrongCungMotTruyVan() {
        UUID tinX = UUID.randomUUID();
        UUID ownerX = UUID.randomUUID();
        ThongTinTinGoiY tinXHetTaiTro = new ThongTinTinGoiY(
                tinX, ownerX, "Tin X vừa hết gói", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false);

        var port = mock(com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.class);
        when(port.layDanhSachUngVienBR01KemCoTaiTro(any(), any())).thenReturn(List.of(tinXHetTaiTro));
        when(port.layDanhSachTinCongKhaiHopLe(any(), any())).thenReturn(List.of());
        when(port.layDanhSachTinTaiTroHopLe(any(), any())).thenReturn(List.of());

        GoiYApplicationService service = new GoiYApplicationService(
                permissionService, port, diemGoiYRepository,
                thuatToanTinhDiem, fixedClock, new Random(1));

        GoiYResponse res = service.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 20));
        List<UUID> tuNhienIds = res.goiYTuNhien().stream()
                .map(com.realestates.backend.recommendation.dto.TinGoiYItemDto::tinId)
                .toList();
        List<UUID> taiTroIds = res.duocTaiTro().stream()
                .map(com.realestates.backend.recommendation.dto.TinGoiYItemDto::tinId)
                .toList();

        assertTrue(tuNhienIds.contains(tinX), "Tin công khai hết tài trợ phải nằm trong gợi ý tự nhiên");
        assertFalse(taiTroIds.contains(tinX), "Tin hết tài trợ không được nằm trong khu vực tài trợ");
        verify(port, times(1)).layDanhSachUngVienBR01KemCoTaiTro(any(), any());
        verify(port, never()).layDanhSachTinCongKhaiHopLe(any(), any());
        verify(port, never()).layDanhSachTinTaiTroHopLe(any(), any());
    }

    @Test
    @DisplayName("PR28 P2: InMemoryAdapter trả cùng một kết quả nhất quán cho cả hai chiều đổi trạng thái gói")
    void testChuyenDoiTrangThaiTaiTroHaiChieuTrenInMemoryAdapter() {
        UUID tinX = UUID.randomUUID();
        UUID ownerX = UUID.randomUUID();
        ThongTinTinGoiY tinXThuong = new ThongTinTinGoiY(
                tinX, ownerX, "Tin X", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false);
        ThongTinTinGoiY tinXTaiTro = new ThongTinTinGoiY(
                tinX, ownerX, "Tin X", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", true);

        kiemTraTinAdapter.mockThemTin(tinXThuong);
        GoiYResponse lucThuong = goiYApplicationService.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 20));
        assertEquals(1, lucThuong.goiYTuNhien().size());
        assertTrue(lucThuong.duocTaiTro().isEmpty());

        // Chiều 1: thường -> tài trợ
        kiemTraTinAdapter.mockThemTin(tinXTaiTro);
        GoiYResponse lucTaiTro = goiYApplicationService.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 20));
        assertTrue(lucTaiTro.goiYTuNhien().isEmpty());
        assertEquals(1, lucTaiTro.duocTaiTro().size());

        // Chiều 2: tài trợ -> hết tài trợ (vẫn công khai BR-01)
        kiemTraTinAdapter.mockThemTin(tinXThuong);
        GoiYResponse lucHetTaiTro = goiYApplicationService.layGoiY(null, new GoiYQueryRequest(null, null, null, null, null, null, null, 20));
        assertEquals(1, lucHetTaiTro.goiYTuNhien().size());
        assertTrue(lucHetTaiTro.duocTaiTro().isEmpty());
    }

    @Test
    @DisplayName("PR30 P2-1: Instance A từng bật fallback cục bộ vẫn dùng được điểm mới khi worker B đã phục hồi checkpoint mới hơn")
    void testInstanceCuDungDiemMoiKhiWorkerKhacDaPhucHoiCheckpoint() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Tin gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Tin xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Cu Chi", new ViTriToaDo(new BigDecimal("11.0000"), new BigDecimal("106.5000")),
                now.minusSeconds(30), null, "da_duyet", "hoat_dong", false));
        diemGoiYRepository.saveAll(List.of(
                new DiemGoiY(userId, tinGan, new BigDecimal("10.00"), now),
                new DiemGoiY(userId, tinXa, new BigDecimal("99.00"), now)
        ));

        var sharedLeaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        String tokenB = sharedLeaseRepo.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "worker-b", java.time.Duration.ofMinutes(2), now.minusSeconds(30)).orElseThrow();
        sharedLeaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, tokenB, now.minusSeconds(30));

        TrangThaiJobGoiYPort trangThaiCucBoA = mock(TrangThaiJobGoiYPort.class);
        when(trangThaiCucBoA.isDangKichHoatFallback()).thenReturn(true);
        when(trangThaiCucBoA.getThoiDiemLoiGanNhat()).thenReturn(now.minusSeconds(120));

        TrangThaiJobGoiYPort trangThaiCucBoB = mock(TrangThaiJobGoiYPort.class);
        when(trangThaiCucBoB.isDangKichHoatFallback()).thenReturn(false);

        GoiYApplicationService apiOnA = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                sharedLeaseRepo, trangThaiCucBoA, thuatToanTinhDiem, fixedClock, random);
        GoiYApplicationService apiOnB = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                sharedLeaseRepo, trangThaiCucBoB, thuatToanTinhDiem, fixedClock, random);

        assertEquals(tinXa, apiOnB.layGoiY("valid-cookie", null).goiYTuNhien().getFirst().tinId());
        assertEquals(tinXa, apiOnA.layGoiY("valid-cookie", null).goiYTuNhien().getFirst().tinId(),
                "Instance A phải dùng điểm mới khi checkpoint dùng chung mới hơn thời điểm lỗi cục bộ");
    }

    @Test
    @DisplayName("PR30 P2-1: Khi kho checkpoint không đọc được, API kích hoạt fallback gần trước mới sau")
    void testFallbackKhiKhoCheckpointKhongDocDuoc() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Tin gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Tin xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Cu Chi", new ViTriToaDo(new BigDecimal("11.0000"), new BigDecimal("106.5000")),
                now.minusSeconds(30), null, "da_duyet", "hoat_dong", false));
        diemGoiYRepository.saveAll(List.of(
                new DiemGoiY(userId, tinGan, new BigDecimal("10.00"), now),
                new DiemGoiY(userId, tinXa, new BigDecimal("99.00"), now)
        ));

        var brokenLeaseRepo = mock(com.realestates.backend.recommendation.domain.JobLeaseRepository.class);
        when(brokenLeaseRepo.findLastProcessedAt(any())).thenThrow(new RuntimeException("Không đọc được checkpoint"));

        GoiYApplicationService serviceWithBrokenCheckpoint = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                brokenLeaseRepo, null, thuatToanTinhDiem, fixedClock, random);

        assertEquals(tinGan, serviceWithBrokenCheckpoint.layGoiY("valid-cookie", null).goiYTuNhien().getFirst().tinId());
    }

    @Test
    @DisplayName("PR30 P2-2: API dùng điểm nền tại đúng biên 5 phút và chuyển fallback khi checkpoint cũ hơn 5 phút")
    void testDungDiemNenTaiBien5PhutVaFallbackKhiQua5Phut() {
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principal));

        UUID tinGan = UUID.randomUUID();
        UUID tinXa = UUID.randomUUID();
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinGan, UUID.randomUUID(), "Tin gần", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Quan 1", ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                now, null, "da_duyet", "hoat_dong", false));
        kiemTraTinAdapter.mockThemTin(new ThongTinTinGoiY(
                tinXa, UUID.randomUUID(), "Tin xa", "Mô tả", "ban", "can_ho",
                new BigDecimal("1000000000"), "vnd_tong", new BigDecimal("1000000000"), BigDecimal.ZERO,
                new BigDecimal("50"), "Địa chỉ", "Cu Chi", new ViTriToaDo(new BigDecimal("11.0000"), new BigDecimal("106.5000")),
                now.minusSeconds(30), null, "da_duyet", "hoat_dong", false));

        var leaseRepo = new com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository();
        GoiYApplicationService apiService = new GoiYApplicationService(
                permissionService, kiemTraTinAdapter, diemGoiYRepository,
                leaseRepo, null, thuatToanTinhDiem, fixedClock, random);

        // Tại đúng biên 5 phút: vẫn dùng điểm nền (tinXa đứng đầu)
        Instant atBoundary = now.minus(java.time.Duration.ofMinutes(5));
        diemGoiYRepository.saveAll(List.of(
                new DiemGoiY(userId, tinGan, new BigDecimal("10.00"), atBoundary),
                new DiemGoiY(userId, tinXa, new BigDecimal("99.00"), atBoundary)
        ));
        String token = leaseRepo.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "worker-1", java.time.Duration.ofMinutes(2), atBoundary).orElseThrow();
        leaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, atBoundary);
        assertEquals(tinXa, apiService.layGoiY("valid-cookie", null).goiYTuNhien().getFirst().tinId(),
                "Tại đúng biên 5 phút phải vẫn dùng điểm nền");

        // Sau biên 5 phút (6 phút): kích hoạt fallback gần trước mới sau (tinGan đứng đầu)
        Instant pastBoundary = now.minus(java.time.Duration.ofMinutes(6));
        diemGoiYRepository.saveAll(List.of(
                new DiemGoiY(userId, tinGan, new BigDecimal("10.00"), pastBoundary),
                new DiemGoiY(userId, tinXa, new BigDecimal("99.00"), pastBoundary)
        ));
        leaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, pastBoundary);
        assertEquals(tinGan, apiService.layGoiY("valid-cookie", null).goiYTuNhien().getFirst().tinId(),
                "Khi checkpoint cũ hơn 5 phút phải chuyển sang fallback gần trước mới sau");
    }
}
