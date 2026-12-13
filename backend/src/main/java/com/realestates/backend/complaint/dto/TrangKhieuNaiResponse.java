package com.realestates.backend.complaint.dto;

import java.util.List;

/** Danh sách phiếu khiếu nại phân trang (dùng chung cho người dùng và Admin). */
public record TrangKhieuNaiResponse(
        List<KhieuNaiItemResponse> noiDung,
        int trang,
        int kichThuoc,
        long tongSo
) {
}
