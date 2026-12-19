package com.realestates.backend.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/** Chỉ số giám sát vận hành hệ thống cho Admin (UC-21, AC-10.3). */
@JsonInclude(JsonInclude.Include.ALWAYS)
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
