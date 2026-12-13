package com.realestates.backend.wallet.domain.payment;

import java.util.Locale;

/**
 * Chế độ vận hành của cổng thanh toán (OPEN-01, S3-02).
 * Phân biệt tuyệt đối giữa cổng mô phỏng và cổng thực tế để không bao giờ
 * nhận nhầm dữ liệu mô phỏng là bằng chứng tiền thật.
 */
public enum CheDoCongThanhToan {
    MO_PHONG("mo_phong", "[MÔ PHỎNG]", true),
    SANDBOX_THAT("sandbox_that", "[SANDBOX]", false),
    SAN_XUAT_THAT("san_xuat_that", "", false);

    private final String ma;
    private final String nhanHienThi;
    private final boolean laMoPhong;

    CheDoCongThanhToan(String ma, String nhanHienThi, boolean laMoPhong) {
        this.ma = ma;
        this.nhanHienThi = nhanHienThi;
        this.laMoPhong = laMoPhong;
    }

    public String getMa() {
        return ma;
    }

    public String getNhanHienThi() {
        return nhanHienThi;
    }

    public boolean laMoPhong() {
        return laMoPhong;
    }

    public static CheDoCongThanhToan tuMa(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Chế độ cổng thanh toán không được để trống.");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (CheDoCongThanhToan value : values()) {
            if (value.ma.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Chế độ cổng thanh toán không hợp lệ: " + raw);
    }
}
