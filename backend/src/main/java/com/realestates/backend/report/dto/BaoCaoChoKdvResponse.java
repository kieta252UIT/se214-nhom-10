package com.realestates.backend.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.realestates.backend.moderation.dto.PhienBanNoiDung;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record BaoCaoChoKdvResponse(
        UUID id,
        UUID tinId,
        UUID nguoiGuiId,
        UUID phienBanThamChieuId,
        String lyDo,
        String moTa,
        String trangThai,
        Instant guiLuc,
        String lyDoDong,
        Instant dongLuc,
        UUID phienBanKetLuanId,
        UUID nguoiXuLyId,
        Instant xuLyLuc,
        String lyDoQuyetDinh,
        String trangThaiTin,
        long phienBanCapNhatTin,
        UUID phienBanDaDuyetId,
        PhienBanNoiDung phienBanDaDuyetGanNhat,
        List<AnhBangChungHienThi> anhBangChung,
        /** Chủ tin, để KDV gửi đề xuất khóa (UC-14b). */
        UUID chuTinId
) {
    public BaoCaoChoKdvResponse {
        anhBangChung = anhBangChung == null ? List.of() : List.copyOf(anhBangChung);
    }
}

