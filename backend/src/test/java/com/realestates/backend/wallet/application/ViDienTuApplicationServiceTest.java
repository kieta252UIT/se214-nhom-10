package com.realestates.backend.wallet.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.dto.ViDienTuResponse;
import com.realestates.backend.wallet.exception.TestBalanceSeedDisabledException;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ViDienTuApplicationServiceTest {

    private CurrentPermissionAndCsrfService permissionAndCsrfService;
    private InMemoryViDienTuRepository viDienTuRepository;
    private InMemoryGiaoDichViRepository giaoDichViRepository;
    private Clock fixedClock;
    private ViDienTuApplicationService viDienTuApplicationService;

    private UUID userId;
    private PrincipalPhienHienTai principal;

    @BeforeEach
    void setUp() {
        permissionAndCsrfService = mock(CurrentPermissionAndCsrfService.class);
        viDienTuRepository = new InMemoryViDienTuRepository();
        giaoDichViRepository = new InMemoryGiaoDichViRepository();
        fixedClock = Clock.fixed(Instant.parse("2026-11-22T10:00:00Z"), ZoneOffset.UTC);

        viDienTuApplicationService = new ViDienTuApplicationService(
                permissionAndCsrfService,
                viDienTuRepository,
                giaoDichViRepository,
                fixedClock,
                true
        );

        userId = UUID.randomUUID();
        principal = new PrincipalPhienHienTai(
                UUID.randomUUID(),
                userId,
                "cookie_hash",
                "test@example.com",
                "Nguyễn Văn A",
                "0901234567",
                VaiTroTaiKhoan.NGUOI_DUNG,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );
    }

    @Test
    void testLayViCuaToi_KhoiTaoTuDongNeuChuaCo() {
        when(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai("valid-cookie")).thenReturn(principal);

        ViDienTuResponse response = viDienTuApplicationService.layViCuaToi("valid-cookie");

        assertNotNull(response);
        assertEquals(userId, response.taiKhoanId());
        assertEquals(BigDecimal.ZERO, response.soDuVnd());
        assertTrue(response.giaoDichGanDay().isEmpty());
    }

    @Test
    void testKhoiTaoSoDuThuNhatQuan_VaKiemToanKhopSoDu() {
        BigDecimal soTienKhoiTao = new BigDecimal("200000");
        ViDienTu vi = viDienTuApplicationService.khoiTaoSoDuThuNhatQuan(userId, soTienKhoiTao, "Số dư ban đầu để kiểm thử");

        assertEquals(soTienKhoiTao, vi.soDuVnd());

        // Kiểm toán số dư khớp sổ giao dịch
        boolean nhatQuan = viDienTuApplicationService.kiemToanNhatQuanSoDu(vi.id());
        assertTrue(nhatQuan, "Số dư ví phải bằng tổng các bút toán trong sổ cái");

        // Gọi lại lấy ví qua cookie
        when(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai("valid-cookie")).thenReturn(principal);
        ViDienTuResponse response = viDienTuApplicationService.layViCuaToi("valid-cookie");

        assertEquals(soTienKhoiTao, response.soDuVnd());
        assertEquals(1, response.giaoDichGanDay().size());
        assertEquals("cong", response.giaoDichGanDay().getFirst().chieuBienDong());
        assertEquals(soTienKhoiTao, response.giaoDichGanDay().getFirst().soTien());
    }

    @Test
    void testKhoiTaoSoDuThuQuaCookie_KhiChoPhepMoPhongKiemThu() {
        when(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai("valid-cookie")).thenReturn(principal);
        ViDienTuResponse response = viDienTuApplicationService.khoiTaoSoDuThu("valid-cookie", new BigDecimal("500000"), "Nạp số dư thử nghiệm");

        assertEquals(new BigDecimal("500000"), response.soDuVnd());
        assertEquals(1, response.giaoDichGanDay().size());
        assertEquals("khoi_tao_thu_nghiem", response.giaoDichGanDay().getFirst().loai());
        assertEquals("cong", response.giaoDichGanDay().getFirst().chieuBienDong());
        assertEquals(new BigDecimal("500000"), response.giaoDichGanDay().getFirst().soTien());

        boolean nhatQuan = viDienTuApplicationService.kiemToanNhatQuanSoDu(response.viId());
        assertTrue(nhatQuan, "Số dư ví sau khi khởi tạo qua cookie phải nhất quán");
    }

    @Test
    @DisplayName("Review PR #21 Điểm 2: Chặn thao tác tự cộng số dư thử qua API trong cấu hình sản phẩm thông thường (allow-test-balance-seed=false)")
    void testKhoiTaoSoDuThuQuaCookie_BiChanTrongCauHinhThongThuong() {
        ViDienTuApplicationService prodService = new ViDienTuApplicationService(
                permissionAndCsrfService,
                viDienTuRepository,
                giaoDichViRepository
        );
        assertFalse(prodService.isAllowTestBalanceSeed(), "Cấu hình mặc định phải tắt quyền tự cộng số dư thử qua API");

        when(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai("valid-cookie")).thenReturn(principal);

        TestBalanceSeedDisabledException ex = assertThrows(
                TestBalanceSeedDisabledException.class,
                () -> prodService.khoiTaoSoDuThu("valid-cookie", new BigDecimal("500000"), "Cố tình tự nạp số dư")
        );
        assertEquals("KHONG_CHO_PHEP_KHOI_TAO_SO_DU_THU", ex.getMaLoi());
        assertTrue(viDienTuRepository.findByTaiKhoanId(userId).isEmpty(), "Không được tạo ví hoặc cộng tiền khi bị chặn");
    }

    @Test
    @DisplayName("Review Điểm 4: Hai lượt seed đồng thời ở in-memory giữ ví và sổ nhất quán")
    void testHaiLuotSeedDongThoiInMemoryNhatQuan() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<ViDienTu> f1 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return viDienTuApplicationService.khoiTaoSoDuThuNhatQuan(userId, new BigDecimal("100000"), "Seed 1");
            });
            Future<ViDienTu> f2 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return viDienTuApplicationService.khoiTaoSoDuThuNhatQuan(userId, new BigDecimal("100000"), "Seed 2");
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            f1.get(5, TimeUnit.SECONDS);
            f2.get(5, TimeUnit.SECONDS);
        }

        ViDienTu vi = viDienTuRepository.findByTaiKhoanId(userId).orElseThrow();
        assertEquals(0, new BigDecimal("200000").compareTo(vi.soDuVnd()));
        assertEquals(2, giaoDichViRepository.findByViId(vi.id()).size());
        assertTrue(viDienTuApplicationService.kiemToanNhatQuanSoDu(vi.id()));
    }

    @Test
    @DisplayName("Review Điểm 5: Chuẩn hóa số tiền seed về scale 0 và trả 400 cho số <= 0 hoặc có phần lẻ")
    void testChuanHoaVaKiemTraSoTienSeed() {
        when(permissionAndCsrfService.kiemTraPhienVaQuyenHienTai("valid-cookie")).thenReturn(principal);

        ViDienTuResponse normalized = viDienTuApplicationService.khoiTaoSoDuThu(
                "valid-cookie", new BigDecimal("500000.00"), "Số nguyên có .00");
        assertEquals(0, normalized.soDuVnd().scale());
        assertEquals(0, new BigDecimal("500000").compareTo(normalized.soDuVnd()));

        for (BigDecimal invalid : new BigDecimal[]{BigDecimal.ZERO, new BigDecimal("-1000"), new BigDecimal("100.5")}) {
            AuthValidationException ex = assertThrows(AuthValidationException.class,
                    () -> viDienTuApplicationService.khoiTaoSoDuThu("valid-cookie", invalid, "Sai số tiền"));
            assertEquals("DU_LIEU_KHONG_HOP_LE", ex.getMaLoi());
        }
    }
}
