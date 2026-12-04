-- SE214 - Flyway V3: Bao cao vi pham, anh bang chung, thong bao, su kien vi pham,
-- yeu cau khoa tai khoan va mo rong yeu_cau_ghi / nhat_ky_kiem_toan / su_kien_goi.
-- Bam sat hop dong Muc 5.1 cua docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md (S2-02).
-- Giu tuong thich xuoi voi V1 (Sprint 1) va V4 (Vi & Goi day tin).

-- 1. MO RONG BANG se214.bao_cao_vi_pham
ALTER TABLE se214.bao_cao_vi_pham
    ADD COLUMN IF NOT EXISTS mo_ta text CHECK (mo_ta IS NULL OR btrim(mo_ta) <> ''),
    ADD COLUMN IF NOT EXISTS phien_ban_ket_luan_id uuid,
    ADD COLUMN IF NOT EXISTS nguoi_xu_ly_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS xu_ly_luc timestamptz,
    ADD COLUMN IF NOT EXISTS ly_do_quyet_dinh text CHECK (ly_do_quyet_dinh IS NULL OR btrim(ly_do_quyet_dinh) <> '');

ALTER TABLE se214.bao_cao_vi_pham
    DROP CONSTRAINT IF EXISTS fk_bao_cao_ban_ket_luan;
ALTER TABLE se214.bao_cao_vi_pham
    ADD CONSTRAINT fk_bao_cao_ban_ket_luan
        FOREIGN KEY (tin_id, phien_ban_ket_luan_id)
        REFERENCES se214.phien_ban_tin(tin_id, id)
        ON DELETE RESTRICT;

ALTER TABLE se214.bao_cao_vi_pham DROP CONSTRAINT IF EXISTS bao_cao_vi_pham_trang_thai_check;
ALTER TABLE se214.bao_cao_vi_pham DROP CONSTRAINT IF EXISTS ck_bao_cao_trang_thai;
ALTER TABLE se214.bao_cao_vi_pham DROP CONSTRAINT IF EXISTS ck_bao_cao_dong;
ALTER TABLE se214.bao_cao_vi_pham DROP CONSTRAINT IF EXISTS ck_bao_cao_trang_thai_hop_le;

ALTER TABLE se214.bao_cao_vi_pham
    ADD CONSTRAINT ck_bao_cao_trang_thai CHECK (
        trang_thai IN ('cho_xu_ly', 'da_xac_nhan', 'da_bac_bo', 'da_dong')
    );

ALTER TABLE se214.bao_cao_vi_pham
    ADD CONSTRAINT ck_bao_cao_trang_thai_hop_le CHECK (
        (
            trang_thai = 'cho_xu_ly'
            AND ly_do_dong IS NULL
            AND dong_luc IS NULL
            AND phien_ban_ket_luan_id IS NULL
            AND nguoi_xu_ly_id IS NULL
            AND xu_ly_luc IS NULL
            AND ly_do_quyet_dinh IS NULL
        )
        OR (
            trang_thai = 'da_dong'
            AND ly_do_dong IS NOT NULL
            AND ly_do_dong = 'tin_da_xoa'
            AND dong_luc IS NOT NULL
            AND phien_ban_ket_luan_id IS NULL
            AND ly_do_quyet_dinh IS NULL
        )
        OR (
            trang_thai IN ('da_xac_nhan', 'da_bac_bo')
            AND ly_do_dong IS NULL
            AND dong_luc IS NULL
            AND phien_ban_ket_luan_id IS NOT NULL
            AND nguoi_xu_ly_id IS NOT NULL
            AND xu_ly_luc IS NOT NULL
            AND ly_do_quyet_dinh IS NOT NULL
            AND btrim(ly_do_quyet_dinh) <> ''
        )
    );

CREATE INDEX IF NOT EXISTS ix_bao_cao_nguoi_tin_gui_luc
    ON se214.bao_cao_vi_pham(nguoi_gui_id, tin_id, gui_luc DESC);

-- 2. BANG ANH BANG CHUNG RIENG TU (se214.anh_bang_chung)
CREATE TABLE IF NOT EXISTS se214.anh_bang_chung (
    id uuid PRIMARY KEY,
    nguoi_tai_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    bao_cao_id uuid REFERENCES se214.bao_cao_vi_pham(id) ON DELETE RESTRICT,
    khoa_tep_goc text NOT NULL CHECK (btrim(khoa_tep_goc) <> ''),
    khoa_anh_hien_thi text CHECK (khoa_anh_hien_thi IS NULL OR btrim(khoa_anh_hien_thi) <> ''),
    mime_type text NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/png', 'image/webp')),
    kich_thuoc_byte bigint NOT NULL CHECK (kich_thuoc_byte BETWEEN 1 AND 10000000),
    thu_tu integer,
    trang_thai text NOT NULL DEFAULT 'tam' CHECK (trang_thai IN ('tam', 'da_gan', 'cho_don')),
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_anh_bang_chung_thu_tu UNIQUE (bao_cao_id, thu_tu),
    CONSTRAINT ck_anh_bang_chung_gan CHECK (
        (
            trang_thai = 'da_gan'
            AND bao_cao_id IS NOT NULL
            AND thu_tu IS NOT NULL
            AND thu_tu BETWEEN 1 AND 5
        )
        OR (
            trang_thai IN ('tam', 'cho_don')
            AND bao_cao_id IS NULL
            AND thu_tu IS NULL
        )
    )
);

CREATE INDEX IF NOT EXISTS ix_anh_bang_chung_nguoi_trang_thai
    ON se214.anh_bang_chung(nguoi_tai_id, trang_thai);
CREATE INDEX IF NOT EXISTS ix_anh_bang_chung_bao_cao
    ON se214.anh_bang_chung(bao_cao_id);

-- 3. BANG THONG BAO KET QUA BAO CAO (se214.thong_bao)
CREATE TABLE IF NOT EXISTS se214.thong_bao (
    id uuid PRIMARY KEY,
    nguoi_nhan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    bao_cao_id uuid NOT NULL REFERENCES se214.bao_cao_vi_pham(id) ON DELETE RESTRICT,
    loai_thong_bao text NOT NULL CHECK (
        loai_thong_bao IN ('bao_cao_xac_nhan', 'bao_cao_bac_bo', 'bao_cao_dong_tin_xoa')
    ),
    tieu_de text NOT NULL CHECK (btrim(tieu_de) <> ''),
    noi_dung text NOT NULL CHECK (btrim(noi_dung) <> ''),
    da_doc boolean NOT NULL DEFAULT false,
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_thong_bao_bao_cao_loai UNIQUE (bao_cao_id, loai_thong_bao)
);

CREATE INDEX IF NOT EXISTS ix_thong_bao_nguoi_nhan
    ON se214.thong_bao(nguoi_nhan_id, tao_luc DESC, id);

-- 4. BANG SU KIEN VI PHAM (toi da 1 su kien moi tin - AC-08.1)
CREATE TABLE IF NOT EXISTS se214.su_kien_vi_pham (
    id uuid PRIMARY KEY,
    tin_id uuid NOT NULL UNIQUE REFERENCES se214.tin_bat_dong_san(id) ON DELETE RESTRICT,
    chu_tin_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    phien_ban_ket_luan_id uuid NOT NULL,
    thoi_diem timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_su_kien_vi_pham_ban
        FOREIGN KEY (tin_id, phien_ban_ket_luan_id)
        REFERENCES se214.phien_ban_tin(tin_id, id)
        ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS ix_su_kien_vi_pham_chu
    ON se214.su_kien_vi_pham(chu_tin_id, thoi_diem DESC);

-- 5. BANG YEU CAU KHOA TAI KHOAN (toi da 1 phieu cho_admin moi tai khoan - AC-08.4)
CREATE TABLE IF NOT EXISTS se214.yeu_cau_khoa_tai_khoan (
    id uuid PRIMARY KEY,
    tai_khoan_bi_de_xuat_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    nguoi_de_xuat_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    trang_thai text NOT NULL DEFAULT 'cho_admin' CHECK (
        trang_thai IN ('cho_admin', 'da_duyet', 'bi_tu_choi')
    ),
    ly_do_de_xuat text NOT NULL CHECK (btrim(ly_do_de_xuat) <> ''),
    snapshot_can_cu jsonb NOT NULL CHECK (jsonb_typeof(snapshot_can_cu) = 'object'),
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    nguoi_quyet_dinh_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    quyet_dinh_luc timestamptz,
    ly_do_quyet_dinh text,
    CONSTRAINT ck_yeu_cau_khoa_trang_thai CHECK (
        (
            trang_thai = 'cho_admin'
            AND nguoi_quyet_dinh_id IS NULL
            AND quyet_dinh_luc IS NULL
            AND ly_do_quyet_dinh IS NULL
        )
        OR (
            trang_thai IN ('da_duyet', 'bi_tu_choi')
            AND nguoi_quyet_dinh_id IS NOT NULL
            AND quyet_dinh_luc IS NOT NULL
            AND ly_do_quyet_dinh IS NOT NULL
            AND btrim(ly_do_quyet_dinh) <> ''
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_yeu_cau_khoa_cho_admin
    ON se214.yeu_cau_khoa_tai_khoan(tai_khoan_bi_de_xuat_id)
    WHERE trang_thai = 'cho_admin';

CREATE INDEX IF NOT EXISTS ix_yeu_cau_khoa_tai_khoan
    ON se214.yeu_cau_khoa_tai_khoan(tai_khoan_bi_de_xuat_id, tao_luc DESC);

-- 6. MO RONG se214.su_kien_goi CHO NHANH GO TIN VI PHAM (UC-14a) & GIU TUONG THICH VOI V4 (mua_moi, cong_don, het_han)
ALTER TABLE se214.su_kien_goi DROP CONSTRAINT IF EXISTS su_kien_goi_loai_check;
ALTER TABLE se214.su_kien_goi DROP CONSTRAINT IF EXISTS ck_su_kien_goi_loai;
ALTER TABLE se214.su_kien_goi
    ADD CONSTRAINT ck_su_kien_goi_loai CHECK (
        loai IN (
            'tam_dung',
            'chay_tiep',
            'ket_thuc_do_xoa',
            'ket_thuc_do_go_vi_pham',
            'mua_moi',
            'cong_don',
            'het_han'
        )
    );

-- 7. MO RONG se214.nhat_ky_kiem_toan CHO BAO CAO & QUAN TRI & GIU TUONG THICH VOI V4 (mua_goi, cong_don_goi)
ALTER TABLE se214.nhat_ky_kiem_toan ALTER COLUMN tin_id DROP NOT NULL;
ALTER TABLE se214.nhat_ky_kiem_toan
    ADD COLUMN IF NOT EXISTS tai_khoan_muc_tieu_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT;

ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_doi_tuong;
ALTER TABLE se214.nhat_ky_kiem_toan
    ADD CONSTRAINT ck_nhat_ky_doi_tuong CHECK (
        tin_id IS NOT NULL OR tai_khoan_muc_tieu_id IS NOT NULL
    );

ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_phien_ban_tin;
ALTER TABLE se214.nhat_ky_kiem_toan
    ADD CONSTRAINT ck_nhat_ky_phien_ban_tin CHECK (
        phien_ban_tin_id IS NULL OR tin_id IS NOT NULL
    );

ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS nhat_ky_kiem_toan_hanh_dong_check;
ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_hanh_dong;
ALTER TABLE se214.nhat_ky_kiem_toan
    ADD CONSTRAINT ck_nhat_ky_hanh_dong CHECK (
        hanh_dong IN (
            'dang_tin',
            'sua_tin',
            'xoa_tin',
            'phe_duyet',
            'tu_choi',
            'gui_bao_cao',
            'xac_nhan_vi_pham',
            'bac_bo_bao_cao',
            'dong_bao_cao_tin_xoa',
            'tao_yeu_cau_khoa',
            'tao_tai_khoan',
            'cap_nhat_tai_khoan',
            'khoa_tai_khoan',
            'tu_choi_khoa_tai_khoan',
            'mo_khoa_tai_khoan',
            'mua_goi',
            'cong_don_goi'
        )
    );

ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_ly_do;
ALTER TABLE se214.nhat_ky_kiem_toan
    ADD CONSTRAINT ck_nhat_ky_ly_do CHECK (
        (ly_do IS NULL OR btrim(ly_do) <> '')
        AND (
            hanh_dong NOT IN (
                'tu_choi',
                'xac_nhan_vi_pham',
                'bac_bo_bao_cao',
                'khoa_tai_khoan',
                'tu_choi_khoa_tai_khoan',
                'mo_khoa_tai_khoan'
            )
            OR (ly_do IS NOT NULL AND btrim(ly_do) <> '')
        )
    );

-- 8. MO RONG se214.yeu_cau_ghi CHO REPLAY BAO CAO & QUAN TRI (QD-S2-03 & Muc 3.4)
ALTER TABLE se214.yeu_cau_ghi DROP CONSTRAINT IF EXISTS yeu_cau_ghi_loai_thao_tac_check;
ALTER TABLE se214.yeu_cau_ghi DROP CONSTRAINT IF EXISTS ck_yeu_cau_loai_thao_tac;
ALTER TABLE se214.yeu_cau_ghi
    ADD CONSTRAINT ck_yeu_cau_loai_thao_tac CHECK (
        loai_thao_tac IN (
            'dang_tin',
            'sua_tin',
            'xoa_tin',
            'quyet_dinh',
            'gui_bao_cao',
            'xu_ly_bao_cao',
            'tao_yeu_cau_khoa',
            'quyet_dinh_yeu_cau_khoa',
            'mo_khoa_tai_khoan',
            'tao_tai_khoan_quan_tri',
            'cap_nhat_tai_khoan_quan_tri'
        )
    );

ALTER TABLE se214.yeu_cau_ghi
    ALTER COLUMN tin_ket_qua_id DROP NOT NULL,
    ALTER COLUMN trang_thai_ket_qua DROP NOT NULL,
    ALTER COLUMN phien_ban_cap_nhat_ket_qua DROP NOT NULL;

ALTER TABLE se214.yeu_cau_ghi
    ADD COLUMN IF NOT EXISTS ket_qua_json jsonb,
    ADD COLUMN IF NOT EXISTS trang_thai_xu_ly text NOT NULL DEFAULT 'hoan_tat'
        CHECK (trang_thai_xu_ly IN ('dang_xu_ly', 'hoan_tat', 'can_thu_hoi_provider')),
    ADD COLUMN IF NOT EXISTS lease_id uuid,
    ADD COLUMN IF NOT EXISTS lease_den_luc timestamptz,
    ADD COLUMN IF NOT EXISTS provider_user_id uuid;

ALTER TABLE se214.yeu_cau_ghi DROP CONSTRAINT IF EXISTS ck_yeu_cau_phien_ban_ket_qua;
ALTER TABLE se214.yeu_cau_ghi
    ADD CONSTRAINT ck_yeu_cau_phien_ban_ket_qua CHECK (
        phien_ban_ket_qua_id IS NULL OR tin_ket_qua_id IS NOT NULL
    );

ALTER TABLE se214.yeu_cau_ghi DROP CONSTRAINT IF EXISTS ck_yeu_cau_ket_qua_theo_nhom;
ALTER TABLE se214.yeu_cau_ghi
    ADD CONSTRAINT ck_yeu_cau_ket_qua_theo_nhom CHECK (
        (
            loai_thao_tac IN ('dang_tin', 'sua_tin', 'xoa_tin', 'quyet_dinh')
            AND tin_ket_qua_id IS NOT NULL
            AND trang_thai_ket_qua IS NOT NULL
            AND phien_ban_cap_nhat_ket_qua IS NOT NULL
            AND trang_thai_xu_ly = 'hoan_tat'
            AND lease_id IS NULL
            AND lease_den_luc IS NULL
        )
        OR (
            loai_thao_tac IN (
                'gui_bao_cao',
                'xu_ly_bao_cao',
                'tao_yeu_cau_khoa',
                'quyet_dinh_yeu_cau_khoa',
                'mo_khoa_tai_khoan',
                'tao_tai_khoan_quan_tri',
                'cap_nhat_tai_khoan_quan_tri'
            )
            AND trang_thai_xu_ly = 'hoan_tat'
            AND ket_qua_json IS NOT NULL
            AND jsonb_typeof(ket_qua_json) = 'object'
            AND lease_id IS NULL
            AND lease_den_luc IS NULL
        )
        OR (
            loai_thao_tac = 'tao_tai_khoan_quan_tri'
            AND trang_thai_xu_ly = 'dang_xu_ly'
            AND lease_id IS NOT NULL
            AND lease_den_luc IS NOT NULL
            AND ket_qua_json IS NULL
        )
        OR (
            loai_thao_tac = 'tao_tai_khoan_quan_tri'
            AND trang_thai_xu_ly = 'can_thu_hoi_provider'
            AND provider_user_id IS NOT NULL
            AND lease_id IS NULL
            AND lease_den_luc IS NULL
        )
    );
