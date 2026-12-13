package com.realestates.backend.admin.dto;

import java.util.UUID;

/** Một dòng sai lệch chi tiết phát hiện trong phiên đối soát (UC-22, AC-13.2). */
public record DongSaiLechDoiSoatDto(
        UUID id,
        String loaiSaiLech,
        UUID giaoDichViId,
        UUID taiKhoanId,
        String maYeuCauNap,
        String maThuTienCong,
        Long soTienCongVnd,
        Long soTienNoiBoVnd,
        Long chenhLechVnd,
        String moTa
) {
}
