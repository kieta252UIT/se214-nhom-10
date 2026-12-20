package com.realestates.backend.wallet.domain.payment;

/**
 * Mã lý do chuẩn khi từ chối thông báo callback hoặc khoản thu thanh toán (AC-11.2, S3-02).
 */
public enum LyDoTuChoiXacMinhCallback {
    NGUON_KHONG_DANG_TIN_CAY("NGUON_KHONG_DANG_TIN_CAY"),
    CONG_CHUA_CAU_HINH_BI_MAT("CONG_CHUA_CAU_HINH_BI_MAT"),
    THIEU_CHU_KY("THIEU_CHU_KY"),
    CHU_KY_KHONG_HOP_LE("CHU_KY_KHONG_HOP_LE"),
    THOI_DIEM_KY_KHONG_HOP_LE("THOI_DIEM_KY_KHONG_HOP_LE"),
    DU_LIEU_CALLBACK_KHONG_HOP_LE("DU_LIEU_CALLBACK_KHONG_HOP_LE"),
    SAI_MA_YEU_CAU_NAP("SAI_MA_YEU_CAU_NAP"),
    SAI_SO_TIEN_THANH_TOAN("SAI_SO_TIEN_THANH_TOAN"),
    SAI_DON_VI_TIEN_TE("SAI_DON_VI_TIEN_TE"),
    THIEU_MA_THU_TIEN_CONG("THIEU_MA_THU_TIEN_CONG"),
    THIEU_THOI_DIEM_THANH_TOAN("THIEU_THOI_DIEM_THANH_TOAN"),
    KHONG_TIM_THAY_BANG_CHUNG_CONG("KHONG_TIM_THAY_BANG_CHUNG_CONG"),
    KHOAN_THU_CONG_KHONG_KHOP("KHOAN_THU_CONG_KHONG_KHOP"),
    XUNG_DOT_MA_THU_TIEN("XUNG_DOT_MA_THU_TIEN"),
    /** Chữ ký hợp lệ nhưng sự kiện không phải khoản thu của hệ thống này: tiếp nhận rồi bỏ qua, không báo lỗi. */
    SU_KIEN_KHONG_LIEN_QUAN("SU_KIEN_KHONG_LIEN_QUAN");

    private final String maLoi;

    LyDoTuChoiXacMinhCallback(String maLoi) {
        this.maLoi = maLoi;
    }

    public String getMaLoi() {
        return maLoi;
    }
}
