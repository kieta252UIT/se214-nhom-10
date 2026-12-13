package com.realestates.backend.complaint.dto;

import java.time.Instant;
import java.util.UUID;

/** Thông tin ảnh bằng chứng khiếu nại giao dịch (UC-12, AC-12.3). */
public record AnhBangChungKhieuNaiResponse(
        UUID id,
        String tenTepGoc,
        long kichThuocByte,
        String dinhDang,
        String urlNoiDung,
        Instant taoLuc
) {
}
