package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.UUID;

/** Bút toán điều chỉnh ví kèm kiểm toán số dư trước/sau (UC-24, AC-14.2). */
public record DieuChinhViResponse(
        UUID giaoDichId,
        UUID viId,
        UUID taiKhoanId,
        String chieuBienDong,
        Long soTienVnd,
        Long soDuTruocVnd,
        Long soDuSauVnd,
        String lyDo,
        boolean laBuThietHai,
        UUID giaoDichGocId,
        UUID nguoiThucHienId,
        Instant thoiDiemGhiNhan
) {
}
