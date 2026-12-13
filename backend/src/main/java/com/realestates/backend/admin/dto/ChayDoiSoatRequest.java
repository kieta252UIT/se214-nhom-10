package com.realestates.backend.admin.dto;

import java.time.LocalDate;

/** Yêu cầu chạy đối soát thủ công theo kỳ ngày Asia/Ho_Chi_Minh (UC-22, AC-13.1). */
public record ChayDoiSoatRequest(
        LocalDate tuNgay,
        LocalDate denNgay,
        String ghiChu
) {
}
