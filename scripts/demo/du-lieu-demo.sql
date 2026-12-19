\set ON_ERROR_STOP on
-- Dữ liệu demo: 5 tài khoản, 25 tin ở nhiều trạng thái, ảnh, ví có số dư, báo cáo vi phạm chờ xử lý.
-- Không chạy trực tiếp: dùng nap-du-lieu-demo.ps1 để tạo tài khoản Auth, tải ảnh rồi truyền biến vào đây.
-- Chỉ dùng cho database demo trên máy. Mọi dòng có mã cố định nên chạy lần hai sẽ bị từ chối.
BEGIN;

CREATE TEMP TABLE demo_tk ON COMMIT DROP AS
SELECT * FROM (VALUES
    ('chutin',   'd1400000-0000-4000-8000-000000000001'::uuid, :'auth_chutin'::uuid,   lower(:'email_chutin'),   'Nguyễn Minh Anh',   '0901000001', 'nguoi_dung'),
    ('chutin2',  'd1400000-0000-4000-8000-000000000002'::uuid, :'auth_chutin2'::uuid,  lower(:'email_chutin2'),  'Trần Quốc Bảo',     '0901000002', 'nguoi_dung'),
    ('nguoixem', 'd1400000-0000-4000-8000-000000000003'::uuid, :'auth_nguoixem'::uuid, lower(:'email_nguoixem'), 'Lê Thu Hà',         '0901000003', 'nguoi_dung'),
    ('kdv',      'd1400000-0000-4000-8000-000000000004'::uuid, :'auth_kdv'::uuid,      lower(:'email_kdv'),      'Phạm Gia Huy (KDV)', '0901000004', 'kiem_duyet_vien'),
    ('qtv',      'd1400000-0000-4000-8000-000000000005'::uuid, :'auth_qtv'::uuid,      lower(:'email_qtv'),      'Võ Thanh Tâm (QTV)', '0901000005', 'quan_tri_vien')
) AS t(ma, id, auth_id, email, ho_ten, sdt, vai_tro);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM se214.tai_khoan k JOIN demo_tk d ON k.id = d.id) THEN
        RAISE EXCEPTION 'Du lieu demo da duoc nap vao database nay.';
    END IF;
    IF EXISTS (SELECT 1 FROM se214.tai_khoan k JOIN demo_tk d ON k.email = d.email OR k.supabase_auth_user_id = d.auth_id) THEN
        RAISE EXCEPTION 'Email hoac tai khoan Auth demo da gan voi mot tai khoan khac trong database.';
    END IF;
END $$;

INSERT INTO se214.tai_khoan (id, supabase_auth_user_id, email, ho_ten, so_dien_thoai, vai_tro, trang_thai, email_da_xac_minh)
SELECT id, auth_id, email, ho_ten, sdt, vai_tro, 'hoat_dong', true FROM demo_tk;

INSERT INTO se214.vi_dien_tu (id, tai_khoan_id, so_du_vnd)
SELECT md5('demo-vi-' || ma)::uuid, id, CASE WHEN ma = 'chutin' THEN 500000 ELSE 0 END FROM demo_tk;

-- Số dư của chủ tin có bút toán đi kèm để sổ giao dịch và đối soát khớp nhau.
INSERT INTO se214.giao_dich_vi (id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau, ma_y_dinh, ghi_chu)
VALUES (md5('demo-gd-khoi-tao')::uuid, md5('demo-vi-chutin')::uuid, 'khoi_tao_thu_nghiem', 'cong',
        500000, 0, 500000, 'SEED_INTENT_demo-chutin', 'Số dư khởi tạo cho dữ liệu demo');

CREATE TEMP TABLE demo_anh ON COMMIT DROP AS
SELECT * FROM (VALUES
    ('can-ho-01', 284058), ('can-ho-02', 148833), ('nha-01', 233226), ('dat-01', 216435), ('dat-02', 283735),
    ('phong-khach-01', 122269), ('phong-khach-02', 215525), ('phong-khach-03', 51839), ('phong-khach-04', 191684),
    ('phong-an-01', 46277), ('phong-ngu-01', 117782), ('phong-ngu-02', 109042), ('phong-ngu-03', 132382), ('bep-01', 123727)
) AS t(ten, kich_thuoc);

CREATE TEMP TABLE demo_tin ON COMMIT DROP AS
SELECT t.*, md5('demo-tin-' || n)::uuid AS tin_id, md5('demo-ban-' || n)::uuid AS ban_id,
       (SELECT id FROM demo_tk WHERE ma = t.chu) AS chu_id,
       CURRENT_TIMESTAMP - (n || ' days')::interval - (n * 37 || ' minutes')::interval AS dang_luc
FROM (VALUES
    (1,  'chutin',  'da_duyet', 'ban', 'can_ho', 'Căn hộ 2 phòng ngủ view sông, nội thất đầy đủ', 'Căn hộ tầng 18, hai phòng ngủ, hai vệ sinh, ban công hướng Đông Nam nhìn ra sông. Nội thất gỗ, bếp từ, máy lạnh từng phòng. Sổ hồng riêng, hỗ trợ vay ngân hàng.', 4200000000, 'vnd_tong', 72, '12 Nguyễn Hữu Cảnh', 'Phường Bình Thạnh, Thành phố Hồ Chí Minh', 10.7936, 106.7200, ARRAY['can-ho-01','phong-khach-01','bep-01']),
    (2,  'chutin',  'da_duyet', 'cho_thue', 'can_ho', 'Cho thuê căn hộ studio gần trung tâm, dọn vào ở ngay', 'Studio 35 m2, có máy giặt, tủ lạnh, bếp. Tòa nhà có bảo vệ và thang máy, giờ giấc tự do. Phí quản lý đã gồm trong giá thuê.', 9500000, 'vnd_thang', 35, '45 Trần Quang Khải', 'Phường Tân Định, Thành phố Hồ Chí Minh', 10.7905, 106.6900, ARRAY['phong-khach-03','phong-ngu-01']),
    (3,  'chutin',  'da_duyet', 'ban', 'nha_rieng', 'Nhà phố 1 trệt 2 lầu hẻm xe hơi, sổ hồng chính chủ', 'Nhà 4 x 16 m, ba phòng ngủ, sân để xe, hẻm 6 m thông. Khu dân cư yên tĩnh, cách chợ và trường tiểu học 300 m.', 7800000000, 'vnd_tong', 64, '128/7 Lê Đức Thọ', 'Phường Gò Vấp, Thành phố Hồ Chí Minh', 10.8387, 106.6653, ARRAY['nha-01','phong-khach-02','phong-ngu-02']),
    (4,  'chutin',  'da_duyet', 'cho_thue', 'phong_tro', 'Phòng trọ có gác, gần đại học, an ninh tốt', 'Phòng 22 m2 có gác lửng, vệ sinh riêng, chỗ để xe miễn phí. Điện nước tính theo giá nhà nước. Ưu tiên sinh viên và người đi làm.', 3200000, 'vnd_thang', 22, '31 Đường số 8', 'Phường Thủ Đức, Thành phố Hồ Chí Minh', 10.8494, 106.7537, ARRAY['phong-ngu-03','phong-khach-04']),
    (5,  'chutin',  'da_duyet', 'ban', 'dat', 'Đất nền thổ cư 100 m2, đường nhựa 12 m', 'Lô đất 5 x 20 m, thổ cư toàn bộ, đã có sổ riêng. Hạ tầng điện nước hoàn chỉnh, xây dựng tự do.', 38000000, 'vnd_m2', 100, 'Lô B12 Đường Nguyễn Duy Trinh', 'Phường Bình Trưng, Thành phố Hồ Chí Minh', 10.7900, 106.7700, ARRAY['dat-01','dat-02']),
    (6,  'chutin',  'da_duyet', 'cho_thue', 'can_ho', 'Căn hộ 3 phòng ngủ cho gia đình, gần sân bay', 'Căn góc 98 m2, ba phòng ngủ, phòng khách rộng, bếp tách biệt. Có hồ bơi và khu vui chơi trẻ em trong khuôn viên.', 22000000, 'vnd_thang', 98, '18 Hồng Hà', 'Phường Tân Sơn Nhất, Thành phố Hồ Chí Minh', 10.8010, 106.6600, ARRAY['can-ho-02','phong-an-01','phong-ngu-01']),
    (7,  'chutin',  'da_duyet', 'cho_thue', 'khac', 'Mặt bằng kinh doanh mặt tiền, vỉa hè rộng', 'Mặt bằng 6 x 18 m trống suốt, phù hợp mở cửa hàng hoặc quán cà phê. Hợp đồng dài hạn, cọc hai tháng.', 450000, 'vnd_m2_thang', 108, '210 Phan Xích Long', 'Phường Phú Nhuận, Thành phố Hồ Chí Minh', 10.7992, 106.6800, ARRAY['phong-khach-04','phong-an-01']),
    (8,  'chutin',  'da_duyet', 'ban', 'can_ho', 'Căn hộ cao cấp trung tâm, bàn giao hoàn thiện', 'Căn hộ 86 m2, hai phòng ngủ, tầng cao, tầm nhìn thoáng. Tiện ích gồm phòng tập, hồ bơi tràn và sảnh đón khách.', 9600000000, 'vnd_tong', 86, '2 Tôn Đức Thắng', 'Phường Sài Gòn, Thành phố Hồ Chí Minh', 10.7769, 106.7009, ARRAY['phong-khach-01','bep-01','phong-ngu-02','can-ho-01']),
    (9,  'chutin2', 'da_duyet', 'ban', 'nha_rieng', 'Nhà 4 tầng ngõ ô tô, gần hồ Tây', 'Nhà xây mới 45 m2, bốn tầng, bốn phòng ngủ, ngõ ô tô đỗ cửa. Sổ đỏ chính chủ, giao dịch ngay.', 11500000000, 'vnd_tong', 45, '27 Ngõ 12 Đặng Thai Mai', 'Phường Tây Hồ, Thành phố Hà Nội', 21.0680, 105.8230, ARRAY['nha-01','phong-khach-02','bep-01']),
    (10, 'chutin2', 'da_duyet', 'cho_thue', 'can_ho', 'Cho thuê căn hộ 2 phòng ngủ gần công viên Cầu Giấy', 'Căn hộ 70 m2, đủ nội thất, tầng trung, thoáng mát. Gần trường học, siêu thị và bến xe buýt.', 14000000, 'vnd_thang', 70, '99 Trần Thái Tông', 'Phường Cầu Giấy, Thành phố Hà Nội', 21.0362, 105.7906, ARRAY['can-ho-02','phong-khach-03','phong-ngu-03']),
    (11, 'chutin2', 'da_duyet', 'cho_thue', 'phong_tro', 'Phòng trọ khép kín, có điều hòa, gần bệnh viện', 'Phòng 25 m2, có điều hòa, nóng lạnh, giường tủ. Chủ nhà ở tầng một, khóa vân tay, camera hành lang.', 3800000, 'vnd_thang', 25, '15 Ngõ 34 Phương Mai', 'Phường Đống Đa, Thành phố Hà Nội', 21.0180, 105.8290, ARRAY['phong-ngu-01','phong-khach-04']),
    (12, 'chutin',  'da_duyet', 'ban', 'dat', 'Đất mặt tiền kinh doanh, sổ đỏ lâu dài', 'Lô đất 120 m2, mặt tiền 6 m, khu dân cư hiện hữu. Phù hợp xây nhà ở kết hợp kinh doanh.', 65000000, 'vnd_m2', 120, '402 Quang Trung', 'Phường Hà Đông, Thành phố Hà Nội', 20.9710, 105.7790, ARRAY['dat-02','dat-01']),
    (13, 'chutin2', 'da_duyet', 'ban', 'can_ho', 'Căn hộ 3 phòng ngủ ven sông Hồng', 'Căn hộ 110 m2, ba phòng ngủ, hai ban công. Khu đô thị có trường liên cấp, công viên và trung tâm thương mại.', 6900000000, 'vnd_tong', 110, '7 Nguyễn Văn Cừ', 'Phường Long Biên, Thành phố Hà Nội', 21.0380, 105.8900, ARRAY['can-ho-01','phong-an-01','phong-ngu-02']),
    (14, 'chutin2', 'da_duyet', 'cho_thue', 'khac', 'Văn phòng 60 m2 phố cổ, vào làm ngay', 'Văn phòng tầng ba, có thang máy, điều hòa trung tâm, bàn ghế sẵn. Giá đã gồm phí dịch vụ.', 650000, 'vnd_m2_thang', 60, '36 Hàng Bài', 'Phường Hoàn Kiếm, Thành phố Hà Nội', 21.0285, 105.8542, ARRAY['phong-khach-01','phong-an-01']),
    (15, 'chutin',  'da_duyet', 'cho_thue', 'can_ho', 'Căn hộ ven biển cho thuê theo ngày', 'Căn hộ một phòng ngủ cách biển 200 m, có bếp và máy giặt. Phù hợp gia đình nhỏ đi nghỉ dưỡng.', 900000, 'vnd_ngay', 48, '88 Võ Nguyên Giáp', 'Phường Sơn Trà, Thành phố Đà Nẵng', 16.1060, 108.2520, ARRAY['phong-ngu-02','phong-khach-01','bep-01']),
    (16, 'chutin2', 'da_duyet', 'ban', 'nha_rieng', 'Nhà 3 tầng gần cầu Rồng, đường 7,5 m', 'Nhà 5 x 20 m, ba tầng, bốn phòng ngủ, có sân trước. Đang cho thuê ổn định, tiện vừa ở vừa kinh doanh.', 8200000000, 'vnd_tong', 100, '56 Trần Hưng Đạo', 'Phường An Hải, Thành phố Đà Nẵng', 16.0590, 108.2400, ARRAY['nha-01','phong-khach-02']),
    (17, 'chutin2', 'da_duyet', 'ban', 'dat', 'Đất nền khu đô thị ven biển', 'Lô 7 x 20 m, đường 10,5 m, vỉa hè 5 m. Pháp lý rõ ràng, có thể xây ngay.', 42000000, 'vnd_m2', 140, 'Lô 21 Khu đô thị Hòa Hải', 'Phường Ngũ Hành Sơn, Thành phố Đà Nẵng', 16.0030, 108.2630, ARRAY['dat-01']),
    (18, 'chutin',  'da_duyet', 'cho_thue', 'nha_rieng', 'Nhà nguyên căn 2 tầng trung tâm Ninh Kiều', 'Nhà 4,5 x 18 m, ba phòng ngủ, có chỗ để ô tô. Gần bến Ninh Kiều và chợ đêm.', 12000000, 'vnd_thang', 81, '24 Lý Tự Trọng', 'Phường Ninh Kiều, Thành phố Cần Thơ', 10.0340, 105.7880, ARRAY['nha-01','phong-khach-03','phong-ngu-03']),
    (19, 'chutin',  'cho_kiem_duyet', 'ban', 'can_ho', 'Căn hộ 1 phòng ngủ khu Nam Sài Gòn', 'Căn hộ 52 m2, tầng 9, nội thất cơ bản. Gần trung tâm thương mại và bệnh viện quốc tế.', 3100000000, 'vnd_tong', 52, '5 Nguyễn Lương Bằng', 'Phường Tân Mỹ, Thành phố Hồ Chí Minh', 10.7290, 106.7180, ARRAY['can-ho-02','phong-khach-03']),
    (20, 'chutin2', 'cho_kiem_duyet', 'cho_thue', 'phong_tro', 'Phòng trọ mới xây, có ban công', 'Phòng 20 m2, có ban công phơi đồ, vệ sinh riêng. Nhà mới xây, chưa ai ở.', 2800000, 'vnd_thang', 20, '9 Ngõ 5 Đội Cấn', 'Phường Ba Đình, Thành phố Hà Nội', 21.0340, 105.8140, ARRAY['phong-ngu-03']),
    (21, 'chutin',  'cho_kiem_duyet', 'ban', 'dat', 'Đất vườn 300 m2 ven sông Cái Răng', 'Đất vườn có sẵn cây ăn trái, đường xe máy vào tận nơi. Phù hợp làm nhà vườn nghỉ dưỡng.', 8500000, 'vnd_m2', 300, 'Tổ 4 Khu vực Thạnh Mỹ', 'Phường Cái Răng, Thành phố Cần Thơ', 10.0030, 105.7850, ARRAY['dat-02']),
    (22, 'chutin',  'bi_tu_choi', 'cho_thue', 'can_ho', 'Cho thuê căn hộ giá rẻ', 'Căn hộ đẹp, liên hệ để biết thêm.', 5000000, 'vnd_thang', 40, '1 Đường số 1', 'Phường Tân Hưng, Thành phố Hồ Chí Minh', 10.7430, 106.6990, ARRAY['phong-khach-04']),
    (23, 'chutin2', 'bi_tu_choi', 'ban', 'nha_rieng', 'Bán nhà gấp', 'Nhà đẹp giá tốt.', 2500000000, 'vnd_tong', 38, '3 Hải Phòng', 'Phường Thanh Khê, Thành phố Đà Nẵng', 16.0640, 108.1900, ARRAY['nha-01']),
    (24, 'chutin2', 'bi_go_vi_pham', 'cho_thue', 'can_ho', 'Căn hộ cho thuê giá sốc chỉ 2 triệu', 'Căn hộ trung tâm, đủ nội thất, giá thấp hơn thị trường. Chuyển khoản đặt cọc trước để giữ chỗ.', 2000000, 'vnd_thang', 60, '100 Bạch Đằng', 'Phường Hải Châu, Thành phố Đà Nẵng', 16.0600, 108.2200, ARRAY['can-ho-01']),
    (25, 'chutin',  'da_xoa', 'cho_thue', 'phong_tro', 'Phòng trọ giá sinh viên gần chợ Bến Thành', 'Phòng 18 m2, dùng chung bếp, giờ giấc tự do.', 2500000, 'vnd_thang', 18, '72 Lê Thị Riêng', 'Phường Bến Thành, Thành phố Hồ Chí Minh', 10.7721, 106.6983, ARRAY['phong-ngu-01'])
) AS t(n, chu, trang_thai, loai_gd, loai_bds, tieu_de, mo_ta, gia, don_vi, dien_tich, dia_chi, khu_vuc, vi_do, kinh_do, anh);

INSERT INTO se214.tin_bat_dong_san (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id, ly_do_ngung_hien_thi)
SELECT tin_id, chu_id, trang_thai, dang_luc, ban_id,
       CASE WHEN trang_thai IN ('da_duyet', 'da_xoa', 'bi_go_vi_pham') THEN ban_id END,
       CASE trang_thai WHEN 'bi_go_vi_pham' THEN 'Tin có dấu hiệu lừa đảo đặt cọc' WHEN 'da_xoa' THEN 'Chủ tin tự xóa' END
FROM demo_tin;

INSERT INTO se214.phien_ban_tin
    (id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds, gia_goc, don_vi_gia, dien_tich_m2,
     dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo, ket_qua_kiem_duyet, nguoi_duyet_id,
     thoi_diem_quyet_dinh, ly_do_tu_choi, tao_luc)
SELECT ban_id, tin_id, 1, tieu_de, mo_ta, loai_gd, loai_bds, gia, don_vi, dien_tich, dia_chi, khu_vuc, vi_do, kinh_do, 'dat',
       CASE trang_thai WHEN 'cho_kiem_duyet' THEN 'cho_kiem_duyet' WHEN 'bi_tu_choi' THEN 'bi_tu_choi' ELSE 'da_duyet' END,
       CASE WHEN trang_thai <> 'cho_kiem_duyet' THEN (SELECT id FROM demo_tk WHERE ma = 'kdv') END,
       CASE WHEN trang_thai <> 'cho_kiem_duyet' THEN dang_luc + interval '2 hours' END,
       CASE WHEN trang_thai = 'bi_tu_choi' THEN 'Mô tả quá sơ sài, chưa đủ thông tin để người xem đánh giá' END,
       dang_luc
FROM demo_tin;

INSERT INTO se214.anh_tin (id, chu_id, phien_ban_tin_id, khoa_tep_goc, khoa_anh_hien_thi, mime_type, kich_thuoc_byte, thu_tu, trang_thai)
SELECT md5('demo-anh-' || t.n || '-' || a.thu_tu)::uuid, t.chu_id, t.ban_id,
       'demo-' || a.ten || '.jpg', 'demo-' || a.ten || '.jpg', 'image/jpeg', d.kich_thuoc, a.thu_tu, 'da_gan'
FROM demo_tin t
CROSS JOIN LATERAL unnest(t.anh) WITH ORDINALITY AS a(ten, thu_tu)
JOIN demo_anh d ON d.ten = a.ten;

-- Người xem có lịch sử xem và tin đã lưu để trang chủ có gợi ý.
INSERT INTO se214.lich_su_xem (id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem)
SELECT md5('demo-xem-' || t.n)::uuid, k.id, t.tin_id, x.luc, (x.luc AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
FROM demo_tin t
JOIN demo_tk k ON k.ma = 'nguoixem'
CROSS JOIN LATERAL (SELECT CURRENT_TIMESTAMP - ((t.n % 5) || ' days')::interval - interval '1 hour' AS luc) x
WHERE t.trang_thai = 'da_duyet' AND t.n IN (1, 2, 6, 8, 10, 13, 15);

INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
SELECT id, 1, CURRENT_TIMESTAMP FROM demo_tk WHERE ma = 'nguoixem';

INSERT INTO se214.yeu_thich_tin (tai_khoan_id, tin_id)
SELECT k.id, t.tin_id FROM demo_tin t JOIN demo_tk k ON k.ma = 'nguoixem' WHERE t.n IN (1, 8, 15);

-- Ba báo cáo chờ kiểm duyệt viên xử lý; báo cáo đầu có ảnh bằng chứng.
INSERT INTO se214.bao_cao_vi_pham (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, mo_ta, gui_luc)
SELECT md5('demo-bao-cao-' || t.n)::uuid, t.tin_id, k.id, t.ban_id, b.ly_do, b.mo_ta, CURRENT_TIMESTAMP - b.truoc
FROM (VALUES
    (3,  'nguoixem', 'Thông tin sai sự thật', 'Diện tích thực tế nhỏ hơn nhiều so với tin đăng, tôi đã đến xem trực tiếp.', interval '26 hours'),
    (7,  'nguoixem', 'Tin trùng lặp hoặc spam', 'Mặt bằng này đã được đăng nhiều lần với giá khác nhau.', interval '5 hours'),
    (12, 'chutin2',  'Có dấu hiệu lừa đảo', 'Người đăng yêu cầu chuyển khoản đặt cọc trước khi cho xem giấy tờ.', interval '2 hours')
) AS b(n, nguoi_gui, ly_do, mo_ta, truoc)
JOIN demo_tin t ON t.n = b.n
JOIN demo_tk k ON k.ma = b.nguoi_gui;

INSERT INTO se214.anh_bang_chung (id, nguoi_tai_id, bao_cao_id, khoa_tep_goc, khoa_anh_hien_thi, mime_type, kich_thuoc_byte, thu_tu, trang_thai)
SELECT md5('demo-bang-chung-1')::uuid, k.id, md5('demo-bao-cao-3')::uuid,
       'demo-bang-chung-01.jpg', 'demo-bang-chung-01.jpg', 'image/jpeg', 51839, 1, 'da_gan'
FROM demo_tk k WHERE k.ma = 'nguoixem';

COMMIT;
ANALYZE;

SELECT 'tai_khoan' AS bang, count(*) FROM se214.tai_khoan WHERE id::text LIKE 'd1400000-%'
UNION ALL SELECT 'tin ' || trang_thai, count(*) FROM se214.tin_bat_dong_san t
          WHERE chu_id::text LIKE 'd1400000-%' GROUP BY trang_thai
UNION ALL SELECT 'bao_cao cho_xu_ly', count(*) FROM se214.bao_cao_vi_pham
          WHERE nguoi_gui_id::text LIKE 'd1400000-%' AND trang_thai = 'cho_xu_ly'
ORDER BY 1;
