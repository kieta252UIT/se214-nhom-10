# Phân bố Dataset Chuẩn NFR & Snapshot Index PostgreSQL (`S3-14`)

- **Run timestamp (UTC):** `2026-12-16T08:03:17Z` (setup & seed) / `2026-12-16T09:22:00Z` (index snapshot)
- **Git commit:** `3574ab22564209aa351f2f87eb56a0e962ca8f0b` (`main`)
- **Dataset version:** `s3-nfr-dataset-v1.0` (`scripts/nfr/seed-nfr-sprint-3.sql`)
- **Database:** `PostgreSQL 17.12` (container cô lập `se214-nfr-postgres`, DB `s3_nfr_load`), `Flyway 12.4.0` (`V1..V16`, validate 17 migrations PASS)

---

## 1. Kết quả kiểm chứng phân bố (`verify-nfr-dataset.sql`)

```text
NOTICE: VERIFY PASS: 1000 tai_khoan, 1000 vi, 10000 tin, 7 don_vi_gia,
        goi(chay=300, tam_dung=500, het_han=300, qua_han_thuc_te=100),
        user(co_lich_su=486 du 5 ngay [2430 dong], nguoi_moi=485),
        queue=486 (khop 100% tap ID)
```

### Tổng quan bảng chính (trước khi gắn 8 ảnh NFR-02 và trước khi job tính điểm chạy)

| Nhóm | Chỉ tiêu | Số lượng |
|---|---|---:|
| `1_TONG_QUAN` | `tai_khoan` | 1.000 |
| `1_TONG_QUAN` | `vi_dien_tu` | 1.000 |
| `1_TONG_QUAN` | `tin_bat_dong_san` | 10.000 |
| `1_TONG_QUAN` | `phien_ban_tin` | 10.500 |
| `1_TONG_QUAN` | `goi_day_tin` | 1.200 |
| `1_TONG_QUAN` | `lich_su_xem` | 2.430 |
| `1_TONG_QUAN` | `goi_y_tai_khoan_can_tinh` | 486 |
| `1_TONG_QUAN` | `diem_goi_y` (sau khi `JOB_TINH_DIEM_GOI_Y` chạy xong trong 31p04s) | 3.783.024 (`738 MB`: `305 MB` bảng + `433 MB` index) |
| `1_TONG_QUAN` | `anh_tin` (tin mục tiêu NFR-02 `32000000-0000-4000-8010-000000000004`, gắn bằng `prepare-nfr-02-images.ps1`) | 8 ảnh JPEG (`1200×800`, `139.869–150.223 B`/ảnh) |

### Phân bố tài khoản

| Vai trò | Trạng thái | Số tài khoản |
|---|---|---:|
| `kiem_duyet_vien` | `hoat_dong` | 1 |
| `quan_tri_vien` | `hoat_dong` | 1 |
| `nguoi_dung` | `hoat_dong` | 971 |
| `nguoi_dung` | `bi_khoa` | 27 |

### Phân bố trạng thái tin

| Trạng thái tin | Số tin |
|---|---:|
| `da_duyet` | 8.000 |
| `cho_kiem_duyet` | 500 |
| `bi_tu_choi` | 500 |
| `bi_go_vi_pham` | 500 |
| `da_xoa` | 500 |

### Phân bố 7 đơn vị giá

| Loại giao dịch | Đơn vị giá | Số tin | Giá min | Giá max |
|---|---|---:|---:|---:|
| `ban` | `vnd_m2` | 1.429 | 25.000.000 | 149.000.000 |
| `ban` | `vnd_tong` | 1.428 | 1.200.000.000 | 11.180.000.000 |
| `cho_thue` | `vnd_m2_ngay` | 1.428 | 5.000 | 49.000 |
| `cho_thue` | `vnd_m2_thang` | 1.428 | 120.000 | 790.000 |
| `cho_thue` | `vnd_nam` | 1.429 | 42.000.000 | 358.000.000 |
| `cho_thue` | `vnd_ngay` | 1.429 | 300.000 | 1.950.000 |
| `cho_thue` | `vnd_thang` | 1.429 | 3.500.000 | 43.000.000 |

### Phân bố 8 khu vực

Mỗi khu vực đúng **1.250 tin**: `Bình Thạnh`, `Gò Vấp`, `Phú Nhuận`, `Quận 1`, `Quận 3`, `Quận 7`, `Tân Bình`, `Thủ Đức`.

### Phân bố gói đẩy tin (`se214.goi_day_tin`)

| Trạng thái | Phân nhóm | Số gói |
|---|---|---:|
| `dang_hoat_dong` | `con_hieu_luc` | 300 |
| `dang_hoat_dong` | `qua_han_thuc_te` (`AC-02.2`) | 100 |
| `het_han` | `mac_dinh` | 300 |
| `tam_dung_cho_duyet` | `mac_dinh` | 500 |

---

## 2. Snapshot Index trên các bảng liên quan NFR (`pg_indexes`, `schema = se214`)

| Bảng | Tên Index | Định nghĩa |
|---|---|---|
| `anh_tin` | `anh_tin_pkey` | `CREATE UNIQUE INDEX anh_tin_pkey ON se214.anh_tin USING btree (id)` |
| `anh_tin` | `ix_anh_chu_trang_thai` | `CREATE INDEX ix_anh_chu_trang_thai ON se214.anh_tin USING btree (chu_id, trang_thai)` |
| `anh_tin` | `uq_anh_thu_tu` | `CREATE UNIQUE INDEX uq_anh_thu_tu ON se214.anh_tin USING btree (phien_ban_tin_id, thu_tu)` |
| `diem_goi_y` | `diem_goi_y_pkey` | `CREATE UNIQUE INDEX diem_goi_y_pkey ON se214.diem_goi_y USING btree (tai_khoan_id, tin_id)` |
| `diem_goi_y` | `ix_diem_goi_y_diem` | `CREATE INDEX ix_diem_goi_y_diem ON se214.diem_goi_y USING btree (tai_khoan_id, diem DESC)` |
| `goi_day_tin` | `goi_day_tin_pkey` | `CREATE UNIQUE INDEX goi_day_tin_pkey ON se214.goi_day_tin USING btree (id)` |
| `goi_day_tin` | `ix_goi_tin` | `CREATE INDEX ix_goi_tin ON se214.goi_day_tin USING btree (tin_id)` |
| `goi_day_tin` | `uq_goi_chua_ket_thuc` | `CREATE UNIQUE INDEX uq_goi_chua_ket_thuc ON se214.goi_day_tin USING btree (tin_id) WHERE (trang_thai = ANY (ARRAY['dang_hoat_dong'::text, 'tam_dung_cho_duyet'::text]))` |
| `goi_y_tai_khoan_can_tinh` | `goi_y_tai_khoan_can_tinh_pkey` | `CREATE UNIQUE INDEX goi_y_tai_khoan_can_tinh_pkey ON se214.goi_y_tai_khoan_can_tinh USING btree (tai_khoan_id)` |
| `job_lease` | `job_lease_pkey` | `CREATE UNIQUE INDEX job_lease_pkey ON se214.job_lease USING btree (job_name)` |
| `lich_su_xem` | `ix_lich_su_xem_tai_khoan` | `CREATE INDEX ix_lich_su_xem_tai_khoan ON se214.lich_su_xem USING btree (tai_khoan_id, thoi_diem_xem DESC)` |
| `lich_su_xem` | `ix_lich_su_xem_thoi_diem` | `CREATE INDEX ix_lich_su_xem_thoi_diem ON se214.lich_su_xem USING btree (thoi_diem_xem)` |
| `lich_su_xem` | `lich_su_xem_pkey` | `CREATE UNIQUE INDEX lich_su_xem_pkey ON se214.lich_su_xem USING btree (id)` |
| `lich_su_xem` | `uq_lich_su_xem_ngay` | `CREATE UNIQUE INDEX uq_lich_su_xem_ngay ON se214.lich_su_xem USING btree (tai_khoan_id, tin_id, ngay_xem)` |
| `phien_ban_tin` | `ix_phien_ban_bo_loc` | `CREATE INDEX ix_phien_ban_bo_loc ON se214.phien_ban_tin USING btree (loai_giao_dich, loai_bds, khu_vuc)` |
| `phien_ban_tin` | `ix_phien_ban_nguoi_duyet` | `CREATE INDEX ix_phien_ban_nguoi_duyet ON se214.phien_ban_tin USING btree (nguoi_duyet_id)` |
| `phien_ban_tin` | `phien_ban_tin_pkey` | `CREATE UNIQUE INDEX phien_ban_tin_pkey ON se214.phien_ban_tin USING btree (id)` |
| `phien_ban_tin` | `uq_phien_ban_so` | `CREATE UNIQUE INDEX uq_phien_ban_so ON se214.phien_ban_tin USING btree (tin_id, so_phien_ban)` |
| `phien_ban_tin` | `uq_phien_ban_tin_id` | `CREATE UNIQUE INDEX uq_phien_ban_tin_id ON se214.phien_ban_tin USING btree (tin_id, id)` |
| `phien_xac_thuc` | `ix_phien_tai_khoan` | `CREATE INDEX ix_phien_tai_khoan ON se214.phien_xac_thuc USING btree (tai_khoan_id)` |
| `phien_xac_thuc` | `phien_xac_thuc_ma_cookie_bam_key` | `CREATE UNIQUE INDEX phien_xac_thuc_ma_cookie_bam_key ON se214.phien_xac_thuc USING btree (ma_cookie_bam)` |
| `phien_xac_thuc` | `phien_xac_thuc_pkey` | `CREATE UNIQUE INDEX phien_xac_thuc_pkey ON se214.phien_xac_thuc USING btree (id)` |
| `phien_xac_thuc` | `phien_xac_thuc_supabase_session_id_key` | `CREATE UNIQUE INDEX phien_xac_thuc_supabase_session_id_key ON se214.phien_xac_thuc USING btree (supabase_session_id)` |
| `tai_khoan` | `tai_khoan_email_key` | `CREATE UNIQUE INDEX tai_khoan_email_key ON se214.tai_khoan USING btree (email)` |
| `tai_khoan` | `tai_khoan_pkey` | `CREATE UNIQUE INDEX tai_khoan_pkey ON se214.tai_khoan USING btree (id)` |
| `tai_khoan` | `tai_khoan_supabase_auth_user_id_key` | `CREATE UNIQUE INDEX tai_khoan_supabase_auth_user_id_key ON se214.tai_khoan USING btree (supabase_auth_user_id)` |
| `tin_bat_dong_san` | `ix_tin_chu_ngay` | `CREATE INDEX ix_tin_chu_ngay ON se214.tin_bat_dong_san USING btree (chu_id, ngay_dang DESC, id)` |
| `tin_bat_dong_san` | `ix_tin_trang_thai_ngay` | `CREATE INDEX ix_tin_trang_thai_ngay ON se214.tin_bat_dong_san USING btree (trang_thai, ngay_dang DESC, id)` |
| `tin_bat_dong_san` | `tin_bat_dong_san_pkey` | `CREATE UNIQUE INDEX tin_bat_dong_san_pkey ON se214.tin_bat_dong_san USING btree (id)` |
