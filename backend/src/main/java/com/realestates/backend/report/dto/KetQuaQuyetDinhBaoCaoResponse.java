package com.realestates.backend.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record KetQuaQuyetDinhBaoCaoResponse(
        UUID baoCaoId,
        UUID tinId,
        String trangThaiBaoCao,
        String lyDoDong,
        UUID phienBanKetLuanId,
        String trangThaiTin,
        long phienBanCapNhat,
        boolean coTheDeXuatKhoa,
        Instant xuLyLuc
) {
}

