package com.realestates.backend.recommendation.application;

import java.time.Instant;

/**
 * Port cung cấp thông tin trạng thái hoạt động của Job nền tính điểm gợi ý,
 * cho phép tầng đọc (GoiYApplicationService) nhận biết sự cố để kích hoạt
 * cơ chế Fallback hợp lệ ("Gần trước, mới sau") theo AC-03.2 & AC-03.3.
 */
public interface TrangThaiJobGoiYPort {

    /**
     * Kiểm tra xem Job nền có đang ở trạng thái lỗi và kích hoạt Fallback hay không.
     */
    boolean isDangKichHoatFallback();

    /**
     * Thời điểm xảy ra lỗi gần nhất (nếu có).
     */
    Instant getThoiDiemLoiGanNhat();

    /**
     * Thông điệp lỗi gần nhất (nếu có).
     */
    String getThongDiepLoiGanNhat();
}
