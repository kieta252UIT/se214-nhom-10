package com.realestates.backend.moderation.dto;

import com.realestates.backend.detail.dto.LienHeChuTin;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Chỉ hồ sơ đang chờ thẩm định mới có thông tin liên hệ của chủ tin. */
public record TrangLichSuKiemDuyet(
        UUID phienBanHienTaiId,
        LienHeChuTin chuTin,
        List<QuyetDinh> noiDung,
        int trang,
        boolean coTrangSau
) {
    public record QuyetDinh(
            UUID tinId, UUID phienBanId, int soPhienBan, String tieuDe,
            String ketQua, String nguoiDuyet, Instant thoiDiemQuyetDinh, String lyDoTuChoi
    ) {}
}
