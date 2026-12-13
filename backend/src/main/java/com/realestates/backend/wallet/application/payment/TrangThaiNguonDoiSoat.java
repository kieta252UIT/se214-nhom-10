package com.realestates.backend.wallet.application.payment;

/**
 * Trạng thái sẵn sàng của nguồn đối soát độc lập từ cổng thanh toán (UC-22, AC-13.2).
 * Khi khác {@link #SAN_SANG}, tiến trình đối soát (S3-10) BẮT BUỘC ghi nhận {@code co_sai_lech},
 * tuyệt đối không được báo {@code khop_hoan_toan}.
 */
public enum TrangThaiNguonDoiSoat {
    SAN_SANG("san_sang"),
    THIEU_NGUON("thieu_nguon"),
    LOI_KET_NOI_CONG("loi_ket_noi_cong");

    private final String ma;

    TrangThaiNguonDoiSoat(String ma) {
        this.ma = ma;
    }

    public String getMa() {
        return ma;
    }

    public boolean coDuLieuHopLeDeDoiSoat() {
        return this == SAN_SANG;
    }
}
