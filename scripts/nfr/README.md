# Bộ Seed Dữ Liệu Chuẩn NFR & Script Đo k6 / Lighthouse — Sprint 3 (`S3-13`)

Thư mục này chứa toàn bộ kịch bản dựng dữ liệu chuẩn NFR (**10.000 tin đăng, 1.000 tài khoản**) và kịch bản đo **NFR-01** (Tìm kiếm), **NFR-02** (Chi tiết tin ≥ 8 ảnh), **NFR-03** (Gợi ý) tương thích với mã nguồn hiện thực thực tế trên `main` (`Flyway V1..V11` và sẵn sàng khi nâng lên `V12+`).

> **Nguyên tắc nghiệm thu (`kiem-thu-NFR.md`):**
> - Chỉ chạy trên CSDL PostgreSQL cô lập có tên bắt đầu bằng `s3_nfr_*`; tuyệt đối không chạy lên DB ứng dụng chung.
> - Tuyệt đối không dùng `EXPLAIN` hay dữ liệu nhỏ thay thế bài đo chuẩn `10.000` tin / `1.000` tài khoản.
> - Lưu đủ mọi mẫu thô (`P50/P95/P99`, tỷ lệ lỗi, 5 lượt Lighthouse); không loại bỏ mẫu chậm để làm đẹp số.
> - Không lưu giá trị cookie phiên, mật khẩu hay Supabase key vào Git hoặc file JSON.

---

## 1. Danh sách tệp trong `scripts/nfr/`

| Tệp | Mục đích |
|---|---|
| `seed-nfr-sprint-3.sql` | Seed đúng **1.000 tài khoản**, **1.000 ví điện tử** (`V4`), **10.000 tin & phiên bản tin** (đủ 7 đơn vị giá, 5 trạng thái tin, 5 loại BĐS, 8 khu vực), gói đẩy tin đủ 3 trạng thái (`dang_hoat_dong` + quá hạn thực tế `AC-02.2`, `tam_dung_cho_duyet`, `het_han`), `lich_su_xem` (`V2+V9`) và hàng đợi `goi_y_tai_khoan_can_tinh` (`V7`). |
| `verify-nfr-dataset.sql` | Kiểm tra ràng buộc phân bố dataset (`RAISE EXCEPTION` nếu thiếu) và in bảng thống kê phân bố để lưu bằng chứng. |
| `NfrHelpers.psm1` | Module PowerShell dùng chung (tách riêng để tránh ghi đè tham số khi nạp): parser/so ngưỡng gốc Lighthouse (bắt cả JSON bị ghi dở), kiểm tra nhãn + `POSTGRES_DB` + ánh xạ cổng `5432/tcp` của container Docker trước khi chạy Flyway, và helper SQL rollback probe. |
| `setup-nfr-postgres.ps1` | Dựng container Docker `postgres:17` cô lập (`s3_nfr_load`), gắn nhãn quản lý NFR (`se214.managed=true`, `se214.role=nfr-postgres`, `se214.nfr.database`), bắt buộc `docker inspect` xác minh nhãn + `POSTGRES_DB` thực tế + ánh xạ cổng `5432/tcp` khớp `127.0.0.1:<HostPort>` trước khi xóa/dùng lại/chạy Flyway, seed dữ liệu và verify phân bố. |
| `test-nfr-scripts.ps1` | Bộ kiểm thử tự động kiểm chứng parser/so ngưỡng Lighthouse (`LH-01..06`, gồm JSON bị cắt dở), bảo vệ nhãn/DB/cổng container Docker (`DK-01..07`), bảo toàn tham số tùy chỉnh (`CFG-01`) và các ca âm tính `verify-nfr-dataset.sql` (`-IncludePostgresTests`, `SQL-01..07`). |
| `prepare-nfr-02-images.ps1` | Tự vẽ 8 ảnh JPEG hợp lệ (`1200×800`, ~120–250 KB/ảnh, không lấy ảnh cá nhân từ máy), sinh SQL gắn vào `se214.anh_tin` cho tin `32000000-0000-4000-8010-000000000004`, và tùy chọn upload lên prefix cô lập `nfr-s3/` trên Supabase Storage (`-UploadToSupabase`). |
| `cleanup-nfr-02-images.ps1` | Xóa sạch đúng 8 ảnh trong prefix `nfr-s3/` trên Supabase Storage sau khi đo xong. |
| `provision-nfr-sessions.ps1` | Cấp cookie phiên thử hợp lệ trong `se214.phien_xac_thuc` (khớp SHA-256 Base64Url của `DefaultAuthBrowserSessionLifecycleAdapter`) cho nhóm `nguoi_moi` và `co_lich_su`, xuất ra file gitignored `session-env.local.ps1`. |
| `kich-ban-nfr-sprint-3.js` | Script k6 cho `NFR-01` (200 VUs, 2m + 10m, `P95 <= 400ms`, kiểm `KetQuaTimKiem` + `BR-06`) và `NFR-03` (100 req/s, 2m + 10m, `P95 <= 600ms`, `dropped_iterations == 0`, kiểm `GoiYResponse` `goiYTuNhien`/`duocTaiTro` + `nguCanh` + `BR-06`). |
| `inputs-nfr-sprint-3.example.json` | Mẫu tập tham số tìm kiếm (10 bộ lọc đa dạng) và 6 ngữ cảnh gợi ý (`khach`, `nguoi_moi`, `co_lich_su` × có/không GPS). |
| `run-nfr-02-lighthouse.ps1` | Script tự động chạy Lighthouse Mobile 4G (390×844, 4/1 Mbps, RTT 150ms, CPU 4x slowdown, cache lạnh) tối thiểu 5 lượt, lưu đủ `.report.json`/`.report.html` và xuất bảng tổng hợp `FCP <= 1.5s`, `LCP <= 2.5s`. |

---

## 2. Công cụ yêu cầu

- Docker Desktop (engine đang chạy, dùng image `postgres:17` có sẵn `psql`)
- Java 21 (chạy backend & Flyway qua `backend/mvnw.cmd`)
- Node.js 20+ & npm (chạy frontend)
- `k6` (`>= v0.50` / đã kiểm chứng trên `v2.4.0`)
- `lighthouse` CLI (`>= 12` / đã kiểm chứng trên `13.8.0`) + Google Chrome
- `caddy` (chạy reverse proxy HTTPS cùng nguồn `https://localhost` theo `proxy/Caddyfile`)

---

## 3. Quy trình chuẩn bị trước khi đo (chạy trên bản Release Candidate)

### Bước 1 — Dựng DB PostgreSQL 17 cô lập + Flyway + Seed 10.000 tin / 1.000 tài khoản

```powershell
.\scripts\nfr\setup-nfr-postgres.ps1 -Recreate
```

*(Tạo container `se214-nfr-postgres` ở cổng `55433`, DB `s3_nfr_load`, chạy Flyway `V1..V11+`, seed đủ dữ liệu và in bảng phân bố).*

### Bước 2 — Chuẩn bị 8 ảnh cho tin mục tiêu NFR-02 (`32000000-0000-4000-8010-000000000004`)

- **Chạy thử khô cục bộ (không chạm Supabase cloud):**
  ```powershell
  .\scripts\nfr\prepare-nfr-02-images.ps1
  ```
- **Chạy thật trước khi đo NFR-02 (tải 8 ảnh vào prefix riêng `nfr-s3/` và gắn vào DB `s3_nfr_load`):**
  ```powershell
  .\scripts\nfr\prepare-nfr-02-images.ps1 -UploadToSupabase -ApplySql -EnvFile .\backend\.env
  ```

### Bước 3 — Cấp cookie phiên thử cho NFR-03 (`nguoi_moi` & `co_lich_su`)

```powershell
.\scripts\nfr\provision-nfr-sessions.ps1
. .\scripts\nfr\session-env.local.ps1
```

### Bước 4 — Khởi chạy Backend (trỏ DB `s3_nfr_load`), Frontend & Caddy HTTPS

1. Khởi chạy **Backend** trỏ `DB_URL=jdbc:postgresql://127.0.0.1:55433/s3_nfr_load`, `DB_USERNAME=se214_nfr`, `DB_PASSWORD=local-nfr-only-change-if-needed`, `APP_REPOSITORY_TYPE=postgres`, `FLYWAY_ENABLED=false` (đã migrate ở Bước 1). Chờ `JobTinhDiemGoiYNenService` xử lý hàng đợi `se214.goi_y_tai_khoan_can_tinh` (~1–2 phút) trước khi đo NFR-03.
2. Build & preview **Frontend** (`cd frontend; npm run build; npm run preview -- --port 5173`) — dùng bản build production cho Lighthouse NFR-02, không đo trên dev server chưa tối ưu.
3. Chạy **Caddy**: `cd proxy; caddy run --config Caddyfile` (phục vụ tại `https://localhost`).

---

## 4. Lệnh chạy bài đo chính thức (thực hiện ở gói `S3-14`, ngày 15/12/2026)

```powershell
Copy-Item .\scripts\nfr\inputs-nfr-sprint-3.example.json .\scripts\nfr\inputs-nfr-sprint-3.json -Force
New-Item -ItemType Directory -Path .\scripts\nfr\results -Force | Out-Null

$env:S3_BASE_URL = 'https://localhost'
$env:S3_INPUTS = (Resolve-Path .\scripts\nfr\inputs-nfr-sprint-3.json).Path
$env:S3_INSECURE_TLS = 'true'

# NFR-01: Tìm kiếm (200 VUs, warm-up 2m, measure 10m, P95 <= 400ms)
$env:S3_NFR = '01'
k6 run --out json=.\scripts\nfr\results\nfr-01-raw.json `
       --summary-export=.\scripts\nfr\results\nfr-01-summary.json `
       .\scripts\nfr\kich-ban-nfr-sprint-3.js

# NFR-03: Gợi ý (100 req/s, warm-up 2m, measure 10m, P95 <= 600ms, dropped_iterations == 0)
. .\scripts\nfr\session-env.local.ps1
$env:S3_NFR = '03'
k6 run --out json=.\scripts\nfr\results\nfr-03-raw.json `
       --summary-export=.\scripts\nfr\results\nfr-03-summary.json `
       .\scripts\nfr\kich-ban-nfr-sprint-3.js

# NFR-02: Trang chi tiết >= 8 ảnh (Lighthouse Mobile 4G, >= 5 lượt cache lạnh)
.\scripts\nfr\run-nfr-02-lighthouse.ps1 `
    -BaseUrl https://localhost `
    -ListingId 32000000-0000-4000-8010-000000000004 `
    -Runs 5 `
    -IgnoreCertificateErrors
```

### Dọn dẹp sau khi hoàn tất đo

```powershell
# Xóa 8 ảnh tổng hợp trên Supabase Storage (nếu đã upload ở Bước 2)
.\scripts\nfr\cleanup-nfr-02-images.ps1 -EnvFile .\backend\.env

# Xóa container DB NFR cô lập
docker rm -f se214-nfr-postgres
```

> **Mẹo kiểm tra nhanh cấu hình k6 (v2.4.0):** lệnh `k6 run` tự đọc biến môi trường hệ thống (`--include-system-env-vars` mặc định `true`), còn lệnh `k6 inspect` cần thêm `--include-system-env-vars` (hoặc truyền `-e S3_NFR=...`).

---

## 5. Mẫu ghi nhận thông số môi trường (đính kèm báo cáo NFR)

| Hạng mục | Giá trị thực tế khi chạy |
|---|---|
| Run-ID & Thời gian chạy | *(ghi lúc chạy chính thức)* |
| Commit Git (`git rev-parse HEAD`) | *(ghi commit RC)* |
| Dataset version & Seed | `s3-nfr-dataset-v1.0` (`scripts/nfr/seed-nfr-sprint-3.sql`) |
| OS / CPU / RAM máy chạy | *(ghi thông số máy)* |
| PostgreSQL / Flyway | `PostgreSQL 17 (Docker)` / `Flyway V1..V12+` |
| Backend / Frontend / Proxy | `Java 21 + Spring Boot 4.1.2` / `Vite prod build` / `Caddy 2.11.9` |
| Công cụ đo | `k6 v2.4.0` / `Lighthouse 13.8.0` + `Google Chrome` |
| Trạng thái Provider ngoài | Auth: phiên thử DB cô lập (`NFR-03`) · Storage: Supabase Storage prefix `nfr-s3/` (`NFR-02`) · Payment: `[MÔ PHỎNG]` |
