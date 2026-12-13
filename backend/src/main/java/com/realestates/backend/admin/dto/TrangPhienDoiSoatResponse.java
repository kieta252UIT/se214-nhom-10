package com.realestates.backend.admin.dto;

import java.util.List;

/** Danh sách phiên đối soát phân trang. */
public record TrangPhienDoiSoatResponse(
        List<PhienDoiSoatTomTatResponse> noiDung,
        int trang,
        int kichThuoc,
        long tongSo
) {
}
