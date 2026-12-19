ALTER TABLE se214.yeu_cau_nap_vi
    ADD COLUMN url_quay_lai_hien_thi text CHECK (char_length(url_quay_lai_hien_thi) <= 500),
    ADD COLUMN don_vi_tien_te text NOT NULL DEFAULT 'VND' CHECK (don_vi_tien_te = 'VND'),
    ADD COLUMN thoi_diem_ghi_nhan timestamptz,
    ADD COLUMN nhan_hien_thi text,
    ADD COLUMN lease_id uuid,
    ADD COLUMN lease_den_luc timestamptz,
    ADD COLUMN thu_lai_sau timestamptz,
    ADD CONSTRAINT ck_yeu_cau_nap_lease CHECK ((lease_id IS NULL) = (lease_den_luc IS NULL)),
    ADD CONSTRAINT ck_yeu_cau_nap_nhan CHECK (
        nhan_hien_thi IS NULL OR (btrim(nhan_hien_thi) <> ''
            AND (NOT la_mo_phong OR position('[MÔ PHỎNG]' IN nhan_hien_thi) > 0))
    );

DROP INDEX se214.ix_yeu_cau_nap_cho_han;

CREATE INDEX ix_yeu_cau_nap_cho_han
    ON se214.yeu_cau_nap_vi (han_thanh_toan, id)
    WHERE trang_thai = 'cho_thanh_toan' AND thu_lai_sau IS NULL;

CREATE INDEX ix_yeu_cau_nap_cho_thu_lai
    ON se214.yeu_cau_nap_vi (thu_lai_sau, han_thanh_toan, id)
    WHERE trang_thai = 'cho_thanh_toan' AND thu_lai_sau IS NOT NULL;

UPDATE se214.yeu_cau_nap_vi y
SET thoi_diem_ghi_nhan = gd.thoi_diem_ghi_nhan
FROM se214.giao_dich_vi gd
WHERE gd.vi_id = y.vi_id AND gd.id = y.giao_dich_vi_id;

CREATE TABLE se214.su_kien_thanh_toan (
    id uuid PRIMARY KEY,
    yeu_cau_nap_vi_id uuid NOT NULL REFERENCES se214.yeu_cau_nap_vi(id) ON DELETE RESTRICT,
    ma_nha_cung_cap text NOT NULL,
    ma_su_kien_webhook text,
    ma_thu_tien_cong text,
    trang_thai_tai_cong text NOT NULL,
    hanh_dong text NOT NULL,
    tiep_nhan_luc timestamptz NOT NULL
);

CREATE INDEX ix_su_kien_thanh_toan_webhook
    ON se214.su_kien_thanh_toan (ma_nha_cung_cap, ma_su_kien_webhook) WHERE ma_su_kien_webhook IS NOT NULL;

CREATE INDEX ix_su_kien_thanh_toan_yeu_cau
    ON se214.su_kien_thanh_toan (yeu_cau_nap_vi_id, tiep_nhan_luc);
