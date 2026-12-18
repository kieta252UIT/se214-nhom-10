package com.realestates.backend.wallet.exception;

import org.springframework.http.HttpStatus;

public class NapViException extends RuntimeException {
    private final HttpStatus status;
    private final String maLoi;

    public NapViException(HttpStatus status, String maLoi, String message) {
        super(message);
        this.status = status;
        this.maLoi = maLoi;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMaLoi() {
        return maLoi;
    }

    public static NapViException duLieuKhongHopLe(String message) {
        return new NapViException(HttpStatus.BAD_REQUEST, "DU_LIEU_KHONG_HOP_LE", message);
    }

    public static NapViException khongTimThay() {
        return new NapViException(HttpStatus.NOT_FOUND, "KHONG_TIM_THAY", "Không tìm thấy yêu cầu nạp ví.");
    }

    public static NapViException chuKyKhongHopLe() {
        return new NapViException(HttpStatus.UNAUTHORIZED, "CHU_KY_WEBHOOK_KHONG_HOP_LE",
                "Không thể xác minh chữ ký hoặc nguồn webhook thanh toán.");
    }

    public static NapViException xungDotMaThuTien() {
        return new NapViException(HttpStatus.CONFLICT, "XUNG_DOT_MA_THU_TIEN",
                "Mã thu tiền cổng xung đột với dữ liệu đã ghi nhận.");
    }
}
