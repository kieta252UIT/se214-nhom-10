package com.realestates.backend.notification.dto;

import java.util.List;

public record TrangThongBao(List<ThongBao> noiDung, int trang, int kichThuoc, boolean coTrangTiep) {}
