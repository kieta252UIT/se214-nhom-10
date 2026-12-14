-- ============================================================================
-- SE214 Sprint 3 (S3-13) - Kiem tra va thong ke phan bo bo du lieu chuan NFR
-- Ap dung cho dataset s3-nfr-dataset-v1.0 TRUOC khi chay recommendation worker.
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
    v_user_co_lich_su_du_5_ngay bigint;
    v_user_co_lich_su_khong_du_5_ngay bigint;
    v_tong_lich_su bigint;
    v_lich_su_tai_khoan_khong_hop_le bigint;
    v_user_nguoi_moi bigint;
    v_hang_doi_goi_y bigint;
    v_hang_doi_thieu_id bigint;
    v_hang_doi_sai_id bigint;
    v_phien_co_lich_su_thieu bigint;
    v_phien_nguoi_moi_co_lich_su bigint;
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

    -- Kiem tra chat nhom co_lich_su, nguoi_moi va hang doi tinh diem (dataset v1.0 truoc worker)
    SELECT count(*) INTO v_tong_lich_su FROM se214.lich_su_xem;
    SELECT count(DISTINCT tai_khoan_id) INTO v_user_co_lich_su FROM se214.lich_su_xem;

    SELECT count(*) INTO v_user_co_lich_su_du_5_ngay
      FROM (
          SELECT ls.tai_khoan_id
            FROM se214.lich_su_xem ls
            JOIN se214.tai_khoan tk ON tk.id = ls.tai_khoan_id
           WHERE tk.vai_tro = 'nguoi_dung'
             AND tk.trang_thai = 'hoat_dong'
           GROUP BY ls.tai_khoan_id
          HAVING count(DISTINCT ls.ngay_xem) = 5
      ) s;

    SELECT count(*) INTO v_user_co_lich_su_khong_du_5_ngay
      FROM (
          SELECT ls.tai_khoan_id
            FROM se214.lich_su_xem ls
           GROUP BY ls.tai_khoan_id
          HAVING count(DISTINCT ls.ngay_xem) <> 5
      ) s;

    SELECT count(*) INTO v_lich_su_tai_khoan_khong_hop_le
      FROM se214.lich_su_xem ls
      JOIN se214.tai_khoan tk ON tk.id = ls.tai_khoan_id
     WHERE tk.vai_tro <> 'nguoi_dung' OR tk.trang_thai <> 'hoat_dong';

    SELECT count(*) INTO v_user_nguoi_moi
      FROM se214.tai_khoan tk
     WHERE tk.vai_tro = 'nguoi_dung'
       AND tk.trang_thai = 'hoat_dong'
       AND NOT EXISTS (SELECT 1 FROM se214.lich_su_xem ls WHERE ls.tai_khoan_id = tk.id);

    -- Kiem tra rieng cac tai khoan duoc chon cap phien NFR-03 (provision-nfr-sessions.ps1):
    --   nguoi_moi  : 32000000-0000-4000-8000-000000000003..000000000005 (phai co 0 dong lich su)
    --   co_lich_su : 32000000-0000-4000-8000-000000000501..000000000503 (phai du 5 ngay xem)
    SELECT count(*) INTO v_phien_co_lich_su_thieu
      FROM unnest(ARRAY[
          '32000000-0000-4000-8000-000000000501'::uuid,
          '32000000-0000-4000-8000-000000000502'::uuid,
          '32000000-0000-4000-8000-000000000503'::uuid
      ]) AS req(id)
     WHERE NOT EXISTS (
         SELECT 1
           FROM se214.lich_su_xem ls
          WHERE ls.tai_khoan_id = req.id
          GROUP BY ls.tai_khoan_id
         HAVING count(DISTINCT ls.ngay_xem) = 5
     );

    SELECT count(*) INTO v_phien_nguoi_moi_co_lich_su
      FROM unnest(ARRAY[
          '32000000-0000-4000-8000-000000000003'::uuid,
          '32000000-0000-4000-8000-000000000004'::uuid,
          '32000000-0000-4000-8000-000000000005'::uuid
      ]) AS req(id)
     WHERE EXISTS (
         SELECT 1 FROM se214.lich_su_xem ls WHERE ls.tai_khoan_id = req.id
     );

    -- Kiem tra tap ID trong hang doi khop 1-1 voi tap tai khoan co lich su (khong chi dem tong dong)
    SELECT count(*) INTO v_hang_doi_goi_y FROM se214.goi_y_tai_khoan_can_tinh;

    SELECT count(*) INTO v_hang_doi_thieu_id
      FROM (
          SELECT DISTINCT tai_khoan_id FROM se214.lich_su_xem
          EXCEPT
          SELECT tai_khoan_id FROM se214.goi_y_tai_khoan_can_tinh
      ) d;

    SELECT count(*) INTO v_hang_doi_sai_id
      FROM (
          SELECT tai_khoan_id FROM se214.goi_y_tai_khoan_can_tinh
          EXCEPT
          SELECT DISTINCT tai_khoan_id FROM se214.lich_su_xem
      ) d;

    SELECT EXISTS (
        SELECT 1
          FROM se214.tin_bat_dong_san t
          JOIN se214.tai_khoan tk ON tk.id = t.chu_id
         WHERE t.id = '32000000-0000-4000-8010-000000000004'::uuid
           AND t.trang_thai = 'da_duyet'
           AND t.phien_ban_da_duyet_id = '32000000-0000-4000-8020-000000000004'::uuid
           AND tk.trang_thai = 'hoat_dong'
    ) INTO v_tin_nfr02_ok;

    IF v_tai_khoan <> 1000 THEN RAISE EXCEPTION 'Dataset v1.0 phai co dung 1000 tai khoan, hien co: %', v_tai_khoan; END IF;
    IF v_vi <> 1000 THEN RAISE EXCEPTION 'Dataset v1.0 phai co dung 1000 vi dien tu, hien co: %', v_vi; END IF;
    IF v_tin <> 10000 THEN RAISE EXCEPTION 'Dataset v1.0 phai co dung 10000 tin dang, hien co: %', v_tin; END IF;
    IF v_don_vi <> 7 THEN RAISE EXCEPTION 'Phai du 7 don vi gia, hien co: %', v_don_vi; END IF;
    IF v_trang_thai_tin <> 5 THEN RAISE EXCEPTION 'Phai du 5 trang thai tin, hien co: %', v_trang_thai_tin; END IF;
    IF v_goi_dang_chay = 0 THEN RAISE EXCEPTION 'Thieu goi dang_hoat_dong con han'; END IF;
    IF v_goi_tam_dung = 0 THEN RAISE EXCEPTION 'Thieu goi tam_dung_cho_duyet'; END IF;
    IF v_goi_het_han = 0 THEN RAISE EXCEPTION 'Thieu goi het_han'; END IF;
    IF v_goi_qua_han_thuc_te = 0 THEN RAISE EXCEPTION 'Thieu goi dang_hoat_dong nhung het han thuc te (AC-02.2)'; END IF;

    IF v_user_co_lich_su <> 486 THEN
        RAISE EXCEPTION 'Dataset v1.0 phai co dung 486 tai khoan co lich su xem, hien co: %', v_user_co_lich_su;
    END IF;
    IF v_user_co_lich_su_du_5_ngay <> 486 OR v_user_co_lich_su_khong_du_5_ngay <> 0 THEN
        RAISE EXCEPTION 'Moi tai khoan co lich su phai du dung 5 ngay xem (du_5_ngay=%, khong_du_5_ngay=%)',
            v_user_co_lich_su_du_5_ngay, v_user_co_lich_su_khong_du_5_ngay;
    END IF;
    IF v_tong_lich_su <> 2430 THEN
        RAISE EXCEPTION 'Dataset v1.0 phai co dung 2430 dong lich_su_xem (486 x 5), hien co: %', v_tong_lich_su;
    END IF;
    IF v_lich_su_tai_khoan_khong_hop_le <> 0 THEN
        RAISE EXCEPTION 'Phat hien % dong lich_su_xem thuoc tai khoan bi khoa hoac khong phai nguoi_dung', v_lich_su_tai_khoan_khong_hop_le;
    END IF;
    IF v_user_nguoi_moi <> 485 THEN
        RAISE EXCEPTION 'Dataset v1.0 phai co dung 485 tai khoan nguoi_moi hoat_dong, hien co: %', v_user_nguoi_moi;
    END IF;
    IF v_phien_co_lich_su_thieu <> 0 THEN
        RAISE EXCEPTION 'Co % tai khoan cap phien co_lich_su (501..503) thieu du 5 ngay lich_su_xem', v_phien_co_lich_su_thieu;
    END IF;
    IF v_phien_nguoi_moi_co_lich_su <> 0 THEN
        RAISE EXCEPTION 'Co % tai khoan cap phien nguoi_moi (3..5) lai co du lieu lich_su_xem', v_phien_nguoi_moi_co_lich_su;
    END IF;
    IF v_hang_doi_goi_y <> 486 OR v_hang_doi_thieu_id <> 0 OR v_hang_doi_sai_id <> 0 THEN
        RAISE EXCEPTION 'Hang doi se214.goi_y_tai_khoan_can_tinh khong khop tap ID nhom co_lich_su (tong=%, thieu_id=%, sai_id=%)',
            v_hang_doi_goi_y, v_hang_doi_thieu_id, v_hang_doi_sai_id;
    END IF;

    IF NOT v_tin_nfr02_ok THEN RAISE EXCEPTION 'Tin muc tieu NFR-02 (32000000-0000-4000-8010-000000000004) khong o trang thai cong khai hop le'; END IF;
    IF NOT EXISTS (SELECT 1 FROM se214.phien_ban_tin WHERE khu_vuc = 'Thủ Đức') THEN
        RAISE EXCEPTION 'Loi encoding UTF-8: khong tim thay khu_vuc = ''Thủ Đức'' (kiem tra lai cach nap file SQL UTF-8)';
    END IF;

    RAISE NOTICE 'VERIFY PASS: % tai_khoan, % vi, % tin, % don_vi_gia, goi(chay=%, tam_dung=%, het_han=%, qua_han_thuc_te=%), user(co_lich_su=% du 5 ngay [% dong], nguoi_moi=%), queue=% (khop 100%% tap ID)',
        v_tai_khoan, v_vi, v_tin, v_don_vi, v_goi_dang_chay, v_goi_tam_dung, v_goi_het_han, v_goi_qua_han_thuc_te,
        v_user_co_lich_su, v_tong_lich_su, v_user_nguoi_moi, v_hang_doi_goi_y;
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
