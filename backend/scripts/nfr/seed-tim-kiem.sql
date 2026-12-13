\set ON_ERROR_STOP on
-- Dữ liệu giả cho đo NFR-01 (TS1-067): 1.000 tài khoản, 10.000 tin. Chỉ chạy trên database đo riêng, đang trống.
-- Tái lập được: mọi mã và thuộc tính suy từ số thứ tự. Ảnh chỉ có metadata, không có object trong Storage.
BEGIN;

INSERT INTO se214.tai_khoan (id, supabase_auth_user_id, email, ho_ten, vai_tro, trang_thai, email_da_xac_minh)
SELECT md5('nfr-tk-' || i)::uuid,
       md5('nfr-auth-' || i)::uuid,
       'nfr' || i || '@example.test',
       'Tài khoản NFR ' || i,
       CASE WHEN i <= 5 THEN 'kiem_duyet_vien' ELSE 'nguoi_dung' END,
       CASE WHEN i % 50 = 0 THEN 'bi_khoa' ELSE 'hoat_dong' END,
       true
FROM generate_series(1, 1000) AS i;

CREATE TEMP TABLE t_tin ON COMMIT DROP AS
SELECT i,
       md5('nfr-tin-' || i)::uuid AS tin_id,
       md5('nfr-ban-' || i)::uuid AS ban_id,
       md5('nfr-tk-' || (6 + (i % 995)))::uuid AS chu_id,
       CASE WHEN i % 100 < 80 THEN 'da_duyet'
            WHEN i % 100 < 88 THEN 'cho_kiem_duyet'
            WHEN i % 100 < 93 THEN 'bi_tu_choi'
            WHEN i % 100 < 97 THEN 'da_xoa'
            ELSE 'bi_go_vi_pham' END AS trang_thai,
       CASE WHEN i % 3 = 0 THEN 'cho_thue' ELSE 'ban' END AS loai_giao_dich,
       (ARRAY['can_ho','nha_rieng','dat','phong_tro','khac'])[1 + (i % 5)] AS loai_bds,
       (30 + (i * 7) % 270)::numeric AS dien_tich,
       1 + (i % 20) AS kv,
       timestamptz '2026-12-01 00:00:00+00' - (i || ' minutes')::interval AS ngay_dang
FROM generate_series(1, 10000) AS i;

INSERT INTO se214.tin_bat_dong_san
    (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id, ly_do_ngung_hien_thi)
SELECT tin_id, chu_id, trang_thai, ngay_dang, ban_id,
       CASE WHEN trang_thai IN ('da_duyet','da_xoa','bi_go_vi_pham') THEN ban_id END,
       CASE WHEN trang_thai = 'bi_go_vi_pham' THEN 'Vi phạm (dữ liệu đo)' END
FROM t_tin;

INSERT INTO se214.phien_ban_tin
    (id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds, gia_goc, don_vi_gia, dien_tich_m2,
     dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo, ket_qua_kiem_duyet, nguoi_duyet_id,
     thoi_diem_quyet_dinh, ly_do_tu_choi, tao_luc)
SELECT ban_id, tin_id, 1,
       (ARRAY['Căn hộ','Nhà riêng','Đất nền','Phòng trọ','Mặt bằng'])[1 + (i % 5)]
           || (ARRAY[' view sông',' gần trường học',' hẻm xe hơi',' nội thất đầy đủ',' sổ hồng riêng',' giá tốt'])[1 + (i % 6)]
           || ' số ' || i,
       'Mô tả tin đo hiệu năng số ' || i || '. Khu dân cư yên tĩnh, gần chợ và bệnh viện.',
       loai_giao_dich, loai_bds,
       CASE
           WHEN loai_giao_dich = 'ban' AND i % 2 = 0 THEN (500 + (i * 13) % 20000)::numeric * 1000000
           WHEN loai_giao_dich = 'ban' THEN (10 + (i * 11) % 200)::numeric * 1000000
           WHEN i % 5 = 0 THEN (100 + (i % 900))::numeric * 1000
           WHEN i % 5 = 1 THEN (2 + (i % 60))::numeric * 1000000
           WHEN i % 5 = 2 THEN (24 + (i % 700))::numeric * 1000000
           WHEN i % 5 = 3 THEN (3 + (i % 30))::numeric * 1000
           ELSE (50 + (i % 500))::numeric * 1000
       END,
       CASE
           WHEN loai_giao_dich = 'ban' AND i % 2 = 0 THEN 'vnd_tong'
           WHEN loai_giao_dich = 'ban' THEN 'vnd_m2'
           WHEN i % 5 = 0 THEN 'vnd_ngay'
           WHEN i % 5 = 1 THEN 'vnd_thang'
           WHEN i % 5 = 2 THEN 'vnd_nam'
           WHEN i % 5 = 3 THEN 'vnd_m2_ngay'
           ELSE 'vnd_m2_thang'
       END,
       dien_tich,
       (i % 500) || ' Đường số ' || (i % 90),
       'Phường ' || kv || ', ' || (ARRAY['Thành phố Hồ Chí Minh','Hà Nội','Đà Nẵng','Cần Thơ'])[1 + (i % 4)],
       10.70 + (i % 100) * 0.001,
       106.60 + (i % 137) * 0.001,
       'dat',
       CASE trang_thai WHEN 'cho_kiem_duyet' THEN 'cho_kiem_duyet' WHEN 'bi_tu_choi' THEN 'bi_tu_choi' ELSE 'da_duyet' END,
       CASE WHEN trang_thai <> 'cho_kiem_duyet' THEN md5('nfr-tk-' || (1 + i % 5))::uuid END,
       CASE WHEN trang_thai <> 'cho_kiem_duyet' THEN ngay_dang + interval '1 hour' END,
       CASE WHEN trang_thai = 'bi_tu_choi' THEN 'Thiếu thông tin (dữ liệu đo)' END,
       ngay_dang
FROM t_tin;

INSERT INTO se214.anh_tin
    (id, chu_id, phien_ban_tin_id, khoa_tep_goc, khoa_anh_hien_thi, mime_type, kich_thuoc_byte, thu_tu, trang_thai)
SELECT md5('nfr-anh-' || i)::uuid, chu_id, ban_id, 'nfr/goc/' || i, 'nfr/hien-thi/' || i,
       'image/jpeg', 100000, 1, 'da_gan'
FROM t_tin;

-- Gói đẩy tin: 300 đang chạy, 100 tạm dừng, 100 hết hạn.
INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
SELECT md5('nfr-goi-' || i)::uuid, tin_id,
       CASE WHEN n <= 300 THEN 'dang_hoat_dong' WHEN n <= 400 THEN 'tam_dung_cho_duyet' ELSE 'het_han' END,
       CASE WHEN n <= 400 THEN interval '7 days' ELSE interval '0 seconds' END,
       CASE WHEN n <= 300 THEN CURRENT_TIMESTAMP + interval '7 days' END
FROM (SELECT i, tin_id, row_number() OVER (ORDER BY i) AS n FROM t_tin WHERE trang_thai = 'da_duyet' AND i % 7 = 0) g
WHERE n <= 500;

COMMIT;
ANALYZE;

SELECT 'tai_khoan' AS bang, count(*) FROM se214.tai_khoan
UNION ALL SELECT 'tin', count(*) FROM se214.tin_bat_dong_san
UNION ALL SELECT 'tin_da_duyet', count(*) FROM se214.tin_bat_dong_san WHERE trang_thai = 'da_duyet'
UNION ALL SELECT 'goi', count(*) FROM se214.goi_day_tin;
