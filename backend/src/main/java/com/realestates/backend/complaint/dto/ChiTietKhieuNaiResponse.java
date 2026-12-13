package com.realestates.backend.complaint.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Chi tiết phiếu khiếu nại kèm ảnh bằng chứng, lịch sử phiếu liên quan và hạn mức chưa bù (UC-12, UC-23). */
public record ChiTietKhieuNaiResponse(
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
        List<AnhBangChungKhieuNaiResponse> anhBangChung,
        Long thietHaiXacMinhToiDaVnd,
        Long tongDaBuGiaoDichGocVnd,
        Long phanThietHaiChuaBuVnd,
        Long soTienDaBuPhieuNayVnd,
        String lyDoQuyetDinh,
        UUID nguoiQuyetDinhId,
        Instant quyetDinhLuc,
        Instant taoLuc,
        List<KhieuNaiItemResponse> lichSuPhieuLienQuan
) {
}
