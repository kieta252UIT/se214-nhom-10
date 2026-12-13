package com.realestates.backend.complaint.dto;

import java.util.List;
import java.util.UUID;

/**
 * Yêu cầu gửi hoặc gửi lại khiếu nại giao dịch (UC-12, S3-01, AC-12.1..12.3).
 * Khi gửi lại phiếu đã giải quyết, bắt buộc truyền {@code phieuTruocId} và {@code canCuBoSung}.
 */
public record GuiKhieuNaiRequest(
        UUID giaoDichGocId,
        String lyDo,
        List<UUID> anhBangChungIds,
        UUID phieuTruocId,
        String canCuBoSung
) {
}
