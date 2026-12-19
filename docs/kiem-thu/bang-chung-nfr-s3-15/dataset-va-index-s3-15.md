# Phân bố Dataset Chuẩn NFR & Snapshot Index PostgreSQL (`S3-15`)

- **Thời điểm chụp trước khi đo** `2026-12-19T08:29:01Z` (UTC), sau khi seed, trước khi gắn ảnh NFR-02 và khởi động Backend.
- **Git commit** `9830bfe58812c0bb13de6e3a51c4169c0cbb61ca` (`main`).
- **Dataset** `s3-nfr-dataset-v1.0`, dùng lại [seed Sprint 3](../../../scripts/nfr/seed-nfr-sprint-3.sql) của đợt S3-14.
- **CSDL** PostgreSQL `17.12`, container cô lập `se214-nfr-postgres`, DB `s3_nfr_load`. Flyway `12.4.0` đã áp dụng 19 migration có phiên bản (`V1..V18`, gồm `16.1`).
- **Nguồn đối chiếu** `db-pre-snapshot.json` và các trường `preSnapshot`, `drain`, `finalSnapshot` trong `s3-15-run-meta.json` tại `scripts/nfr/results/s315-logs/`. [Báo cáo đo lại S3-15](../ket-qua-nfr-s3-15-do-lai.md).

## 1. Kết quả kiểm chứng phân bố dữ liệu

Bước dựng CSDL và [kiểm tra phân bố](../../../scripts/nfr/verify-nfr-dataset.sql) hoàn tất với exit code 0. Số dòng dưới đây lấy từ `rowCounts`. Hàng đợi khởi tạo khớp tập 486 tài khoản `co_lich_su`, mỗi tài khoản có lịch sử xem đủ 5 ngày. Có 485 tài khoản `nguoi_moi`.

| Bảng trước khi đo | Số dòng |
|---|---:|
| `tai_khoan` | 1.000 |
| `vi_dien_tu` | 1.000 |
| `tin_bat_dong_san` | 10.000 |
| `phien_ban_tin` | 10.500 |
| `goi_day_tin` | 1.200 |
| `lich_su_xem` | 2.430 |
| `goi_y_tai_khoan_can_tinh` | 486 |

### Ảnh NFR-02 và điểm gợi ý sau khi khởi tạo

| Hạng mục | Kết quả |
|---|---|
| `anh_tin` | Gắn 8 ảnh JPEG tổng hợp, 139.869–150.223 byte/ảnh cho tin `32000000-0000-4000-8010-000000000004`. Sau khi đo đã xóa 8/8 ảnh trên Supabase Storage. |
| `goi_y_tai_khoan_can_tinh` | Từ 486 tài khoản còn 0 sau khoảng 64,3 giây (`2026-12-19T08:29:30.8327107Z` → `2026-12-19T08:30:35.1631466Z`). Hàng đợi trống cả trước và sau bài đo tải NFR-03. |
| `diem_goi_y` | 3.783.024 dòng (486 × 7.784), tổng 737 MB, gồm 305 MB dữ liệu bảng và 432 MB index. Số dòng và dung lượng ở cuối đợt đo chính thức giữ nguyên. |
| `job_lease` | Khi hàng đợi đã trống, `leaseActive = false`. Cả hai lần chụp sau khởi tạo và cuối đợt đo chính thức đều ghi `last_failed_at = null`. |

## 2. Snapshot index trên các bảng liên quan NFR (`pg_indexes`, `schema = se214`)

Cả 29 index trên 10 bảng đều trùng tên và định nghĩa với [snapshot S3-14](../bang-chung-nfr-s3-14/dataset-va-index-s3-14.md). Kết quả trước và sau đợt đo S3-15 giống nhau. Không có index mới trên các bảng này sau PR #76.

`phien_ban_tin` vẫn dùng B-tree `ix_phien_ban_bo_loc` cho bộ lọc. Chưa có GIN cho `vector_tim_kiem` hay index `pg_trgm` cho `khu_vuc_chuan`. `diem_goi_y` giữ khóa chính `(tai_khoan_id, tin_id)` và B-tree `ix_diem_goi_y_diem` trên `(tai_khoan_id, diem DESC)`.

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
