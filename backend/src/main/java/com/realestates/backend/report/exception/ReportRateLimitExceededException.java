package com.realestates.backend.report.exception;

public class ReportRateLimitExceededException extends RuntimeException {

    public static final String MA_LOI_VUOT_HAN_MUC_BAO_CAO = "VUOT_HAN_MUC_BAO_CAO";

    public ReportRateLimitExceededException(String message) {
        super(message);
    }

    public String getMaLoi() {
        return MA_LOI_VUOT_HAN_MUC_BAO_CAO;
    }
}
