-- Bổ sung cột ngay_xem (theo giờ Việt Nam) và ràng buộc duy nhất theo ngày cho lịch sử xem tin (TS2-09).
ALTER TABLE se214.lich_su_xem
    ADD COLUMN IF NOT EXISTS ngay_xem date;

UPDATE se214.lich_su_xem
SET ngay_xem = (thoi_diem_xem AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
WHERE ngay_xem IS NULL;

DELETE FROM se214.lich_su_xem a
USING se214.lich_su_xem b
WHERE a.tai_khoan_id = b.tai_khoan_id
  AND a.tin_id = b.tin_id
  AND a.ngay_xem = b.ngay_xem
  AND (a.thoi_diem_xem > b.thoi_diem_xem OR (a.thoi_diem_xem = b.thoi_diem_xem AND a.id > b.id));

ALTER TABLE se214.lich_su_xem
    ALTER COLUMN ngay_xem SET DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date,
    ALTER COLUMN ngay_xem SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_lich_su_xem_ngay'
          AND conrelid = 'se214.lich_su_xem'::regclass
    ) THEN
        ALTER TABLE se214.lich_su_xem
            ADD CONSTRAINT uq_lich_su_xem_ngay UNIQUE (tai_khoan_id, tin_id, ngay_xem);
    END IF;
END $$;
