package com.realestates.backend.admin.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Chi tiết một phiên đối soát kèm mốc chốt, số dư đầu/cuối kỳ và các dòng sai lệch (UC-22). */
public record ChiTietPhienDoiSoatResponse(
        UUID id,
        String loaiChay,
        Instant tuLuc,
        Instant denLuc,
        Instant mocChot,
        String trangThai,
        String trangThaiNguonCong,
        String lyDoThieuNguon,
        String maNguonCong,
        boolean laMoPhong,
        String checksumNguonCong,
        Long tongSoDuDauKyVnd,
        Long tongNapTrongKyVnd,
        Long tongHoanTrongKyVnd,
        Long tongDieuChinhRongVnd,
        Long tongMuaGoiTrongKyVnd,
        Long tongSoDuCuoiKyVnd,
        Long tongThuCongVnd,
        List<DongSaiLechDoiSoatDto> danhSachSaiLech,
        UUID nguoiChayId,
        Instant taoLuc
) {
}
