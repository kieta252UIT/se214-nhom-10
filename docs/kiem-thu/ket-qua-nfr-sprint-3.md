# Báo cáo kết quả đo NFR Sprint 3 — S3-14

## 1. Thông tin đợt đo

- **Mã tài liệu / gói công việc** `S3-14` · Báo cáo kết quả NFR Sprint 3.
- **Ngày thực thi** 16/12/2026, từ `08:03Z` đến `09:22Z` UTC (giờ Việt Nam `15:03`–`16:22 +07:00`).
- **Người thực hiện** Trần Quốc Khánh, nhánh `sprint3/Khanh-s3-14-thuc-thi-nfr-01-02-03`.
- **Phiên bản đo** Đợt đo 1 trên bản **tiền Release Candidate**, `main` tại commit `3574ab2` (`3574ab22564209aa351f2f87eb56a0e962ca8f0b`), sau PR #63 (`V16`). Các tính năng Tìm kiếm, Chi tiết tin và Gợi ý đã ổn định trên `main`. Đợt đo cung cấp số liệu cho Khoa Phạm tối ưu truy vấn và index ở gói `S3-15` (dòng 44 backlog), trước khi chốt Release Candidate (`S3-13`) và đo lại ở Task 4 (`S3-15`, dòng 42).

| Bài đo | Run-ID | Bằng chứng |
|---|---|---|
| NFR-01 — tải tìm kiếm | `nfr01-s314-20261216` | [Summary k6](bang-chung-nfr-s3-14/nfr-01-summary.json) |
| NFR-01 — kiểm chứng BR-01/06 dưới tải | `nfr01-s314-20261216-under-load` | [JSON](bang-chung-nfr-s3-14/nfr-01-br-probe.json) · [Bảng probe](bang-chung-nfr-s3-14/nfr-01-br-probe.md) |
| NFR-02 — Lighthouse | `nfr02-s314-20261216` | [JSON](bang-chung-nfr-s3-14/nfr-02-summary.json) · [Bảng tổng hợp](bang-chung-nfr-s3-14/nfr-02-summary.md) |
| NFR-03 — tải gợi ý chính thức | `nfr03-s314-20261216-official` | [Summary k6](bang-chung-nfr-s3-14/nfr-03-summary.json) |
| NFR-03 — kiểm chứng động | `nfr03-s314-20261216-dynamic` | [JSON](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.json) · [Bảng probe](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.md) |

Các tệp raw k6 `nfr-01-raw.json`, `nfr-03-raw.json` của các Run-ID chính thức và 5 cặp HTML/JSON Lighthouse đầy đủ nằm trong thư mục tương ứng theo Run-ID dưới `scripts/nfr/results/`. Thư mục này được Git bỏ qua để tránh vượt giới hạn 100 MB của GitHub. Các summary JSON/MD và log probe đã loại bỏ dữ liệu bí mật được lưu trong [thư mục bằng chứng S3-14](bang-chung-nfr-s3-14/).

## 2. Tóm tắt kết luận

| NFR | Ngưỡng nghiệm thu | Kết quả thực đo | Trạng thái | Bằng chứng |
|---|---|---|---|---|
| NFR-01 — Tìm kiếm | P95 ≤ 400 ms với 200 VUs. Kịch bản yêu cầu checks đạt 100% trong `scenario:measure` và kiểm chứng BR-01/06 dưới tải. | P95 529,89 ms. Checks 99,9687%, 87 lỗi HTTP 503 trong pha đo. Probe BR-01/06 đạt 5/5. | **Không đạt** | [k6](bang-chung-nfr-s3-14/nfr-01-summary.json) · [Probe](bang-chung-nfr-s3-14/nfr-01-br-probe.md) |
| NFR-02 — Chi tiết tin ≥ 8 ảnh | FCP ≤ 1500 ms và LCP ≤ 2500 ms ở từng lượt trong ít nhất 5 lượt Lighthouse Mobile 4G cache lạnh tải thành công đủ 8/8 ảnh (HTTP 200). | Lượt 2–5 đều đạt FCP/LCP và tải đủ 8/8 ảnh. Lượt 1 đạt FCP/LCP nhưng chỉ tải được 7/8 ảnh do thumbnail `anh-06` trả HTTP 503. | **Chưa đủ 5 lượt hợp lệ (4/4 lượt đủ 8/8 ảnh đều Đạt)** | [Lighthouse](bang-chung-nfr-s3-14/nfr-02-summary.json) |
| NFR-03 — Gợi ý | P95 ≤ 600 ms ở tải 100 req/s, `dropped_iterations == 0` và checks đạt 100% trong `scenario:measure`. Cập nhật ≤ 5 phút, loại ngay tin gỡ/chủ bị khóa và fallback đúng thứ tự. | P95 14,88 s (14.882,78 ms), 39.502 lượt bị bỏ trong pha đo. Checks đạt 100,00%. JSON của lượt `nfr03-s314-20261216-dynamic` ghi 5/5 PASS và ca cập nhật đơn lẻ mất 36,43 giây trên bản probe gốc ở commit `01e0f4b`, trước khi siết kiểm chứng ở commit `ca0eaae` và lần sửa tiếp theo trong PR #66. | **Không đạt** | [k6](bang-chung-nfr-s3-14/nfr-03-summary.json) · [JSON probe](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.json) |
| NFR-05 — Khả năng sẵn sàng | ≥ 99,5% trong cửa sổ 30 ngày. | Chưa có dữ liệu giám sát từ bên ngoài đủ cửa sổ đo. | **Chưa đủ điều kiện (30 ngày)** | [Phạm vi bàn giao NFR-05](#7-giới-hạn-đo-nfr-05) |

## 3. Môi trường, cấu hình và dữ liệu đo

| Hạng mục | Cấu hình thực tế |
|---|---|
| Hệ điều hành | Windows 10/11 Home Single Language (`Build 26300.10251`, `26H2`). |
| CPU / RAM | 12th Gen Intel(R) Core(TM) i7-12700H, 20 luồng logic, RAM 15,63 GB. |
| PostgreSQL / Flyway | PostgreSQL `17.12` trong Docker Desktop `29.9.3`, container cô lập `se214-nfr-postgres` tại `127.0.0.1:55433`, DB `s3_nfr_load`. Flyway `12.4.0` (`V1..V16`) validate đạt 17 migration. |
| Backend | Spring Boot `4.1.2`, JAR `backend-0.0.1-SNAPSHOT.jar`. `pom.xml` đặt `<java.version>21</java.version>`, biên dịch `--release 21`. Chạy trên JDK `23.0.1` với `-Duser.timezone=UTC`, Apache Tomcat `11.0.27`, cổng `8080`. |
| Cấu hình Backend | `APP_REPOSITORY_TYPE=postgres`, `FLYWAY_ENABLED=false`, `COOKIE_SECURE=true`, `SESSION_COOKIE_NAME=__Host-se214_session`, `CSRF_COOKIE_NAME=__Host-se214_csrf`. `application.yaml` trên `main` dùng mặc định HikariCP 10 kết nối và Tomcat 200 worker thread. |
| Frontend | React 19, TypeScript 5.8, Vite `7.3.8`. Bản build production chạy bằng `npm run build` và `npm run preview -- --port 5173 --host 127.0.0.1`. |
| Reverse proxy / mạng | Caddy `v2.11.9` phục vụ HTTPS cùng nguồn tại `https://localhost` với `tls internal` và `keepalive_idle_conns_per_host 256` theo `proxy/Caddyfile`. Các dịch vụ chạy trên loopback. Backend đọc ảnh NFR-02 từ Supabase Storage cloud. |
| Công cụ đo | k6 `v2.4.0`, Lighthouse `13.8.0`, Google Chrome `159.0.8154.58`. |
| Dataset | `s3-nfr-dataset-v1.0`, từ `seed-nfr-sprint-3.sql`. Kiểm chứng đạt 10.000 tin và 1.000 tài khoản, có 486 tài khoản `co_lich_su` trong hàng đợi và 485 tài khoản `nguoi_moi`. [Phân bố dữ liệu và snapshot index](bang-chung-nfr-s3-14/dataset-va-index-s3-14.md). |
| Index tại thời điểm đo | `se214.phien_ban_tin` có B-tree `ix_phien_ban_bo_loc` trên `(loai_giao_dich, loai_bds, khu_vuc)` và chưa có GIN cho `vector_tim_kiem` hay index `pg_trgm` cho `khu_vuc_chuan`. `se214.diem_goi_y` có khóa chính `(tai_khoan_id, tin_id)` và B-tree `ix_diem_goi_y_diem` trên `(tai_khoan_id, diem DESC)`. [Snapshot index](bang-chung-nfr-s3-14/dataset-va-index-s3-14.md). |
| Kiểm thử bộ script | `scripts/nfr/test-nfr-scripts.ps1` đạt **15/15 PASS** (`LH-01..06`, `DK-01..07`, `CFG-01..02`). |

| Provider | Trạng thái trong đợt đo |
|---|---|
| Storage (NFR-02) | **Supabase Storage thật**, bucket `anh-tin`, tiền tố cô lập `nfr-s3/32000000-0000-4000-8010-000000000004/`. Dùng 8 ảnh JPEG tổng hợp `1200×800`, dung lượng 139.869–150.223 byte/ảnh. Đã xóa toàn bộ 8 ảnh bằng `cleanup-nfr-02-images.ps1` sau khi đo. |
| Auth (NFR-03) | Phiên thử cấp trực tiếp vào `se214.phien_xac_thuc` trên DB cô lập `s3_nfr_load` bằng `provision-nfr-sessions.ps1`, dùng SHA-256 Base64Url tương thích với `DefaultAuthBrowserSessionLifecycleAdapter`. Supabase Auth thật nằm ngoài phạm vi chạy. |
| Payment | `[MÔ PHỎNG]` theo cấu hình mặc định `app.payment.mode=mo_phong`, ngoài đường xử lý của NFR-01 đến NFR-03. |

## 4. NFR-01 — Tìm kiếm và BR-01/06

k6 chạy 200 VUs, khởi động tải 2 phút và đo 10 phút. Exit code **99**. Bảng dùng nguyên giá trị `http_req_duration` từ summary, gồm cả request lỗi. Các cột thời gian tính bằng ms.

| Phạm vi | count | min | avg | P50 | P95 | P99 | max |
|---|---:|---:|---:|---:|---:|---:|---:|
| Toàn bộ | 340978 | 3.7501 | 421.6409113611341 | 410.3467 | 522.270335 | 739.1842029999991 | 1873.3855 |
| `scenario:measure` | 278048 | 4.158 | 431.08095368821415 | 418.3658 | 529.8861899999998 | 767.0622349999985 | 1873.3855 |

- **Lỗi HTTP.** Có 87/340.978 request lỗi (0,0255%) trong toàn bộ lượt chạy. Cả 87 lỗi đều thuộc `scenario:measure` (87/278.048, 0,0313%) và đều là HTTP 503 (`code=1503`, `TAM_GIAN_DOAN`). Caddy `handle_errors` trả lỗi khi upstream Tomcat tạm quá tải ở khoảng 473 req/s. Log Spring Boot ghi nhận 0 exception HTTP 500.
- **Checks.** Pha đo có 833.883 checks đạt, 261 checks lỗi, tương ứng 99,9687%. Toàn bộ lượt có 1.022.673 checks đạt và 261 checks lỗi.
- **So với nợ Sprint 2.** Sau `V12`, P95 giảm từ 1,20 s xuống 529,88 ms theo số đối chiếu đợt chạy, vẫn vượt ngưỡng 400 ms thêm 129,88 ms. Kết luận theo P95 gốc của pha đo là **Không đạt**. [Summary k6](bang-chung-nfr-s3-14/nfr-01-summary.json).

Probe `probe-nfr-01-br01-br06.ps1` chạy ngay trong cửa sổ đo 200 VUs, từ `2026-12-16T08:44:28.5637369+00:00` đến `2026-12-16T08:44:37.1058882+00:00`. Tổng cộng **5/5 PASS**. [Bảng probe](bang-chung-nfr-s3-14/nfr-01-br-probe.md).

| Ca probe | HTTP trước | HTTP sau | Thời gian ca (ms) | Kết quả quan sát | Trạng thái |
|---|---:|---:|---:|---|---|
| `BR01-REMOVE-LISTING` | 200 | 200 | 2334 | Tin bị gỡ biến mất khỏi cả hai nhóm ngay ở truy vấn tiếp theo. | PASS |
| `BR01-PENDING-MODERATION` | 200 | 200 | 1949 | Tin chuyển sang chờ kiểm duyệt biến mất khỏi cả hai nhóm ngay ở truy vấn tiếp theo. | PASS |
| `BR01-LOCK-OWNER` | 200 | 200 | 2000 | Khi khóa chủ, tin biến mất khỏi cả hai nhóm ngay ở truy vấn tiếp theo. | PASS |
| `BR06-ACTIVE-BOOST-ONLY-SPONSORED` | 200 | — | 815 | Tin có gói đẩy còn hiệu lực chỉ xuất hiện trong nhóm tài trợ. | PASS |
| `BR06-EXPIRED-BOOST-RETURNS-ORGANIC` | 200 | — | 809 | Tin có gói đẩy hết hiệu lực chỉ xuất hiện trong nhóm tự nhiên. | PASS |

## 5. NFR-02 — Chi tiết tin có ít nhất 8 ảnh

Đo trang `https://localhost/tin-dang/32000000-0000-4000-8010-000000000004` trên Lighthouse Mobile 4G. Profile dùng viewport `390×844` (`dsf=3`), throttling `devtools`, RTT 150 ms, tải xuống 4096 kbps, tải lên 1024 kbps (4/1 Mbps), CPU slowdown 4×. Mỗi lượt dùng một thư mục dữ liệu Chrome riêng để đo cache lạnh.

Bảng giữ nguyên giá trị `FcpRawMs`, `LcpRawMs`, `TbtMs`, `Cls` và `PerfScore` từ summary JSON. Cả 5 lượt gọi đúng `GET /api/listings/32000000-0000-4000-8010-000000000004` và nhận HTTP 200, đồng thời gửi đủ 8 yêu cầu `/api/images/.../content`. [Summary Lighthouse](bang-chung-nfr-s3-14/nfr-02-summary.json).

| Lượt | FCP gốc (ms) | LCP gốc (ms) | TBT (ms) | CLS | Score | Ảnh HTTP 200 | Kết quả nghiệm thu | Báo cáo gốc |
|---:|---:|---:|---:|---:|---:|---:|---|---|
| 1 | 1028.544 | 1763.4 | 252.4 | 0.6813 | 72 | 7/8 | Không hợp lệ (7/8 ảnh HTTP 200; thumbnail anh-06 trả 503) | `run-01.report.json` |
| 2 | 1074.82 | 1794.331 | 215.2 | 0.6813 | 73 | 8/8 | Đạt | `run-02.report.json` |
| 3 | 1089.576 | 1824.854 | 236.3 | 0.6813 | 72 | 8/8 | Đạt | `run-03.report.json` |
| 4 | 1051.469 | 1788.856 | 197 | 0.6813 | 74 | 8/8 | Đạt | `run-04.report.json` |
| 5 | 1080.817 | 1825.165 | 255.8 | 0.6813 | 72 | 8/8 | Đạt | `run-05.report.json` |

- **Lượt 2–5.** Cả 4/4 lượt hợp lệ tải đủ 8/8 ảnh với HTTP 200 và đạt FCP ≤ 1500 ms (1051,469–1089,576 ms), LCP ≤ 2500 ms (1788,856–1825,165 ms).
- **Lượt 1.** FCP 1028,544 ms và LCP 1763,4 ms đều đạt ngưỡng. Ảnh chính `anh-01.jpg` trả HTTP 200 (kích thước truyền 150.380 B), nhưng thumbnail `anh-06` (`32000000-0000-4000-8050-000000000006`) trả HTTP 503 thoáng qua ở đường proxy ảnh Supabase Storage. Chỉ 7/8 ảnh tải thành công nên lượt 1 **không hợp lệ** để nghiệm thu.
- **Kết luận.** NFR-02 cần đo lại trong Task 4 (`S3-15`) để có ít nhất 5 lượt hợp lệ, mỗi lượt tải đủ 8/8 ảnh với HTTP 200 và đạt cả hai ngưỡng. Tệp `nfr-02-summary.json` giữ giá trị `allRunsPassed: true` từ bộ kiểm tra tự động, vốn chỉ xét FCP, LCP và `runtimeError`. Báo cáo nghiệm thu xét thêm điều kiện tải đủ 8/8 ảnh. [Summary Lighthouse](bang-chung-nfr-s3-14/nfr-02-summary.json).
- **CLS.** Cả 5 lượt ghi nhận `0,6813`. Nhóm có thể dùng số CLS để kiểm tra khung giữ chỗ ảnh và độ ổn định bố cục.

## 6. NFR-03 — Gợi ý

### Cấu hình phiên HTTPS và lượt đo chính thức

Lần chạy thử đầu dùng tên phiên HTTP `SESSION_COOKIE_NAME=se214_session` từ cấu hình cục bộ `backend/.env`, khiến 4/6 ngữ cảnh đăng nhập bị nhận thành khách. Backend đã được khởi động lại với `COOKIE_SECURE=true`, `SESSION_COOKIE_NAME=__Host-se214_session` và `CSRF_COOKIE_NAME=__Host-se214_csrf` để khớp với Caddy HTTPS. Sau đó chạy lại đầy đủ 2 phút khởi động tải và 10 phút đo ở mức 100 req/s trong `nfr03-s314-20261216-official`. Exit code k6 **99**.

### Kết quả tải

Bảng dùng nguyên giá trị `http_req_duration` từ summary. Các cột thời gian tính bằng ms. [Summary k6](bang-chung-nfr-s3-14/nfr-03-summary.json).

| Phạm vi | count | min | avg | P50 | P95 | P99 | max |
|---|---:|---:|---:|---:|---:|---:|---:|
| Toàn bộ | 25026 | 362.0566 | 8548.222524994018 | 8799.260549999999 | 14492.400975 | 17876.355649999998 | 31126.1325 |
| `scenario:measure` | 20499 | 2634.0392 | 8791.04804441191 | 8902.4386 | 14882.777619999999 | 18258.832748 | 31126.1325 |

| Phạm vi | `dropped_iterations` | Checks đạt | Lỗi HTTP |
|---|---:|---:|---:|
| Toàn bộ | 46.677 | 100.104/100.104 (100,00%) | 0% |
| `scenario:measure` | 39.502 | 81.996/81.996 (100,00%) | 0% |

- **Bão hòa tải.** Kịch bản chạm trần 300 VUs sau 7 giây khởi động tải. Thông lượng thực tế bão hòa ở khoảng 34,42 req/s (`http_reqs.rate` của toàn đợt là `34.415402971946044`). Pha đo hoàn tất 20.499 mẫu.
- **Không đạt hiệu năng.** P50 của pha đo là 8,90 s (8902,44 ms), P95 là 14,88 s (14882,78 ms), P99 là 18,26 s và max là 31,13 s. P95 vượt ngưỡng 600 ms khoảng 24,8 lần. Pha đo cũng vượt ngưỡng `dropped_iterations == 0`, dù checks của các request đã thực hiện đạt 100,00%.

### Kiểm chứng động

Lượt `nfr03-s314-20261216-dynamic` đạt **5/5 PASS** theo bản gốc của `scripts/nfr/probe-nfr-03-dynamic.ps1` ở commit `01e0f4b`. JSON gốc ghi commit ứng dụng được đo là `3574ab2`. Lượt này chạy trước các thay đổi trong commit `ca0eaae` và lần sửa tiếp theo trong PR #66, gồm `targetScored`, `matchingGroupScoreCount`, điều kiện `afterMatchingRecsCount > beforeMatchingRecsCount`, `interactionImpactVerified`, `-LeaseWaitSeconds` và khôi phục lease khi mất phản hồi sau `COMMIT`. Thời gian cả ca trong bảng lấy từ `elapsedMs`. [JSON probe](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.json) · [Bảng probe](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.md).

JSON gốc ghi `topIdsChanged = true` và `scoreCount = 7784`. Đối chiếu các ID trong JSON với dữ liệu seed cho thấy cả 20 gợi ý tự nhiên sau lượt xem thuộc nhóm `(nha_rieng, Tân Bình)` của tin `32000000-0000-4000-8010-000000000006` vừa xem. JSON gốc của ca giả lập lỗi ghi `leaseExisted = true` và chưa có trường `leaseExpiredBeforeInject` (phép chờ và kiểm tra lease hết hạn trước khi ghi được bổ sung sau đợt đo). Bản probe đã sửa đã qua kiểm tra AST và kiểm thử hồi quy mô phỏng trên Windows PowerShell 5.1. Task 4 (`S3-15`) sẽ chạy bản này trên PostgreSQL 17. [JSON probe](bang-chung-nfr-s3-14/nfr-03-dynamic-probe.json) · [Dữ liệu seed](../../scripts/nfr/seed-nfr-sprint-3.sql).

| Ca probe | HTTP theo thứ tự | Thời gian ca (ms) | Kết quả quan sát | Trạng thái |
|---|---|---:|---|---|
| `NFR03-FALLBACK-MISSING-SCORES` | 200, 200 | 693 | Tài khoản `nguoi_moi` chưa có điểm nhận gợi ý theo thứ tự fallback “Gần trước, mới sau”. | PASS |
| `NFR03-INTERACTION-UPDATE-5M` | 200, 200, 200, 200, 200 | 37014 | Sau khi hàng đợi khởi tạo đã trống, tài khoản mới `32000000-0000-4000-8000-000000000005` gọi `POST /api/listings/{id}/views` cho tin `32000000-0000-4000-8010-000000000006`. Sau 36,43 giây (≤ 300 giây / 5 phút), có 7.784 dòng điểm mới và top 20 gợi ý đổi thứ tự (`topIdsChanged = true`). | PASS |
| `NFR03-REMOVE-LISTING-IMMEDIATE` | 200, 200, 200 | 765 | Sau khi tin chuyển sang `bi_go_vi_pham`, `GET /api/recommendations` kế tiếp loại ngay tin trong 115 ms dù dòng điểm vẫn còn. | PASS |
| `NFR03-LOCK-OWNER-IMMEDIATE` | 200, 200, 200 | 712 | Sau khi chủ chuyển sang `bi_khoa`, `GET /api/recommendations` kế tiếp loại ngay tin trong 106 ms dù dòng điểm vẫn còn. | PASS |
| `NFR03-FALLBACK-JOB-FAILURE` | 200, 200, 200 | 854 | Giả lập `se214.job_lease.last_failed_at > last_processed_at`, API trả HTTP 200 và danh sách ID tự nhiên khớp 100% thứ tự fallback của ca thiếu điểm. | PASS |

Hai ca gỡ tin và khóa chủ có hiệu lực ở truy vấn kế tiếp, trước nhịp job 1 phút. Cả hai ca fallback trả HTTP 200, có `khoangCachKm` không giảm và giữ BR-06 (hai nhóm kết quả không trùng tin).

### Nút cổ chai khi khởi tạo điểm gợi ý

Khi Backend khởi động trên dataset chuẩn 10.000 tin / 1.000 tài khoản, `JOB_TINH_DIEM_GOI_Y` xử lý 486 tài khoản `co_lich_su` trong `se214.goi_y_tai_khoan_can_tinh`. `JobTinhDiemGoiYNenService` tải toàn bộ 7.784 tin công khai hợp lệ. Chú thích dòng 403 đề cập “tập 200 tin ứng viên”, trong khi đường xử lý thực tế chưa giới hạn tập ứng viên.

`PostgreSqlDiemGoiYRepository.saveAll(...)` thực thi từng dòng `INSERT ... ON CONFLICT` trong một transaction duy nhất (486 × 7.784 = 3.783.024 lệnh). Đợt khởi tạo kéo dài **31 phút 04 giây** (`08:08:20Z` → `08:39:24Z`), vượt xa `lease_until` 2 phút do `dungHeartbeat` dừng heartbeat trước transaction ghi. Bảng `se214.diem_goi_y` chiếm **738 MB**, gồm 305 MB dữ liệu bảng và 433 MB index. [Snapshot dữ liệu và index](bang-chung-nfr-s3-14/dataset-va-index-s3-14.md).

Mốc 36,43 giây đạt yêu cầu 5 phút cho một người dùng khi hàng đợi đã trống. Với backlog hàng trăm tài khoản, lần khởi tạo thực tế đã vượt xa 5 phút. Việc ghi từng dòng và xử lý toàn bộ ứng viên khiến ca đơn lẻ chưa đủ để xác nhận thời hạn cập nhật khi có backlog tương tự.

## 7. Giới hạn đo NFR-05

Theo `kiem-thu-NFR.md`, công thức nghiệm thu là **`Tỷ lệ = (T − M − D) / (T − M) ≥ 99,5%`** trên cửa sổ 30 ngày. `T` là tổng thời gian đo, `M` là thời gian bảo trì hợp lệ đã thông báo trước và `D` là thời gian sự cố ngoài `M`. Khi báo cáo cần kèm tỷ lệ tổng trên toàn bộ `T`, tính cả thời gian bảo trì.

Profile giám sát lấy mẫu mỗi 60 giây, timeout 10 giây và gồm một kiểm tra sẵn sàng kèm một truy vấn tìm kiếm công khai. **Chưa đủ điều kiện (30 ngày)** vì thời lượng dự án dưới 30 ngày và chưa triển khai giám sát từ bên ngoài đủ cửa sổ. Phạm vi bàn giao gồm công thức, profile và trạng thái chưa đủ dữ liệu. Tỷ lệ thực đo cần được xác lập từ chuỗi mẫu của provider giám sát khi đủ cửa sổ.

## 8. Bàn giao S3-15 và đo lại Task 4

> **Cập nhật ngày 19/12/2026.** Xem [Báo cáo đo lại S3-15 và so sánh trước/sau tối ưu](ket-qua-nfr-s3-15-do-lai.md) trên `main@9830bfe`. Nội dung bàn giao dưới đây được giữ nguyên theo đợt đo S3-14.

| Ưu tiên | Hạng mục bàn giao cho Khoa Phạm | Vị trí và căn cứ |
|---|---|---|
| **P0** | Giới hạn tập ứng viên cho job, ghi batch theo lô và kiểm tra vòng đời lease đến khi ghi xong. Đo lại cả thời gian xả backlog và thời gian cập nhật sau tương tác. | `JobTinhDiemGoiYNenService.java` (`JOB_TINH_DIEM_GOI_Y`, `dungHeartbeat`), `PostgreSqlDiemGoiYRepository.java` (`saveAll`), `se214.goi_y_tai_khoan_can_tinh`, `se214.diem_goi_y`, `se214.job_lease`. Khởi tạo 31 phút 04 giây, 3.783.024 lệnh ghi, 738 MB. |
| **P1** | Tối ưu truy vấn đọc gợi ý và tìm kiếm. Kiểm tra khối lượng điểm đọc trước khi xếp hạng, rà kế hoạch truy vấn và đánh giá GIN cho `vector_tim_kiem` cùng index `pg_trgm` cho `khu_vuc_chuan`. Đối chiếu lỗi upstream khi đo lại tìm kiếm. | **NFR-03 (P95 14,88 s / 14.882,78 ms).** Trên bộ đầu vào đo, `layDanhSachUngVienBR01KemCoTaiTro` trong `PostgreSqlKiemTraTinChoGoiYAdapter.java` SELECT toàn bộ khoảng 7.784 tin `da_duyet` đủ điều kiện cho mỗi request, gồm subquery lấy ảnh đại diện từ `se214.anh_tin` và bước gọi `PriceConverter.quyDoi` khi ánh xạ các dòng đủ điều kiện quy đổi. Rà thêm `GoiYApplicationService.java`, `PostgreSqlDiemGoiYRepository.java` (`findByTaiKhoanId`) và `se214.diem_goi_y`. **NFR-01 (P95 529,89 ms, 87 lỗi 503).** Rà `PostgreSqlTimKiemRepository.java`, `se214.phien_ban_tin` và `proxy/Caddyfile`. **Nút cổ chai chung của NFR-03 và NFR-01.** `application.yaml` giữ pool HikariCP mặc định 10 kết nối, giới hạn số truy vấn có thể dùng kết nối đồng thời dưới tải. |
| **P2** | Kiểm tra lỗi thoáng qua ở đường tải thumbnail và thử khung giữ chỗ ảnh trên trang chi tiết. | `AnhTinController.java`, `SupabaseStorageRestClientAdapter.java`, `PropertyDetailPage.tsx`, `property-detail-page.css`. Lượt đầu có 1 thumbnail HTTP 503, cả 5 lượt có CLS 0,6813. |

Sau khi Khoa Phạm merge commit tối ưu (`S3-15`, dòng 44 backlog) và chốt Release Candidate (`S3-13`), thực hiện **Task 4** (`S3-15`, dòng 42). Ghi commit RC và snapshot index mới, dùng lại dataset `s3-nfr-dataset-v1.0` với 10.000 tin / 1.000 tài khoản, cùng bộ đầu vào, cấu hình pool/thread, HTTPS và phiên thử. Đo lại NFR-01 (200 VUs, probe BR-01/06 dưới tải) và NFR-03 (100 req/s, chạy bản probe động đã sửa trên PostgreSQL 17 sau bài đo tải). Mỗi bài đo tải có 2 phút khởi động và 10 phút đo. Đo lại NFR-02 với Lighthouse Mobile 4G cache lạnh và cùng bộ ảnh tổng hợp, giữ toàn bộ lượt đo và xác nhận ít nhất 5 lượt hợp lệ tải đủ 8/8 ảnh với HTTP 200 và đạt cả ngưỡng FCP lẫn LCP. Lưu raw và summary theo Run-ID mới để đối chiếu với đợt tiền RC. [Quy trình chạy](../../scripts/nfr/README.md).
