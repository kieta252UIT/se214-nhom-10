-- Bổ sung ràng buộc CHECK (phien_ban_cong_thuc >= 1) cho bảng diem_goi_y
-- đối với các database nâng cấp từ bản V8 cũ của task 14 (7e4468e),
-- đồng thời đưa các tài khoản có điểm phiên bản < 1 vừa được chuẩn hóa vào hàng đợi tính lại.
WITH updated_accounts AS (
    UPDATE se214.diem_goi_y
    SET phien_ban_cong_thuc = 1
    WHERE phien_ban_cong_thuc < 1
    RETURNING tai_khoan_id
)
INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
FROM updated_accounts
ON CONFLICT (tai_khoan_id) DO UPDATE
SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
    cap_nhat_luc = EXCLUDED.cap_nhat_luc;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE n.nspname = 'se214'
          AND t.relname = 'diem_goi_y'
          AND c.contype = 'c'
          AND pg_get_constraintdef(c.oid) LIKE '%phien_ban_cong_thuc >= 1%'
    ) THEN
        ALTER TABLE se214.diem_goi_y
            ADD CONSTRAINT chk_diem_goi_y_phien_ban_cong_thuc CHECK (phien_ban_cong_thuc >= 1);
    END IF;
END $$;
