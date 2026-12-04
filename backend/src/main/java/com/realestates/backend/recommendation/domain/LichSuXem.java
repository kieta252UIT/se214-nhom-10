package com.realestates.backend.recommendation.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * Thực thể ghi nhận lịch sử tương tác (xem tin chi tiết) của người dùng.
 * Theo TS2-09: Ngày xem được tính theo múi giờ Việt Nam (Asia/Ho_Chi_Minh) để khử trùng lặp.
 */
public record LichSuXem(
        UUID id,
        UUID taiKhoanId,
        UUID tinId,
        Instant thoiDiemXem,
        LocalDate ngayXem
) {
    public static final ZoneId MUI_GIO_VIET_NAM = ZoneId.of("Asia/Ho_Chi_Minh");

    public LichSuXem {
        Objects.requireNonNull(id, "id không được null");
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        Objects.requireNonNull(tinId, "tinId không được null");
        Objects.requireNonNull(thoiDiemXem, "thoiDiemXem không được null");
        if (ngayXem == null) {
            ngayXem = thoiDiemXem.atZone(MUI_GIO_VIET_NAM).toLocalDate();
        }
    }

    public LichSuXem(UUID id, UUID taiKhoanId, UUID tinId, Instant thoiDiemXem) {
        this(id, taiKhoanId, tinId, thoiDiemXem, thoiDiemXem.atZone(MUI_GIO_VIET_NAM).toLocalDate());
    }

    public static LichSuXem taoMoi(UUID taiKhoanId, UUID tinId, Instant now) {
        return new LichSuXem(UUID.randomUUID(), taiKhoanId, tinId, now, now.atZone(MUI_GIO_VIET_NAM).toLocalDate());
    }
}
