package com.realestates.backend.recommendation.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.dto.GhiNhanTuongTacRequest;
import com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TuongTacApplicationServiceTest {

    private CurrentPermissionAndCsrfService permissionService;
    private LichSuXemRepository lichSuXemRepository;
    private KiemTraTinChoGoiYPort kiemTraTinPort;
    private Clock fixedClock;

    private TuongTacApplicationService tuongTacService;

    private final Instant now = Instant.parse("2026-11-24T10:00:00Z");
    private UUID userId;
    private PrincipalPhienHienTai principalNguoiDung;
    private PrincipalPhienHienTai principalKdv;
    private PrincipalPhienHienTai principalQtv;

    @BeforeEach
    void setUp() {
        permissionService = mock(CurrentPermissionAndCsrfService.class);
        lichSuXemRepository = spy(new InMemoryLichSuXemRepository());
        kiemTraTinPort = mock(KiemTraTinChoGoiYPort.class);
        fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        tuongTacService = new TuongTacApplicationService(
                permissionService,
                lichSuXemRepository,
                kiemTraTinPort,
                fixedClock
        );

        userId = UUID.randomUUID();
        principalNguoiDung = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                userId,
                "cookie_hash_user",
                "user@example.com",
                "Nguyen Van A",
                "0901234567",
                VaiTroTaiKhoan.NGUOI_DUNG,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );

        principalKdv = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "cookie_hash_kdv",
                "kdv@example.com",
                "Kiem Duyet Vien",
                "0909999999",
                VaiTroTaiKhoan.KIEM_DUYET_VIEN,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );

        principalQtv = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "cookie_hash_qtv",
                "admin@example.com",
                "Quan Tri Vien",
                "0908888888",
                VaiTroTaiKhoan.QUAN_TRI_VIEN,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );
    }

    @Test
    @DisplayName("Review Point 2: Khách xem tin công khai hợp lệ -> không lưu vào CSDL lich_su_xem, trả về false")
    void testTuongTac_KhachVangLai_TinCongKhai_KhongGhiDB() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(null)).thenReturn(Optional.empty());

        boolean ketQua = tuongTacService.ghiNhanTuongTac(null, tinId);

        assertFalse(ketQua, "Khách xem tin công khai phải trả về false");
        verify(lichSuXemRepository, never()).save(any(LichSuXem.class));
    }

    @Test
    @DisplayName("Review Point 2: Người dùng đăng nhập hợp lệ xem tin -> lưu lịch sử vào CSDL, trả về true")
    void testTuongTac_NguoiDungDangNhap_TinCongKhai_GhiNhanVaoDB() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principalNguoiDung));

        boolean ketQua = tuongTacService.ghiNhanTuongTac("valid-cookie", tinId);

        assertTrue(ketQua, "Người dùng đăng nhập phải trả về true");
        verify(lichSuXemRepository, times(1)).save(any(LichSuXem.class));

        var lichSu = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, lichSu.size());
        assertEquals(tinId, lichSu.getFirst().tinId());
        assertEquals(userId, lichSu.getFirst().taiKhoanId());
        assertEquals(now, lichSu.getFirst().thoiDiemXem());
    }

    @Test
    @DisplayName("Review Point 2: KDV (Kiểm duyệt viên) xem tin -> không lưu vào CSDL lich_su_xem, trả về false")
    void testTuongTac_KiemDuyetVien_KhongGhiDB() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("kdv-cookie"))
                .thenReturn(Optional.of(principalKdv));

        boolean ketQua = tuongTacService.ghiNhanTuongTac("kdv-cookie", tinId);

        assertFalse(ketQua, "KDV xem tin không được ghi nhận lịch sử tương tác");
        verify(lichSuXemRepository, never()).save(any(LichSuXem.class));
        assertTrue(lichSuXemRepository.findByTaiKhoanId(principalKdv.getTaiKhoanId()).isEmpty());
    }

    @Test
    @DisplayName("Review Point 2: QTV (Quản trị viên) xem tin -> không lưu vào CSDL lich_su_xem, trả về false")
    void testTuongTac_QuanTriVien_KhongGhiDB() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("qtv-cookie"))
                .thenReturn(Optional.of(principalQtv));

        boolean ketQua = tuongTacService.ghiNhanTuongTac("qtv-cookie", tinId);

        assertFalse(ketQua, "QTV xem tin không được ghi nhận lịch sử tương tác");
        verify(lichSuXemRepository, never()).save(any(LichSuXem.class));
        assertTrue(lichSuXemRepository.findByTaiKhoanId(principalQtv.getTaiKhoanId()).isEmpty());
    }

    @Test
    @DisplayName("Quyền Người dùng nhưng bị khóa hoặc chưa xác minh email -> không ghi vào CSDL lich_su_xem")
    void testTuongTac_NguoiDungKhongHopLe_KhongGhiDB() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinId, now)).thenReturn(true);

        // Trường hợp 1: Tài khoản bị khóa
        PrincipalPhienHienTai userBiKhoa = new PrincipalPhienHienTai(
                UUID.randomUUID(), userId, "h", "u@ex.com", "User", "090",
                VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.BI_KHOA, true, 0L
        );
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("locked-cookie"))
                .thenReturn(Optional.of(userBiKhoa));
        assertFalse(tuongTacService.ghiNhanTuongTac("locked-cookie", tinId));

        // Trường hợp 2: Tài khoản chưa xác minh email
        PrincipalPhienHienTai userChuaXacMinh = new PrincipalPhienHienTai(
                UUID.randomUUID(), userId, "h", "u@ex.com", "User", "090",
                VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, false, 0L
        );
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("unverified-cookie"))
                .thenReturn(Optional.of(userChuaXacMinh));
        assertFalse(tuongTacService.ghiNhanTuongTac("unverified-cookie", tinId));

        verify(lichSuXemRepository, never()).save(any(LichSuXem.class));
    }

    @Test
    @DisplayName("BR-01: Tin không công khai hợp lệ (bị gỡ hoặc chủ bị khóa) -> ném ListingNotFoundException")
    void testTuongTac_TinKhongCongKhaiHoacKhongTonTai_NemListingNotFoundException() {
        UUID tinBiGoId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(tinBiGoId, now)).thenReturn(false);

        assertThrows(ListingNotFoundException.class, () ->
                tuongTacService.ghiNhanTuongTac("valid-cookie", tinBiGoId)
        );

        verify(lichSuXemRepository, never()).save(any(LichSuXem.class));
    }

    @Test
    @DisplayName("Review Point 3 / TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày (giờ VN) -> chỉ ghi 1 dòng")
    void testTS2_09_CungTaiKhoanXemCungTinNhieuLanTrongNgay_ChiGhiMotDong() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any(Instant.class))).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principalNguoiDung));

        // Lần 1: Xem lúc 08:00 sáng giờ VN (01:00 UTC) ngày 24/11/2026
        Instant lan1 = Instant.parse("2026-11-24T01:00:00Z");
        TuongTacApplicationService serviceLan1 = new TuongTacApplicationService(
                permissionService, lichSuXemRepository, kiemTraTinPort,
                Clock.fixed(lan1, ZoneOffset.UTC)
        );
        assertTrue(serviceLan1.ghiNhanTuongTac("valid-cookie", tinId));

        // Lần 2: Xem lúc 15:30 chiều giờ VN (08:30 UTC) cùng ngày 24/11/2026
        Instant lan2 = Instant.parse("2026-11-24T08:30:00Z");
        TuongTacApplicationService serviceLan2 = new TuongTacApplicationService(
                permissionService, lichSuXemRepository, kiemTraTinPort,
                Clock.fixed(lan2, ZoneOffset.UTC)
        );
        assertTrue(serviceLan2.ghiNhanTuongTac("valid-cookie", tinId));

        // Lần 3: Xem lúc 23:00 tối giờ VN (16:00 UTC) cùng ngày 24/11/2026
        Instant lan3 = Instant.parse("2026-11-24T16:00:00Z");
        TuongTacApplicationService serviceLan3 = new TuongTacApplicationService(
                permissionService, lichSuXemRepository, kiemTraTinPort,
                Clock.fixed(lan3, ZoneOffset.UTC)
        );
        assertTrue(serviceLan3.ghiNhanTuongTac("valid-cookie", tinId));

        // Kiểm tra trong CSDL: Chỉ có đúng 1 dòng được lưu
        var danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSach.size(), "Cùng tài khoản xem cùng tin nhiều lần trong 1 ngày theo giờ VN chỉ ghi 1 dòng");
    }

    @Test
    @DisplayName("Review Point 3 / TS2-09: Hai lượt qua nửa đêm theo giờ Việt Nam -> ghi 2 dòng cho 2 ngày")
    void testTS2_09_HaiLuotQuaNuaDem_GhiHaiDong() {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any(Instant.class))).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principalNguoiDung));

        // Lượt 1: 23:59:00 ngày 24/11/2026 giờ VN (16:59:00 UTC) -> ngày VN là 2026-11-24
        Instant truocNuaDem = Instant.parse("2026-11-24T16:59:00Z");
        TuongTacApplicationService serviceTruoc = new TuongTacApplicationService(
                permissionService, lichSuXemRepository, kiemTraTinPort,
                Clock.fixed(truocNuaDem, ZoneOffset.UTC)
        );
        assertTrue(serviceTruoc.ghiNhanTuongTac("valid-cookie", tinId));

        // Lượt 2: 00:01:00 ngày 25/11/2026 giờ VN (17:01:00 UTC) -> ngày VN là 2026-11-25
        Instant sauNuaDem = Instant.parse("2026-11-24T17:01:00Z");
        TuongTacApplicationService serviceSau = new TuongTacApplicationService(
                permissionService, lichSuXemRepository, kiemTraTinPort,
                Clock.fixed(sauNuaDem, ZoneOffset.UTC)
        );
        assertTrue(serviceSau.ghiNhanTuongTac("valid-cookie", tinId));

        // Kiểm tra trong CSDL: Phải có đủ 2 dòng cho 2 ngày khác nhau theo giờ Việt Nam
        var danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(2, danhSach.size(), "Hai lượt xem qua nửa đêm theo giờ VN phải ghi nhận 2 dòng");
        assertEquals("2026-11-24", danhSach.get(0).ngayXem().toString());
        assertEquals("2026-11-25", danhSach.get(1).ngayXem().toString());
    }

    @Test
    @DisplayName("Review Point 3 / TS2-09: Hai request đồng thời từ cùng tài khoản xem cùng tin -> chỉ ghi 1 dòng duy nhất")
    void testTS2_09_HaiRequestDongThoi_ChiGhiMotDong() throws Exception {
        UUID tinId = UUID.randomUUID();
        when(kiemTraTinPort.kiemTraTinHopLeCongKhai(eq(tinId), any(Instant.class))).thenReturn(true);
        when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("valid-cookie"))
                .thenReturn(Optional.of(principalNguoiDung));

        int soLuongThreads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(soLuongThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(soLuongThreads);
        List<Boolean> ketQuaList = new ArrayList<>();

        for (int i = 0; i < soLuongThreads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    boolean res = tuongTacService.ghiNhanTuongTac("valid-cookie", tinId);
                    synchronized (ketQuaList) {
                        ketQuaList.add(res);
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        // Bắn đồng thời toàn bộ request
        startLatch.countDown();
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        // Mọi request đều trả về true
        assertEquals(soLuongThreads, ketQuaList.size());
        for (Boolean res : ketQuaList) {
            assertTrue(res);
        }

        // Nhưng trong CSDL chỉ có đúng 1 dòng duy nhất
        var danhSach = lichSuXemRepository.findByTaiKhoanId(userId);
        assertEquals(1, danhSach.size(), "Dù có nhiều request đồng thời, chỉ có đúng 1 dòng được lưu vào CSDL");
    }

    @Test
    @DisplayName("Xử lý lỗi: Ghi nhận tương tác bằng request DTO null hoặc tinId null -> ném Exception")
    void testTuongTac_RequestNull_NemNullPointerException() {
        assertThrows(NullPointerException.class, () ->
                tuongTacService.ghiNhanTuongTac("valid-cookie", (GhiNhanTuongTacRequest) null)
        );
        assertThrows(NullPointerException.class, () ->
                tuongTacService.ghiNhanTuongTac("valid-cookie", (UUID) null)
        );
    }
}
