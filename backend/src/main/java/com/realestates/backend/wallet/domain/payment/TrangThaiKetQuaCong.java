package com.realestates.backend.wallet.domain.payment;

import java.util.Locale;

/**
 * Trạng thái khoản thu do cổng thanh toán xác nhận (UC-10, state-giao-dich-nap.mmd).
 */
public enum TrangThaiKetQuaCong {
    THANH_CONG("thanh_cong"),
    THAT_BAI("that_bai"),
    DA_HUY("da_huy"),
    DANG_CHO("cho_thanh_toan");

    private final String ma;

    TrangThaiKetQuaCong(String ma) {
        this.ma = ma;
    }

    public String getMa() {
        return ma;
    }

    public static TrangThaiKetQuaCong tuMa(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Trạng thái kết quả cổng không được để trống.");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (TrangThaiKetQuaCong value : values()) {
            if (value.ma.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Trạng thái kết quả cổng không hợp lệ: " + raw);
    }
}
