-- V15__phien_va_sai_lech_doi_soat.sql
-- S3-03 (Sang): phiên đối soát tự động 02:00 Asia/Ho_Chi_Minh / thủ công và từng dòng sai lệch (UC-22, AC-13.1–13.2).
-- Theo hợp đồng S3-01 (docs/sprint-3/openapi-sprint-3.yaml); chuyển từ thiết kế V8 trên Drive, đánh số lại.
-- Đối soát chỉ đọc và ghi kết quả, không sửa tiền ví. Lease job 02:00 dùng se214.job_lease (V2).

CREATE TABLE se214.phien_doi_soat (
    id uuid PRIMARY KEY,
    loai_chay text NOT NULL CHECK (loai_chay IN ('tu_dong_02h', 'thu_cong')),
    nguoi_chay_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    ma_y_dinh text CHECK (ma_y_dinh IS NULL OR btrim(ma_y_dinh) <> ''),
    du_lieu_bam text CHECK (du_lieu_bam IS NULL OR btrim(du_lieu_bam) <> ''),
    tu_luc timestamptz NOT NULL,
    den_luc timestamptz NOT NULL,
    ghi_chu text CHECK (ghi_chu IS NULL OR btrim(ghi_chu) <> ''),
    ma_nguon_cong text NOT NULL CHECK (btrim(ma_nguon_cong) <> ''),
    la_mo_phong boolean NOT NULL,
    trang_thai_xu_ly text NOT NULL DEFAULT 'dang_chay' CHECK (
        trang_thai_xu_ly IN ('dang_chay', 'da_xong', 'that_bai')
    ),
    moc_chot timestamptz,
    trang_thai text CHECK (trang_thai IN ('khop_hoan_toan', 'co_sai_lech')),
    trang_thai_nguon_cong text CHECK (
        trang_thai_nguon_cong IN ('SAN_SANG', 'THIEU_NGUON', 'LOI_KET_NOI_CONG')
    ),
    ly_do_thieu_nguon text CHECK (ly_do_thieu_nguon IS NULL OR btrim(ly_do_thieu_nguon) <> ''),
    checksum_nguon_cong text CHECK (checksum_nguon_cong IS NULL OR btrim(checksum_nguon_cong) <> ''),
    tong_so_du_dau_ky_vnd bigint CHECK (tong_so_du_dau_ky_vnd >= 0),
    tong_nap_trong_ky_vnd bigint CHECK (tong_nap_trong_ky_vnd >= 0),
    tong_hoan_trong_ky_vnd bigint CHECK (tong_hoan_trong_ky_vnd >= 0),
    tong_dieu_chinh_rong_vnd bigint,
    tong_mua_goi_trong_ky_vnd bigint CHECK (tong_mua_goi_trong_ky_vnd >= 0),
    tong_so_du_cuoi_ky_vnd bigint CHECK (tong_so_du_cuoi_ky_vnd >= 0),
    tong_thu_cong_vnd bigint CHECK (tong_thu_cong_vnd >= 0),
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    hoan_tat_luc timestamptz,
    CONSTRAINT ck_phien_doi_soat_ky CHECK (den_luc > tu_luc),
    CONSTRAINT ck_phien_doi_soat_nguoi_chay CHECK (
        (loai_chay = 'tu_dong_02h' AND nguoi_chay_id IS NULL AND ma_y_dinh IS NULL AND du_lieu_bam IS NULL)
        OR (loai_chay = 'thu_cong' AND nguoi_chay_id IS NOT NULL AND ma_y_dinh IS NOT NULL AND du_lieu_bam IS NOT NULL)
    ),
    CONSTRAINT uq_phien_doi_soat_y_dinh UNIQUE (nguoi_chay_id, ma_y_dinh),
    -- AC-13.2: nguồn cổng không sẵn sàng thì không bao giờ được kết luận khớp hoàn toàn.
    CONSTRAINT ck_phien_doi_soat_khop_can_nguon CHECK (
        trang_thai IS DISTINCT FROM 'khop_hoan_toan' OR trang_thai_nguon_cong = 'SAN_SANG'
    ),
    CONSTRAINT ck_phien_doi_soat_ly_do_thieu_nguon CHECK (
        trang_thai_nguon_cong IS NULL
        OR (trang_thai_nguon_cong = 'SAN_SANG' AND ly_do_thieu_nguon IS NULL)
        OR (trang_thai_nguon_cong <> 'SAN_SANG' AND ly_do_thieu_nguon IS NOT NULL)
    ),
    CONSTRAINT ck_phien_doi_soat_trang_thai_xu_ly CHECK (
        (trang_thai_xu_ly = 'dang_chay' AND trang_thai IS NULL AND moc_chot IS NULL AND hoan_tat_luc IS NULL)
        OR (
            trang_thai_xu_ly = 'da_xong'
            AND trang_thai IS NOT NULL AND moc_chot IS NOT NULL AND trang_thai_nguon_cong IS NOT NULL
            AND tong_so_du_dau_ky_vnd IS NOT NULL AND tong_nap_trong_ky_vnd IS NOT NULL
            AND tong_hoan_trong_ky_vnd IS NOT NULL AND tong_dieu_chinh_rong_vnd IS NOT NULL
            AND tong_mua_goi_trong_ky_vnd IS NOT NULL AND tong_so_du_cuoi_ky_vnd IS NOT NULL
            AND hoan_tat_luc IS NOT NULL
        )
        OR (trang_thai_xu_ly = 'that_bai' AND trang_thai IS NULL AND hoan_tat_luc IS NOT NULL)
    )
);

-- Một phiên tự động còn hiệu lực mỗi kỳ; phiên lỗi được chạy lại. Phiên thủ công lưu riêng từng yêu cầu.
CREATE UNIQUE INDEX uq_phien_doi_soat_tu_dong ON se214.phien_doi_soat(tu_luc, den_luc)
    WHERE loai_chay = 'tu_dong_02h' AND trang_thai_xu_ly <> 'that_bai';
CREATE INDEX ix_phien_doi_soat_tao_luc ON se214.phien_doi_soat(tao_luc DESC, id);
CREATE INDEX ix_phien_doi_soat_ky ON se214.phien_doi_soat(tu_luc, den_luc);

CREATE TABLE se214.sai_lech_doi_soat (
    id uuid PRIMARY KEY,
    phien_id uuid NOT NULL REFERENCES se214.phien_doi_soat(id) ON DELETE RESTRICT,
    loai_sai_lech text NOT NULL CHECK (
        loai_sai_lech IN (
            'CONG_THU_CHUA_CONG_VI',
            'VI_CONG_KHONG_CO_CONG',
            'CONG_LAP_MA_THU_TIEN',
            'LECH_SO_TIEN',
            'LECH_SO_DU_KY',
            'LECH_THOI_LUONG_GOI',
            'THIEU_NGUON_CONG'
        )
    ),
    giao_dich_vi_id uuid REFERENCES se214.giao_dich_vi(id) ON DELETE RESTRICT,
    tai_khoan_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    yeu_cau_nap_id uuid REFERENCES se214.yeu_cau_nap_vi(id) ON DELETE RESTRICT,
    ma_thu_tien_cong text CHECK (ma_thu_tien_cong IS NULL OR btrim(ma_thu_tien_cong) <> ''),
    so_tien_cong_vnd bigint,
    so_tien_noi_bo_vnd bigint,
    chenh_lech_vnd bigint,
    mo_ta text NOT NULL CHECK (btrim(mo_ta) <> '')
);

CREATE INDEX ix_sai_lech_doi_soat_phien ON se214.sai_lech_doi_soat(phien_id, id);
