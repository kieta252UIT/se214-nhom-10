# Test Plan — Sprint 3, SE214 (`TP-S3`)

- **Mã:** `TP-S3` | **Phiên bản:** `1.0` | **Ngày:** `12/12/2026`
- **Gói công việc:** `S3-04` (Nhánh `Khoa-Nguyen/task12,14-spr3-12/12` — Khoa Nguyễn)
- **Trạng thái:** Thiết kế để rà soát; **chưa là kết quả thực thi hoặc bằng chứng chức năng đã hoàn tất**.
- **Tài liệu liên kết:** [TSP-S3](test-specification-sprint-3.md), [Bảng quyết định & Bộ dữ liệu S3](bang-quyet-dinh-phan-lop-bien-va-du-lieu-thu-s3.md), [OpenAPI Sprint 3](../sprint-3/openapi-sprint-3.yaml), [Hợp đồng S3-01](../sprint-3/s3-01-hop-dong-openapi-va-dto.md), [Thiết kế cổng S3-02](../sprint-3/s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md).

---

## 1. Mục tiêu và nguồn

Mở rộng kế hoạch kiểm thử từ `TP-S1` và Sprint 2 cho toàn bộ phạm vi **Sprint 3** trên kiến trúc `React → API Spring Boot → Application/Domain → PostgreSQL 17`:
1. Kiểm chứng luồng tài chính nhạy cảm: **Nạp ví & callback cổng thanh toán** (`UC-10`, `AC-11.1..11.4`), **Khiếu nại giao dịch** (`UC-12`, `AC-12.1..12.3`), **Giải quyết khiếu nại & bồi hoàn** (`UC-23`, `AC-13.3..13.4`), **Điều chỉnh ví Admin** (`UC-24`, `AC-14.1..14.3`), **Đối soát tự động 02:00 VN & thủ công** (`UC-22`, `AC-13.1..13.2`), **Thống kê 3 số doanh thu & giám sát** (`UC-19..21`, `AC-10.1..10.3`).
2. Bảo vệ bất biến tiền/sổ giao dịch/phiếu/audit/quyền trước lỗi từng bước, retry (`Idempotency-Key`), webhook đến muộn/trùng/giả, tài khoản bị khóa và tranh chấp đồng thời giữa nhiều Admin/luồng nạp-mua.
3. Chuẩn bị khung hồi quy S1–S3, bảo mật (URL ảnh bằng chứng riêng tư, `403`, Cookie/CSRF), giao diện Desktop/Mobile và các bài đo `NFR-01..NFR-05` theo đúng quy trình (không lấy số liệu nhỏ/giả thay thế; `NFR-05` ghi rõ giới hạn thiếu 30 ngày).

## 2. Phạm vi mở rộng Sprint 3

| FR | Phạm vi kiểm thử Sprint 3 | Ghi chú & Ranh giới |
|---|---|---|
| **FR-10** | `UC-19..21`, `AC-10.1..10.3`: 3 số doanh thu gói, nạp ví riêng, bồi hoàn khác kỳ, tin/vi phạm, giám sát, quyền Admin | Kiểm tra bằng SQL Oracle độc lập (`S3-12`) |
| **FR-11** | `UC-10`, `AC-11.1..11.4`: Nạp `10.000–10.000.000` bội `10.000`, hạn 5 phút + worker phục hồi, HMAC-SHA256 callback, muộn/quá hạn/trùng/khóa; không áp bội `10.000` cho giá gói | Dùng `CongThanhToanMoPhongAdapter` có nhãn `[MÔ PHỎNG]` (`OPEN-01` giữ mở) |
| **FR-12** | `UC-12`, `AC-12.1..12.3`: Gửi/gửi lại khiếu nại từ `WalletPage`, tối đa 1 phiếu `cho_giai_quyet`/giao dịch, 1–5 ảnh JPG/PNG/WebP `<= 10.000.000` byte, `Idempotency-Key` | Kháng cáo khóa tài khoản đi qua email ngoài hệ thống |
| **FR-13** | `UC-22`, `UC-23`, `AC-13.1..13.4`: Đối soát 02:00 `Asia/Ho_Chi_Minh` & thủ công, `mocChot`, thiếu nguồn báo `co_sai_lech`, bù không vượt phần chưa bù, không giảm hạn gói | Kết quả `[MÔ PHỎNG]` tách riêng tích hợp cổng thật |
| **FR-14** | `UC-24`, `AC-14.1..14.3`: Điều chỉnh ví `cong`/`tru` kèm lý do, không âm ví, liên kết bù thiệt hại vào FR-13, audit trước/sau | `laBuThietHai=true` chỉ cho phép `chieuBienDong=cong` |
| **Hồi quy & NFR** | Hồi quy `S1–S2` (`AC-01..09`, `AC-11.5..11.6`, `AC-15`), bảo mật ảnh/CSRF/cookie, `NFR-01..05` | Chạy sau khi chốt Release Candidate (`S3-13..S3-16`) |

## 3. Chiến lược và mức kiểm thử

| Mức | Đối tượng & Bằng chứng bắt buộc | Công cụ / Kỹ thuật |
|---|---|---|
| **Contract & Schema** | `OpenAPI 3.1.1`, parity trường bắt buộc TypeScript, JSON xuất đối soát `S3-02`, schema `oneOf` | `OpenApiSprint3ContractTest` (JUnit 5 + Jackson + SnakeYAML), `tsc --strict` |
| **Unit** | Luật bội 10k, đối chiếu khoản thu nạp ví, chữ ký HMAC-SHA256, bảng quyết định giới hạn bù | JUnit 5, clock kiểm soát, test double |
| **Integration DB** | Migration `V14+` (`S3-03`), lock order (`Tài khoản -> Ví -> Phiếu`, giao dịch gốc chỉ đọc; xem `docs/sprint-3/s3-03-thu-tu-khoa.md`), transaction nguyên tử & rollback | Spring Boot Test + PostgreSQL 17 thật + `CountDownLatch` / inject lỗi từng bước |
| **API / Security** | RBAC (`401`/`403`/`404` IDOR ảnh bằng chứng), `Idempotency-Key`, webhook không cookie (`AC-11.4`) | MockMvc / REST Assured + Cookie/CSRF thật |
| **E2E / UI** | `WalletPage` (nạp ví, đếm ngược 5 phút, gửi/gửi lại khiếu nại), Admin (`/admin/khieu-nai`, `/admin/doi-soat`, `/admin/thong-ke`, `/admin/giam-sat`) | Playwright / kiểm thử tay trên Desktop & Mobile có ảnh chụp |
| **NFR** | `NFR-01` tìm kiếm, `NFR-02` chi tiết, `NFR-03` gợi ý, `NFR-04` dừng/khôi phục CSDL giữa tải, `NFR-05` | k6, Lighthouse 4G, failure harness trên dataset `10.000` tin / `1.000` tài khoản |

## 4. Môi trường, dữ liệu và Flyway

- PostgreSQL 17 dùng một lần (`_test`), Flyway quản lý toàn bộ DDL từ `V1..V13` và các migration mới của `S3-03` (`V14+`), Hibernate `ddl-auto=validate`.
- Mọi bộ kiểm sử dụng bộ dữ liệu cô lập `DS-S3` (chi tiết tại [Bảng quyết định & Bộ dữ liệu S3](bang-quyet-dinh-phan-lop-bien-va-du-lieu-thu-s3.md)), reset giữa các ca và giữ bằng chứng/audit trước khi dọn.
- Chế độ cổng thanh toán mặc định `mo_phong` (`[MÔ PHỎNG]`): mọi bằng chứng nạp ví/đối soát gắn nhãn rõ mô phỏng, không kết luận thay tích hợp cổng thanh toán thật (`OPEN-01`).

## 5. Điều kiện vào, dừng, chạy lại và kết thúc

- **Điều kiện vào:** Hợp đồng `S3-01` & cổng `S3-02` đã chốt; migration `S3-03` (`V14+`) qua Flyway validate trên PostgreSQL 17; endpoint thuộc phạm vi suite đã nối và qua compile/lint.
- **Điều kiện dừng:** Lỗi P0 gây sai tiền, âm ví, bù vượt thiệt hại, thiếu nguồn đối soát nhưng báo `khop_hoan_toan`, hoặc lộ ảnh bằng chứng riêng tư (`200` cho người không có quyền).
- **Chạy lại:** Sửa lỗi, reset fixture `DS-S3`, chạy lại ca lỗi + toàn bộ ca hồi quy liên quan khóa/tiền. Test đồng thời bắt buộc dùng `CountDownLatch`/barrier trên PostgreSQL thật, cấm dùng `Thread.sleep` ngẫu nhiên.
- **Kết thúc:** Mọi ca bắt buộc trong `TSP-S3` có trạng thái thật (`Đạt` / `Không đạt` / `Bị chặn` / `Chưa thực hiện`); không bỏ ca bị chặn khỏi báo cáo; mọi AC chỉ kết luận `Đạt` khi toàn bộ biến thể bắt buộc đạt đúng mức bằng chứng.

## 6. Phân công, sản phẩm bàn giao và rủi ro

- **Phân công theo backlog Sprint 3:** `S3-04` (Khoa Nguyễn — thiết kế `TP-S3`, `TSP-S3`, Decision Table & `DS-S3`); `S3-06`, `S3-09`, `S3-16` (Kiệt Cao — thực thi test nạp/webhook, cạnh tranh bù/điều chỉnh & hồi quy); `S3-12` (Khánh — thực thi test đối soát & SQL Oracle thống kê); `S3-13..S3-15` (Khôi, Khánh, Sang — NFR).
- **Rủi ro chính:** Tranh chấp khóa giữa luồng nạp/mua gói/bồi hoàn/điều chỉnh (`S3-03` lock order), sai lệch múi giờ `Asia/Ho_Chi_Minh` vs UTC ở đối soát/thống kê, và thiếu 30 ngày quan sát cho `NFR-05` (xử lý bằng cách ghi trung thực số ngày quan sát thực).
