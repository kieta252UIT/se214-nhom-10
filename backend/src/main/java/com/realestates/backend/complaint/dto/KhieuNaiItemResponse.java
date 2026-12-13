package com.realestates.backend.complaint.dto;

import java.time.Instant;
import java.util.UUID;

/** Tóm tắt một phiếu khiếu nại trong danh sách người dùng và Admin (UC-12, UC-23). */
public record KhieuNaiItemResponse(
        UUID id,
        UUID giaoDichGocId,
        String loaiGiaoDichGoc,
        Long soTienGiaoDichGocVnd,
        UUID nguoiGuiId,
        String emailNguoiGui,
        UUID phieuTruocId,
        String trangThai,
        String lyDo,
        String canCuBoSung,
        Long soTienBuDeXuatVnd,
        Long soTienDaBuPhieuNayVnd,
        Long tongDaBuGiaoDichGocVnd,
        String lyDoQuyetDinh,
        int soLuongAnh,
        Instant taoLuc,
        Instant quyetDinhLuc
) {
}
