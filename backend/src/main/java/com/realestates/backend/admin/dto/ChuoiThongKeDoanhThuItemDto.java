package com.realestates.backend.admin.dto;

/** Một điểm dữ liệu theo ngày hoặc tháng trong thống kê doanh thu và nạp ví (UC-19). */
public record ChuoiThongKeDoanhThuItemDto(
        String ky,
        Long tongTienMuaGoiThanhCongVnd,
        Long tongBoiHoanLienQuanGoiVnd,
        Long doanhThuSauBoiHoanVnd,
        Long tongTienNapViVnd
) {
}
