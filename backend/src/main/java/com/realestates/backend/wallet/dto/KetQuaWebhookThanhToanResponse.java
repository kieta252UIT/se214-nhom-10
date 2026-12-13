package com.realestates.backend.wallet.dto;

/**
 * Phản hồi tiếp nhận webhook callback từ cổng thanh toán (UC-10, S3-01, S3-02).
 */
public record KetQuaWebhookThanhToanResponse(
        boolean daTiepNhan,
        String hanhDong,
        String maYeuCauNap,
        String maThuTienCong,
        String trangThaiGiaoDich,
        boolean daGhiNhanTruocDo,
        boolean thanhToanQuaHan
) {
}
