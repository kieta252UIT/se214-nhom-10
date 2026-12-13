package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.UUID;

/** Tóm tắt một phiên đối soát (tự động 02:00 VN hoặc thủ công). */
public record PhienDoiSoatTomTatResponse(
        UUID id,
        String loaiChay,
        Instant tuLuc,
        Instant denLuc,
        Instant mocChot,
        String trangThai,
        String trangThaiNguonCong,
        String maNguonCong,
        boolean laMoPhong,
        int soDongSaiLech,
        UUID nguoiChayId,
        Instant taoLuc
) {
}
