-- TS2-03: ghi khóa tệp trước khi gọi kho ảnh (trạng thái 'cho_tai'), để tác vụ dọn luôn biết tệp cần xóa
-- kể cả khi bước xác nhận và lần xóa bù cùng lỗi.
ALTER TABLE se214.anh_bang_chung DROP CONSTRAINT anh_bang_chung_trang_thai_check;
ALTER TABLE se214.anh_bang_chung ADD CONSTRAINT anh_bang_chung_trang_thai_check
    CHECK (trang_thai IN ('cho_tai', 'tam', 'da_gan', 'cho_don'));

ALTER TABLE se214.anh_bang_chung DROP CONSTRAINT ck_anh_bang_chung_gan;
ALTER TABLE se214.anh_bang_chung ADD CONSTRAINT ck_anh_bang_chung_gan CHECK (
    (
        trang_thai = 'da_gan'
        AND bao_cao_id IS NOT NULL
        AND thu_tu IS NOT NULL
        AND thu_tu BETWEEN 1 AND 5
    )
    OR (
        trang_thai IN ('cho_tai', 'tam', 'cho_don')
        AND bao_cao_id IS NULL
        AND thu_tu IS NULL
    )
);
