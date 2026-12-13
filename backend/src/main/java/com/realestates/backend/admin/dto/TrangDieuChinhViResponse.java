package com.realestates.backend.admin.dto;

import java.util.List;

/** Danh sách lịch sử điều chỉnh ví phân trang. */
public record TrangDieuChinhViResponse(
        List<DieuChinhViResponse> noiDung,
        int trang,
        int kichThuoc,
        long tongSo
) {
}
