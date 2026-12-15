# Thứ tự khóa (Lock Order) Sprint 3 — S3-03

- **Mã công việc:** `S3-03` (Backlog Sprint 3 — Gói Nền tảng)
- **Ngày chốt:** 15/12/2026 (cập nhật theo hai vòng review PR #58)
- **Kế thừa:** [Bảng 4 — Thứ tự khóa Sprint 2](../ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md#4-bảng-4--thứ-tự-khóa-lock-order-toàn-cục-chống-deadlock--race-condition).
- **Áp dụng cho:** S3-05 (nạp ví), S3-07 (khiếu nại), S3-08 (bồi hoàn, điều chỉnh ví), S3-10 (đối soát), S3-11 (thống kê) và kiểm thử đồng thời S3-09.
- **Quyết định liên quan:** [nhật ký quyết định kỹ thuật Sprint 3](s3-quyet-dinh-ky-thuat.md) (D0–D15).

> **Tên bảng Sprint 3** lấy theo migration `V14`–`V15` của PR #56 (S3-03, chưa merge). Nếu PR #56 đổi tên bảng trước khi merge, cập nhật tài liệu này theo; thứ tự các bậc giữ nguyên.

## 1. Quyết định đã chốt

| # | Nội dung | Quyết định |
|---|---|---|
| Q1 | Migration Sprint 3 | Viết mới từ `V14__` trên nền `V1`–`V13` (D1). |
| Q2 | Vị trí khóa phiếu khiếu nại | Ví → gói → **phiếu** (D5). |
| Q3 | Thứ tự tin và ví | Giữ như Sprint 2: **ví `[4]` trước tin `[6]`** (D6). Luồng Sprint 3 không khóa tin. |
| Q4 | Hợp đồng API | `docs/sprint-3/openapi-sprint-3.yaml`. Không có `If-Match`, `/verified-loss`, `verify-topup` (D7–D8). |
| Q5 | Cổng thanh toán | Cổng mô phỏng qua `CongThanhToanPort` (D3). |
| Q6 | Mốc quá hạn | Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan` (D11). |
| Q7 | Loại bút toán | Bồi hoàn `hoan_tien`, điều chỉnh `dieu_chinh_admin` (D13). |
| Q8 | Idempotency | `ma_y_dinh` + `UNIQUE` trên từng bảng tài chính. Không dùng `yeu_cau_ghi` (D14). |
| Q9 | Bù vượt mức | Trả `409 VUOT_THIET_HAI_CHUA_BU`, không tự cắt số tiền (D15). |

## 2. Thứ tự phân cấp khóa dòng toàn cục (Sprint 1–3)

Mọi giao dịch ghi lấy khóa dòng (`SELECT ... FOR UPDATE`) theo chiều từ trên xuống. Use case không dùng bậc nào thì bỏ qua bậc đó và giữ nguyên thứ tự các bậc còn lại.

```text
[1]  se214.tai_khoan                ORDER BY id ASC FOR UPDATE (gom caller + chủ ví liên quan)
 ↓
[2]  se214.phien_xac_thuc           ORDER BY id ASC FOR UPDATE
 ↓
[3]  se214.yeu_cau_khoa_tai_khoan   ORDER BY id ASC FOR UPDATE
 ↓
[3a] se214.yeu_cau_nap_vi           FOR UPDATE                        ← S3
 ↓
[4]  se214.vi_dien_tu               FOR UPDATE
 ↓
[5]  se214.han_muc_thang            FOR UPDATE
 ↓
[6]  se214.tin_bat_dong_san         ORDER BY id ASC FOR UPDATE
 ↓
[7]  se214.anh_tin / anh_bang_chung ORDER BY id ASC FOR UPDATE
 ↓
[8]  se214.goi_day_tin              FOR UPDATE
 ↓
[8a] se214.khieu_nai_giao_dich      ORDER BY id ASC FOR UPDATE        ← S3
 ↓
[8b] se214.anh_khieu_nai            ORDER BY id ASC FOR UPDATE        ← S3
 ↓
[9]  se214.bao_cao_vi_pham / su_kien_vi_pham
```

**Không bao giờ `FOR UPDATE` (hoặc `FOR SHARE`) trên bảng chỉ ghi thêm.** `se214_runtime` chỉ có `SELECT, INSERT` trên `giao_dich_vi`, `lan_mua_goi`, `boi_hoan_dieu_chinh_vi`, `sai_lech_doi_soat`, `yeu_cau_ghi`, `nhat_ky_kiem_toan`. PostgreSQL yêu cầu quyền `UPDATE` cho `FOR UPDATE`/`FOR SHARE`, nên khóa các bảng này sẽ lỗi `42501` (xem `QuanTriRuntimeRole.java`). Không cấp thêm `UPDATE` vì sẽ phá bất biến chỉ ghi thêm của sổ.

**Giao dịch gốc** (`giao_dich_vi` được khiếu nại hoặc bù) chỉ đọc thường. Mọi thao tác trên một giao dịch gốc được tuần tự hóa bằng khóa `[1]` tài khoản chủ ví (mỗi giao dịch gốc thuộc đúng một ví, mỗi ví thuộc đúng một tài khoản) và khóa `[4]` ví khi ghi tiền.

**Chỉ chèn thêm ở cuối giao dịch:** bút toán mới trong `giao_dich_vi`, liên kết bù `boi_hoan_dieu_chinh_vi`, `sai_lech_doi_soat`, `nhat_ky_kiem_toan`. Khóa ngoại của các bảng này trỏ lên dòng cha đã được khóa trong cùng giao dịch, nên khóa `FOR KEY SHARE` do PostgreSQL tự lấy không chặn ngược lên bậc trên.

**Đối soát** (`phien_doi_soat`, `sai_lech_doi_soat`) nằm ngoài chuỗi khóa tiền. Xem UC-22.

## 3. Quy tắc chung

1. **Gom tài khoản trước.** Với use case liên quan nhiều tài khoản (Admin và chủ ví), đọc trước các khóa ngoại bất biến ở ngoài khóa (`giao_dich_vi.vi_id → vi_dien_tu.tai_khoan_id`), rồi gọi `CurrentPermissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(...)`. Hàm này sắp xếp ID bằng `MaTranQuyenSprint2.sapXepThuTuKhoaUuid` và khóa `[1]` trước mọi bậc khác.
2. **ID ví khác ID tài khoản.** `vi_dien_tu.id` sinh từ `md5('se214_vi_' || tai_khoan.id)`. Mọi kiểm tra "giao dịch thuộc người gửi" phải đi qua `vi_dien_tu.tai_khoan_id`.
3. **Không gọi dịch vụ ngoài trong lúc giữ khóa DB.** Gồm mọi hàm của `CongThanhToanPort` và Supabase Storage.
4. **Lấy mốc thời gian sau khi khóa xong.** Dùng `clock.instant()` của ứng dụng, không dùng `now()` hay `CURRENT_TIMESTAMP`.
5. **Khóa dòng cha trước khi đếm hoặc chèn trên tập rỗng.** Ví dụ: "tối đa một phiếu chờ cho mỗi giao dịch gốc" được tuần tự hóa nhờ khóa `[1]` chủ ví; partial unique index là lớp chặn cuối.
6. **Kiểm phần thiệt hại chưa bù trong vùng khóa, vượt thì từ chối.** Khi đang giữ `[1]` chủ ví: `phanChuaBu = mucThietHaiToiDa − tongDaBu`, trong đó `mucThietHaiToiDa` lấy theo D15 và `tongDaBu` là tổng các bút toán bù (`boi_hoan_dieu_chinh_vi.la_bu_thiet_hai = true`) liên kết cùng giao dịch gốc, gồm cả bồi hoàn (UC-23) và điều chỉnh cộng bù (UC-24). Chỉ chấp nhận khi `1 ≤ soTienBu ≤ phanChuaBu`. Nếu `soTienBu > phanChuaBu` thì trả **`409 VUOT_THIET_HAI_CHUA_BU`** và rollback. **Không tự cắt số tiền Admin nhập.**
7. **Idempotency theo `ma_y_dinh` của từng bảng** (D14). Tra replay ngay sau khi khóa `[1]`–`[2]`: cùng khóa và cùng dữ liệu băm thì trả lại kết quả cũ; cùng khóa khác dữ liệu thì trả `409`. Điều chỉnh ví tính phạm vi khóa theo Admin; quyết định khiếu nại so cả dữ liệu băm của quyết định.
8. **Không trả kết quả cũ khi quyền đã đổi.** Kiểm lại phiên và quyền ngay sau khi khóa `[1]`–`[2]`, kể cả ở nhánh phát lại.

## 4. Thứ tự khóa theo từng luồng ghi Sprint 3

### 4.1. Nạp ví

| Luồng | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **UC-10 Tạo yêu cầu nạp** (`POST /api/me/wallet/deposits`) | **TX1:** `[1]` chủ ví → `[2]` phiên → tra `UNIQUE (vi_id, ma_y_dinh)` trên `yeu_cau_nap_vi`. Đã có thì trả yêu cầu cũ (khác dữ liệu băm thì `409`). Chưa có thì chèn yêu cầu `cho_thanh_toan`, hạn = thời điểm tạo + 5 phút → commit. **Ngoài TX:** `CongThanhToanPort.taoHoacTraCuuPhienThanhToan` (lũy đẳng theo `maYeuCauNap`/`maYDinh`, có timeout). **TX2:** `[3a]` `yeu_cau_nap_vi FOR UPDATE` → đọc lại trạng thái và hạn → lưu mã phiên và URL thanh toán. | Mỗi `(vi_id, ma_y_dinh)` có một yêu cầu. Gửi lại cùng khóa khi yêu cầu còn `cho_thanh_toan`, còn hạn nhưng chưa có URL thì gọi lại cổng (lũy đẳng) rồi chạy TX2, nên mất phản hồi ở TX2 vẫn phục hồi được link. Không khóa ví vì chưa cộng tiền. |
| **Webhook xác nhận khoản thu** (`POST /api/payments/webhook/{providerCode}`) | **Ngoài TX:** `xacMinhNguonVaTraCuuKhoanThu` (chữ ký, nguồn, khoản thu tại cổng). **TX:** `[1]` chủ ví → `[3a]` `yeu_cau_nap_vi FOR UPDATE` → đã `thanh_cong` thì trả kết quả cũ → `[4]` ví → chèn bút toán `nap_tien` có `ma_thu_tien_cong` (`UNIQUE` từ `V4`) → cập nhật yêu cầu (`giao_dich_vi_id`, trạng thái, dấu quá hạn). | Cộng đúng 1 lần cho mỗi yêu cầu, kể cả webhook lặp hoặc đến muộn. Tài khoản bị khóa vẫn ghi khoản thu hợp lệ. Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan`. |
| **Worker phục hồi hạn 5 phút** (TS3-010) | Đọc danh sách yêu cầu `cho_thanh_toan` đã quá hạn (không khóa). Với từng yêu cầu: **ngoài TX:** `CongThanhToanPort.traCuuBangChungThuTien`. **TX:** `[1]` chủ ví → `[3a]` `yeu_cau_nap_vi FOR UPDATE` → kiểm lại còn `cho_thanh_toan`. Có bằng chứng thu thì `[4]` ví và ghi như webhook; không có thì đóng `da_huy` kèm `ly_do_dong_phien`. | Cùng thứ tự khóa với webhook nên không deadlock khi webhook và worker xử lý cùng một yêu cầu. Bên nào vào sau thấy trạng thái đã đổi và dừng. |

### 4.2. Khiếu nại

| Luồng | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **Tải ảnh khiếu nại** (`POST /api/complaint-images`) | Kiểm quyền → tra `UNIQUE (nguoi_tai_id, ma_y_dinh)` trên `anh_khieu_nai` (cùng khóa khác SHA-256 thì `409`). **TX1:** chèn ảnh `cho_tai` kèm khóa tệp → commit. **Ngoài TX:** Storage lưu tệp. **TX2:** `[8b]` `anh_khieu_nai FOR UPDATE` → `cho_tai` thành `tam`. Không còn `cho_tai` (đã bị dọn) thì xóa bù theo cách của ảnh bằng chứng S2 (PR #59): giữ hoặc ghi lại khóa tệp vào hàng chờ dọn trước khi xóa. | Tệp đã lên kho luôn có bản ghi giữ khóa tệp, trừ khi xóa bù đã chắc chắn xóa được tệp. |
| **UC-12 Gửi / gửi lại khiếu nại** (`POST /api/me/complaints`) | `[1]` người gửi → `[2]` phiên → tra replay `UNIQUE (nguoi_gui_id, ma_y_dinh)` trên `khieu_nai_giao_dich` (bắt buộc theo OpenAPI, TS3-016) → đọc giao dịch gốc (kiểm thuộc ví người gửi) → `[8a]` phiếu trước (khi gửi lại, bắt buộc `canCuBoSung`) → chèn phiếu mới `cho_giai_quyet` → `[8b]` ảnh `ORDER BY id FOR UPDATE`, kiểm lại vẫn `tam` và đúng người tải, gắn 1–5 ảnh (`tam` thành `da_gan`). | Tối đa một phiếu chờ cho mỗi giao dịch gốc. Ảnh cùng chủ, còn hạn, chưa bị gắn hay bị dọn. |
| **Worker dọn ảnh khiếu nại** | Đánh dấu ảnh `tam`/`cho_tai` chưa gắn phiếu và quá 1 giờ thành `cho_don` bằng một lệnh `UPDATE ... WHERE trang_thai IN ('tam','cho_tai') AND khieu_nai_id IS NULL` → **ngoài TX** xóa tệp → xóa hàng. | Tranh chấp với UC-12 trên `[8b]`: bên nào khóa hàng trước thì thắng. UC-12 kiểm lại `tam` sau khi khóa, worker chỉ đổi hàng chưa gắn phiếu. |

### 4.3. Bồi hoàn và điều chỉnh ví

| Luồng | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **UC-23 Quyết định khiếu nại / bồi hoàn** (`POST /api/admin/complaints/{complaintId}/decision`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → replay theo `ma_y_dinh_quyet_dinh` và dữ liệu băm của quyết định (cả chấp thuận lẫn từ chối; khác dữ liệu thì `409`) → đọc giao dịch gốc → `[4]` ví → `[8a]` `khieu_nai_giao_dich FOR UPDATE` (kiểm còn `cho_giai_quyet`) → kiểm phần chưa bù theo quy tắc 6 → chấp thuận thì chèn bút toán `hoan_tien`, `boi_hoan_dieu_chinh_vi` (`loai = 'boi_hoan'`), audit → cập nhật phiếu. Mọi thứ commit trong cùng một giao dịch. | Không bù vượt mức thiệt hại tối đa (`409 VUOT_THIET_HAI_CHUA_BU`). Hai Admin xử lý cùng lúc thì bên sau thấy phiếu không còn chờ. Không giảm thời hạn gói. |
| **UC-24 Điều chỉnh ví — thường** (`POST /api/admin/wallets/{accountId}/adjustments`) | `[1]` {Admin, chủ ví} → `[2]` phiên Admin → replay theo **(Admin, `ma_y_dinh`)**: cùng Admin, cùng khóa mà khác tài khoản đích hoặc khác dữ liệu thì `409` → `[4]` ví → kiểm số dư khi `tru` → chèn bút toán `dieu_chinh_admin`, `boi_hoan_dieu_chinh_vi` (`loai = 'dieu_chinh'`, `la_bu_thiet_hai = false`), audit. | Lý do là bắt buộc. Không để ví âm. Không dùng điều chỉnh làm thao tác rút tiền. |
| **UC-24 Điều chỉnh ví — cộng bù** (`laBuThietHai = true`) | Giống điều chỉnh thường, thêm: đọc giao dịch gốc (phải cùng ví) và kiểm phần chưa bù theo quy tắc 6 **trước** `[4]` ví. Liên kết bù ghi `la_bu_thiet_hai = true` và `giao_dich_goc_id`. | Dùng chung giới hạn bù với UC-23 nên tổng bù không vượt mức thiệt hại. |

### 4.4. Đối soát, thống kê

| Luồng | Thứ tự khóa và ghi | Bất biến được bảo vệ |
|---|---|---|
| **UC-22 Đối soát tự động 02:00** | Lấy lease `se214.job_lease` (V2, có fencing token) → **ngoài TX:** `CongThanhToanPort.layNguonThuTienDocLapTheoKy(tuLuc, denLuc)` → **TX đọc REPEATABLE READ:** chụp sổ nội bộ tại `mocChot` (theo `giao_dich_vi.thoi_diem_ghi_nhan`) → **TX ghi:** chèn `phien_doi_soat` (`loai_chay = 'tu_dong_02h'`) và `sai_lech_doi_soat` → xác nhận lease còn hiệu lực rồi mới công bố kết quả. | **Không khóa ví, không sửa tiền.** Nguồn `THIEU_NGUON` hoặc `LOI_KET_NOI_CONG` thì ghi có sai lệch, không báo khớp. Mỗi kỳ tối đa một phiên tự động. |
| **UC-22 Đối soát chạy tay** (`POST /api/admin/reconciliations/run`) | `[1]` Admin → `[2]` phiên Admin → replay theo `UNIQUE (nguoi_chay_id, ma_y_dinh)` của `phien_doi_soat` → chèn phiên `dang_chay` (`loai_chay = 'thu_cong'`) → commit → các bước nguồn, chụp sổ và ghi kết quả như job tự động (cập nhật `phien_doi_soat FOR UPDATE` khi xong). | Gửi lại cùng khóa trả về phiên cũ. Phiên chạy tay lưu riêng, không thay phiên tự động. Audit hành động chạy đối soát cần nới `ck_nhat_ky_doi_tuong` (D1). |
| **UC-19–21 Thống kê và giám sát** | Chỉ đọc, không khóa. Doanh thu gói theo `lan_mua_goi.thoi_diem_mua`; khoản bù theo `giao_dich_vi.thoi_diem_ghi_nhan`. | Hoàn nạp và điều chỉnh không liên quan lần mua thì không trừ vào doanh thu gói. Khoản bù khác kỳ giữ liên kết tới lần mua gốc. |

## 5. Kiểm chứng (đầu vào cho S3-09)

Chạy dưới quyền `se214_runtime` (như `QuanTriRuntimeRole`) để bắt lỗi `42501`.

| Ca | Thao tác đồng thời | Kỳ vọng |
|---|---|---|
| LO-01 | 2 Admin cùng quyết định một phiếu | Một bên thành công, một bên nhận lỗi xung đột. Tổng bù không vượt mức thiệt hại. |
| LO-02 | Bồi hoàn (UC-23) song song với điều chỉnh cộng bù (UC-24) trên cùng giao dịch gốc, tổng hai yêu cầu vượt phần chưa bù | Không deadlock. Bên vào sau nhận `409 VUOT_THIET_HAI_CHUA_BU`. |
| LO-03 | Webhook gửi lặp N lần cùng lúc, kèm worker phục hồi chạy cùng lúc | Ví chỉ được cộng 1 lần. Có đúng một bút toán với `ma_thu_tien_cong` đó. |
| LO-04 | Điều chỉnh trừ song song với mua gói trên cùng ví | Không deadlock. Số dư không âm. |
| LO-05 | Đối soát chạy trong lúc webhook đang ghi | Đối soát không chặn webhook. Kết quả đúng theo `mocChot`. |
| LO-06 | Gửi khiếu nại 2 lần song song trên cùng giao dịch gốc (khác `ma_y_dinh`) | Chỉ một phiếu chờ được tạo. |
| LO-07 | Gửi khiếu nại gắn ảnh trong lúc worker dọn ảnh chạy | Ảnh hoặc được gắn, hoặc bị dọn, không ở trạng thái lẫn. Phiếu không gắn ảnh đã bị dọn. |

## 6. Việc còn mở

- Đổi tên bảng trong tài liệu này nếu PR #56 đổi trước khi merge.
- `/verified-loss`, `verify-topup`, `If-Match` cho quyết định khiếu nại, Admin chỉnh mức thiệt hại (AC-13.3): danh sách nợ (D8).
