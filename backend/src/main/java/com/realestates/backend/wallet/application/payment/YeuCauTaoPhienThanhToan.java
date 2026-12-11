package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Đầu vào tạo hoặc tra cứu phiên thanh toán nạp ví tại cổng (UC-10, seq-nap-tien.mmd).
 *
 * Lưu ý bảo mật (S3-02, AC-11.2):
 * {@code urlQuayLaiHienThi} chỉ dùng để chuyển hướng trình duyệt về trang hiển thị trạng thái chờ/tra cứu server;
 * tuyệt đối không dùng redirect URL hay tham số query client làm nguồn cộng tiền ví.
 */
public record YeuCauTaoPhienThanhToan(
        String maYeuCauNap,
        String maYDinh,
        UUID taiKhoanId,
        BigDecimal soTienVnd,
        String donViTienTe,
        Instant taoLuc,
        Instant hanThanhToan,
        String moTa,
        String urlQuayLaiHienThi
) {
    public YeuCauTaoPhienThanhToan {
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        if (maYDinh == null || maYDinh.isBlank()) {
            throw new IllegalArgumentException("maYDinh không được để trống.");
        }
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        if (!DoiChieuKhoanThuNapVi.laSoTienNapHopLe(soTienVnd)) {
            throw new IllegalArgumentException(
                    "Số tiền nạp phải là số nguyên VND từ 10.000 đến 10.000.000 và chia hết cho 10.000."
            );
        }
        soTienVnd = soTienVnd.stripTrailingZeros().setScale(0, RoundingMode.UNNECESSARY);
        if (donViTienTe == null || !DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN.equals(donViTienTe.trim())) {
            throw new IllegalArgumentException("Đơn vị tiền tệ nạp ví bắt buộc là VND.");
        }
        donViTienTe = DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN;
        Objects.requireNonNull(taoLuc, "taoLuc không được null");
        Objects.requireNonNull(hanThanhToan, "hanThanhToan không được null");
        if (!hanThanhToan.isAfter(taoLuc)) {
            throw new IllegalArgumentException("hanThanhToan phải lớn hơn thời điểm tạo yêu cầu nạp.");
        }
        maYeuCauNap = maYeuCauNap.trim();
        maYDinh = maYDinh.trim();
    }
}
