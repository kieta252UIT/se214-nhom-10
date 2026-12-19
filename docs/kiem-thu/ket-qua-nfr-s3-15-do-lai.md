# Báo cáo kết quả đo lại NFR Sprint 3 — S3-15

## 1. Thông tin đợt đo lại (`S3-15`)

- **Mã tài liệu / gói công việc** `S3-15` · Task 4, đo lại NFR-01, NFR-02 và NFR-03 sau tối ưu. Đối chiếu với [đợt đo S3-14](ket-qua-nfr-sprint-3.md) trên `3574ab2`.
- **Ngày thực thi** 19/12/2026, từ `08:27Z` đến `09:03Z` UTC (giờ Việt Nam `15:27`–`16:03 +07:00`), tính đến khi hoàn tất probe động lần hai.
- **Người thực hiện** Trần Quốc Khánh, nhánh `sprint3/Khanh-s3-15-do-lai-nfr-sau-toi-uu`.
- **Phiên bản đo** `main` tại commit `9830bfe` (`9830bfe58812c0bb13de6e3a51c4169c0cbb61ca`), sau PR #76 (`df3f7c3`), #80 (`34fab47`), #84 (`19841da`) và #85 (`9830bfe`). Flyway đã áp dụng 19 migration có phiên bản (`V1..V18`, gồm `16.1`).
- **Trạng thái Release Candidate** Tại thời điểm đo, `main@9830bfe` đã có đủ chức năng Sprint 3 và cả hai PR tối ưu, sửa lỗi của `S3-15` (#76, #85). Các PR còn mở (#81–#83) chỉ liên quan đến kiểm thử và tài liệu. Không còn PR mở thay đổi mã chạy thực tế. Nhóm chưa gắn thẻ Git RC chính thức (`S3-13`, dòng 33 backlog).

[Manifest chạy k6 & checksum](bang-chung-nfr-s3-15/s3-15-run-manifest.json) ghi lại cấu hình tải và mã SHA-256 của các tệp bằng chứng. Với NFR-02, có thể đối chiếu từng lượt Lighthouse với trạng thái HTTP của từng ảnh theo Run-ID và tên báo cáo.

| Bài đo | Run-ID | Bằng chứng |
|---|---|---|
| NFR-01 — tải tìm kiếm | `nfr01-s315-20261219` | [Summary k6](bang-chung-nfr-s3-15/nfr-01-summary.json) · [Manifest chạy k6 & checksum](bang-chung-nfr-s3-15/s3-15-run-manifest.json) |
| NFR-01 — BR-01/06 dưới tải | `nfr01-s315-20261219-under-load` | [JSON](bang-chung-nfr-s3-15/nfr-01-br-probe.json) · [Bảng probe](bang-chung-nfr-s3-15/nfr-01-br-probe.md) |
| NFR-02 — Lighthouse lô 1 | `nfr02-s315-20261219` | [JSON](bang-chung-nfr-s3-15/nfr-02-summary-batch1.json) · [Bảng tổng hợp](bang-chung-nfr-s3-15/nfr-02-summary-batch1.md) · [Kiểm chứng 8/8 ảnh](bang-chung-nfr-s3-15/nfr-02-image-checks.json) |
| NFR-02 — Lighthouse lô 2 | `nfr02-s315-20261219-batch2` | [JSON](bang-chung-nfr-s3-15/nfr-02-summary-batch2.json) · [Bảng tổng hợp](bang-chung-nfr-s3-15/nfr-02-summary-batch2.md) · [Kiểm chứng 8/8 ảnh](bang-chung-nfr-s3-15/nfr-02-image-checks.json) |
| NFR-03 — tải gợi ý chính thức | `nfr03-s315-20261219-official` | [Summary k6](bang-chung-nfr-s3-15/nfr-03-summary.json) · [Manifest chạy k6 & checksum](bang-chung-nfr-s3-15/s3-15-run-manifest.json) |
| NFR-03 — kiểm chứng động lần đầu | `nfr03-s315-20261219-dynamic` | 4/5 PASS, xem mục 6. Log lưu cục bộ theo Run-ID. |
| NFR-03 — kiểm chứng động sau khi cấu hình lại origin | `nfr03-s315-20261219-dynamic-v2` | [JSON](bang-chung-nfr-s3-15/nfr-03-dynamic-probe.json) · [Bảng probe](bang-chung-nfr-s3-15/nfr-03-dynamic-probe.md) |

[Phân bố dữ liệu và snapshot index](bang-chung-nfr-s3-15/dataset-va-index-s3-15.md) ghi nhận trạng thái CSDL trước và sau khi đo. Các tệp `nfr-01-raw.json`, `nfr-03-raw.json` và 10 cặp báo cáo Lighthouse `run-0*.report.json`, `run-0*.report.html` đầy đủ nằm trong thư mục theo Run-ID dưới `scripts/nfr/results/`, được Git bỏ qua.

## 2. Tóm tắt kết luận và so sánh trước/sau tối ưu

| NFR | Trước — S3-14 (`3574ab2`) | Sau — S3-15 (`9830bfe`) | Kết luận S3-15 |
|---|---|---|---|
| NFR-01 — Tìm kiếm | P95 **529,89 ms**, 278.048 mẫu pha đo, khoảng 473 req/s toàn lượt. Checks 99,9687%, 87 lỗi HTTP 503. | P95 **393,65 ms**, 364.314 mẫu pha đo, khoảng 610 req/s toàn lượt. BR-01/06 dưới tải **5/5 PASS**. `checks{scenario:measure}` đạt **99,9358%**. Có 234 lỗi HTTP 503 (0,0642%), 0 HTTP 500 ở Backend. k6 exit code 99. | **Không đạt trọn vẹn ngưỡng checks 100%**. Đạt P95 ≤ 400 ms và BR-01/06. |
| NFR-02 — Chi tiết tin ≥ 8 ảnh | 4/5 lượt hợp lệ, cả 4 lượt đều đạt FCP/LCP. Lượt đầu chỉ tải được 7/8 ảnh. | Giữ đủ 10 lượt. Lô 1 có 1 lượt không hợp lệ và không đạt (6/8 ảnh, LCP 5625,325 ms), 4 lượt sau đạt. Lô 2 đạt **5/5 lượt liên tiếp** với 8/8 ảnh HTTP 200, FCP 1014,809–1238,672 ms và LCP 1725,618–1995,187 ms. | **Đạt ngưỡng FCP/LCP**. Cả **9/9 lượt hợp lệ** đều đạt. Còn rủi ro P2 về HTTP 503 ở proxy ảnh Supabase Storage và CLS 0,6813. |
| NFR-03 — Gợi ý | P95 **14.882,78 ms** (14,88 s), bỏ 39.502 lượt trong pha đo. Khởi tạo điểm mất 31 phút 04 giây. | P95 **40,80 ms** (nhanh hơn khoảng 365 lần), đủ 60.000/60.000 mẫu pha đo, 0 lượt bị bỏ, 0 lỗi HTTP. Toàn lượt đạt 99,99 req/s, k6 exit code 0. Khởi tạo 3.783.024 dòng điểm cho 486 tài khoản mất khoảng 64,3 giây, `last_failed_at = null`. Probe đã siết đạt **5/5 PASS**, cập nhật sau 57,33 giây. | **Đạt 100%** các tiêu chí đo. P95 ≤ 600 ms, checks 100,00%, cập nhật trong 5 phút, loại tin và fallback đúng yêu cầu. |
| NFR-04 — Dừng/khôi phục CSDL | Phạm vi kiểm thử riêng. | Kiệt Cao đã kiểm lại trên `main@9830bfe` sau bản sửa của Khoa Phạm ở PR #85. | Theo dõi tại **PR #83**, không đo trùng trong PR này. |
| NFR-05 — Khả năng sẵn sàng | Chưa đủ dữ liệu giám sát bên ngoài. | Chưa có chuỗi mẫu đủ cửa sổ 30 ngày. | **Chưa đủ điều kiện (30 ngày)**. |

## 3. Môi trường, cấu hình và đối chiếu điều kiện đo (`3574ab2` và `9830bfe`)

| Hạng mục | Điều kiện đo và thay đổi giữa hai đợt |
|---|---|
| Máy chạy | Cùng CPU Intel Core i7-12700H, 20 luồng logic, RAM 15,63 GB. Đợt đo lại dùng Windows 11 Home Single Language, build `26300`. |
| PostgreSQL / Flyway | PostgreSQL `17.12` trong Docker `29.9.3`, container cô lập `se214-nfr-postgres`, DB `s3_nfr_load`. Flyway `12.4.0` từ `V1..V16` (17 migration) lên `V1..V18` (19 migration có phiên bản, gồm `16.1`). |
| Backend | Spring Boot `4.1.2` chạy trên JDK `23.0.1` với `-Duser.timezone=UTC`. Giữ mặc định HikariCP 10 kết nối và Tomcat 200 luồng xử lý. |
| HTTPS và phiên thử | Caddy `2.11.9` tại `https://localhost`. Dùng phiên thử trên DB cô lập, `COOKIE_SECURE=true`, `SESSION_COOKIE_NAME=__Host-se214_session` và `CSRF_COOKIE_NAME=__Host-se214_csrf`. Probe động lần hai ghi đè thêm `FRONTEND_ORIGIN=https://localhost`. |
| Công cụ đo | Cùng k6 `2.4.0` và Lighthouse `13.8.0`. Chrome thay đổi từ `159.0.8154.58` ở S3-14 sang `159.0.8154.108` ở S3-15. |
| Dữ liệu và tải | Cùng `s3-nfr-dataset-v1.0`, 10.000 tin / 1.000 tài khoản, cùng bộ đầu vào. Mỗi bài k6 khởi động tải 2 phút và đo 10 phút. NFR-02 dùng bản build production và 8 ảnh JPEG tổng hợp trên Supabase Storage thật. |
| Truy vấn và index | PR #76 tối ưu truy vấn tìm kiếm, đọc gợi ý và ghi điểm theo lô. [Snapshot S3-15](bang-chung-nfr-s3-15/dataset-va-index-s3-15.md) cho thấy cả 29 index trên 10 bảng liên quan giữ nguyên so với S3-14. PR #85 bổ sung xử lý lỗi CSDL tạm thời bằng HTTP 503. |

[Manifest chạy S3-15](bang-chung-nfr-s3-15/s3-15-run-manifest.json) lưu SHA-256 của [kịch bản k6](../../scripts/nfr/kich-ban-nfr-sprint-3.js), [tệp đầu vào mẫu](../../scripts/nfr/inputs-nfr-sprint-3.example.json) và các summary. Tệp đầu vào thực tế có cùng SHA-256 với bản mẫu. Với các biến môi trường của đợt đo, `k6 inspect` xác nhận NFR-01 dùng 200 VUs và NFR-03 dùng 100 req/s. Cả hai đều khởi động tải 2 phút rồi đo 10 phút (`2m + 10m`). Các mốc đầu và cuối mỗi pha trong `rawObservation` là thời điểm sớm nhất và muộn nhất của mẫu `http_reqs` trong log k6.

**Kiểm tra checksum.** Theo quy ước `sha256-utf8-lf`, bộ kiểm thử chuyển CRLF thành LF như cách Git lưu các tệp này trong kho mã, rồi tính SHA-256 trên các byte UTF-8 không BOM. Vì vậy, các ca `EV-01..05` trong [bộ kiểm thử NFR](../../scripts/nfr/test-nfr-scripts.ps1) cho cùng kết quả trên Windows và Linux, bất kể cấu hình `core.autocrlf`. Ca `EV-03` đổi kiểu xuống dòng trên bản sao hai tệp summary rồi kiểm tra lại cả manifest và bằng chứng ảnh.

**Giới hạn đối chiếu.** Đợt S3-14 (`3574ab2`) không lưu tệp JSON manifest k6 riêng trong kho mã. Để đối chiếu tải và thời lượng của đợt đó, nhóm dựa vào [báo cáo S3-14](ket-qua-nfr-sprint-3.md), giá trị mặc định trong `kich-ban-nfr-sprint-3.js` cùng `vus_max` và số request trong [summary NFR-01](bang-chung-nfr-s3-14/nfr-01-summary.json) và [summary NFR-03](bang-chung-nfr-s3-14/nfr-03-summary.json). Đợt S3-15 có đầy đủ manifest và checksum trong kho mã.

**Dọn dẹp sau khi đo.** Đã xóa 8/8 ảnh trên Supabase Storage (`cleanupSupabaseOk = true`), xóa container `se214-nfr-postgres` (`cleanupDockerOk = true`) và dừng toàn bộ tiến trình k6, Frontend, Backend, Caddy. Mục `environment.cleanup` trong [manifest S3-15](bang-chung-nfr-s3-15/s3-15-run-manifest.json) ghi lại kết quả này từ `s3-15-run-meta.json`, gồm cả `cleanupProcesses` và `deletedImages`.

## 4. NFR-01 — Tìm kiếm và BR-01/06 dưới tải

k6 chạy 200 VUs, exit code **99**. Bảng giữ nguyên giá trị `http_req_duration` từ [summary S3-15](bang-chung-nfr-s3-15/nfr-01-summary.json), gồm cả request lỗi. Các cột thời gian tính bằng ms.

| Phạm vi | count | min | avg | P50 | P95 | P99 | max |
|---|---:|---:|---:|---:|---:|---:|---:|
| Toàn bộ | 439741 | 1.1133 | 326.8122539065009 | 318.8954 | 389.9527 | 600.7343999999994 | 1264.3477 |
| `scenario:measure` | 364314 | 1.1133 | 328.8798910313644 | 320.54475 | 393.65216 | 606.7907629999999 | 1264.3477 |

- **Độ trễ và thông lượng.** So với [summary S3-14](bang-chung-nfr-s3-14/nfr-01-summary.json), P95 pha đo giảm từ **529,89 ms → 393,65 ms**, giảm 25,71% theo số gốc. Số mẫu pha đo tăng từ 278.048 lên 364.314 (+86.266). Thông lượng toàn lượt (`http_reqs.rate`) tăng từ `473.28914301617124` lên `610.4810090544934` req/s, tương ứng khoảng **473 → 610 req/s**.
- **Lỗi HTTP.** Đối chiếu `nfr-01-raw.json` cho thấy cả 75.427 request khởi động đều trả HTTP 200. Trong `scenario:measure`, có 364.080 request HTTP 200 và **234/364.314 request HTTP 503** (`error_code=1503`, 0,0642%). Tỷ lệ lỗi pha đo tăng từ 0,0313% ở S3-14 lên 0,0642%. Tính cả khởi động, tỷ lệ lỗi là 234/439.741 (0,0532%).
- **Checks.** Pha đo có 1.092.240 checks đạt và 702 checks lỗi, tương ứng **99,9358%**. Mỗi nhóm kiểm tra (HTTP 200, đủ hai nhóm kết quả, BR-06 không trùng tin) ghi nhận 234 lần lỗi. Vì vậy, dù P95 đạt ngưỡng 400 ms, k6 vẫn báo không đạt `checks{scenario:measure}` ở ngưỡng 100%.
- **Đối chiếu Backend.** Log Spring Boot ghi nhận 0 dòng HTTP 500, 0 `ERROR` và 0 `Exception`. Cần đối chiếu thời gian chờ kết nối HikariCP với log upstream của Caddy khi tải cao. Sau PR #85, Backend cũng trả 503 khi gặp lỗi CSDL tạm thời. Chỉ dựa vào mã HTTP chưa thể xác định nơi phát sinh từng lỗi.

### Kiểm chứng BR-01/06 trong pha đo

`probe-nfr-01-br01-br06.ps1` chạy từ `08:34:35Z` đến `08:34:42Z`, trong cửa sổ đo 200 VUs. Cả **5/5 PASS**. Ba ca BR-01 đã khôi phục dữ liệu sau khi kiểm tra. [JSON probe](bang-chung-nfr-s3-15/nfr-01-br-probe.json).

| Ca probe | HTTP trước | HTTP sau | Thời gian ca (ms) | Kết quả quan sát | Trạng thái |
|---|---:|---:|---:|---|---|
| `BR01-REMOVE-LISTING` | 200 | 200 | 1781 | Tin bị gỡ biến mất khỏi cả hai nhóm ngay ở truy vấn kế tiếp. | PASS |
| `BR01-PENDING-MODERATION` | 200 | 200 | 1577 | Tin chuyển sang chờ kiểm duyệt biến mất khỏi cả hai nhóm ngay ở truy vấn kế tiếp. | PASS |
| `BR01-LOCK-OWNER` | 200 | 200 | 1537 | Sau khi khóa chủ, truy vấn kế tiếp loại tin khỏi cả hai nhóm. | PASS |
| `BR06-ACTIVE-BOOST-ONLY-SPONSORED` | 200 | — | 656 | Tin có gói đẩy còn hiệu lực chỉ xuất hiện trong nhóm tài trợ. | PASS |
| `BR06-EXPIRED-BOOST-RETURNS-ORGANIC` | 200 | — | 599 | Tin có gói đẩy hết hiệu lực chỉ xuất hiện trong nhóm tự nhiên. | PASS |

## 5. NFR-02 — Chi tiết tin có ít nhất 8 ảnh

Đo trang `https://localhost/tin-dang/32000000-0000-4000-8010-000000000004` với cùng profile [Lighthouse S3-14](bang-chung-nfr-s3-14/nfr-02-summary.json). Lighthouse Mobile 4G dùng viewport `390×844` (`dsf=3`), throttling `devtools`, RTT 150 ms, tải xuống 4096 kbps, tải lên 1024 kbps và CPU slowdown 4×. Mỗi lượt dùng thư mục dữ liệu Chrome riêng để đo cache lạnh.

Hai bảng giữ đủ **10 lượt**, dùng nguyên `FcpRawMs`, `LcpRawMs`, `TbtMs`, `Cls` và `PerfScore` từ summary JSON. Cột ảnh HTTP 200 lấy từ [Kiểm chứng trạng thái HTTP từng ảnh (10 lượt)](bang-chung-nfr-s3-15/nfr-02-image-checks.json), trích từ các yêu cầu mạng trong báo cáo Lighthouse gốc. Cả 10 lượt đều nhận HTTP 200 từ API chi tiết tin và gửi đủ 8 yêu cầu ảnh.

**Điều kiện nghiệm thu từng lượt.** Một lượt chỉ đạt khi FCP ≤ 1500 ms, LCP ≤ 2500 ms, không có `runtimeError`, `GET /api/listings/{id}` trả HTTP 200 và cả **8/8 ảnh** khác nhau đều trả HTTP 200. Các ca `EV-01..02` trong [test-nfr-scripts.ps1](../../scripts/nfr/test-nfr-scripts.ps1) đối chiếu Run-ID, số lượt, tên báo cáo và `fetchTime`, tính lại kết quả **4/5 ở lô 1** và **5/5 ở lô 2**, rồi kiểm tra rằng chỉ một ảnh trả HTTP 503 cũng khiến lượt đó không đạt dù FCP và LCP đều đạt.

### Lô 1 — `nfr02-s315-20261219`

| Lượt | FCP gốc (ms) | LCP gốc (ms) | TBT (ms) | CLS | Score | Ảnh HTTP 200 | Kết quả nghiệm thu | Báo cáo gốc |
|---:|---:|---:|---:|---:|---:|---:|---|---|
| 1 | 1103.359 | 5625.325 | 1170.1 | 0.6813 | 30 | 6/8 | Không hợp lệ / Không đạt | `run-01.report.json` |
| 2 | 1073.771 | 1775.017 | 70.1 | 0.6813 | 76 | 8/8 | Đạt | `run-02.report.json` |
| 3 | 1171.533 | 1982.705 | 129.3 | 0.6813 | 75 | 8/8 | Đạt | `run-03.report.json` |
| 4 | 1142.649 | 1887.299 | 63.2 | 0.6813 | 76 | 8/8 | Đạt | `run-04.report.json` |
| 5 | 999.511 | 1770.222 | 74.1 | 0.6813 | 76 | 8/8 | Đạt | `run-05.report.json` |

**Lượt 1 không hợp lệ và không đạt.** Hai thumbnail `anh-06` và `anh-07` trả HTTP 503 thoáng qua ở đường proxy ảnh Supabase Storage. Chỉ 6/8 ảnh tải thành công. FCP 1103,359 ms đạt ngưỡng, nhưng LCP **5625,325 ms** vượt 2500 ms. [Summary lô 1](bang-chung-nfr-s3-15/nfr-02-summary-batch1.json) ghi `allRunsPassed: false`. Lượt 2–5 đạt cả hai ngưỡng và tải đủ 8/8 ảnh. Lô này có **4/4 lượt hợp lệ đạt**, còn thiếu một lượt hợp lệ để nghiệm thu.

### Lô 2 — `nfr02-s315-20261219-batch2`

| Lượt | FCP gốc (ms) | LCP gốc (ms) | TBT (ms) | CLS | Score | Ảnh HTTP 200 | Kết quả nghiệm thu | Báo cáo gốc |
|---:|---:|---:|---:|---:|---:|---:|---|---|
| 1 | 1112.68 | 1845.903 | 103.2 | 0.6813 | 76 | 8/8 | Đạt | `run-01.report.json` |
| 2 | 1049.45 | 1749.158 | 84.1 | 0.6813 | 76 | 8/8 | Đạt | `run-02.report.json` |
| 3 | 1175.935 | 1920.722 | 86 | 0.6813 | 76 | 8/8 | Đạt | `run-03.report.json` |
| 4 | 1238.672 | 1995.187 | 250.3 | 0.6813 | 71 | 8/8 | Đạt | `run-04.report.json` |
| 5 | 1014.809 | 1725.618 | 59.3 | 0.6813 | 77 | 8/8 | Đạt | `run-05.report.json` |

**Lô 2 đạt 5/5 lượt hợp lệ liên tiếp.** Cả 5 lượt đều tải đủ 8/8 ảnh HTTP 200, FCP **1014,809–1238,672 ms ≤ 1500 ms**, LCP **1725,618–1995,187 ms ≤ 2500 ms**. [Summary lô 2](bang-chung-nfr-s3-15/nfr-02-summary-batch2.json) ghi `allRunsPassed: true`.

**Kết luận.** Riêng lô 2 đã đủ tối thiểu 5 lượt hợp lệ. Tính cả hai lô, **9/10 lượt hợp lệ và 9/9 lượt hợp lệ đều Đạt**. S3-14 cũng gặp HTTP 503 ở thumbnail `anh-06` trong lượt đầu. CLS giữ ở mức 0,6813 trong cả 10 lượt đo lại. Hai vấn đề này tiếp tục được theo dõi ở mức P2.

## 6. NFR-03 — Gợi ý, job tính điểm nền và kiểm chứng động trên PostgreSQL 17

### Kết quả tải gợi ý

Trước khi chạy k6, phiên của tài khoản có lịch sử đã trả đúng ngữ cảnh `C4_NGUOI_DUNG_CO_GPS`. Tải mục tiêu 100 req/s, exit code **0**. Bảng giữ nguyên giá trị `http_req_duration` từ [summary S3-15](bang-chung-nfr-s3-15/nfr-03-summary.json). Các cột thời gian tính bằng ms.

| Phạm vi | count | min | avg | P50 | P95 | P99 | max |
|---|---:|---:|---:|---:|---:|---:|---:|
| Toàn bộ | 71998 | 1.0336 | 29.689662015611614 | 24.9929 | 41.52314999999998 | 82.57731099999992 | 1465.3089 |
| `scenario:measure` | 60000 | 5.3506 | 28.133622088333333 | 24.8014 | 40.80192999999999 | 71.44784200000002 | 655.0042 |

| Phạm vi | `dropped_iterations` | Checks đạt | Lỗi HTTP |
|---|---:|---:|---:|
| Toàn bộ | 0 | 287.992/287.992 (100,00%) | 0 |
| `scenario:measure` | 0 | 240.000/240.000 (100,00%) | 0 |

- **Độ trễ.** So với [summary S3-14](bang-chung-nfr-s3-14/nfr-03-summary.json), P95 pha đo giảm từ **14.882,78 ms (14,88 s) → 40,80 ms**, nhanh hơn khoảng 365 lần và đạt ngưỡng 600 ms.
- **Khả năng duy trì tải.** Số mẫu pha đo tăng từ 20.499 lên **60.000/60.000** (+39.501), `dropped_iterations` giảm từ **39.502 → 0**. Thông lượng toàn lượt tăng từ 34,42 lên 99,99 req/s (`http_reqs.rate = 99.99394553173153` ở S3-15). Checks đạt 100,00% ở cả hai đợt.

### Job tính điểm nền

`JOB_TINH_DIEM_GOI_Y` xử lý cùng hàng đợi 486 tài khoản `co_lich_su`. Mỗi tài khoản có 7.784 dòng điểm, tổng cộng **3.783.024 dòng**. PR #76 chuyển sang ghi theo lô. [Snapshot S3-14](bang-chung-nfr-s3-14/dataset-va-index-s3-14.md) · [Snapshot S3-15](bang-chung-nfr-s3-15/dataset-va-index-s3-15.md).

| Chỉ tiêu | S3-14 | S3-15 — lượt chính thức |
|---|---|---|
| Thời gian xử lý hàng đợi khởi tạo | **31 phút 04 giây** (`08:08:20Z` → `08:39:24Z`) | **Khoảng 64,3 giây** (`08:29:30.8327107Z` → `08:30:35.1631466Z`) |
| Lease | Thời gian ghi vượt thời hạn lease 2 phút. | Job hoàn tất trước khi lease hết hạn, `last_failed_at = null`. Hàng đợi còn 0 tài khoản cả trước và sau bài đo tải. |
| Dung lượng `diem_goi_y` | 738 MB (305 MB bảng + 433 MB index) | 737 MB (305 MB bảng + 432 MB index) |

Thời gian 64,3 giây tính từ lúc quan sát thấy công việc đầu tiên (`firstObservedWorkUtc`) đến lúc hàng đợi trống (`drainFinishedUtc`). Theo ghi nhận riêng khi dựng lại CSDL sạch cho probe động v2, job khởi tạo điểm mất khoảng **62,9 giây**. Tệp `s3-15-run-meta.json` chỉ ghi thời gian khởi tạo của lượt chính thức. Thời gian cập nhật sau một lượt xem được đo riêng khi hàng đợi khởi tạo đã trống.

### Kiểm chứng động bằng bản probe đã siết

**Lần đầu** (`nfr03-s315-20261219-dynamic`, `08:54:39Z`–`08:54:44Z`) đạt **4/5 PASS**. Hai ca fallback, ca gỡ tin và ca khóa chủ đều đạt. Riêng `NFR03-INTERACTION-UPDATE-5M` nhận HTTP 403 khi gọi `POST /api/listings/{id}/views`. Cấu hình `FRONTEND_ORIGIN` dành cho môi trường HTTP cục bộ trong `backend/.env` đã ghi đè giá trị mặc định `https://localhost`. `CsrfAndOriginProtectionFilter` từ chối yêu cầu từ origin HTTPS nên lượt này chưa kiểm chứng được cập nhật điểm sau tương tác.

**Lần hai** (`nfr03-s315-20261219-dynamic-v2`, `09:02:10Z`–`09:03:12Z`) ghi đè `FRONTEND_ORIGIN=https://localhost` theo [Bước 4 của quy trình chạy](../../scripts/nfr/README.md). Dựng lại PostgreSQL 17 cô lập với `V1..V18` và `s3-nfr-dataset-v1.0`. Bản `probe-nfr-03-dynamic.ps1` đã siết trong PR #66 (`ca0eaae` và `759005a`) chạy trực tiếp trên PostgreSQL 17, đạt **5/5 PASS**. Cột thời gian ca lấy từ `elapsedMs`. [JSON probe v2](bang-chung-nfr-s3-15/nfr-03-dynamic-probe.json) · [Bảng probe](bang-chung-nfr-s3-15/nfr-03-dynamic-probe.md).

| Ca probe | HTTP theo thứ tự | Thời gian ca (ms) | Kết quả quan sát | Trạng thái |
|---|---|---:|---|---|
| `NFR03-FALLBACK-MISSING-SCORES` | 200, 200 | 928 | Tài khoản chưa có điểm nhận thứ tự fallback “Gần trước, mới sau”, `distanceNonDecreasing = true`, `overlapCount = 0`. | PASS |
| `NFR03-INTERACTION-UPDATE-5M` | 200, 200, 200, 200, 200 | 58495 | `elapsedSeconds = 57.33` (≤ 300 giây), `scoreCount = 7784`, `targetScored = true`, `matchingGroupScoreCount = 243`. `beforeMatchingRecsCount = 0` → `afterMatchingRecsCount = 20`, `topIdsChanged = true`, `interactionImpactVerified = true`, `cleanupConfirmed = true`. | PASS |
| `NFR03-REMOVE-LISTING-IMMEDIATE` | 200, 200, 200 | 877 | Truy vấn kế tiếp loại ngay tin bị gỡ. `checkElapsedMs = 83`, `scoreRowExists = true`, `restored = true`. | PASS |
| `NFR03-LOCK-OWNER-IMMEDIATE` | 200, 200, 200 | 1062 | Truy vấn kế tiếp loại ngay tin của chủ bị khóa. `checkElapsedMs = 242`, `scoreRowExists = true`, `restored = true`. | PASS |
| `NFR03-FALLBACK-JOB-FAILURE` | 200, 200, 200 | 1132 | Chỉ giả lập lỗi sau khi lease đã hết hạn. `leaseExisted = true`, `leaseExpiredBeforeInject = true`, `waitedForExpiredLeaseMs = 305`. Thứ tự ID khớp ca thiếu điểm, `matchesFallbackIds = true`, `restored = true`. | PASS |

Sau **57,33 giây** (≤ 5 phút), số gợi ý tự nhiên cùng nhóm `(nha_rieng, Tân Bình)` với tin vừa xem tăng từ 0 lên 20. S3-14 ghi nhận 36,43 giây bằng bản probe gốc. Lần đo lại kiểm tra thêm điểm của chính tin vừa xem và số gợi ý cùng nhóm tăng sau tương tác. Cả hai lần đều trong hạn 5 phút.

## 7. Giới hạn NFR-05 và nợ kỹ thuật bàn giao cuối Sprint 3

NFR-05 yêu cầu `(T − M − D) / (T − M) ≥ 99,5%` trên cửa sổ 30 ngày. Giữ nguyên [công thức và profile giám sát S3-14](ket-qua-nfr-sprint-3.md#7-giới-hạn-đo-nfr-05). Các lượt đo tải cục bộ chưa cung cấp đủ dữ liệu để tính tỷ lệ sẵn sàng.

| Hạng mục | Ghi nhận và việc còn mở |
|---|---|
| **P1 — NFR-01** | 234 lỗi HTTP 503 ở 200 VUs, khoảng 610 req/s. Kiểm tra khả năng quá tải upstream của Caddy và thời gian chờ pool HikariCP 10 kết nối. Rà kế hoạch truy vấn khi chưa có GIN cho `vector_tim_kiem` và index `pg_trgm` cho `khu_vuc_chuan`. |
| **P2 — NFR-02** | CLS 0,6813 và lỗi 503 thoáng qua khi tải đồng thời các thumbnail với cache lạnh. Kiểm tra khung giữ chỗ ảnh và đường proxy đến Supabase Storage. |
| **NFR-05** | **Chưa đủ điều kiện (30 ngày)**. Cần giám sát từ bên ngoài đủ 30 ngày và ghi nhận thời gian bảo trì, sự cố. |
| **S3-13** | Chưa gắn thẻ RC chính thức. Khi chốt thẻ, đối chiếu commit với `9830bfe` để xác định phạm vi kết quả còn áp dụng. |
