package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Bằng chứng khoản thu đã được xác minh từ nguồn chính thức của cổng thanh toán
 * (webhook có chữ ký hợp lệ hoặc tra cứu trực tiếp server-to-server).
 */
public record BangChungThuTienCong(
        String maThuTienCong,
        String maYeuCauNap,
        String maPhienCong,
        BigDecimal soTienVnd,
        String donViTienTe,
        TrangThaiKetQuaCong trangThaiTaiCong,
        Instant thoiDiemThanhToanTaiCong,
        String maLoiCong,
        String maNhaCungCap,
        CheDoCongThanhToan cheDo,
        boolean laMoPhong,
        String nhanMoPhong
) {
    public BangChungThuTienCong {
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        Objects.requireNonNull(soTienVnd, "soTienVnd không được null");
        Objects.requireNonNull(trangThaiTaiCong, "trangThaiTaiCong không được null");
        Objects.requireNonNull(cheDo, "cheDo không được null");
        if (laMoPhong && (nhanMoPhong == null || !nhanMoPhong.contains("[MÔ PHỎNG]"))) {
            throw new IllegalArgumentException("Bằng chứng từ cổng mô phỏng bắt buộc gắn nhãn [MÔ PHỎNG].");
        }
    }

    public DoiChieuKhoanThuNapVi.BangChungKhoanThuDaXacMinh toBangChungDoiChieu(NguonXacNhanThanhToan nguonXacNhan) {
        return new DoiChieuKhoanThuNapVi.BangChungKhoanThuDaXacMinh(
                nguonXacNhan,
                maYeuCauNap,
                maThuTienCong,
                soTienVnd,
                donViTienTe,
                trangThaiTaiCong,
                thoiDiemThanhToanTaiCong,
                maLoiCong,
                laMoPhong
        );
    }
}
