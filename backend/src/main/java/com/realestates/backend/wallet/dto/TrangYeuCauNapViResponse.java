package com.realestates.backend.wallet.dto;

import java.util.List;

/** Danh sách yêu cầu nạp ví phân trang theo chuẩn noiDung/trang/kichThuoc/tongSo. */
public record TrangYeuCauNapViResponse(
        List<YeuCauNapViResponse> noiDung,
        int trang,
        int kichThuoc,
        long tongSo
) {
}
