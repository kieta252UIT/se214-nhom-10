package com.realestates.backend.admin.dto;

import java.util.UUID;

/**
 * Yêu cầu Admin điều chỉnh cộng/trừ số dư ví (UC-24, S3-01, AC-14.1..14.3).
 * Nếu {@code laBuThietHai == true}, bắt buộc truyền {@code giaoDichGocId} để liên kết tính vào phần đã bù (FR-13).
 */
public record DieuChinhViRequest(
        String chieuBienDong,
        Long soTienVnd,
        String lyDo,
        Boolean laBuThietHai,
        UUID giaoDichGocId
) {
    public boolean isLaBuThietHai() {
        return laBuThietHai != null && laBuThietHai;
    }
}
