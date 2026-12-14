-- ============================================================================
-- SE214 Sprint 3 (S3-13) - Seed du lieu chuan NFR (1.000 tai khoan, 10.000 tin)
-- Dataset version : s3-nfr-dataset-v1.0
-- Tuong thich     : Flyway V1..V11 (va an toan khi nang cap len V12+)
-- Nguyen tac      :
--   1. Chi chay tren CSDL PostgreSQL co lap co ten bat dau bang 's3_nfr_' va dang trong.
--   2. Khong chua du lieu that/bi mat; toan bo email dung domain '.invalid'.
--   3. Khong tu tao anh tren Supabase Storage hay phien dang nhap o file SQL nay
--      (dung prepare-nfr-02-images.ps1 va provision-nfr-sessions.ps1 rieng).
-- Cach chay:
--   psql -X -v ON_ERROR_STOP=1 -d s3_nfr_load -f scripts/nfr/seed-nfr-sprint-3.sql
-- ============================================================================

BEGIN;

-- Bao ve chong chay nham vao DB chinh hoac DB da co du lieu
DO $$
BEGIN
    IF current_database() !~ '^s3_nfr_' THEN
        RAISE EXCEPTION 'Tu choi seed: ten CSDL hien tai (%) phai bat dau bang s3_nfr_', current_database();
    END IF;
    IF EXISTS (SELECT 1 FROM se214.tai_khoan) THEN
        RAISE EXCEPTION 'Tu choi seed: bang se214.tai_khoan khong trong. Hay dung CSDL s3_nfr_* sach moi.';
    END IF;
END $$;

-- ----------------------------------------------------------------------------
-- 1. 1.000 TAI KHOAN + 1.000 VI DIEN TU
--    - i = 1        : kiem_duyet_vien (hoat_dong)
--    - i = 2        : quan_tri_vien   (hoat_dong)
--    - i = 3..500   : nguoi_dung nhom 'nguoi_moi' (KHONG co lich_su_xem)
--    - i = 501..1000: nguoi_dung nhom 'co_lich_su' (CO lich_su_xem + hang doi tinh diem)
--    - i % 37 = 0   : trang_thai = 'bi_khoa' (27 tai khoan khoa de kiem chung BR-01)
-- ----------------------------------------------------------------------------
CREATE TEMP TABLE s3_nfr_accounts ON COMMIT DROP AS
SELECT
    i,
    ('32000000-0000-4000-8000-' || lpad(i::text, 12, '0'))::uuid AS id,
    ('32000000-0000-4000-8001-' || lpad(i::text, 12, '0'))::uuid AS auth_id,
    ('32000000-0000-4000-8002-' || lpad(i::text, 12, '0'))::uuid AS vi_id,
    CASE
        WHEN i = 1 THEN 'kiem_duyet_vien'
        WHEN i = 2 THEN 'quan_tri_vien'
        ELSE 'nguoi_dung'
    END AS vai_tro,
    CASE
        WHEN i > 2 AND (i % 37 = 0) THEN 'bi_khoa'
        ELSE 'hoat_dong'
    END AS trang_thai
FROM generate_series(1, 1000) AS s(i);

INSERT INTO se214.tai_khoan (
    id,
    supabase_auth_user_id,
    email,
    ho_ten,
    so_dien_thoai,
    vai_tro,
    trang_thai,
    email_da_xac_minh
)
SELECT
    id,
    auth_id,
    's3-nfr-' || lpad(i::text, 4, '0') || '@example.invalid',
    CASE
        WHEN vai_tro = 'kiem_duyet_vien' THEN 'KDV Kiem Thu NFR'
        WHEN vai_tro = 'quan_tri_vien' THEN 'QTV Kiem Thu NFR'
        ELSE 'Nguoi Dung NFR ' || lpad(i::text, 4, '0')
    END,
    '090' || lpad(((1000000 + i) % 10000000)::text, 7, '0'),
    vai_tro,
    trang_thai,
    true
FROM s3_nfr_accounts;

-- Khop schema V4: se214.vi_dien_tu yeu cau ca id va tai_khoan_id (NOT NULL UNIQUE)
INSERT INTO se214.vi_dien_tu (id, tai_khoan_id, so_du_vnd)
SELECT vi_id, id, 0
FROM s3_nfr_accounts;

-- ----------------------------------------------------------------------------
-- 2. 10.000 TIN BAT DONG SAN & PHIEN BAN TIN
--    - 5 trang thai tin:
--        n % 20 = 0 (500 tin)   : cho_kiem_duyet (co phien ban cu da_duyet + ban moi cho_kiem_duyet)
--        n % 20 = 1 (500 tin)   : bi_tu_choi     (phien_ban_da_duyet_id = NULL)
--        n % 20 = 2 (500 tin)   : bi_go_vi_pham  (co ly_do_ngung_hien_thi)
--        n % 20 = 3 (500 tin)   : da_xoa         (co ly_do_ngung_hien_thi)
--        con lai    (8.000 tin) : da_duyet       (bao gom mot phan nho chu bi_khoa de test BR-01)
--    - 7 don vi gia khop rang buoc ck_phien_ban_don_vi (V1):
--        ban      -> vnd_tong, vnd_m2
--        cho_thue -> vnd_ngay, vnd_thang, vnd_nam, vnd_m2_ngay, vnd_m2_thang
--    - 5 loai BDS : can_ho, nha_rieng, dat, phong_tro, khac
--    - 8 khu vuc  : Quan 1, Quan 3, Quan 7, Thu Duc, Binh Thanh, Go Vap, Tan Binh, Phu Nhuan
--    - Tin n = 4  : tin muc tieu NFR-02 co dinh (32000000-0000-4000-8010-000000000004,
--                   chu i = 6 hoat_dong, trang_thai = da_duyet) de gan >= 8 anh
-- ----------------------------------------------------------------------------
CREATE TEMP TABLE s3_nfr_listings ON COMMIT DROP AS
SELECT
    n AS i,
    a.id AS owner_id,
    ('32000000-0000-4000-8010-' || lpad(n::text, 12, '0'))::uuid AS tin_id,
    ('32000000-0000-4000-8020-' || lpad(n::text, 12, '0'))::uuid AS ban_id,
    ('32000000-0000-4000-8021-' || lpad(n::text, 12, '0'))::uuid AS ban_cu_id,
    CASE (n % 20)
        WHEN 0 THEN 'cho_kiem_duyet'
        WHEN 1 THEN 'bi_tu_choi'
        WHEN 2 THEN 'bi_go_vi_pham'
        WHEN 3 THEN 'da_xoa'
        ELSE 'da_duyet'
    END AS state,
    (ARRAY['can_ho', 'nha_rieng', 'dat', 'phong_tro', 'khac'])[(n % 5) + 1] AS loai_bds,
    CASE
        WHEN (n % 7) IN (0, 1) THEN 'ban'
        ELSE 'cho_thue'
    END AS loai_gd,
    (ARRAY[
        'vnd_tong',
        'vnd_m2',
        'vnd_ngay',
        'vnd_thang',
        'vnd_nam',
        'vnd_m2_ngay',
        'vnd_m2_thang'
    ])[(n % 7) + 1] AS don_vi,
    (ARRAY[
        'Quận 1',
        'Quận 3',
        'Quận 7',
        'Thủ Đức',
        'Bình Thạnh',
        'Gò Vấp',
        'Tân Bình',
        'Phú Nhuận'
    ])[(n % 8) + 1] AS khu_vuc,
    (25 + (n % 350))::numeric AS dien_tich_m2,
    CURRENT_TIMESTAMP - ((n % 28) * interval '1 day') - ((n % 1440) * interval '1 minute') AS dang_luc
FROM generate_series(1, 10000) AS s(n)
JOIN s3_nfr_accounts a ON a.i = 3 + ((n - 1) % 998);

INSERT INTO se214.tin_bat_dong_san (
    id,
    chu_id,
    trang_thai,
    ngay_dang,
    phien_ban_hien_tai_id,
    phien_ban_da_duyet_id,
    ly_do_ngung_hien_thi
)
SELECT
    tin_id,
    owner_id,
    state,
    dang_luc,
    ban_id,
    CASE
        WHEN state = 'cho_kiem_duyet' THEN ban_cu_id
        WHEN state = 'bi_tu_choi' THEN NULL
        ELSE ban_id
    END,
    CASE
        WHEN state = 'bi_go_vi_pham' THEN 'Tin bi go vi pham trong du lieu NFR Sprint 3'
        WHEN state = 'da_xoa' THEN 'Chu tin xoa trong du lieu NFR Sprint 3'
        ELSE NULL
    END
FROM s3_nfr_listings;

INSERT INTO se214.phien_ban_tin (
    id,
    tin_id,
    so_phien_ban,
    tieu_de,
    mo_ta,
    loai_giao_dich,
    loai_bds,
    gia_goc,
    don_vi_gia,
    dien_tich_m2,
    dia_chi,
    khu_vuc,
    vi_do,
    kinh_do,
    ket_qua_so_bo,
    ket_qua_kiem_duyet,
    nguoi_duyet_id,
    thoi_diem_quyet_dinh,
    ly_do_tu_choi,
    tao_luc
)
SELECT
    ver.id,
    l.tin_id,
    ver.so_phien_ban,
    CASE l.loai_bds
        WHEN 'can_ho' THEN 'Căn hộ cao cấp nhà đất ' || l.khu_vuc || ' mã #' || l.i
        WHEN 'nha_rieng' THEN 'Nhà riêng chính chủ nhà đất ' || l.khu_vuc || ' mã #' || l.i
        WHEN 'dat' THEN 'Đất nền thổ cư nhà đất ' || l.khu_vuc || ' mã #' || l.i
        WHEN 'phong_tro' THEN 'Phòng trọ đầy đủ tiện nghi nhà đất ' || l.khu_vuc || ' mã #' || l.i
        ELSE 'Bất động sản thương mại nhà đất ' || l.khu_vuc || ' mã #' || l.i
    END,
    'Dữ liệu kiểm thử tải NFR Sprint 3 (' || l.loai_gd || ', ' || l.loai_bds || ', đơn vị ' || l.don_vi || ') tại ' || l.khu_vuc || ', TP.HCM. Diện tích ' || l.dien_tich_m2 || ' m2, pháp lý rõ ràng, giao thông thuận tiện.',
    l.loai_gd,
    l.loai_bds,
    CASE l.don_vi
        WHEN 'vnd_tong'     THEN 1200000000::numeric + ((l.i % 500) * 20000000::numeric)
        WHEN 'vnd_m2'       THEN 25000000::numeric   + ((l.i % 125) * 1000000::numeric)
        WHEN 'vnd_ngay'     THEN 300000::numeric     + ((l.i % 34)  * 50000::numeric)
        WHEN 'vnd_thang'    THEN 3500000::numeric    + ((l.i % 80)  * 500000::numeric)
        WHEN 'vnd_nam'      THEN 42000000::numeric   + ((l.i % 80)  * 4000000::numeric)
        WHEN 'vnd_m2_ngay'  THEN 5000::numeric       + ((l.i % 45)  * 1000::numeric)
        WHEN 'vnd_m2_thang' THEN 120000::numeric     + ((l.i % 68)  * 10000::numeric)
    END,
    l.don_vi,
    l.dien_tich_m2,
    'Số ' || (10 + (l.i % 490)) || ' Đường NFR ' || ((l.i % 40) + 1) || ', ' || l.khu_vuc || ', TP.HCM',
    l.khu_vuc,
    round((10.7000 + ((l.i % 170) / 1000.0))::numeric, 6),
    round((106.6000 + (((l.i * 7) % 170) / 1000.0))::numeric, 6),
    'hop_le_nfr_seed',
    ver.ket_qua_kiem_duyet,
    CASE
        WHEN ver.ket_qua_kiem_duyet <> 'cho_kiem_duyet'
            THEN '32000000-0000-4000-8000-000000000001'::uuid
        ELSE NULL
    END,
    CASE
        WHEN ver.ket_qua_kiem_duyet <> 'cho_kiem_duyet' THEN l.dang_luc
        ELSE NULL
    END,
    CASE
        WHEN ver.ket_qua_kiem_duyet = 'bi_tu_choi' THEN 'Tu choi trong bo du lieu NFR Sprint 3'
        ELSE NULL
    END,
    l.dang_luc
FROM s3_nfr_listings l
CROSS JOIN LATERAL (
    SELECT
        l.ban_id AS id,
        CASE WHEN l.state = 'cho_kiem_duyet' THEN 2 ELSE 1 END AS so_phien_ban,
        CASE
            WHEN l.state IN ('cho_kiem_duyet', 'bi_tu_choi') THEN l.state
            ELSE 'da_duyet'
        END AS ket_qua_kiem_duyet
    UNION ALL
    SELECT
        l.ban_cu_id AS id,
        1 AS so_phien_ban,
        'da_duyet' AS ket_qua_kiem_duyet
    WHERE l.state = 'cho_kiem_duyet'
) ver;

-- ----------------------------------------------------------------------------
-- 3. GOI DAY TIN (DU 3 TRANG THAI: dang_hoat_dong, tam_dung_cho_duyet, het_han)
--    - tam_dung_cho_duyet : 500 tin cho_kiem_duyet (thoi_luong_con_lai = 3 days, het_han_luc = NULL)
--    - dang_hoat_dong     : tin da_duyet voi i % 25 = 5 (con hieu luc 7 ngay)
--    - dang_hoat_dong (qua han thuc te): tin da_duyet voi i % 100 = 9 (het_han_luc da qua 2 gio
--                           nhung trang_thai chua doi, de kiem chung AC-02.2 / BR-06)
--    - het_han            : tin da_duyet voi i % 25 = 7 (het_han_luc da qua 1 ngay)
-- ----------------------------------------------------------------------------
INSERT INTO se214.goi_day_tin (
    id,
    tin_id,
    trang_thai,
    thoi_luong_con_lai,
    het_han_luc
)
SELECT
    ('32000000-0000-4000-8030-' || lpad(i::text, 12, '0'))::uuid,
    tin_id,
    CASE
        WHEN state = 'cho_kiem_duyet' THEN 'tam_dung_cho_duyet'
        WHEN (i % 25 = 5) OR (i % 100 = 9) THEN 'dang_hoat_dong'
        ELSE 'het_han'
    END,
    CASE
        WHEN state = 'cho_kiem_duyet' THEN interval '3 days'
        WHEN i % 25 = 5 THEN interval '7 days'
        ELSE interval '0 seconds'
    END,
    CASE
        WHEN state = 'cho_kiem_duyet' THEN NULL
        WHEN i % 25 = 5 THEN CURRENT_TIMESTAMP + interval '7 days'
        WHEN i % 100 = 9 THEN CURRENT_TIMESTAMP - interval '2 hours'
        ELSE CURRENT_TIMESTAMP - interval '1 day'
    END
FROM s3_nfr_listings
WHERE state = 'cho_kiem_duyet'
   OR (state = 'da_duyet' AND ((i % 25) IN (5, 7) OR (i % 100) = 9));

-- ----------------------------------------------------------------------------
-- 4. LICH SU XEM (V2 + V9) VA HANG DOI TINH DIEM GOI Y (V7)
--    - Chi seed cho tai khoan hoat_dong trong nhom 'co_lich_su' (i = 501..1000)
--    - Nhom 'nguoi_moi' (i = 3..500) giu rong lich_su_xem va diem_goi_y
--    - Moi tai khoan co_lich_su xem 5 tin cong khai trong 5 ngay gan nhat (gio VN)
-- ----------------------------------------------------------------------------
INSERT INTO se214.lich_su_xem (
    id,
    tai_khoan_id,
    tin_id,
    thoi_diem_xem,
    ngay_xem
)
SELECT
    ('32000000-0000-4000-8040-' || lpad(((a.i * 10) + days.n)::text, 12, '0'))::uuid,
    a.id,
    l.tin_id,
    (CURRENT_TIMESTAMP - (days.n * interval '1 day') - interval '1 hour'),
    ((CURRENT_TIMESTAMP - (days.n * interval '1 day') - interval '1 hour') AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
FROM s3_nfr_accounts a
CROSS JOIN generate_series(0, 4) AS days(n)
JOIN s3_nfr_listings l
    ON l.i = ((((a.i - 500) * 5 + days.n) * 20) % 9900) + 4 + (days.n % 4)
WHERE a.i BETWEEN 501 AND 1000
  AND a.trang_thai = 'hoat_dong'
  AND l.state = 'da_duyet'
ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING;

-- Khop schema V7: se214.goi_y_tai_khoan_can_tinh (thay cho ten bang cu job_tinh_diem)
INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
FROM se214.lich_su_xem
ON CONFLICT (tai_khoan_id) DO UPDATE
SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
    cap_nhat_luc = EXCLUDED.cap_nhat_luc;

COMMIT;
