# Thứ tự khóa (Lock Order) Sprint 3 — S3-03

- **Mã công việc:** `S3-03` (Backlog Sprint 3 — Gói Nền tảng)
- **Ngày chốt:** 15/12/2026 (bản nháp)
- **Kế thừa:** [Bảng 4 — Thứ tự khóa Sprint 2](../ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md#4-bảng-4--thứ-tự-khóa-lock-order-toàn-cục-chống-deadlock--race-condition) và mục *Quy ước ghi và khóa* trong `database-design-sprint-3.md`.
- **Áp dụng cho:** S3-05 (nạp ví), S3-07 (khiếu nại), S3-08 (bồi hoàn, điều chỉnh ví), S3-10 (đối soát), S3-11 (thống kê) và kịch bản kiểm thử đồng thời S3-09.

## 1. Quyết định đã chốt

| # | Nội dung | Quyết định |
|---|---|---|
| Q1 | Số phiên bản migration Sprint 3 | Bản nháp `V6`, `V7`, `V8` đổi tên thành **`V14`, `V15`, `V16`**, giữ nguyên nội dung. `main` đã có V1–V13. Migration mới sau đó dùng từ `V17`. |
| Q2 | Vị trí khóa phiếu khiếu nại | Theo tài liệu thiết kế CSDL: **giao dịch gốc → ví → gói → phiếu** (phiếu khóa sau ví). |
| Q3 | Thứ tự tin và ví | **Giữ thứ tự Sprint 2: ví `[4]` trước tin `[6]`.** Các luồng Sprint 3 không khóa tin. |
| Q4 | Hợp đồng API | Theo `docs/sprint-3/openapi-sprint-3.yaml` trong repo. |
| Q5 | Cổng thanh toán | **Cổng mô phỏng** (`app.payment.mode=mo_phong`, `cong_mo_phong_se214`). Migration giữ nguyên tên cột payOS (`kenh_payos`, `ma_don_payos`, `khoan_thu_payos`). Trong tài liệu này, "cổng" chỉ `CongThanhToanPort`, đang chạy bản mô phỏng. |

Xem thêm [nhật ký quyết định kỹ thuật Sprint 3](s3-quyet-dinh-ky-thuat.md).

## 2. Thứ tự phân cấp khóa dòng toàn cục (Sprint 1–3)

Mọi giao dịch ghi lấy khóa dòng (`SELECT ... FOR UPDATE`) theo chiều từ trên xuống. Use case không dùng bậc nào thì bỏ qua bậc đó và giữ nguyên thứ tự các bậc còn lại.

```text
[1]  se214.tai_khoan                  ORDER BY id ASC FOR UPDATE (gom caller + mọi tài khoản liên quan)
 ↓
[2]  se214.phien_xac_thuc             ORDER BY id ASC FOR UPDATE
 ↓
[3]  se214.yeu_cau_khoa_tai_khoan     ORDER BY id ASC FOR UPDATE
 ↓
[3a] se214.yeu_cau_nap                FOR UPDATE                      ← S3
 ↓
[3b] se214.giao_dich_vi (giao dịch gốc) ORDER BY id ASC FOR UPDATE    ← S3
 ↓
[3c] se214.thiet_hai_giao_dich        FOR UPDATE (theo giao dịch gốc) ← S3
 ↓
[4]  se214.vi_dien_tu                 FOR UPDATE
 ↓
[5]  se214.han_muc_thang              FOR UPDATE
 ↓
[6]  se214.tin_bat_dong_san           ORDER BY id ASC FOR UPDATE
 ↓
[7]  se214.anh_tin / anh_bang_chung   ORDER BY id ASC FOR UPDATE
 ↓
[8]  se214.goi_day_tin                FOR UPDATE
 ↓
[8a] se214.khieu_nai_giao_dich (phiếu) ORDER BY id ASC FOR UPDATE     ← S3
 ↓
[8b] se214.bang_chung_khieu_nai       ORDER BY id ASC FOR UPDATE      ← S3
 ↓
[9]  se214.bao_cao_vi_pham / su_kien_vi_pham
```

**Bảng chỉ chèn thêm ở cuối giao dịch (không lấy `FOR UPDATE`):** `khoan_thu_payos`, `nhat_ky_yeu_cau_nap`, `xu_ly_so_du_sprint_3`, `nhat_ky_xac_minh_thiet_hai`, `giao_dich_vi` (bút toán mới), `yeu_cau_ghi`, `nhat_ky_kiem_toan`. Khóa ngoại của các bảng này trỏ lên dòng cha đã bị khóa trước đó trong cùng giao dịch, nên khóa `FOR KEY SHARE` mà PostgreSQL tự lấy không chặn ngược lên bậc trên.

**Bảng của đối soát** (`phien_doi_soat`, `chi_tiet_doi_soat`) nằm ngoài chuỗi khóa tiền. Xem UC-22.

## 3. Quy tắc chung

1. **Gom tài khoản trước.** Với use case liên quan nhiều tài khoản (Admin và chủ ví), đọc trước các khóa ngoại bất biến ở ngoài khóa, ví dụ `giao_dich_vi.vi_id → chủ ví`, rồi gọi `CurrentPermissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(...)`. Hàm này sắp xếp ID bằng `MaTranQuyenSprint2.sapXepThuTuKhoaUuid` và khóa `[1]` trước mọi bậc khác.
2. **Không gọi dịch vụ ngoài trong lúc giữ khóa DB.** Gồm cổng thanh toán (tạo link, tra cứu, xác minh) và Supabase Storage. Mọi hàm của `CongThanhToanPort` đều gọi ngoài transaction ghi.
3. **Lấy mốc thời gian sau khi khóa xong.** Dùng `clock.instant()` của ứng dụng, không dùng `now()` hay `CURRENT_TIMESTAMP`.
4. **Khóa dòng cha trước khi đếm hoặc chèn trên tập rỗng.** Ví dụ: giữ khóa giao dịch gốc `[3b]` trước khi kiểm "tối đa một phiếu chờ"; partial unique index là lớp chặn cuối.
5. **Tính tổng đã bù khi đang giữ khóa giao dịch gốc.** Chỉ cộng phần còn lại: `min(soTienYeuCau, mucThietHai − tongDaBu)`.
6. **Không trả kết quả cũ khi quyền đã đổi.** Kiểm lại phiên và quyền ngay sau khi khóa `[1]`–`[2]`, kể cả ở nhánh phát lại (replay) idempotency.

## 4. Thứ tự khóa theo từng use case Sprint 3

| Use case | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **UC-10 Tạo yêu cầu nạp** (`POST /api/me/wallet/deposits`) | **TX1:** `[1]` chủ ví → `[2]` phiên → replay `yeu_cau_ghi` → chèn `yeu_cau_nap` (`ma_don_payos` lấy từ sequence) → commit. **Ngoài TX:** lấy advisory lock cấp phiên theo ID yêu cầu → gọi cổng tạo link (có timeout). **TX2:** `[3a]` `yeu_cau_nap FOR UPDATE` → đọc lại trạng thái và hạn → lưu link → nhả advisory lock trong khối dọn dẹp. | Mỗi `(vi_id, ma_y_dinh)` có một yêu cầu. Gửi lại với cùng key trả về yêu cầu cũ. Không khóa ví vì chưa cộng tiền. |
| **Webhook xác nhận khoản thu** (`POST /api/payments/webhook/{providerCode}`) | **Ngoài TX:** xác minh chữ ký và tra lại khoản thu tại cổng. **TX:** `[1]` chủ ví → `[3a]` `yeu_cau_nap` → `[4]` ví → chèn `khoan_thu_payos` (unique mã thu) → chèn `giao_dich_vi` → cập nhật trạng thái yêu cầu và `nhat_ky_yeu_cau_nap`. | Cộng đúng 1 lần cho mỗi yêu cầu, kể cả khi webhook lặp hoặc đến muộn. Tài khoản bị khóa vẫn được ghi khoản thu hợp lệ. Thu sau hạn thì gắn dấu quá hạn. |
| **UC-12 Gửi / gửi lại khiếu nại** (`POST /api/me/complaints`) | `[1]` người gửi → `[2]` phiên → `[3b]` giao dịch gốc (kiểm cùng chủ) → `[8a]` phiếu trước (khi gửi lại) → chèn phiếu mới → `[8b]` `bang_chung_khieu_nai` của các ảnh tạm (`ORDER BY id`), gắn 1–5 ảnh. | Tối đa một phiếu chờ cho mỗi giao dịch gốc. Ảnh phải cùng chủ, còn hạn 1 giờ và chưa bị gắn. |
| **UC-23 Giải quyết khiếu nại / bồi hoàn** (`POST /api/admin/complaints/{id}/decision`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → `[3b]` giao dịch gốc → `[3c]` `thiet_hai_giao_dich` → đọc tổng đã bù từ `xu_ly_so_du_sprint_3` → `[4]` ví → `[8a]` phiếu (kiểm `cho_giai_quyet` và ETag) → chèn bút toán bù, `xu_ly_so_du_sprint_3`, audit → cập nhật phiếu. Ví, sổ, phiếu và audit commit trong cùng một giao dịch. | Không bù vượt mức thiệt hại đã xác minh. Hai Admin xử lý cùng lúc thì một bên nhận `409`. Không giảm thời hạn gói. |
| **Sửa mức thiệt hại đã xác minh** | `[1]` {Admin, chủ ví} → `[3b]` giao dịch gốc → `[3c]` `thiet_hai_giao_dich` → so mức mới với tổng đã bù → chèn `nhat_ky_xac_minh_thiet_hai` (giá trị trước/sau, căn cứ). | Mức mới thấp hơn tổng đã bù thì trả `409`, giữ nguyên mức cũ, ví và bút toán. |
| **UC-24 Điều chỉnh ví — thường** (`POST /api/admin/wallets/{accountId}/adjustments`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → replay `yeu_cau_ghi` → `[4]` ví → kiểm số dư khi trừ → chèn bút toán, `xu_ly_so_du_sprint_3` (giao dịch gốc để trống) và audit. | Lý do là bắt buộc. Không để ví âm. Không dùng điều chỉnh làm thao tác rút tiền. |
| **UC-24 Điều chỉnh ví — cộng bù** (`laBuThietHai = true`) | Giống điều chỉnh thường, thêm `[3b]` giao dịch gốc → `[3c]` thiệt hại → tính tổng đã bù **trước** `[4]` ví. | Dùng chung giới hạn bù với UC-23 nên tổng bù không vượt mức thiệt hại. |
| **UC-22 Đối soát** (Job 02:00 và chạy thủ công) | Lấy lease worker → **ngoài TX:** tra nguồn độc lập của cổng theo tập `ma_don_payos` đã lưu (kể cả đơn tạo trước kỳ) → **TX đọc REPEATABLE READ:** chụp sổ nội bộ tại `mocChot` → **TX ghi:** chèn `phien_doi_soat` và `chi_tiet_doi_soat` → xác nhận lease rồi mới công bố kết quả. | **Không khóa ví, không sửa tiền.** Thiếu nguồn thì ghi `co_sai_lech` và phạm vi chưa xác minh, không báo khớp. Mỗi kỳ có tối đa một phiên tự động. |
| **UC-19–21 Thống kê và giám sát** | Chỉ đọc, không khóa. | Hoàn nạp và điều chỉnh không liên quan lần mua thì không trừ vào doanh thu gói. Khoản bù khác kỳ giữ liên kết tới lần mua gốc. |

## 5. Kiểm chứng (đầu vào cho S3-09)

| Ca | Thao tác đồng thời | Kỳ vọng |
|---|---|---|
| LO-01 | 2 Admin cùng bồi hoàn một phiếu | Một bên thành công, một bên nhận `409`. Tổng bù không vượt mức thiệt hại. |
| LO-02 | Bồi hoàn (UC-23) song song với điều chỉnh cộng bù (UC-24) trên cùng giao dịch gốc | Không deadlock. Tổng bù không vượt mức thiệt hại. |
| LO-03 | Webhook gửi lặp N lần cùng lúc | Ví chỉ được cộng 1 lần. Có đúng một dòng `khoan_thu_payos`. |
| LO-04 | Điều chỉnh trừ song song với mua gói trên cùng ví | Không deadlock. Số dư không âm. |
| LO-05 | Đối soát chạy trong lúc webhook đang ghi | Đối soát không chặn webhook. Kết quả đúng theo `mocChot`. |
| LO-06 | Hạ mức thiệt hại song song với bồi hoàn | Không có trạng thái "mức thiệt hại < tổng đã bù". |

## 6. Việc còn mở

- Đối chiếu tên cột trong bảng trên với file `V14`–`V16` sau khi đổi số. Chạy `migrate` và `validate` trên DB trống và trên DB đã ở V13 có dữ liệu.
- Nút "Xác minh lại khoản thu" của QTV chưa có trong OpenAPI. Chuyển sang danh sách nợ.
