package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import java.util.Objects;

/**
 * Thông tin định danh nhà cung cấp cổng thanh toán và trạng thái OPEN-01.
 */
public record ThongTinNhaCungCapCong(
        String maNhaCungCap,
        String tenHienThi,
        CheDoCongThanhToan cheDo,
        boolean laMoPhong,
        String nhanMoPhong,
        String ghiChuTrangThaiOpen01
) {
    public ThongTinNhaCungCapCong {
        if (maNhaCungCap == null || maNhaCungCap.isBlank()) {
            throw new IllegalArgumentException("maNhaCungCap không được để trống.");
        }
        if (tenHienThi == null || tenHienThi.isBlank()) {
            throw new IllegalArgumentException("tenHienThi không được để trống.");
        }
        Objects.requireNonNull(cheDo, "cheDo không được null");
        if (laMoPhong && (nhanMoPhong == null || !nhanMoPhong.contains("[MÔ PHỎNG]"))) {
            throw new IllegalArgumentException("Cổng thanh toán mô phỏng bắt buộc gắn nhãn [MÔ PHỎNG].");
        }
    }
}
