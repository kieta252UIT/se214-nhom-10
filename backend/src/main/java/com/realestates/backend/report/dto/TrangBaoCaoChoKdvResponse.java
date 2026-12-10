package com.realestates.backend.report.dto;

import java.util.List;

public record TrangBaoCaoChoKdvResponse(
        List<BaoCaoChoKdvResponse> noiDung,
        int trang,
        int kichThuoc,
        long tongSo
) {
    public TrangBaoCaoChoKdvResponse {
        noiDung = noiDung == null ? List.of() : List.copyOf(noiDung);
    }
}

