-- Bảng đánh dấu tài khoản cần tính lại điểm gợi ý trong cùng transaction ghi lượt xem,
-- tránh bỏ sót lượt xem được commit muộn sau khi job đã tiến checkpoint.
CREATE TABLE IF NOT EXISTS se214.goi_y_tai_khoan_can_tinh (
    tai_khoan_id uuid PRIMARY KEY REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
    phien_ban bigint NOT NULL DEFAULT 1 CHECK (phien_ban >= 1),
    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
