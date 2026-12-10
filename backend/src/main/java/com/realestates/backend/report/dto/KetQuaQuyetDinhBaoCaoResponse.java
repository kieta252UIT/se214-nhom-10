package com.realestates.backend.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.realestates.backend.report.domain.KiemTraQuyetDinhBaoCao;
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
    @JsonProperty("ketLuan")
    public String ketLuan() {
        return switch (trangThaiBaoCao) {
            case "da_xac_nhan" -> KiemTraQuyetDinhBaoCao.KET_LUAN_XAC_NHAN;
            case "da_bac_bo" -> KiemTraQuyetDinhBaoCao.KET_LUAN_BAC_BO;
            default -> null;
        };
    }
}

