package com.realestates.backend.auth.application;

import javax.sql.DataSource;

/**
 * Kho lưu trữ chạy trên CSDL thật cài thêm cổng này để tầng Application mở giao dịch trên đúng nguồn dữ liệu.
 * Kho trong bộ nhớ không cài. Đặt ngoài Domain để interface Domain không phụ thuộc persistence (TS1-003).
 */
public interface KhoCoGiaoDich {

    DataSource nguonDuLieu();

    static DataSource nguonDuLieuCua(Object kho) {
        return kho instanceof KhoCoGiaoDich coGiaoDich ? coGiaoDich.nguonDuLieu() : null;
    }
}
