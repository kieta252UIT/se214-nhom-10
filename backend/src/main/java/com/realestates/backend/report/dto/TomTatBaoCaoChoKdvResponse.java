package com.realestates.backend.report.dto;

import java.time.Instant;
import java.util.UUID;

public record TomTatBaoCaoChoKdvResponse(
        UUID id,
        UUID tinId,
        UUID nguoiGuiId,
        String lyDo,
        String trangThai,
        Instant guiLuc,
        String lyDoDong,
        String trangThaiTin,
        UUID phienBanDaDuyetId,
        String tieuDeTin
) {
}
