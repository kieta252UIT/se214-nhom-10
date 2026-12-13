package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.UUID;

/** Truy vết khoản bồi hoàn liên kết lần mua gói gốc khi có thể khác kỳ (UC-19, AC-10.2). */
public record TruyVetBoiHoanKhacKyDto(
        UUID giaoDichBoiHoanId,
        UUID lanMuaGocId,
        UUID giaoDichMuaGocId,
        Instant thoiDiemMuaGoc,
        Instant thoiDiemGhiNhanBoiHoan,
        Long soTienBoiHoanVnd,
        boolean khacKyMuaVaBoiHoan
) {
}
