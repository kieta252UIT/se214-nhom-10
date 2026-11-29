package com.realestates.backend.admin.exception;

/** 409 cho các xung đột nghiệp vụ của nhánh Quản trị (S2-02 Bảng 1.1). */
public class AdminConflictException extends RuntimeException {

    public static final String MA_LOI_XUNG_DOT_MA_Y_DINH = "XUNG_DOT_MA_Y_DINH";
    public static final String MA_LOI_TRANG_THAI_KHONG_HOP_LE = "TRANG_THAI_KHONG_HOP_LE";
    public static final String MA_LOI_KHONG_THE_TU_HA_QUYEN = "KHONG_THE_TU_HA_QUYEN";
    public static final String MA_LOI_YEU_CAU_KHOA_DANG_CHO = "YEU_CAU_KHOA_DANG_CHO";
    public static final String MA_LOI_CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA = "CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA";
    public static final String MA_LOI_YEU_CAU_KHOA_DA_XU_LY = "YEU_CAU_KHOA_DA_XU_LY";
    public static final String MA_LOI_KHONG_THE_KHOA_TAI_KHOAN = "KHONG_THE_KHOA_TAI_KHOAN";

    private final String maLoi;

    public AdminConflictException(String maLoi, String message) {
        super(message);
        this.maLoi = maLoi;
    }

    public String getMaLoi() {
        return maLoi;
    }
}
