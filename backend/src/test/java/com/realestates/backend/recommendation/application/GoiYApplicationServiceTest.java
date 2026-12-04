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
}
