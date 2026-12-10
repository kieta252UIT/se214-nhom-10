package com.realestates.backend.report.exception;

public class ReportNotFoundException extends RuntimeException {

    private final String maLoi;

    public ReportNotFoundException(String maLoi, String message) {
        super(message);
        this.maLoi = maLoi;
    }

    public String getMaLoi() {
        return maLoi;
    }
}

