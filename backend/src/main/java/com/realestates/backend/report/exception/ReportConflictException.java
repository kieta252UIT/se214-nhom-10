package com.realestates.backend.report.exception;

public class ReportConflictException extends RuntimeException {

    public static final String MA_LOI_TRANG_THAI_KHONG_HOP_LE = "TRANG_THAI_KHONG_HOP_LE";
    public static final String MA_LOI_XUNG_DOT_MA_Y_DINH = "XUNG_DOT_MA_Y_DINH";

    private final String maLoi;

    public ReportConflictException(String maLoi, String message) {
        super(message);
        this.maLoi = maLoi;
    }

    public String getMaLoi() {
        return maLoi;
    }
}
