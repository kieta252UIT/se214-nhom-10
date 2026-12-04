package com.realestates.backend.recommendation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Thực thể Điểm gợi ý nền (Precomputed Score) cho cặp (taiKhoanId, tinId).
 */
public record DiemGoiY(
        UUID taiKhoanId,
        UUID tinId,
        BigDecimal diem,
        Instant capNhatLuc,
        int phienBanCongThuc
) {
    public static final int PHIEN_BAN_CONG_THUC_CU = 1;
    public static final int PHIEN_BAN_CONG_THUC_DOC_LAP_GPS = 2;

    public DiemGoiY {
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        Objects.requireNonNull(tinId, "tinId không được null");
        Objects.requireNonNull(diem, "diem không được null");
        Objects.requireNonNull(capNhatLuc, "capNhatLuc không được null");
        if (phienBanCongThuc < 1) {
            phienBanCongThuc = PHIEN_BAN_CONG_THUC_CU;
        }
    }

    public DiemGoiY(UUID taiKhoanId, UUID tinId, BigDecimal diem, Instant capNhatLuc) {
        this(taiKhoanId, tinId, diem, capNhatLuc, PHIEN_BAN_CONG_THUC_DOC_LAP_GPS);
    }

    public boolean laCongThucDocLapGps() {
        return phienBanCongThuc >= PHIEN_BAN_CONG_THUC_DOC_LAP_GPS;
    }
}
