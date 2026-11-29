package com.realestates.backend.admin.exception;

/** 404 KHONG_TIM_THAY cho tài khoản / phiếu khóa không tồn tại (che giấu sự tồn tại theo S2-02 Bảng 2). */
public class AdminNotFoundException extends RuntimeException {

    public static final String MA_LOI = "KHONG_TIM_THAY";

    public AdminNotFoundException(String message) {
        super(message);
    }

    public String getMaLoi() {
        return MA_LOI;
    }
}
