package com.realestates.backend.wallet.domain.payment;

/**
 * Nguồn gốc thông tin xác nhận thanh toán (SRS 3.1 UC-10, AC-11.2, S3-02).
 * Tuyệt đối KHÔNG dùng redirect URL hay dữ liệu client tự khai làm nguồn cộng tiền.
 */
public enum NguonXacNhanThanhToan {
    WEBHOOK_CONG_THANH_TOAN("webhook_cong_thanh_toan", true),
    TRA_CUU_TRUC_TIEP_CONG("tra_cuu_truc_tiep_cong", true),
    REDIRECT_URL_CLIENT("redirect_url_client", false),
    DU_LIEU_CLIENT_TU_KHAI("du_lieu_client_tu_khai", false);

    private final String ma;
    private final boolean dangTinCay;

    NguonXacNhanThanhToan(String ma, boolean dangTinCay) {
        this.ma = ma;
        this.dangTinCay = dangTinCay;
    }

    public String getMa() {
        return ma;
    }

    /**
     * Chỉ nguồn server-to-server do cổng gửi qua webhook có chữ ký hoặc server chủ động tra cứu trực tiếp cổng
     * mới được phép tham gia luồng xác nhận cộng tiền.
     */
    public boolean laNguonDangTinCay() {
        return dangTinCay;
    }
}
