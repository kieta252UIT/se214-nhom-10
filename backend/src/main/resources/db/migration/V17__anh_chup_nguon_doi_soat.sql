-- V17__anh_chup_nguon_doi_soat.sql
-- S3-10 (Sang): lưu ảnh chụp nguồn cổng đã dùng cho phiên đối soát để GET .../export trả đúng dữ liệu đã đối chiếu
-- (gọi lại cổng sau đó có thể ra kết quả khác vì mốc chốt mới). Mã yêu cầu nạp của cổng lưu dạng chữ vì yêu cầu
-- nạp có thể chưa tồn tại trong hệ thống (cổng thu nhưng ví chưa ghi nhận).

ALTER TABLE se214.phien_doi_soat
    ADD COLUMN nguon_cong_json text CHECK (nguon_cong_json IS NULL OR btrim(nguon_cong_json) <> ''),
    ADD COLUMN nguon_cong_csv text CHECK (nguon_cong_csv IS NULL OR btrim(nguon_cong_csv) <> '');

ALTER TABLE se214.sai_lech_doi_soat
    ADD COLUMN ma_yeu_cau_nap text CHECK (ma_yeu_cau_nap IS NULL OR btrim(ma_yeu_cau_nap) <> '');

-- Sổ hỏng (tổng có dấu âm) phải được ghi thành phiên co_sai_lech, không làm hỏng việc lưu phiên.
ALTER TABLE se214.phien_doi_soat
    DROP CONSTRAINT phien_doi_soat_tong_so_du_dau_ky_vnd_check,
    DROP CONSTRAINT phien_doi_soat_tong_so_du_cuoi_ky_vnd_check;
