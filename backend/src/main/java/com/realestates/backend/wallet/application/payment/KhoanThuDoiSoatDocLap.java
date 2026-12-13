package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Một dòng khoản thu trong bảng kê nguồn đối soát độc lập do cổng thanh toán xuất ra (UC-22, AC-13.1, AC-13.2).
 * Hoàn toàn tách biệt với bảng sổ giao dịch nội bộ {@code se214.giao_dich_vi}.
 */
public record KhoanThuDoiSoatDocLap(
        String maThuTienCong,
        String maYeuCauNap,
        String maPhienCong,
        BigDecimal soTienVnd,
        String donViTienTe,
        TrangThaiKetQuaCong trangThaiTaiCong,
        Instant thoiDiemThanhToanTaiCong,
        boolean daGuiCallback,
        boolean laMoPhong,
        String nhanNguon,
        String ghiChu
) {
    public KhoanThuDoiSoatDocLap {
        if (maThuTienCong == null || maThuTienCong.isBlank()) {
            throw new IllegalArgumentException("maThuTienCong không được để trống.");
        }
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        Objects.requireNonNull(soTienVnd, "soTienVnd không được null");
        if (donViTienTe == null || donViTienTe.isBlank()) {
            throw new IllegalArgumentException("donViTienTe không được để trống.");
        }
        Objects.requireNonNull(trangThaiTaiCong, "trangThaiTaiCong không được null");
        Objects.requireNonNull(thoiDiemThanhToanTaiCong, "thoiDiemThanhToanTaiCong không được null");
        if (laMoPhong && (nhanNguon == null || !nhanNguon.contains("[MÔ PHỎNG]"))) {
            throw new IllegalArgumentException("Dòng đối soát mô phỏng bắt buộc gắn nhãn [MÔ PHỎNG].");
        }
    }
}
