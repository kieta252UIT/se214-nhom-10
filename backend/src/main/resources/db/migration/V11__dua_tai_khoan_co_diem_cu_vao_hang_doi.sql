-- Khi nâng cấp, đưa toàn bộ tài khoản đang có điểm gợi ý nền vào hàng đợi tính lại một lần
-- để loại bỏ phần điểm cũ còn sót từ tương tác đã hết hạn trước checkpoint.
INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
FROM se214.diem_goi_y
ON CONFLICT (tai_khoan_id) DO UPDATE
SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
    cap_nhat_luc = EXCLUDED.cap_nhat_luc;
