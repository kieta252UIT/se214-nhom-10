package com.realestates.backend.wallet.exception;

public class PurchaseIntentConflictException extends RuntimeException {

    public PurchaseIntentConflictException() {
        super("Mã ý định mua đã được dùng với nội dung khác");
    }

    public String getMaLoi() {
        return "XUNG_DOT_MA_Y_DINH";
    }
}
