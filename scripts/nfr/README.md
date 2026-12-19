# Bộ Seed Dữ Liệu Chuẩn NFR & Script Đo k6 / Lighthouse — Sprint 3 (`S3-13`)

Thư mục này chứa toàn bộ kịch bản dựng dữ liệu chuẩn NFR (**10.000 tin đăng, 1.000 tài khoản**) và kịch bản đo **NFR-01** (Tìm kiếm), **NFR-02** (Chi tiết tin ≥ 8 ảnh), **NFR-03** (Gợi ý). Đợt đo tiền Release Candidate `S3-14` dùng `main` với `Flyway V1..V16`. [Đợt đo lại sau tối ưu S3-15](../../docs/kiem-thu/ket-qua-nfr-s3-15-do-lai.md) dùng `main@9830bfe` với `Flyway V1..V18`.

> **Nguyên tắc nghiệm thu (`kiem-thu-NFR.md`):**
> - Chỉ chạy trên CSDL PostgreSQL cô lập có tên bắt đầu bằng `s3_nfr_*`; tuyệt đối không chạy lên DB ứng dụng chung.
> - Tuyệt đối không dùng `EXPLAIN` hay dữ liệu nhỏ thay thế bài đo chuẩn `10.000` tin / `1.000` tài khoản.
> - Lưu đủ mọi mẫu thô (`P50/P95/P99`, tỷ lệ lỗi, 5 lượt Lighthouse); không loại bỏ mẫu chậm để làm đẹp số.
> - Không lưu giá trị cookie phiên, mật khẩu hay Supabase key vào Git hoặc file JSON.

---

## 1. Danh sách tệp trong `scripts/nfr/`

| Tệp | Mục đích |
|---|---|
| `seed-nfr-sprint-3.sql` | Seed đúng **1.000 tài khoản**, **1.000 ví điện tử** (`V4`), **10.000 tin với 10.500 phiên bản** (đủ 7 đơn vị giá, 5 trạng thái tin, 5 loại BĐS, 8 khu vực), gói đẩy tin đủ 3 trạng thái (`dang_hoat_dong` + quá hạn thực tế `AC-02.2`, `tam_dung_cho_duyet`, `het_han`), `lich_su_xem` (`V2+V9`) và hàng đợi `goi_y_tai_khoan_can_tinh` (`V7`). |
| `verify-nfr-dataset.sql` | Kiểm tra ràng buộc phân bố dataset (`RAISE EXCEPTION` nếu thiếu) và in bảng thống kê phân bố để lưu bằng chứng. |
| `NfrHelpers.psm1` | Module PowerShell dùng chung (tách riêng để tránh ghi đè tham số khi nạp): parser/so ngưỡng gốc Lighthouse (bắt cả JSON bị ghi dở), kiểm tra nhãn + `POSTGRES_DB` + ánh xạ cổng `5432/tcp` của container Docker trước khi chạy Flyway, và helper SQL rollback probe. |
| `setup-nfr-postgres.ps1` | Dựng container Docker `postgres:17` cô lập (`s3_nfr_load`), gắn nhãn quản lý NFR (`se214.managed=true`, `se214.role=nfr-postgres`, `se214.nfr.database`), bắt buộc `docker inspect` xác minh nhãn + `POSTGRES_DB` thực tế + ánh xạ cổng `5432/tcp` khớp `127.0.0.1:<HostPort>` trước khi xóa/dùng lại/chạy Flyway, seed dữ liệu và verify phân bố. |
| `test-nfr-scripts.ps1` | Bộ kiểm thử tự động kiểm chứng parser/so ngưỡng Lighthouse (`LH-01..06`, gồm JSON bị cắt dở), bảo vệ nhãn/DB/cổng container Docker (`DK-01..07`), bảo toàn tham số tùy chỉnh (`CFG-01..02`) và các ca âm tính `verify-nfr-dataset.sql` (`-IncludePostgresTests`, `SQL-01..07`). |
| `prepare-nfr-02-images.ps1` | Tự vẽ 8 ảnh JPEG hợp lệ (`1200×800`, ~120–250 KB/ảnh, không lấy ảnh cá nhân từ máy), sinh SQL gắn vào `se214.anh_tin` cho tin `32000000-0000-4000-8010-000000000004`, và tùy chọn upload lên prefix cô lập `nfr-s3/` trên Supabase Storage (`-UploadToSupabase`). |
| `cleanup-nfr-02-images.ps1` | Xóa sạch đúng 8 ảnh trong prefix `nfr-s3/` trên Supabase Storage sau khi đo xong. |
| `provision-nfr-sessions.ps1` | Cấp cookie phiên thử hợp lệ trong `se214.phien_xac_thuc` (khớp SHA-256 Base64Url của `DefaultAuthBrowserSessionLifecycleAdapter`) cho nhóm `nguoi_moi` và `co_lich_su`, xuất ra file gitignored `session-env.local.ps1`. |
| `kich-ban-nfr-sprint-3.js` | Script k6 cho `NFR-01` (200 VUs, 2m + 10m, `P95 <= 400ms`, kiểm `KetQuaTimKiem` + `BR-06`) và `NFR-03` (100 req/s, 2m + 10m, `P95 <= 600ms`, `dropped_iterations == 0`, kiểm `GoiYResponse` `goiYTuNhien`/`duocTaiTro` + `nguCanh` + `BR-06`). |
| `probe-nfr-01-br01-br06.ps1` | Kiểm chứng dưới tải việc loại tin bị gỡ, tin chờ kiểm duyệt, tin của chủ bị khóa và việc phân nhóm theo hiệu lực gói đẩy. Xuất báo cáo JSON/MD theo Run-ID. |
| `probe-nfr-03-dynamic.ps1` | Kiểm chứng cập nhật gợi ý trong 5 phút, loại ngay tin bị gỡ hoặc có chủ bị khóa và fallback khi thiếu điểm hoặc khi job lỗi. Dùng phiên thử của DB cô lập và xuất báo cáo JSON/MD theo Run-ID. |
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

Lệnh tạo container `se214-nfr-postgres` ở cổng `55433` với DB `s3_nfr_load`, chạy các migration Flyway của commit đang đo (`V1..V16` trong đợt S3-14), seed dữ liệu và in bảng phân bố.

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

1. Khởi chạy **Backend** với `DB_URL=jdbc:postgresql://127.0.0.1:55433/s3_nfr_load`, `DB_USERNAME=se214_nfr`, `DB_PASSWORD` theo cấu hình DB cô lập ở Bước 1, `APP_REPOSITORY_TYPE=postgres` và `FLYWAY_ENABLED=false` vì Flyway đã chạy ở Bước 1. Khi chạy Spring Boot JAR trên Windows với `postgres:17`, truyền `-Duser.timezone=UTC` trước `-jar`. Trong Windows PowerShell 5.1, phải đặt toàn bộ tham số trong dấu nháy đơn (`'-Duser.timezone=UTC'`) để PowerShell truyền nguyên tham số cho Java thay vì tách tại dấu chấm. Đặt `COOKIE_SECURE=true`, `SESSION_COOKIE_NAME=__Host-se214_session`, `CSRF_COOKIE_NAME=__Host-se214_csrf` và `FRONTEND_ORIGIN=https://localhost` trong môi trường tiến trình Backend để ghi đè cấu hình HTTP cục bộ trong `backend/.env` và khớp Caddy HTTPS. Nếu `backend/.env` đặt `FRONTEND_ORIGIN=http://localhost:5173` mà không ghi đè, `CsrfAndOriginProtectionFilter` sẽ từ chối `POST /api/listings/{id}/views` từ `https://localhost` với HTTP 403 khi chạy `probe-nfr-03-dynamic.ps1`. Trước khi đo tải NFR-03, xác nhận `JobTinhDiemGoiYNenService` đã xử lý xong hàng đợi khởi tạo `se214.goi_y_tai_khoan_can_tinh`.
2. Trong thư mục `frontend`, chạy `npm run build` rồi `npm run preview -- --port 5173 --host 127.0.0.1` để dùng bản production cho Lighthouse NFR-02.
3. Trong thư mục `proxy`, chạy `caddy run --config Caddyfile` để phục vụ tại `https://localhost`.

---

## 4. Lệnh chạy bài đo NFR

Chạy từ thư mục gốc của repo. Các lệnh tạo Run-ID theo thời điểm chạy. Run-ID chính thức của đợt 1 (`S3-14`) được ghi trong [báo cáo kết quả đo](../../docs/kiem-thu/ket-qua-nfr-sprint-3.md). Khi đo lại, dùng Run-ID mới để giữ nguyên kết quả đợt 1.

```powershell
Copy-Item .\scripts\nfr\inputs-nfr-sprint-3.example.json .\scripts\nfr\inputs-nfr-sprint-3.json -Force
$runStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$nfr01RunId = "nfr01-$runStamp"
$nfr01Dir = ".\scripts\nfr\results\$nfr01RunId"
$nfr03RunId = "nfr03-$runStamp"
$nfr03Dir = ".\scripts\nfr\results\$nfr03RunId"
New-Item -ItemType Directory -Path $nfr01Dir, $nfr03Dir -Force | Out-Null

$env:S3_BASE_URL = 'https://localhost'
$env:S3_INPUTS = (Resolve-Path .\scripts\nfr\inputs-nfr-sprint-3.json).Path
$env:S3_INSECURE_TLS = 'true'

# NFR-01: Tìm kiếm (200 VUs, warm-up 2m, measure 10m, P95 <= 400ms)
$env:S3_NFR = '01'
k6 run --out "json=$nfr01Dir\nfr-01-raw.json" `
       --summary-export "$nfr01Dir\nfr-01-summary.json" `
       .\scripts\nfr\kich-ban-nfr-sprint-3.js

# NFR-03: Gợi ý (100 req/s, warm-up 2m, measure 10m, P95 <= 600ms, dropped_iterations == 0)
. .\scripts\nfr\session-env.local.ps1
$env:S3_NFR = '03'
k6 run --out "json=$nfr03Dir\nfr-03-raw.json" `
       --summary-export "$nfr03Dir\nfr-03-summary.json" `
       .\scripts\nfr\kich-ban-nfr-sprint-3.js

# NFR-02: Trang chi tiết >= 8 ảnh (Lighthouse Mobile 4G, >= 5 lượt cache lạnh)
.\scripts\nfr\run-nfr-02-lighthouse.ps1 `
    -BaseUrl https://localhost `
    -ListingId 32000000-0000-4000-8010-000000000004 `
    -Runs 5 `
    -RunId "nfr02-$runStamp" `
    -IgnoreCertificateErrors
```

Script Lighthouse cũng tự tạo Run-ID nếu bỏ tham số `-RunId`.

### Probe NFR-01 — BR-01/06 trong pha đo

Mở cửa sổ PowerShell thứ hai và chạy khi k6 đang ở `scenario:measure` với 200 VUs. Probe truy vấn trước và sau khi thay đổi fixture, rồi khôi phục trạng thái fixture trên DB cô lập.

```powershell
$runStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
.\scripts\nfr\probe-nfr-01-br01-br06.ps1 `
    -BaseUrl https://localhost `
    -DockerContainer se214-nfr-postgres `
    -Database s3_nfr_load `
    -PgUser se214_nfr `
    -RunId "nfr01-probe-$runStamp" `
    -OutputBaseDir .\scripts\nfr\results `
    -InsecureTls
```

### Probe NFR-03 — Kiểm chứng động sau bài đo tải

Chạy sau lượt tải NFR-03 chính thức khi hàng đợi khởi tạo đã trống. Dùng tệp phiên thử do Bước 3 tạo và giữ các tên cấu hình phiên HTTPS khớp Bước 4.

```powershell
$runStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
.\scripts\nfr\probe-nfr-03-dynamic.ps1 `
    -BaseUrl https://localhost `
    -DockerContainer se214-nfr-postgres `
    -Database s3_nfr_load `
    -PgUser se214_nfr `
    -SessionEnvScript .\scripts\nfr\session-env.local.ps1 `
    -SessionCookieName '__Host-se214_session' `
    -CsrfCookieName '__Host-se214_csrf' `
    -MaxUpdateWaitSeconds 300 `
    -PollIntervalSeconds 5 `
    -LeaseWaitSeconds 30 `
    -RunId "nfr03-probe-$runStamp" `
    -OutputBaseDir .\scripts\nfr\results `
    -InsecureTls
```

Hai probe dùng `-InsecureTls` cho chứng chỉ Caddy nội bộ ở loopback và lưu cặp JSON/MD trong thư mục con mang tên `-RunId` dưới `-OutputBaseDir`.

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

Thông số thực tế, Run-ID, commit tiền RC và kết quả chính thức S3-14 có trong [Báo cáo kết quả đo NFR Sprint 3](../../docs/kiem-thu/ket-qua-nfr-sprint-3.md). Xem [Báo cáo đo lại S3-15](../../docs/kiem-thu/ket-qua-nfr-s3-15-do-lai.md) để đối chiếu kết quả trước và sau tối ưu trên `main@9830bfe` (`V1..V18`).

| Hạng mục | Giá trị thực tế khi chạy |
|---|---|
| Run-ID & Thời gian chạy | *(ghi lúc chạy chính thức)* |
| Commit Git (`git rev-parse HEAD`) | *(ghi commit RC)* |
| Dataset version & Seed | `s3-nfr-dataset-v1.0` (`scripts/nfr/seed-nfr-sprint-3.sql`) |
| OS / CPU / RAM máy chạy | *(ghi thông số máy)* |
| PostgreSQL / Flyway | `PostgreSQL 17 (Docker)` / *(ghi dải migration của commit đo, S3-14 dùng `V1..V16`, S3-15 dùng `V1..V18`)* |
| Backend / Frontend / Proxy | `Java --release 21 + Spring Boot 4.1.2` / `Vite prod build` / `Caddy 2.11.9`. Ghi thêm phiên bản JDK chạy JAR. |
| Công cụ đo | `k6 v2.4.0` / `Lighthouse 13.8.0` + `Google Chrome` |
| Trạng thái Provider ngoài | Auth: phiên thử DB cô lập (`NFR-03`) · Storage: Supabase Storage prefix `nfr-s3/` (`NFR-02`) · Payment: `[MÔ PHỎNG]` |
