# S3-17 — Đối chiếu hồ sơ SE113 với Rubric môn học và danh mục mục còn mở

- **Ngày đối chiếu:** 19/12/2026
- **Mốc mã nguồn đối chiếu:** `main` tại `9d8341f` (`Merge pull request #86 from kieta252UIT/Khoa-Nguyen/spr3-14/12`)
- **Người thực hiện:** Khoa Nguyễn (`Khoa-Nguyen/spr3-17/12`)
- **Nguồn chuẩn đối chiếu:** `ke-hoach-kiem-thu-SE113.md` (13/11/2026), `Test-Plan-Sprint-1-theo-mau-18-muc.md` (mẫu 18 mục UIT), `tieu-chi-nghiem-thu.md`, `kiem-thu-NFR.md`, `backlog-sprint-3.md` và toàn bộ bằng chứng hiện có trên `main@9d8341f`.

> **Nguyên tắc ghi nhận:** Hồ sơ chỉ xác nhận các hạng mục đã có bằng chứng thực tế tại `main@9d8341f`. Các hạng mục chưa có **Rubric chính thức của giảng viên** được đánh dấu rõ là **`Chưa xác nhận`**; tuyệt đối không tự đặt ngưỡng phần trăm coverage, số ca tối thiểu, công cụ bắt buộc hay ngày nộp chính thức.

---

## 1. Tình trạng Rubric môn học SE113

| Nội dung yêu cầu môn học | Nguồn xác nhận | Trạng thái hiện tại | Ghi chú |
|---|---|---|---|
| Yêu cầu chính của SE113: **một bộ kế hoạch và công cụ test** | `ke-hoach-kiem-thu-SE113.md` (xác nhận bởi chủ dự án ngày 13/11/2026) | **Đã xác nhận** | Bộ kế hoạch theo mẫu 18 mục + công cụ test có lệnh chạy tái lập và bằng chứng thực |
| Mẫu trình bày Test Plan 18 mục & phụ lục 18 trường ca kiểm thử | `test-plan-template-UIT-18-muc.docx` / `Test-Plan-Sprint-1-theo-mau-18-muc.md` | **Đã xác nhận** | Dùng làm khung cấu trúc hồ sơ nộp; các ví dụ tên người/dự án/ngày trong mẫu không phải dữ kiện nhóm |
| **Rubric chấm điểm chi tiết của giảng viên** (trọng số, ngưỡng coverage, số ca tối thiểu, yêu cầu công cụ bổ sung) | Chưa được cung cấp trong bộ tài liệu dự án | **Chưa xác nhận** | Không tự đặt KPI hoặc ngưỡng giả; cần cập nhật lại bảng này ngay khi nhận Rubric chính thức |
| Hạn nộp chính thức môn SE113 | Chưa chốt riêng ngoài lịch dự án SE214 | **Chưa xác nhận** | Lịch 3 sprint SE214 không mặc định là hạn nộp chính thức của SE113 |

---

## 2. Đối chiếu danh mục đầu ra `KT-01`..`KT-13` (theo `ke-hoach-kiem-thu-SE113.md`)

| Mã | Đầu ra SE113 | Bằng chứng hiện có trên `main@9d8341f` | Trạng thái trên `main@9d8341f` | Phần còn mở / chưa đủ điều kiện |
|---|---|---|---|---|
| **KT-01** | Đối chiếu yêu cầu chính và mẫu 18 mục | Tài liệu đối chiếu này; `ke-hoach-kiem-thu-SE113.md` (bộ tài liệu ngoài repo) | **Đạt một phần (chờ Rubric)** | Chưa có Rubric chính thức và hạn nộp riêng của SE113 |
| **KT-02** | Kế hoạch kiểm thử tổng và các sprint | [TP-S3](test-plan-sprint-3.md); `TP-S1` / bản 18 mục (bộ tài liệu dự án) | **Đạt một phần** | Chưa hợp nhất bản Test Plan 18 mục cuối cùng xuyên suốt S1–S3 có mục *Record of change* và *Signature page* thật |
| **KT-03** | Đặc tả và bộ dữ liệu S1 | `test-specification-sprint-1.md` (72 `TS1` + 23 `AC` trong bộ tài liệu); [báo cáo Flyway S1](../database/kiem-tra-flyway-sprint-1.md) | **Đạt một phần** | Chưa có bảng kết quả chạy hồi quy cuối cùng cho toàn bộ 72 `TS1` trên Release Candidate |
| **KT-04** | Thiết kế kiểm thử hộp đen (biên, phân lớp, bảng quyết định, chuyển trạng thái) | [Bảng quyết định & phân lớp biên S3](bang-quyet-dinh-phan-lop-bien-va-du-lieu-thu-s3.md); [dữ liệu cạnh tranh S2](du-lieu-ky-vong-bao-cao-vi-pham-canh-tranh-s2.md) | **Đạt phần thiết kế (chờ Rubric)** | Kỹ thuật hộp đen bắt buộc theo thang điểm môn còn **Chưa xác nhận** do thiếu Rubric |
| **KT-05** | Kiểm thử đơn vị và kiểm thử mã | Bộ JUnit 5 trong `backend/src/test` + JaCoCo trong `pom.xml`; [S3-06](ket-qua-kiem-thu-s3-06-webhook-nap-vi.md) (89/89) | **Đạt (chờ ngưỡng Rubric nếu có)** | Không tự đặt ngưỡng `% coverage` khi chưa có Rubric |
| **KT-06** | Tích hợp PostgreSQL thật, API, đồng thời và tự động hóa | [Flyway S1](../database/kiem-tra-flyway-sprint-1.md); [S2-12/17](ket-qua-kiem-thu-s2-12-va-s2-17.md); [P5](ket-qua-p5-no-sprint-2.md); [S3-06](ket-qua-kiem-thu-s3-06-webhook-nap-vi.md); [S3-09 đồng thời 17/12](ket-qua-kiem-thu-s3-09-dong-thoi-retry.md); [S3-09 chức năng/biên 18/12](ket-qua-kiem-thu-s3-09-khieu-nai-boi-hoan-dieu-chinh.md); [S3-12](ket-qua-kiem-thu-s3-12-doi-soat-va-thong-ke.md) | **Đạt một phần** | Trên `main@9d8341f` chưa hợp nhất các PR mở: **PR #82** (bổ sung `S3-09` `TS3-021`/`TS3-025`/`LO-04`), **PR #83** (`NFR-04`) |
| **KT-07** | UI, trình duyệt (Desktop/Mobile) và bảo mật | Phần API phân quyền/CSRF có trong bộ backend test; [S2-18](../ban-giao/p8/01_Tai-lieu/06_Kiem-thu/s2-18-ho-so-se113.md) | **Chưa đủ điều kiện** | Chưa hoàn tất `S3-16`: thiếu bằng chứng UI Desktop + Mobile (`390×844`) cho toàn bộ luồng người dùng (`WalletPage`, `TS3-017` mobile), thiếu retest P4 (`Z04/E02/F01/F02`) trên hai engine trình duyệt và thiếu bằng chứng Supabase Auth/Storage thật (`P2`, `P3`, `N16`) |
| **KT-08** | Đặc tả, dữ liệu và kết quả Sprint 2 | [S2-18](../ban-giao/p8/01_Tai-lieu/06_Kiem-thu/s2-18-ho-so-se113.md); [S2-13/14](../ban-giao/p8/01_Tai-lieu/06_Kiem-thu/ket-qua-kiem-thu-s2-13-va-s2-14.md); [S2-12/17](ket-qua-kiem-thu-s2-12-va-s2-17.md); [P5](ket-qua-p5-no-sprint-2.md) | **Đạt một phần** | Còn nợ `P2`, `P3`, `P4`, `P6`, `N03`, `N16` đã liệt kê tại `s2-18-ho-so-se113.md` |
| **KT-09** | Đặc tả, dữ liệu và kết quả Sprint 3 | [TP-S3](test-plan-sprint-3.md); [TSP-S3](test-specification-sprint-3.md); [S3-06](ket-qua-kiem-thu-s3-06-webhook-nap-vi.md); [S3-09 đồng thời 17/12](ket-qua-kiem-thu-s3-09-dong-thoi-retry.md); [S3-09 chức năng/biên 18/12](ket-qua-kiem-thu-s3-09-khieu-nai-boi-hoan-dieu-chinh.md); [S3-12](ket-qua-kiem-thu-s3-12-doi-soat-va-thong-ke.md) | **Đạt một phần** | Cột `Trạng thái` của `TS3-001..TS3-036` trong `test-specification-sprint-3.md` vẫn đang để `Chưa thực hiện`; chờ hợp nhất PR #82 và chạy hồi quy trên RC |
| **KT-10** | Nhật ký lỗi (Defect Log) và kiểm lại (Retest) | Lỗi và giới hạn đang nằm rải rác trong từng báo cáo (`s2-18`, `ket-qua-nfr-sprint-3`, `s3-09`) | **Chưa đủ điều kiện** | Chưa có tệp **Defect Log** hợp nhất S1–S3 với mã lỗi thống nhất, mức độ ưu tiên, SHA sửa và xác nhận Retest độc lập trên RC |
| **KT-11** | Báo cáo tổng kết từng sprint và kết luận AC | [S2-18](../ban-giao/p8/01_Tai-lieu/06_Kiem-thu/s2-18-ho-so-se113.md), [S2-19](../ban-giao/p8/01_Tai-lieu/06_Kiem-thu/s2-19-bien-ban-ban-giao.md) | **Chưa đủ điều kiện (S3)** | Chưa có báo cáo kết luận `AC-01..AC-15` cuối Sprint 3 trên bản Release Candidate (`S3-19`) |
| **KT-12** | Hiệu năng và phục hồi (`NFR-01`..`NFR-05`) | [Kết quả NFR đợt 1 tiền RC](ket-qua-nfr-sprint-3.md) + [bằng chứng S3-14](bang-chung-nfr-s3-14/) | **Chưa đủ điều kiện** | Đợt 1 tiền RC: `NFR-01` **Không đạt** (P95 529,89 ms > 400 ms), `NFR-02` **Chưa đủ 5 lượt hợp lệ** (4/5 đạt 8/8 ảnh), `NFR-03` **Không đạt** (P95 14,88 s > 600 ms); chưa có kết quả đo lại sau tối ưu `S3-15` (PR #76) trên RC. `NFR-04` đang ở PR #83 chưa merge. `NFR-05` **Chưa đủ điều kiện** (thiếu cửa sổ giám sát 30 ngày) |
| **KT-13** | Hồ sơ tổng kết, đóng gói 18 mục và demo SE113 | [Kịch bản demo S3](../ban-giao/kich-ban-demo-sprint-3.md); [quy trình khôi phục](../ban-giao/quy-trinh-khoi-phuc.md) | **Chưa đủ điều kiện** | Chờ hoàn tất `S3-13` (chốt RC), đo lại NFR, `S3-16` (hồi quy & bảo mật), `S3-17` (đóng gói mẫu 18 mục cuối + Defect Log) và `S3-19` (demo & ký xác nhận) |

---

## 3. Đối chiếu cấu trúc mẫu Test Plan 18 mục UIT (`test-plan-template-UIT-18-muc.docx`)

| Mục mẫu 18 mục | Nội dung hiện có | Trạng thái | Việc cần bổ sung cho bản nộp cuối (`S3-17`) |
|---|---|---|---|
| **Record of change & Signature page** | Có khung trong `Test-Plan-Sprint-1-theo-mau-18-muc.md` (S1) | **Còn mở** | Cập nhật lịch sử phiên bản đến Sprint 3 và danh sách thành viên/chữ ký thật của nhóm 6 người |
| **1–4. Introduction, Business Background, Test Objectives, Scope** | Đã có ở `TP-S1` và [TP-S3](test-plan-sprint-3.md) | **Cần hợp nhất** | Gộp phạm vi S1 + S2 + S3 (`FR-01..FR-15`, `NFR-01..NFR-05`) vào một bản tổng hợp duy nhất |
| **5–9. Test Types, Problems Perceived, Architecture, Environment, Assumptions** | Đã có ở `TP-S1`, [TP-S3](test-plan-sprint-3.md), [SDD](../ban-giao/p8/01_Tai-lieu/02_Kien-truc/SDD.md) | **Cần cập nhật** | Đồng bộ phiên bản thực tế (`Spring Boot 4.1.2`, `PostgreSQL 17.12`, `Flyway V1..V18`, `React 19`, `Caddy`) và ghi rõ các thành phần `[MÔ PHỎNG]` (cổng thanh toán, ảnh bộ nhớ ở một số bộ test) |
| **10–13. Functionality, Security, Performance, Usability** | Có kế hoạch ở `TP-S3` và kết quả đợt 1 ở `ket-qua-nfr-sprint-3.md` | **Còn mở** | Bổ sung kết quả chạy thực tế sau `S3-15` (đo lại NFR), `S3-16` (bảo mật & Desktop/Mobile) và `NFR-04` |
| **14–15. Test Team Organization & Schedule** | Có phân công thực tế trong `backlog-sprint-3.md` và Notion | **Cần đồng bộ** | Thay bảng 1 người ở `TP-S1` cũ bằng phân công thực tế 6 thành viên của nhóm |
| **16–18. Defects Classification, Configuration Management, Release Criteria** | Có khung ở `TP-S1` và điều kiện vào/dừng/kết thúc ở [TP-S3](test-plan-sprint-3.md) | **Còn mở** | Gắn liên kết trực tiếp tới **Defect Log** cuối, SHA Release Candidate và quyết định phát hành thực tế |
| **Phụ lục 01 & 02 (Ca kiểm thử, RTM & Flyway)** | Có `TSP-S1`, [TSP-S3](test-specification-sprint-3.md), [Flyway S1](../database/kiem-tra-flyway-sprint-1.md) | **Còn mở** | Cập nhật trạng thái thực thi thật (`Đạt` / `Không đạt` / `Bị chặn` / `Chưa thực hiện`) và Run-ID/SHA cho từng ca `TS1`, `TS2`, `TS3` |

---

## 4. Tổng hợp các mục còn mở / chưa đủ điều kiện trước khi chốt hồ sơ SE113

1. **Chưa có Rubric chính thức môn SE113:** Giữ trạng thái `Chưa xác nhận` cho mọi ngưỡng điểm/coverage/số ca bắt buộc riêng của môn.
2. **Các PR kiểm thử Sprint 3 cần hợp nhất vào `main` trước khi chốt RC:**
   - **PR #82** (`test/s3-09-bo-sung-dong-thoi` — bổ sung `TS3-021`, `TS3-025`, `LO-04`, UI `TS3-017`/`TS3-022`).
   - **PR #83** (`test/s3-14-nfr-04` — kịch bản dừng/khôi phục PostgreSQL `Nfr04IT`).
3. **Đo lại NFR sau tối ưu `S3-15` trên Release Candidate:** Cần số liệu đo lại cho `NFR-01` (P95 ≤ 400 ms), `NFR-02` (đủ ≥ 5 lượt hợp lệ 8/8 ảnh), `NFR-03` (P95 ≤ 600 ms, `dropped_iterations == 0`) và chạy lại `NFR-04` trên nền đã có sửa `503 TAM_GIAN_DOAN` (PR #85).
4. **Giới hạn khách quan của `NFR-05` và provider mô phỏng:**
   - `NFR-05` yêu cầu cửa sổ giám sát ngoài 30 ngày (vượt lịch dự án) → ghi rõ **Chưa đủ điều kiện**, không tạo số liệu bù.
   - Cổng thanh toán dùng `CongThanhToanMoPhongAdapter` (`[MÔ PHỎNG]`) → không tuyên bố đạt tích hợp cổng thanh toán thật (`OPEN-01`).
5. **Hoàn tất `S3-16` và đóng gói hồ sơ cuối `S3-17`:**
   - Chạy hồi quy tự động S1–S3, kiểm thử bảo mật & UI Desktop/Mobile (`390×844`) trên bản RC.
   - Lập **Defect Log** hợp nhất + xác nhận Retest độc lập.
   - Cập nhật trạng thái thực thi thật trong `TSP-S3` và hợp nhất bản Test Plan 18 mục cuối kèm biên bản bàn giao `S3-19`.
