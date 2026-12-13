package com.realestates.backend.wallet.dto;

/**
 * Yêu cầu tạo phiên nạp tiền vào ví (UC-10, S3-01, AC-11.1).
 * {@code urlQuayLaiHienThi} chỉ phục vụ chuyển hướng UX; không dùng để cộng tiền.
 */
public record TaoYeuCauNapViRequest(
        Long soTienVnd,
        String urlQuayLaiHienThi
) {
}
