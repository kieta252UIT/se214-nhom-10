package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Kết quả tạo hoặc tra cứu phiên thanh toán tại cổng (UC-10, S3-02).
 * Khi cổng là mô phỏng, {@code laMoPhong = true} và {@code nhanHienThi} bắt buộc chứa nhãn {@code [MÔ PHỎNG]}.
 */
public record KetQuaPhienThanhToan(
        String maPhienCong,
        String maYeuCauNap,
        String maYDinh,
        BigDecimal soTienVnd,
        String donViTienTe,
        Instant hanThanhToan,
        String urlThanhToan,
        String maNhaCungCap,
        CheDoCongThanhToan cheDo,
        boolean laMoPhong,
        String nhanHienThi,
        boolean phatLaiPhienCu
) {
    public KetQuaPhienThanhToan {
        if (maPhienCong == null || maPhienCong.isBlank()) {
            throw new IllegalArgumentException("maPhienCong không được để trống.");
        }
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        if (maYDinh == null || maYDinh.isBlank()) {
            throw new IllegalArgumentException("maYDinh không được để trống.");
        }
        Objects.requireNonNull(soTienVnd, "soTienVnd không được null");
        Objects.requireNonNull(hanThanhToan, "hanThanhToan không được null");
        Objects.requireNonNull(cheDo, "cheDo không được null");
        if (laMoPhong && (nhanHienThi == null || !nhanHienThi.contains("[MÔ PHỎNG]"))) {
            throw new IllegalArgumentException("Phiên thanh toán mô phỏng bắt buộc gắn nhãn [MÔ PHỎNG].");
        }
    }
}
