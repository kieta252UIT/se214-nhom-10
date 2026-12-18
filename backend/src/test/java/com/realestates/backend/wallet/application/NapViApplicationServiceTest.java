package com.realestates.backend.wallet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.dto.TaoYeuCauNapViRequest;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryYeuCauNapViRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.CannotCreateTransactionException;

class NapViApplicationServiceTest {
    private static final String KEY = "deposit-concurrency";
    private static final String COOKIE = "test-cookie";
    private final UUID owner = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-12-12T10:00:00Z");
    private final CurrentPermissionAndCsrfService permissions = mock(CurrentPermissionAndCsrfService.class);
    private final TaiKhoanRepository accounts = mock(TaiKhoanRepository.class);
    private final CongThanhToanPort gateway = mock(CongThanhToanPort.class);
    private final InMemoryYeuCauNapViRepository deposits = new InMemoryYeuCauNapViRepository();
    private final InMemoryViDienTuRepository wallets = new InMemoryViDienTuRepository();
    private final InMemoryGiaoDichViRepository ledger = new InMemoryGiaoDichViRepository();

    @BeforeEach
    void setUp() {
        PrincipalPhienHienTai principal = mock(PrincipalPhienHienTai.class);
        when(principal.getTaiKhoanId()).thenReturn(owner);
        when(permissions.thucThiGhiCoKiemLaiQuyenTrongTransaction(
                eq(COOKIE), eq(ThaoTacNghiepVu.TAO_YEU_CAU_NAP_VI), isNull(), isNull(), anyMap(), any()))
                .thenAnswer(call -> call.<Function<PrincipalPhienHienTai, ?>>getArgument(5).apply(principal));
        when(gateway.thongTinNhaCungCap()).thenReturn(new ThongTinNhaCungCapCong(
                "sim", "Cổng mô phỏng", CheDoCongThanhToan.MO_PHONG, true, "[MÔ PHỎNG]", ""));
        when(gateway.daCauHinh()).thenReturn(true);
    }

    @Test
    void workerKhongDungLuotQuetKhiDatThuLaiGapTransactionException() {
        when(gateway.taoHoacTraCuuPhienThanhToan(any())).thenAnswer(call -> phien(call.getArgument(0)));
        var api = service(now);
        UUID dau = api.taoYeuCau(COOKIE, KEY, new TaoYeuCauNapViRequest(10000L, null)).yeuCau().id();
        UUID sau = api.taoYeuCau(COOKIE, KEY + "-2", new TaoYeuCauNapViRequest(20000L, null)).yeuCau().id();
        when(gateway.traCuuBangChungThuTien(any(), any())).thenThrow(new IllegalStateException("Cổng lỗi thử nghiệm"));
        var kho = spy(deposits);
        doThrow(new CannotCreateTransactionException("Mất kết nối thử nghiệm")).doCallRealMethod()
                .when(kho).capNhatThuLaiSau(any(), any());

        new NapViApplicationService(permissions, accounts, wallets, ledger, kho, gateway, null,
                Clock.fixed(now.plusSeconds(301), ZoneOffset.UTC)).dongYeuCauHetHan();

        verify(kho, times(2)).capNhatThuLaiSau(any(), any());
        assertThat(Stream.of(dau, sau).map(id -> deposits.findByIdForUpdate(id).orElseThrow().thuLaiSau()))
                .filteredOn(Objects::nonNull).hasSize(1);
    }

    @Test
    void phatLaiDongThoiKhongTaoThemPhienTrongKhiCongDangXuLy() throws Exception {
        var request = new TaoYeuCauNapViRequest(10000L, "/vi-tien");
        var congDaNhan = new CountDownLatch(1);
        var choCongTraVe = new CountDownLatch(1);
        when(gateway.taoHoacTraCuuPhienThanhToan(any())).thenAnswer(call -> {
            congDaNhan.countDown();
            assertThat(choCongTraVe.await(5, TimeUnit.SECONDS)).isTrue();
            return phien(call.getArgument(0));
        });
        var api = service(now);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var taoLanDau = executor.submit(() -> api.taoYeuCau(COOKIE, KEY, request));
            try {
                assertThat(congDaNhan.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> api.taoYeuCau(COOKIE, KEY, request))
                        .isInstanceOf(CongThanhToanKhongKhaDungException.class);
                assertThat(deposits.danhSach(owner, null, 0, 20).tongSo()).isEqualTo(1);
            } finally {
                choCongTraVe.countDown();
            }
            var dau = taoLanDau.get(5, TimeUnit.SECONDS);
            assertThat(dau.taoMoi()).isTrue();
            var phatLai = api.taoYeuCau(COOKIE, KEY, request);
            assertThat(phatLai.taoMoi()).isFalse();
            assertThat(phatLai.yeuCau()).isEqualTo(dau.yeuCau());
        }
        verify(gateway).taoHoacTraCuuPhienThanhToan(any());
    }

    @Test
    void loiKetNoiCongDuocBaoTamGianDoanVaGiaiPhongGiuCho() {
        var request = new TaoYeuCauNapViRequest(10000L, null);
        when(gateway.taoHoacTraCuuPhienThanhToan(any()))
                .thenThrow(new IllegalStateException("Lỗi kết nối thử nghiệm"))
                .thenAnswer(call -> phien(call.getArgument(0)));
        var api = service(now);
        assertThatThrownBy(() -> api.taoYeuCau(COOKIE, KEY, request))
                .isInstanceOfSatisfying(CongThanhToanKhongKhaDungException.class,
                        ex -> assertThat(ex.getMaLoi()).isEqualTo("CONG_THANH_TOAN_TAM_GIAN_DOAN"));
        var dat = deposits.findByViIdAndMaYDinh(wallets.findByTaiKhoanId(owner).orElseThrow().id(), KEY).orElseThrow();
        assertThat(dat.giuCho()).isNull();
        assertThat(api.taoYeuCau(COOKIE, KEY, request).yeuCau().id()).isEqualTo(dat.id());
    }

    @Test
    void giuChoHetHanCoTheTaoLaiPhienCungMaYeuCau() {
        var request = new TaoYeuCauNapViRequest(10000L, null);
        when(gateway.taoHoacTraCuuPhienThanhToan(any())).thenAnswer(call -> {
            throw new AssertionError("Giả lập tiến trình dừng trước khi ghi kết quả cổng");
        }).thenAnswer(call -> phien(call.getArgument(0)));
        assertThatThrownBy(() -> service(now).taoYeuCau(COOKIE, KEY, request)).isInstanceOf(AssertionError.class);
        UUID id = deposits.findByViIdAndMaYDinh(wallets.findByTaiKhoanId(owner).orElseThrow().id(), KEY).orElseThrow().id();

        var phatLai = service(now.plusSeconds(60)).taoYeuCau(COOKIE, KEY, request);
        assertThat(phatLai.yeuCau().id()).isEqualTo(id);
        assertThat(phatLai.yeuCau().maPhienCong()).isEqualTo("sim-session");
        assertThat(phatLai.yeuCau().soDuViHienTaiVnd()).isZero();
    }

    private NapViApplicationService service(Instant taiLuc) {
        return new NapViApplicationService(permissions, accounts, wallets, ledger, deposits,
                gateway, null, Clock.fixed(taiLuc, ZoneOffset.UTC));
    }

    private static KetQuaPhienThanhToan phien(YeuCauTaoPhienThanhToan y) {
        return new KetQuaPhienThanhToan("sim-session", y.maYeuCauNap(), y.maYDinh(), y.soTienVnd(),
                y.donViTienTe(), y.hanThanhToan(), "https://sim.test/pay", "sim",
                CheDoCongThanhToan.MO_PHONG, true, "[MÔ PHỎNG]", false);
    }
}
