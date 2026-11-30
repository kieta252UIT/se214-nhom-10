package com.realestates.backend.recommendation.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * Thực thể ghi nhận lịch sử tương tác (xem tin chi tiết) của người dùng.
 * Quy tắc TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam
 * (Asia/Ho_Chi_Minh / UTC+7) chỉ ghi nhận một dòng.
 */
public record LichSuXem(
        UUID id,
        UUID taiKhoanId,
        UUID tinId,
        Instant thoiDiemXem,
        LocalDate ngayXem
) {
    public static final ZoneId ZONE_VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    public LichSuXem {
        Objects.requireNonNull(id, "id không được null");
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        Objects.requireNonNull(tinId, "tinId không được null");
        Objects.requireNonNull(thoiDiemXem, "thoiDiemXem không được null");
        if (ngayXem == null) {
            ngayXem = thoiDiemXem.atZone(ZONE_VIETNAM).toLocalDate();
        }
    }

    public LichSuXem(UUID id, UUID taiKhoanId, UUID tinId, Instant thoiDiemXem) {
        this(id, taiKhoanId, tinId, thoiDiemXem, thoiDiemXem.atZone(ZONE_VIETNAM).toLocalDate());
    }

    public static LichSuXem taoMoi(UUID taiKhoanId, UUID tinId, Instant now) {
        return new LichSuXem(UUID.randomUUID(), taiKhoanId, tinId, now, now.atZone(ZONE_VIETNAM).toLocalDate());
    }
}
