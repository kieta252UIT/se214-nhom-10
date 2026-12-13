package com.realestates.backend.admin.dto;

import java.time.Instant;

/** Chỉ số giám sát vận hành hệ thống cho Admin (UC-21, AC-10.3). */
public record GiamSatHeThongResponse(
        String trangThaiDichVu,
        double tyLeLoiApiPhanTram,
        Double p95TimKiemMs,
        Double p95GoiYMs,
        Long tuoiDiemGoiYPhut,
        long soJobThatBai24h,
        PhienDoiSoatTomTatResponse phienDoiSoatGanNhat,
        Instant capNhatLuc
) {
}
