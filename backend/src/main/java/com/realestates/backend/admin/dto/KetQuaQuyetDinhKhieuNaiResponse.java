package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.UUID;

/** Kết quả sau khi Admin giải quyết phiếu khiếu nại và bồi hoàn (UC-23). */
public record KetQuaQuyetDinhKhieuNaiResponse(
        UUID phieuId,
        String trangThai,
        Long soTienDaBuPhieuNayVnd,
        Long tongDaBuGiaoDichGocVnd,
        Long phanThietHaiChuaBuConLaiVnd,
        UUID giaoDichHoanTienId,
        Long soDuViSauBuVnd,
        Instant quyetDinhLuc
) {
}
