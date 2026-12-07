package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Phiếu đề xuất khóa tài khoản (UC-14b, UC-17).
 * {@code canCu} là snapshot căn cứ do server dựng từ CSDL lúc KDV gửi phiếu
 * (khóa: soTinViPham, mocViPhamMoiNhat, mocTuChoiGanNhat, suKienViPham[], baoCaoIds[], suKienViPhamDaChon[]).
 */
public record YeuCauKhoaTaiKhoan(
        UUID id,
        TaiKhoanQuanTri taiKhoanBiDeXuat,
        UUID nguoiDeXuatId,
        String nguoiDeXuatHoTen,
        String trangThai,
        String lyDoDeXuat,
        Map<String, Object> canCu,
        Instant taoLuc,
        UUID nguoiQuyetDinhId,
        Instant quyetDinhLuc,
        String lyDoQuyetDinh
) {
}
