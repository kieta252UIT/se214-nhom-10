# Thứ tự khóa (Lock Order) Sprint 3 — S3-03

- **Mã công việc:** `S3-03` (Backlog Sprint 3 — Gói Nền tảng)
- **Ngày chốt:** 15/12/2026
- **Kế thừa:** [Bảng 4 — Thứ tự khóa Sprint 2](../ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md#4-bảng-4--thứ-tự-khóa-lock-order-toàn-cục-chống-deadlock--race-condition).
- **Áp dụng cho:** S3-05 (nạp ví), S3-07 (khiếu nại), S3-08 (bồi hoàn, điều chỉnh ví), S3-10 (đối soát), S3-11 (thống kê) và kiểm thử đồng thời S3-09.
- **Quyết định liên quan:** [nhật ký quyết định kỹ thuật Sprint 3](s3-quyet-dinh-ky-thuat.md) (D0–D13).

> **Tên bảng Sprint 3** trong tài liệu này là **tên làm việc**. Tên chính thức theo migration `V14+` của S3-03. Khi `V14+` merge, đổi tên trong tài liệu này cho khớp; thứ tự các bậc giữ nguyên. Bảng và cột có sẵn (`tai_khoan`, `vi_dien_tu`, `giao_dich_vi`, `lan_mua_goi`…) là tên thật trong `V1`–`V13`.

## 1. Quyết định đã chốt

| # | Nội dung | Quyết định |
|---|---|---|
| Q1 | Migration Sprint 3 | Viết mới từ `V14__` trên nền `V1`–`V13` (D1). |
| Q2 | Vị trí khóa phiếu khiếu nại | Giao dịch gốc → ví → gói → **phiếu** (D5). |
| Q3 | Thứ tự tin và ví | Giữ như Sprint 2: **ví `[4]` trước tin `[6]`** (D6). Luồng Sprint 3 không khóa tin. |
| Q4 | Hợp đồng API | `docs/sprint-3/openapi-sprint-3.yaml`. Không có `If-Match`, `/verified-loss`, `verify-topup` (D7–D8). |
| Q5 | Cổng thanh toán | Cổng mô phỏng qua `CongThanhToanPort` (D3). Tên cột trung tính theo DTO `S3-01` (D4). |
| Q6 | Mốc quá hạn | Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan` (D11). |
| Q7 | Loại bút toán | Bồi hoàn `hoan_tien`, điều chỉnh `dieu_chinh_admin` (D13). |

## 2. Thứ tự phân cấp khóa dòng toàn cục (Sprint 1–3)

Mọi giao dịch ghi lấy khóa dòng (`SELECT ... FOR UPDATE`) theo chiều từ trên xuống. Use case không dùng bậc nào thì bỏ qua bậc đó và giữ nguyên thứ tự các bậc còn lại.

```text
[1]  se214.tai_khoan                    ORDER BY id ASC FOR UPDATE (gom caller + mọi tài khoản liên quan)
 ↓
[2]  se214.phien_xac_thuc               ORDER BY id ASC FOR UPDATE
 ↓
[3]  se214.yeu_cau_khoa_tai_khoan       ORDER BY id ASC FOR UPDATE
 ↓
[3a] yêu cầu nạp (yeu_cau_nap)          FOR UPDATE                           ← S3
 ↓
[3b] se214.giao_dich_vi (giao dịch gốc) ORDER BY id ASC FOR UPDATE           ← S3
 ↓
[4]  se214.vi_dien_tu                   FOR UPDATE
 ↓
[5]  se214.han_muc_thang                FOR UPDATE
 ↓
[6]  se214.tin_bat_dong_san             ORDER BY id ASC FOR UPDATE
 ↓
[7]  se214.anh_tin / anh_bang_chung     ORDER BY id ASC FOR UPDATE
 ↓
[8]  se214.goi_day_tin                  FOR UPDATE
 ↓
[8a] phiếu khiếu nại                    ORDER BY id ASC FOR UPDATE           ← S3
 ↓
[8b] ảnh bằng chứng khiếu nại           ORDER BY id ASC FOR UPDATE           ← S3
 ↓
[9]  se214.bao_cao_vi_pham / su_kien_vi_pham
```

**Chỉ chèn thêm ở cuối giao dịch (không lấy `FOR UPDATE`):** bút toán mới trong `giao_dich_vi`, nhật ký trạng thái yêu cầu nạp, bảng liên kết bù (giao dịch gốc ↔ bút toán bù), `yeu_cau_ghi`, `nhat_ky_kiem_toan`. Khóa ngoại của các bảng này trỏ lên dòng cha đã bị khóa trước đó trong cùng giao dịch, nên khóa `FOR KEY SHARE` mà PostgreSQL tự lấy không chặn ngược lên bậc trên.

**Đối soát** (phiên và chi tiết đối soát) nằm ngoài chuỗi khóa tiền. Xem UC-22.

## 3. Quy tắc chung

1. **Gom tài khoản trước.** Với use case liên quan nhiều tài khoản (Admin và chủ ví), đọc trước các khóa ngoại bất biến ở ngoài khóa, ví dụ `giao_dich_vi.vi_id → vi_dien_tu.tai_khoan_id`, rồi gọi `CurrentPermissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(...)`. Hàm này sắp xếp ID bằng `MaTranQuyenSprint2.sapXepThuTuKhoaUuid` và khóa `[1]` trước mọi bậc khác.
2. **ID ví khác ID tài khoản.** `vi_dien_tu.id` sinh từ `md5('se214_vi_' || tai_khoan.id)`. Mọi kiểm tra "giao dịch thuộc người gửi" phải đi qua `vi_dien_tu.tai_khoan_id`.
3. **Không gọi dịch vụ ngoài trong lúc giữ khóa DB.** Gồm mọi hàm của `CongThanhToanPort` và Supabase Storage.
4. **Lấy mốc thời gian sau khi khóa xong.** Dùng `clock.instant()` của ứng dụng, không dùng `now()` hay `CURRENT_TIMESTAMP`.
5. **Khóa dòng cha trước khi đếm hoặc chèn trên tập rỗng.** Ví dụ: giữ khóa giao dịch gốc `[3b]` trước khi kiểm "tối đa một phiếu chờ"; partial unique index là lớp chặn cuối.
6. **Tính tổng đã bù khi đang giữ khóa giao dịch gốc.** Chỉ cộng phần còn lại: `min(soTienBu, thietHaiXacMinhToiDaVnd − tongDaBu)`. Tổng đã bù gồm cả bồi hoàn (UC-23) và điều chỉnh cộng bù (UC-24) liên kết cùng giao dịch gốc.
7. **Không trả kết quả cũ khi quyền đã đổi.** Kiểm lại phiên và quyền ngay sau khi khóa `[1]`–`[2]`, kể cả ở nhánh phát lại (replay) idempotency.

## 4. Thứ tự khóa theo từng use case Sprint 3

| Use case | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **UC-10 Tạo yêu cầu nạp** (`POST /api/me/wallet/deposits`) | **TX1:** `[1]` chủ ví → `[2]` phiên → replay `yeu_cau_ghi` → chèn yêu cầu nạp (`ma_yeu_cau_nap`, hạn = thời điểm tạo + 300 giây) → commit. **Ngoài TX:** `CongThanhToanPort.taoHoacTraCuuPhienThanhToan` (lũy đẳng theo `maYeuCauNap`/`maYDinh`, có timeout). **TX2:** `[3a]` yêu cầu nạp `FOR UPDATE` → đọc lại trạng thái và hạn → lưu `ma_phien_cong`, URL thanh toán. | Mỗi `(vi_id, ma_y_dinh)` có một yêu cầu. Gửi lại cùng key trả về yêu cầu cũ. Không khóa ví vì chưa cộng tiền. |
| **Webhook xác nhận khoản thu** (`POST /api/payments/webhook/{providerCode}`) | **Ngoài TX:** `xacMinhNguonVaTraCuuKhoanThu` (chữ ký, nguồn, khoản thu tại cổng). **TX:** `[1]` chủ ví → `[3a]` yêu cầu nạp → `[4]` ví → chèn bút toán `nap_tien` với `ma_thu_tien_cong` (`UNIQUE` từ `V4`) → cập nhật trạng thái yêu cầu và nhật ký. | Cộng đúng 1 lần cho mỗi yêu cầu, kể cả webhook lặp hoặc đến muộn. Tài khoản bị khóa vẫn ghi khoản thu hợp lệ. Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan`. |
| **UC-12 Gửi / gửi lại khiếu nại** (`POST /api/me/complaints`) | `[1]` người gửi → `[2]` phiên → `[3b]` giao dịch gốc (kiểm thuộc ví của người gửi qua `vi_dien_tu.tai_khoan_id`) → `[8a]` phiếu trước (khi gửi lại, bắt buộc `canCuBoSung`) → chèn phiếu mới → `[8b]` ảnh bằng chứng (`ORDER BY id`), gắn 1–5 ảnh. | Tối đa một phiếu chờ cho mỗi giao dịch gốc. Ảnh cùng chủ, còn hạn và chưa bị gắn. |
| **UC-23 Quyết định khiếu nại / bồi hoàn** (`POST /api/admin/complaints/{complaintId}/decision`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → replay `yeu_cau_ghi` → `[3b]` giao dịch gốc → đọc tổng đã bù → `[4]` ví → `[8a]` phiếu (kiểm còn chờ giải quyết) → chèn bút toán `hoan_tien`, liên kết bù, audit → cập nhật phiếu. Ví, sổ, phiếu và audit commit trong cùng một giao dịch. | Không bù vượt `thietHaiXacMinhToiDaVnd`. Hai Admin xử lý cùng lúc thì một bên nhận lỗi xung đột (phiếu không còn chờ). Không giảm thời hạn gói. |
| **UC-24 Điều chỉnh ví — thường** (`POST /api/admin/wallets/{accountId}/adjustments`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → replay `yeu_cau_ghi` → `[4]` ví → kiểm số dư khi `tru` → chèn bút toán `dieu_chinh_admin` và audit. | Lý do là bắt buộc. Không để ví âm. Không dùng điều chỉnh làm thao tác rút tiền. |
| **UC-24 Điều chỉnh ví — cộng bù** (`laBuThietHai = true`) | Giống điều chỉnh thường, thêm `[3b]` giao dịch gốc và đọc tổng đã bù **trước** `[4]` ví. Chèn liên kết bù. | Dùng chung giới hạn bù với UC-23 nên tổng bù không vượt mức thiệt hại. |
| **UC-22 Đối soát** (Job 02:00 và `POST /api/admin/reconciliations/run`) | Lấy lease worker → **ngoài TX:** `CongThanhToanPort.layNguonThuTienDocLapTheoKy(tuLuc, denLuc)` → **TX đọc REPEATABLE READ:** chụp sổ nội bộ tại `mocChot` (theo `giao_dich_vi.thoi_diem_ghi_nhan`) → **TX ghi:** chèn phiên và chi tiết đối soát → xác nhận lease rồi mới công bố kết quả. | **Không khóa ví, không sửa tiền.** Nguồn `THIEU_NGUON` hoặc `LOI_KET_NOI_CONG` thì ghi có sai lệch và phạm vi chưa xác minh, không báo khớp. Mỗi kỳ có tối đa một phiên tự động. |
| **UC-19–21 Thống kê và giám sát** | Chỉ đọc, không khóa. Doanh thu gói lấy theo `lan_mua_goi.thoi_diem_mua`; khoản bù lấy theo `giao_dich_vi.thoi_diem_ghi_nhan`. | Hoàn nạp và điều chỉnh không liên quan lần mua thì không trừ vào doanh thu gói. Khoản bù khác kỳ giữ liên kết tới lần mua gốc. |

## 5. Kiểm chứng (đầu vào cho S3-09)

| Ca | Thao tác đồng thời | Kỳ vọng |
|---|---|---|
| LO-01 | 2 Admin cùng quyết định một phiếu | Một bên thành công, một bên nhận lỗi xung đột. Tổng bù không vượt mức thiệt hại. |
| LO-02 | Bồi hoàn (UC-23) song song với điều chỉnh cộng bù (UC-24) trên cùng giao dịch gốc | Không deadlock. Tổng bù không vượt mức thiệt hại. |
| LO-03 | Webhook gửi lặp N lần cùng lúc | Ví chỉ được cộng 1 lần. Có đúng một bút toán với `ma_thu_tien_cong` đó. |
| LO-04 | Điều chỉnh trừ song song với mua gói trên cùng ví | Không deadlock. Số dư không âm. |
| LO-05 | Đối soát chạy trong lúc webhook đang ghi | Đối soát không chặn webhook. Kết quả đúng theo `mocChot`. |
| LO-06 | Gửi khiếu nại song song 2 lần trên cùng giao dịch gốc | Chỉ một phiếu chờ được tạo. |

## 6. Việc còn mở

- Đổi tên làm việc của bảng Sprint 3 trong tài liệu này theo `V14+` sau khi merge.
- `/verified-loss`, `verify-topup`, `If-Match` cho quyết định khiếu nại: nằm trong danh sách nợ (D8).
