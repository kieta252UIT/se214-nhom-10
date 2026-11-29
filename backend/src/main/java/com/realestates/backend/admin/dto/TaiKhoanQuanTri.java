package com.realestates.backend.admin.dto;

import java.util.UUID;

/** Tài khoản hiển thị trên màn quản trị (UC-15/16). Không chứa supabaseAuthUserId, mocThuHoi hay dữ liệu phiên. */
public record TaiKhoanQuanTri(
        UUID id,
        String email,
        String hoTen,
        String soDienThoai,
        String vaiTro,
        String trangThai,
        boolean emailDaXacMinh
) {
}
