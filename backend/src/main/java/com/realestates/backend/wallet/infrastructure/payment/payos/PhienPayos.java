package com.realestates.backend.wallet.infrastructure.payment.payos;

import java.time.Instant;

/**
 * Một link thanh toán payOS ứng với một yêu cầu nạp ví, kèm kết quả cuối cùng payOS đã báo.
 * Sổ này do adapter payOS tự giữ, tách khỏi sổ giao dịch ví, và là nguồn cho đối soát.
 */
public record PhienPayos(
        String maYeuCauNap,
        long orderCode,
        String paymentLinkId,
        String urlThanhToan,
        long soTienVnd,
        Instant taoLuc,
        Instant hanThanhToan,
        String trangThai,
        Long soTienDaThuVnd,
        Instant thuTienLuc,
        boolean daNhanWebhook
) {
    public static final String CHO_THANH_TOAN = "cho_thanh_toan";
    public static final String THANH_CONG = "thanh_cong";
    public static final String DA_HUY = "da_huy";

    public boolean daKetThuc() {
        return !CHO_THANH_TOAN.equals(trangThai);
    }

    public boolean thanhCong() {
        return THANH_CONG.equals(trangThai);
    }
}
