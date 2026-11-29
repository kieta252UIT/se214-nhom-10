package com.realestates.backend.admin.dto;

import java.util.List;

/** Phân trang theo trang/kichThuoc, cùng quy ước với TrangTinQuanLy của Sprint 1. */
public record TrangTaiKhoanQuanTri(List<TaiKhoanQuanTri> noiDung, int trang, int kichThuoc, long tongSo) {
}
