package com.realestates.backend.admin.dto;

/** Kết quả POST /api/admin/lock-requests/{requestId}/decision: phiếu sau quyết định và trạng thái tài khoản mục tiêu. */
public record KetQuaQuyetDinhYeuCauKhoa(YeuCauKhoaTaiKhoan yeuCau, TaiKhoanQuanTri taiKhoan) {
}
