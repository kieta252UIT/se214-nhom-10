package com.realestates.backend.wallet.application.payment;

/**
 * Port xuất nguồn đối soát độc lập ra các định dạng trao đổi/lưu trữ chuẩn (JSON, CSV)
 * có nhãn {@code [MÔ PHỎNG]} khi sử dụng cổng giả lập và mã kiểm toàn vẹn SHA-256 (S3-02, AC-13.1, AC-13.2).
 */
public interface XuatNguonDoiSoatDocLapPort {

    /**
     * Xuất ảnh chụp nguồn đối soát độc lập thành chuỗi JSON chuẩn hóa có thứ tự khóa ổn định.
     */
    String xuatJson(NguonDoiSoatDocLap nguonDoiSoat);

    /**
     * Xuất ảnh chụp nguồn đối soát độc lập thành chuỗi CSV (RFC-4180) kèm phần tiêu đề siêu dữ liệu mốc chốt và nhãn nguồn.
     */
    String xuatCsv(NguonDoiSoatDocLap nguonDoiSoat);
}
