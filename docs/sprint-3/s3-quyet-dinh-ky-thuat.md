# Nhật ký quyết định kỹ thuật Sprint 3

- **Ngày chốt:** 15/12/2026
- **Người chốt:** Khoa Phạm
- **Phạm vi:** các điểm lệch giữa tài liệu thiết kế trên Desktop (bản 27/11), backlog trong Notion và repo `main`.

Mọi thành viên đọc bảng tóm tắt và mục **Việc cần làm** của task mình trước khi code tiếp.

## Tóm tắt

| # | Chủ đề | Quyết định | Ảnh hưởng tới |
|---|---|---|---|
| D1 | Số thứ tự migration Sprint 3 | Ba file nháp `V6__`, `V7__`, `V8__` đổi tên thành **`V14__`, `V15__`, `V16__`**, giữ nguyên nội dung. Migration mới sau đó bắt đầu từ `V17`. | S3-03, S3-13 |
| D2 | Điều kiện merge migration | Chỉ merge khi đạt cả ba: test nâng cấp có sẵn (TS2-01) qua, `kiem-tra-rang-buoc-sprint-3.sql` qua trên DB ở V13, và Backend CI xanh. | S3-03 |
| D3 | Cổng thanh toán | Dùng **cổng mô phỏng** (`app.payment.mode=mo_phong`). Không nối payOS thật trong Sprint 3. | S3-05, S3-10, S3-17, S3-19 |
| D4 | Tên cột payOS trong migration | **Giữ nguyên** `kenh_payos`, `ma_don_payos`, `ma_link_payos`, `khoan_thu_payos`. Khi chạy mô phỏng, `kenh_payos` = mã nhà cung cấp (`cong_mo_phong_se214`). | S3-03, S3-05 |
| D5 | Thứ tự khóa phiếu khiếu nại | Giao dịch gốc → ví → gói → **phiếu** (phiếu khóa sau ví). | S3-05, S3-07, S3-08, S3-09 |
| D6 | Thứ tự tin và ví | Giữ như Sprint 2: **ví trước tin**. | Mọi luồng ghi |
| D7 | Hợp đồng API | Theo `docs/sprint-3/openapi-sprint-3.yaml`. **Không** dùng đường dẫn trong tài liệu tích hợp frontend bản 27/11. | Mọi task UI và API |
| D8 | Nút "Xác minh lại khoản thu" | Chưa có trong OpenAPI. **Chuyển sang danh sách nợ**, không làm trong Sprint 3. | S3-10, S3-19 |
| D9 | Popup "Điều chỉnh ví" | Một component dùng chung, do **Khoa Phạm** làm trong S3-10. S3-08 (UI Admin khiếu nại) mở lại component này, không làm bản riêng. | S3-08, S3-10 |
| D10 | Bucket ảnh bằng chứng | Đưa cấu hình bucket `anh-bang-chung` (commit S2-06 `6cfa85d`, chưa vào `main` của se214) vào `main` qua PR riêng. | Supabase local, S2-06 |

Chi tiết thứ tự khóa: [s3-03-thu-tu-khoa.md](s3-03-thu-tu-khoa.md).

## Chi tiết

### D1–D2. Migration

- **Lý do:** `main` đã có V1–V13 (V12, V13 thuộc phần trả nợ Sprint 2). Bản nháp được đánh số V6–V8 và chỉ kiểm trên nền V1–V5. Dùng lại số cũ sẽ làm Flyway báo trùng phiên bản.
- Ghi chú "Bắt đầu từ V12__" trong task S3-03 và "Flyway V1..V12+" trong S3-13 đã lỗi thời. Đọc thành **V14–V16**.
- Checksum Flyway tính theo nội dung, nên đổi tên file không ảnh hưởng checksum. Sửa luôn các chỗ nhắc "V6–V8" trong `baseline-flyway-sprint-3.md`, README fixture và TSP-S3.
- DB local nào đã lỡ áp bản nháp dưới số V6–V8 thì dựng lại DB đó.

### D3–D4. Cổng thanh toán

- Code S3-02 để ngỏ nhà cung cấp (OPEN-01 chưa chốt). `CongThanhToanMoPhongAdapter` là adapter mặc định, giao diện hiện nhãn **[MÔ PHỎNG]**.
- Tài liệu thiết kế CSDL đặt tên bảng và cột theo payOS. Giữ nguyên để sau này cắm payOS mà không phải sửa schema.
- Báo cáo AC/NFR và hồ sơ SE113 phải ghi rõ: *"Cổng thanh toán chạy chế độ mô phỏng (OPEN-01 chưa chốt). Schema đã sẵn cho payOS."*
- Không đổi chế độ mặc định khỏi `mo_phong`. Các test S3-06 và S3-09 dựa trên kịch bản giả lập của adapter mô phỏng.

### D5–D6. Thứ tự khóa

- **D5:** chọn theo tài liệu thiết kế CSDL (bản đã kiểm bằng SQL) thay cho ghi chú cũ trong task S3-03 ("giao dịch gốc → phiếu → ví").
- **D6:** code mua gói Sprint 2 khóa ví `[4]` rồi mới khóa tin `[6]`. Tài liệu Sprint 3 ghi ngược lại. Luồng Sprint 3 không khóa tin, nên giữ thứ tự Sprint 2 để không tạo deadlock với luồng mua gói.

### D7. Đối chiếu đường dẫn API

| Tài liệu tích hợp frontend (27/11) — **không dùng** | OpenAPI trong repo — **dùng** |
|---|---|
| `/api/me/wallet/topups` | `/api/me/wallet/deposits` |
| `/api/complaint-evidence` | `/api/complaint-images` |
| `/api/admin/statistics/operations` | `/api/admin/statistics/listings` |
| `/api/admin/monitoring` | `/api/admin/monitoring/overview` |
| `/api/admin/reconciliations/{id}/discrepancies` | Dòng sai lệch nằm trong chi tiết phiên: `GET /api/admin/reconciliations/{id}` (`DongSaiLechDoiSoatDto`) |
| `/api/admin/statistics/revenue/compensations` | Truy vết bồi hoàn nằm trong `GET /api/admin/statistics/revenue` (`TruyVetBoiHoanKhacKyDto`) |
| (không có) | `GET /api/admin/reconciliations/{id}/export` |

Type TypeScript dùng `frontend/src/types/adminFinance.ts`.

### D9. Component "Điều chỉnh ví"

- **Vị trí:** `frontend/src/components/admin/DieuChinhViModal.tsx`.
- **Đầu vào:** `accountId`, `giaoDichGocId` (không bắt buộc), `onSuccess`.
- **Hai chế độ:** điều chỉnh thường (cộng/trừ, số tiền, lý do bắt buộc) và cộng bù (cố định cộng, gắn giao dịch gốc).
- **API:** `POST /api/admin/wallets/{accountId}/adjustments`. Mỗi lần mở popup tạo `idempotencyKey` mới bằng `generateIdempotencyKey()` trong `adminService.ts`.
- **Dùng ở:** `ReconciliationPage` (S3-10), `ComplaintResolutionPage` (S3-08). `UserManagementPage` dùng lại nếu còn thời gian.

## Việc cần làm theo task

| Task | Việc |
|---|---|
| S3-03 Migration | Đổi tên V6–V8 thành V14–V16. Đạt đủ điều kiện ở D2 rồi mới merge. Cột `kenh_payos` nhận mã nhà cung cấp của cổng mô phỏng. |
| S3-05 Nạp ví (API, callback) | Theo thứ tự khóa UC-10 và webhook trong `s3-03-thu-tu-khoa.md`. Giữ chế độ `mo_phong`. |
| S3-05 UI nạp ví | Dùng `/api/me/wallet/deposits`. Giữ nhãn [MÔ PHỎNG] theo `ThongTinNhaCungCapCong`. |
| S3-07, S3-08 API khiếu nại, bồi hoàn, điều chỉnh | Theo thứ tự khóa D5. Tính tổng đã bù khi đang giữ khóa giao dịch gốc. |
| S3-08 UI Admin khiếu nại | Mở `DieuChinhViModal` (D9), không làm popup riêng. |
| S3-09 Kiểm thử đồng thời | Dùng các ca LO-01 → LO-06 trong `s3-03-thu-tu-khoa.md`. |
| S3-10, S3-11 UI đối soát, thống kê | Dùng đường dẫn API theo D7. Không làm nút "Xác minh lại khoản thu". |
| S3-13 Chốt RC | Dry-run Flyway V1–V16. Chế độ cổng: `mo_phong`. |
| S3-17, S3-19 Báo cáo | Ghi chế độ mô phỏng (D3). Ghi D8 vào danh sách nợ kỹ thuật. |
