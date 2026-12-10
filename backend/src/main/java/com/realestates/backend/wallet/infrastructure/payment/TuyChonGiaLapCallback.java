package com.realestates.backend.wallet.infrastructure.payment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Tham số tùy chỉnh tùy chọn khi tạo callback giả lập phục vụ kiểm thử biên và kiểm thử tích hợp (S3-02, S3-06).
 */
public record TuyChonGiaLapCallback(
        Instant thoiDiemThanhToanTaiCong,
        Instant thoiDiemKyCallback,
        String maThuTienCongTuyChinh,
        String maYeuCauNapGia,
        BigDecimal soTienGia,
        String donViTienTeGia,
        String maLoiCong,
        String maSuKienWebhookTuyChinh
) {
    public static TuyChonGiaLapCallback macDinh() {
        return new TuyChonGiaLapCallback(null, null, null, null, null, null, null, null);
    }
}
