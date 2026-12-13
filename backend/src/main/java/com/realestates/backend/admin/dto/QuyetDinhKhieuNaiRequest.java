package com.realestates.backend.admin.dto;

/**
 * Quyết định giải quyết khiếu nại và bồi hoàn của Admin (UC-23, S3-01, AC-13.3, AC-13.4).
 * {@code quyetDinh} thuộc tập {da_chap_thuan, da_tu_choi}.
 */
public record QuyetDinhKhieuNaiRequest(
        String quyetDinh,
        Long soTienBuVnd,
        String lyDo
) {
}
