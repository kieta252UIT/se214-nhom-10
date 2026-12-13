package com.realestates.backend.wallet.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Chi tiết trạng thái yêu cầu nạp ví từ server (UC-10, S3-01, AC-11.1..11.4).
 */
public record YeuCauNapViResponse(
        UUID id,
        String maYeuCauNap,
        String maPhienCong,
        String maNhaCungCap,
        Long soTienVnd,
        String donViTienTe,
        String trangThai,
        String urlThanhToan,
        String maThuTienCong,
        Instant taoLuc,
        Instant hanThanhToan,
        Instant thoiDiemThanhToanTaiCong,
        Instant thoiDiemGhiNhan,
        boolean thanhToanQuaHan,
        String lyDoDongPhien,
        boolean laMoPhong,
        String nhanHienThi,
        Long soDuViHienTaiVnd
) {
}
