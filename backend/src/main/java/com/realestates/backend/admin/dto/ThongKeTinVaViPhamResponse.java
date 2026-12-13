package com.realestates.backend.admin.dto;

import java.time.LocalDate;
import java.util.Map;

/** Thống kê tin mới, quyết định kiểm duyệt, báo cáo theo trạng thái và số tin vi phạm duy nhất (UC-20). */
public record ThongKeTinVaViPhamResponse(
        LocalDate tuNgay,
        LocalDate denNgay,
        long soTinMoi,
        long soQuyetDinhPheDuyet,
        long soQuyetDinhTuChoi,
        long soTinViPhamDuyNhat,
        Map<String, Long> baoCaoTheoTrangThai
) {
}
