-- V14__nap_vi_khieu_nai_boi_hoan_va_dieu_chinh.sql
-- S3-03 (Sang): dữ liệu nạp ví (UC-10), khiếu nại giao dịch (UC-12), bồi hoàn (UC-23) và điều chỉnh ví (UC-24).
-- Theo hợp đồng S3-01/S3-02 trong docs/sprint-3 (cổng mô phỏng có nhãn); bảng chuyển từ thiết kế V6/V7 trên Drive
-- (05_Database/database-design-sprint-3.md), đánh số lại vì main đã có V1..V13. Không sửa dữ liệu Sprint 2.
--
-- Thứ tự khóa trong use case (S3-03): tài khoản theo thứ tự ID -> giao dịch gốc -> phiếu -> ví.
-- Không giữ khóa DB khi gọi cổng thanh toán hoặc kho ảnh. Trần bù động (tổng đã bù <= thiệt hại xác minh)
-- và chiều 'cong' của điều chỉnh bù được kiểm trong use case dưới khóa giao dịch gốc, không dựa vào CHECK tĩnh.

-- 0. Khóa ghép để FK chặn tham chiếu chéo chủ ví / ví khác.
ALTER TABLE se214.vi_dien_tu ADD CONSTRAINT uq_vi_dien_tu_id_tai_khoan UNIQUE (id, tai_khoan_id);
ALTER TABLE se214.giao_dich_vi ADD CONSTRAINT uq_giao_dich_vi_vi_id UNIQUE (vi_id, id);

-- 1. YÊU CẦU NẠP VÍ: tách khỏi sổ; chỉ khoản thu đã xác minh mới sinh bút toán nap_tien.
CREATE TABLE se214.yeu_cau_nap_vi (
    id uuid PRIMARY KEY,
    vi_id uuid NOT NULL REFERENCES se214.vi_dien_tu(id) ON DELETE RESTRICT,
    ma_yeu_cau_nap text NOT NULL UNIQUE CHECK (btrim(ma_yeu_cau_nap) <> ''),
    ma_y_dinh text NOT NULL CHECK (btrim(ma_y_dinh) <> ''),
    du_lieu_bam text NOT NULL CHECK (btrim(du_lieu_bam) <> ''),
    ma_nha_cung_cap text NOT NULL CHECK (btrim(ma_nha_cung_cap) <> ''),
    la_mo_phong boolean NOT NULL,
    ma_phien_cong text CHECK (ma_phien_cong IS NULL OR btrim(ma_phien_cong) <> ''),
    url_thanh_toan text CHECK (url_thanh_toan IS NULL OR btrim(url_thanh_toan) <> ''),
    so_tien_vnd bigint NOT NULL CHECK (
        so_tien_vnd BETWEEN 10000 AND 10000000 AND so_tien_vnd % 10000 = 0
    ),
    tao_luc timestamptz NOT NULL,
    han_thanh_toan timestamptz NOT NULL,
    trang_thai text NOT NULL DEFAULT 'cho_thanh_toan' CHECK (
        trang_thai IN ('cho_thanh_toan', 'thanh_cong', 'that_bai', 'da_huy')
    ),
    ly_do_dong_phien text CHECK (ly_do_dong_phien IS NULL OR btrim(ly_do_dong_phien) <> ''),
    ma_thu_tien_cong text CHECK (ma_thu_tien_cong IS NULL OR btrim(ma_thu_tien_cong) <> ''),
    thoi_diem_thanh_toan_tai_cong timestamptz,
    thanh_toan_qua_han boolean GENERATED ALWAYS AS (
        COALESCE(thoi_diem_thanh_toan_tai_cong >= han_thanh_toan, false)
    ) STORED,
    giao_dich_vi_id uuid UNIQUE,
    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_yeu_cau_nap_giao_dich FOREIGN KEY (vi_id, giao_dich_vi_id)
        REFERENCES se214.giao_dich_vi(vi_id, id) ON DELETE RESTRICT,
    CONSTRAINT uq_yeu_cau_nap_y_dinh UNIQUE (vi_id, ma_y_dinh),
    CONSTRAINT uq_yeu_cau_nap_phien_cong UNIQUE (ma_nha_cung_cap, ma_phien_cong),
    CONSTRAINT uq_yeu_cau_nap_thu_tien UNIQUE (ma_nha_cung_cap, ma_thu_tien_cong),
    CONSTRAINT ck_yeu_cau_nap_han CHECK (han_thanh_toan = tao_luc + interval '5 minutes'),
    -- Khoản thu hợp lệ đến muộn sau khi phiên đã đóng vẫn chuyển sang thanh_cong (AC-11.3), giữ lý do đóng cũ.
    CONSTRAINT ck_yeu_cau_nap_trang_thai CHECK (
        (trang_thai = 'cho_thanh_toan' AND giao_dich_vi_id IS NULL AND ly_do_dong_phien IS NULL)
        OR (trang_thai IN ('that_bai', 'da_huy') AND giao_dich_vi_id IS NULL AND ly_do_dong_phien IS NOT NULL)
        OR (
            trang_thai = 'thanh_cong'
            AND giao_dich_vi_id IS NOT NULL
            AND ma_thu_tien_cong IS NOT NULL
            AND thoi_diem_thanh_toan_tai_cong IS NOT NULL
        )
    )
);

CREATE INDEX ix_yeu_cau_nap_vi_luc ON se214.yeu_cau_nap_vi(vi_id, tao_luc DESC, id);
CREATE INDEX ix_yeu_cau_nap_cho_han ON se214.yeu_cau_nap_vi(han_thanh_toan, id)
    WHERE trang_thai = 'cho_thanh_toan';

-- 2. PHIẾU KHIẾU NẠI GIAO DỊCH: người gửi phải là chủ ví của giao dịch gốc; tối đa một phiếu chờ mỗi giao dịch.
CREATE TABLE se214.khieu_nai_giao_dich (
    id uuid PRIMARY KEY,
    nguoi_gui_id uuid NOT NULL,
    vi_id uuid NOT NULL,
    giao_dich_goc_id uuid NOT NULL,
    phieu_truoc_id uuid,
    ly_do text NOT NULL CHECK (btrim(ly_do) <> ''),
    can_cu_bo_sung text CHECK (can_cu_bo_sung IS NULL OR btrim(can_cu_bo_sung) <> ''),
    ma_y_dinh text NOT NULL CHECK (btrim(ma_y_dinh) <> ''),
    du_lieu_bam text NOT NULL CHECK (btrim(du_lieu_bam) <> ''),
    trang_thai text NOT NULL DEFAULT 'cho_giai_quyet' CHECK (
        trang_thai IN ('cho_giai_quyet', 'da_chap_thuan', 'da_tu_choi')
    ),
    nguoi_quyet_dinh_id uuid REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    ly_do_quyet_dinh text,
    ma_y_dinh_quyet_dinh text,
    quyet_dinh_luc timestamptz,
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_khieu_nai_chu_vi FOREIGN KEY (vi_id, nguoi_gui_id)
        REFERENCES se214.vi_dien_tu(id, tai_khoan_id) ON DELETE RESTRICT,
    CONSTRAINT fk_khieu_nai_giao_dich_goc FOREIGN KEY (vi_id, giao_dich_goc_id)
        REFERENCES se214.giao_dich_vi(vi_id, id) ON DELETE RESTRICT,
    CONSTRAINT uq_khieu_nai_goc_id UNIQUE (giao_dich_goc_id, id),
    CONSTRAINT uq_khieu_nai_nguoi_gui_id UNIQUE (nguoi_gui_id, id),
    CONSTRAINT uq_khieu_nai_y_dinh UNIQUE (nguoi_gui_id, ma_y_dinh),
    CONSTRAINT fk_khieu_nai_phieu_truoc FOREIGN KEY (giao_dich_goc_id, phieu_truoc_id)
        REFERENCES se214.khieu_nai_giao_dich(giao_dich_goc_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_khieu_nai_phieu_truoc CHECK (
        phieu_truoc_id IS NULL OR (phieu_truoc_id <> id AND can_cu_bo_sung IS NOT NULL)
    ),
    CONSTRAINT ck_khieu_nai_quyet_dinh CHECK (
        (
            trang_thai = 'cho_giai_quyet'
            AND nguoi_quyet_dinh_id IS NULL AND ly_do_quyet_dinh IS NULL
            AND ma_y_dinh_quyet_dinh IS NULL AND quyet_dinh_luc IS NULL
        )
        OR (
            trang_thai IN ('da_chap_thuan', 'da_tu_choi')
            AND nguoi_quyet_dinh_id IS NOT NULL
            AND ly_do_quyet_dinh IS NOT NULL AND btrim(ly_do_quyet_dinh) <> ''
            AND ma_y_dinh_quyet_dinh IS NOT NULL AND btrim(ma_y_dinh_quyet_dinh) <> ''
            AND quyet_dinh_luc IS NOT NULL
        )
    )
);

CREATE UNIQUE INDEX uq_khieu_nai_dang_cho ON se214.khieu_nai_giao_dich(giao_dich_goc_id)
    WHERE trang_thai = 'cho_giai_quyet';
CREATE INDEX ix_khieu_nai_hang_cho ON se214.khieu_nai_giao_dich(trang_thai, tao_luc, id);
CREATE INDEX ix_khieu_nai_nguoi_gui ON se214.khieu_nai_giao_dich(nguoi_gui_id, tao_luc DESC, id);

-- 3. ẢNH BẰNG CHỨNG KHIẾU NẠI: 1–5 ảnh/phiếu, chỉ chủ ảnh gắn vào phiếu của mình; cùng vòng đời tệp với V13.
CREATE TABLE se214.anh_khieu_nai (
    id uuid PRIMARY KEY,
    nguoi_tai_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    khieu_nai_id uuid,
    khoa_tep text NOT NULL UNIQUE CHECK (btrim(khoa_tep) <> ''),
    ten_tep_goc text NOT NULL CHECK (btrim(ten_tep_goc) <> ''),
    mime_type text NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/png', 'image/webp')),
    kich_thuoc_byte bigint NOT NULL CHECK (kich_thuoc_byte BETWEEN 1 AND 10000000),
    sha256 text NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    ma_y_dinh text NOT NULL CHECK (btrim(ma_y_dinh) <> ''),
    thu_tu integer,
    trang_thai text NOT NULL DEFAULT 'cho_tai' CHECK (trang_thai IN ('cho_tai', 'tam', 'da_gan', 'cho_don')),
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_anh_khieu_nai_chu_phieu FOREIGN KEY (nguoi_tai_id, khieu_nai_id)
        REFERENCES se214.khieu_nai_giao_dich(nguoi_gui_id, id) ON DELETE RESTRICT,
    CONSTRAINT uq_anh_khieu_nai_y_dinh UNIQUE (nguoi_tai_id, ma_y_dinh),
    CONSTRAINT uq_anh_khieu_nai_thu_tu UNIQUE (khieu_nai_id, thu_tu),
    CONSTRAINT ck_anh_khieu_nai_gan CHECK (
        (trang_thai = 'da_gan' AND khieu_nai_id IS NOT NULL AND thu_tu IS NOT NULL AND thu_tu BETWEEN 1 AND 5)
        OR (trang_thai IN ('cho_tai', 'tam', 'cho_don') AND khieu_nai_id IS NULL AND thu_tu IS NULL)
    )
);

CREATE INDEX ix_anh_khieu_nai_cho_don ON se214.anh_khieu_nai(trang_thai, tao_luc, id)
    WHERE trang_thai IN ('cho_tai', 'tam', 'cho_don');

-- 4. LIÊN KẾT BÙT TOÁN BỒI HOÀN / ĐIỀU CHỈNH: căn cứ tính tổng đã bù theo giao dịch gốc (AC-13.3, AC-14.3).
--    Bút toán tiền vẫn nằm ở giao_dich_vi (ledger chỉ ghi thêm); bảng này giữ người làm, lý do và liên kết gốc.
CREATE TABLE se214.boi_hoan_dieu_chinh_vi (
    giao_dich_vi_id uuid PRIMARY KEY,
    vi_id uuid NOT NULL,
    nguoi_thuc_hien_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE RESTRICT,
    loai text NOT NULL CHECK (loai IN ('boi_hoan', 'dieu_chinh')),
    la_bu_thiet_hai boolean NOT NULL,
    giao_dich_goc_id uuid,
    khieu_nai_id uuid UNIQUE,
    ly_do text NOT NULL CHECK (btrim(ly_do) <> ''),
    tao_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_xu_ly_vi_but_toan FOREIGN KEY (vi_id, giao_dich_vi_id)
        REFERENCES se214.giao_dich_vi(vi_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_xu_ly_vi_giao_dich_goc FOREIGN KEY (vi_id, giao_dich_goc_id)
        REFERENCES se214.giao_dich_vi(vi_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_xu_ly_vi_khieu_nai FOREIGN KEY (giao_dich_goc_id, khieu_nai_id)
        REFERENCES se214.khieu_nai_giao_dich(giao_dich_goc_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_xu_ly_vi_khac_goc CHECK (giao_dich_goc_id IS DISTINCT FROM giao_dich_vi_id),
    CONSTRAINT ck_xu_ly_vi_loai CHECK (
        (loai = 'boi_hoan' AND la_bu_thiet_hai AND giao_dich_goc_id IS NOT NULL AND khieu_nai_id IS NOT NULL)
        OR (loai = 'dieu_chinh' AND khieu_nai_id IS NULL AND la_bu_thiet_hai = (giao_dich_goc_id IS NOT NULL))
    )
);

CREATE INDEX ix_xu_ly_vi_giao_dich_goc ON se214.boi_hoan_dieu_chinh_vi(giao_dich_goc_id)
    WHERE la_bu_thiet_hai;
CREATE INDEX ix_xu_ly_vi_vi_luc ON se214.boi_hoan_dieu_chinh_vi(vi_id, tao_luc DESC, giao_dich_vi_id);

-- 5. Thống kê doanh thu/nạp theo kỳ (UC-19..21) đọc bút toán thành công theo loại và thời điểm ghi nhận.
CREATE INDEX ix_giao_dich_vi_loai_thoi_diem ON se214.giao_dich_vi(loai, thoi_diem_ghi_nhan, id)
    WHERE trang_thai = 'thanh_cong';

-- 6. Nhật ký kiểm toán: thêm hành động tài chính Sprint 3, giữ nguyên mọi giá trị V1..V4.
ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_hanh_dong;
ALTER TABLE se214.nhat_ky_kiem_toan ADD CONSTRAINT ck_nhat_ky_hanh_dong CHECK (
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
        'cong_don_goi',
        'gui_khieu_nai',
        'chap_thuan_khieu_nai',
        'tu_choi_khieu_nai',
        'dieu_chinh_vi',
        'chay_doi_soat'
    )
);

ALTER TABLE se214.nhat_ky_kiem_toan DROP CONSTRAINT IF EXISTS ck_nhat_ky_ly_do;
ALTER TABLE se214.nhat_ky_kiem_toan ADD CONSTRAINT ck_nhat_ky_ly_do CHECK (
    (ly_do IS NULL OR btrim(ly_do) <> '')
    AND (
        hanh_dong NOT IN (
            'tu_choi',
            'xac_nhan_vi_pham',
            'bac_bo_bao_cao',
            'khoa_tai_khoan',
            'tu_choi_khoa_tai_khoan',
            'mo_khoa_tai_khoan',
            'chap_thuan_khieu_nai',
            'tu_choi_khieu_nai',
            'dieu_chinh_vi'
        )
        OR (ly_do IS NOT NULL AND btrim(ly_do) <> '')
    )
);
