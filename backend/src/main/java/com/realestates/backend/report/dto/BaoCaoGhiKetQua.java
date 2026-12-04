package com.realestates.backend.report.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BaoCaoGhiKetQua(
        UUID baoCaoId,
        UUID tinId,
        UUID phienBanThamChieuId,
        String trangThai,
        String lyDo,
        String moTa,
        List<UUID> anhIds,
        Instant guiLuc
) {
    public BaoCaoGhiKetQua {
        anhIds = anhIds == null ? List.of() : List.copyOf(anhIds);
    }
}
