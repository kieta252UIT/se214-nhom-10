package com.realestates.backend.admin.dto;

import java.time.LocalDate;
import java.util.List;

/** Thống kê 3 số doanh thu gói và tiền nạp ví tách riêng (UC-19, AC-10.1..10.3). */
public record ThongKeDoanhThuResponse(
        LocalDate tuNgay,
        LocalDate denNgay,
        Long tongTienMuaGoiThanhCongVnd,
        Long tongBoiHoanLienQuanGoiVnd,
        Long doanhThuSauBoiHoanVnd,
        Long tongTienNapViVnd,
        List<ChuoiThongKeDoanhThuItemDto> chuoiTheoKy,
        List<TruyVetBoiHoanKhacKyDto> truyVetBoiHoanLienQuanGoi
) {
}
