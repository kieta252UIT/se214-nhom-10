package com.realestates.backend.admin.dto;

import java.util.List;

public record TrangYeuCauKhoa(List<YeuCauKhoaTaiKhoan> noiDung, int trang, int kichThuoc, long tongSo) {
}
