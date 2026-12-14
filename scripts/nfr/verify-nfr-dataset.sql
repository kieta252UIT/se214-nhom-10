-- ============================================================================
-- SE214 Sprint 3 (S3-13) - Kiem tra va thong ke phan bo bo du lieu chuan NFR
-- Cach chay:
--   psql -X -v ON_ERROR_STOP=1 -d s3_nfr_load -f scripts/nfr/verify-nfr-dataset.sql
-- ============================================================================

DO $$
DECLARE
    v_tai_khoan bigint;
    v_vi bigint;
    v_tin bigint;
    v_don_vi bigint;
    v_trang_thai_tin bigint;
    v_goi_dang_chay bigint;
    v_goi_tam_dung bigint;
    v_goi_het_han bigint;
    v_goi_qua_han_thuc_te bigint;
    v_user_co_lich_su bigint;
    v_user_nguoi_moi bigint;
    v_hang_doi_goi_y bigint;
    v_tin_nfr02_ok boolean;
BEGIN
    SELECT count(*) INTO v_tai_khoan FROM se214.tai_khoan;
    SELECT count(*) INTO v_vi FROM se214.vi_dien_tu;
    SELECT count(*) INTO v_tin FROM se214.tin_bat_dong_san;
    SELECT count(DISTINCT pb.don_vi_gia)
      INTO v_don_vi
      FROM se214.tin_bat_dong_san t
      JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_hien_tai_id;
    SELECT count(DISTINCT trang_thai) INTO v_trang_thai_tin FROM se214.tin_bat_dong_san;

    SELECT count(*) INTO v_goi_dang_chay
      FROM se214.goi_day_tin
     WHERE trang_thai = 'dang_hoat_dong' AND het_han_luc > CURRENT_TIMESTAMP;
    SELECT count(*) INTO v_goi_tam_dung
      FROM se214.goi_day_tin
     WHERE trang_thai = 'tam_dung_cho_duyet';
    SELECT count(*) INTO v_goi_het_han
      FROM se214.goi_day_tin
     WHERE trang_thai = 'het_han';
    SELECT count(*) INTO v_goi_qua_han_thuc_te
      FROM se214.goi_day_tin
     WHERE trang_thai = 'dang_hoat_dong' AND het_han_luc <= CURRENT_TIMESTAMP;

    SELECT count(DISTINCT tai_khoan_id) INTO v_user_co_lich_su FROM se214.lich_su_xem;
    SELECT count(*) INTO v_user_nguoi_moi
      FROM se214.tai_khoan tk
     WHERE tk.vai_tro = 'nguoi_dung'
       AND tk.trang_thai = 'hoat_dong'
       AND NOT EXISTS (SELECT 1 FROM se214.lich_su_xem ls WHERE ls.tai_khoan_id = tk.id);
    SELECT count(*) INTO v_hang_doi_goi_y FROM se214.goi_y_tai_khoan_can_tinh;

    SELECT EXISTS (
        SELECT 1
          FROM se214.tin_bat_dong_san t
          JOIN se214.tai_khoan tk ON tk.id = t.chu_id
         WHERE t.id = '32000000-0000-4000-8010-000000000004'::uuid
           AND t.trang_thai = 'da_duyet'
           AND t.phien_ban_da_duyet_id = '32000000-0000-4000-8020-000000000004'::uuid
           AND tk.trang_thai = 'hoat_dong'
    ) INTO v_tin_nfr02_ok;

    IF v_tai_khoan < 1000 THEN RAISE EXCEPTION 'Thieu tai khoan: % (< 1000)', v_tai_khoan; END IF;
    IF v_vi < 1000 THEN RAISE EXCEPTION 'Thieu vi dien tu: % (< 1000)', v_vi; END IF;
    IF v_tin < 10000 THEN RAISE EXCEPTION 'Thieu tin dang: % (< 10000)', v_tin; END IF;
    IF v_don_vi <> 7 THEN RAISE EXCEPTION 'Phai du 7 don vi gia, hien co: %', v_don_vi; END IF;
    IF v_trang_thai_tin < 5 THEN RAISE EXCEPTION 'Phai du 5 trang thai tin, hien co: %', v_trang_thai_tin; END IF;
    IF v_goi_dang_chay = 0 THEN RAISE EXCEPTION 'Thieu goi dang_hoat_dong con han'; END IF;
    IF v_goi_tam_dung = 0 THEN RAISE EXCEPTION 'Thieu goi tam_dung_cho_duyet'; END IF;
    IF v_goi_het_han = 0 THEN RAISE EXCEPTION 'Thieu goi het_han'; END IF;
    IF v_goi_qua_han_thuc_te = 0 THEN RAISE EXCEPTION 'Thieu goi dang_hoat_dong nhung het han thuc te (AC-02.2)'; END IF;
    IF v_user_co_lich_su = 0 THEN RAISE EXCEPTION 'Thieu nhom nguoi dung co lich su xem'; END IF;
    IF v_user_nguoi_moi = 0 THEN RAISE EXCEPTION 'Thieu nhom nguoi dung moi khong co lich su xem'; END IF;
    IF v_hang_doi_goi_y = 0 THEN RAISE EXCEPTION 'Thieu hang doi se214.goi_y_tai_khoan_can_tinh'; END IF;
    IF NOT v_tin_nfr02_ok THEN RAISE EXCEPTION 'Tin muc tieu NFR-02 (32000000-0000-4000-8010-000000000004) khong o trang thai cong khai hop le'; END IF;
    IF NOT EXISTS (SELECT 1 FROM se214.phien_ban_tin WHERE khu_vuc = 'Thủ Đức') THEN
        RAISE EXCEPTION 'Loi encoding UTF-8: khong tim thay khu_vuc = ''Thủ Đức'' (kiem tra lai cach nap file SQL UTF-8)';
    END IF;

    RAISE NOTICE 'VERIFY PASS: % tai_khoan, % vi, % tin, % don_vi_gia, goi(chay=%, tam_dung=%, het_han=%, qua_han_thuc_te=%), user(co_lich_su=%, nguoi_moi=%), queue=%',
        v_tai_khoan, v_vi, v_tin, v_don_vi, v_goi_dang_chay, v_goi_tam_dung, v_goi_het_han, v_goi_qua_han_thuc_te, v_user_co_lich_su, v_user_nguoi_moi, v_hang_doi_goi_y;
END $$;

-- Bang thong ke phan bo chi tiet (luu lam bang chung dataset NFR)
SELECT '1_TONG_QUAN' AS nhom, 'tai_khoan' AS chi_tieu, count(*)::text AS so_luong FROM se214.tai_khoan
UNION ALL SELECT '1_TONG_QUAN', 'vi_dien_tu', count(*)::text FROM se214.vi_dien_tu
UNION ALL SELECT '1_TONG_QUAN', 'tin_bat_dong_san', count(*)::text FROM se214.tin_bat_dong_san
UNION ALL SELECT '1_TONG_QUAN', 'phien_ban_tin', count(*)::text FROM se214.phien_ban_tin
UNION ALL SELECT '1_TONG_QUAN', 'goi_day_tin', count(*)::text FROM se214.goi_day_tin
UNION ALL SELECT '1_TONG_QUAN', 'lich_su_xem', count(*)::text FROM se214.lich_su_xem
UNION ALL SELECT '1_TONG_QUAN', 'goi_y_tai_khoan_can_tinh', count(*)::text FROM se214.goi_y_tai_khoan_can_tinh
UNION ALL SELECT '1_TONG_QUAN', 'diem_goi_y', count(*)::text FROM se214.diem_goi_y
UNION ALL SELECT '1_TONG_QUAN', 'anh_tin_nfr02',
    count(*)::text
    FROM se214.anh_tin
    WHERE phien_ban_tin_id = '32000000-0000-4000-8020-000000000004'::uuid
      AND trang_thai = 'da_gan'
ORDER BY 1, 2;

SELECT vai_tro, trang_thai, count(*) AS so_tai_khoan
FROM se214.tai_khoan
GROUP BY vai_tro, trang_thai
ORDER BY vai_tro, trang_thai;

SELECT t.trang_thai, count(*) AS so_tin
FROM se214.tin_bat_dong_san t
GROUP BY t.trang_thai
ORDER BY t.trang_thai;

SELECT pb.loai_giao_dich, pb.don_vi_gia, count(*) AS so_tin,
       min(pb.gia_goc) AS gia_min, max(pb.gia_goc) AS gia_max
FROM se214.tin_bat_dong_san t
JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_hien_tai_id
GROUP BY pb.loai_giao_dich, pb.don_vi_gia
ORDER BY pb.loai_giao_dich, pb.don_vi_gia;

SELECT pb.khu_vuc, count(*) AS so_tin
FROM se214.tin_bat_dong_san t
JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_hien_tai_id
GROUP BY pb.khu_vuc
ORDER BY pb.khu_vuc;

SELECT
    trang_thai,
    CASE
        WHEN trang_thai = 'dang_hoat_dong' AND het_han_luc <= CURRENT_TIMESTAMP THEN 'qua_han_thuc_te'
        WHEN trang_thai = 'dang_hoat_dong' THEN 'con_hieu_luc'
        ELSE 'mac_dinh'
    END AS phan_nhom,
    count(*) AS so_goi
FROM se214.goi_day_tin
GROUP BY 1, 2
ORDER BY 1, 2;
