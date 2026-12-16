-- V16__bo_sung_rang_buoc_khieu_nai_doi_soat_va_chi_muc_replay.sql
-- Bổ sung sau review V14-V15 (S3-03). Không sửa V14/V15 vì hai migration đã merge và có checksum cố định ở cả
-- se214-nhom-10 lẫn se347-bds. Chưa có mã nguồn nào ghi khieu_nai_giao_dich nên thêm ràng buộc không cần chuyển dữ liệu.

-- 1. Replay quyết định khiếu nại (UC-23): lưu băm payload quyết định và chặn một QTV dùng trùng Idempotency-Key.
--    Quyết định từ chối không ghi bút toán ví nên không còn nơi nào khác để phát hiện "cùng khóa, khác nội dung".
ALTER TABLE se214.khieu_nai_giao_dich ADD COLUMN du_lieu_bam_quyet_dinh text;

ALTER TABLE se214.khieu_nai_giao_dich DROP CONSTRAINT ck_khieu_nai_quyet_dinh;
ALTER TABLE se214.khieu_nai_giao_dich ADD CONSTRAINT ck_khieu_nai_quyet_dinh CHECK (
    (
        trang_thai = 'cho_giai_quyet'
        AND nguoi_quyet_dinh_id IS NULL AND ly_do_quyet_dinh IS NULL
        AND ma_y_dinh_quyet_dinh IS NULL AND du_lieu_bam_quyet_dinh IS NULL AND quyet_dinh_luc IS NULL
    )
    OR (
        trang_thai IN ('da_chap_thuan', 'da_tu_choi')
        AND nguoi_quyet_dinh_id IS NOT NULL
        AND ly_do_quyet_dinh IS NOT NULL AND btrim(ly_do_quyet_dinh) <> ''
        AND ma_y_dinh_quyet_dinh IS NOT NULL AND btrim(ma_y_dinh_quyet_dinh) <> ''
        AND du_lieu_bam_quyet_dinh IS NOT NULL AND btrim(du_lieu_bam_quyet_dinh) <> ''
        AND quyet_dinh_luc IS NOT NULL
    )
);

ALTER TABLE se214.khieu_nai_giao_dich
    ADD CONSTRAINT uq_khieu_nai_quyet_dinh_y_dinh UNIQUE (nguoi_quyet_dinh_id, ma_y_dinh_quyet_dinh);

-- 2. Nhật ký kiểm toán cho hành động 'chay_doi_soat' (UC-22): đối soát chạy trên toàn hệ thống, không gắn một tin
--    hay một tài khoản mục tiêu nên ck_nhat_ky_doi_tuong của V3 không được chặn riêng hành động này.
--    Lưu ý: nguoi_thuc_hien_id vẫn NOT NULL, chỉ phiên thủ công (có nguoi_chay_id) ghi được audit này.
ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT ck_nhat_ky_doi_tuong;
ALTER TABLE se214.nhat_ky_kiem_toan ADD CONSTRAINT ck_nhat_ky_doi_tuong CHECK (
    tin_id IS NOT NULL OR tai_khoan_muc_tieu_id IS NOT NULL OR hanh_dong = 'chay_doi_soat'
);

-- 3. Phiên đối soát hoàn tất với nguồn cổng SAN_SANG phải có tổng thu từ cổng (tongThuCongVnd là trường bắt buộc
--    trong OpenAPI); khi thiếu nguồn hoặc lỗi kết nối cổng thì tổng này được phép NULL.
ALTER TABLE se214.phien_doi_soat DROP CONSTRAINT ck_phien_doi_soat_trang_thai_xu_ly;
ALTER TABLE se214.phien_doi_soat ADD CONSTRAINT ck_phien_doi_soat_trang_thai_xu_ly CHECK (
    (trang_thai_xu_ly = 'dang_chay' AND trang_thai IS NULL AND moc_chot IS NULL AND hoan_tat_luc IS NULL)
    OR (
        trang_thai_xu_ly = 'da_xong'
        AND trang_thai IS NOT NULL AND moc_chot IS NOT NULL AND trang_thai_nguon_cong IS NOT NULL
        AND tong_so_du_dau_ky_vnd IS NOT NULL AND tong_nap_trong_ky_vnd IS NOT NULL
        AND tong_hoan_trong_ky_vnd IS NOT NULL AND tong_dieu_chinh_rong_vnd IS NOT NULL
        AND tong_mua_goi_trong_ky_vnd IS NOT NULL AND tong_so_du_cuoi_ky_vnd IS NOT NULL
        AND (trang_thai_nguon_cong <> 'SAN_SANG' OR tong_thu_cong_vnd IS NOT NULL)
        AND hoan_tat_luc IS NOT NULL
    )
    OR (trang_thai_xu_ly = 'that_bai' AND trang_thai IS NULL AND hoan_tat_luc IS NOT NULL)
);

-- 4. Replay điều chỉnh ví (S3-08) tra bút toán theo (loai, ma_y_dinh) trên mọi ví; uq_giao_dich_vi_y_dinh của V4 bắt
--    đầu bằng vi_id nên không dùng được cho truy vấn này.
CREATE INDEX ix_giao_dich_vi_loai_y_dinh ON se214.giao_dich_vi(loai, ma_y_dinh)
    WHERE ma_y_dinh IS NOT NULL;
