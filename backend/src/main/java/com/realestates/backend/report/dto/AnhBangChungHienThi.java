package com.realestates.backend.report.dto;

import java.util.UUID;

public record AnhBangChungHienThi(UUID id, int thuTu, String duongDanDoc) {

    public static AnhBangChungHienThi tu(UUID id, int thuTu) {
        return new AnhBangChungHienThi(id, thuTu, "/api/report-images/" + id + "/content");
    }
}

