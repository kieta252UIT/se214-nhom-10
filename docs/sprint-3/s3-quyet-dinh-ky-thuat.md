# Nhật ký quyết định kỹ thuật Sprint 3

- **Ngày chốt:** 15/12/2026. Cập nhật 14:30 và 15:10 theo review PR #58 (Khánh). Bổ sung D16–D17 ngày 19/12/2026.
- **Người chốt:** Khoa Phạm
- **Phạm vi:** các điểm lệch giữa bộ tài liệu SE214 ngoài repo (`SE214_Documents`, bản 27–30/11), backlog Sprint 3 và repo `main` (`5cf6d45`), cùng PR #56/#57 (S3-03, S3-08) đang mở.

Mọi thành viên đọc bảng tóm tắt và mục **Việc cần làm** của task mình trước khi code tiếp.

## Tóm tắt

| # | Chủ đề | Quyết định | Ảnh hưởng tới |
|---|---|---|---|
| D0 | Nguồn đúng duy nhất | **Repo** là chuẩn cho code, API và test: Flyway `V1`–`V13`, `S3-01` (OpenAPI và DTO), `S3-02` (Port/Adapter cổng), `S3-04` (TP-S3, TSP-S3). Bộ `SE214_Documents` ngoài repo chỉ dùng để tham khảo quy tắc nghiệp vụ. **Không chép nguyên văn DDL hay endpoint từ đó.** | Mọi task |
| D1 | Migration Sprint 3 | **Viết mới từ `V14__`** trên nền `V1`–`V13`. PR #56 chia `V14` (nạp ví, khiếu nại, bồi hoàn và điều chỉnh) và `V15` (đối soát). Migration sau đó dùng số kế tiếp sau migration cuối trên `main`. Ba file nháp `V6`–`V8` ngoài repo **không dùng lại**. | S3-03, S3-13 |
| D2 | Điều kiện merge migration | Đạt danh sách kiểm tra ở mục D1–D2 chi tiết, có test nâng cấp từ `V13` có dữ liệu, Backend CI xanh. | S3-03 |
| D3 | Cổng thanh toán | **Cổng mô phỏng** (`app.payment.mode=mo_phong`). Không nối payOS thật trong Sprint 3. | S3-05, S3-10, S3-17, S3-19 |
| D4 | Tên cột liên quan cổng | **Tên trung tính theo DTO `S3-01`**: `ma_yeu_cau_nap`, `ma_phien_cong`, `ma_nha_cung_cap`, `ma_thu_tien_cong`, `la_mo_phong`. **Không** dùng `kenh_payos`, `ma_don_payos`, `ma_link_payos`, `khoan_thu_payos`. | S3-03, S3-05 |
| D5 | Thứ tự khóa phiếu khiếu nại | Ví → gói → **phiếu**. Giao dịch gốc chỉ đọc thường, không `FOR UPDATE` (xem D1, `s3-03-thu-tu-khoa.md`). | S3-05, S3-07, S3-08, S3-09 |
| D6 | Thứ tự tin và ví | Giữ như Sprint 2: **ví trước tin**. | Mọi luồng ghi |
| D7 | Hợp đồng API | Theo `docs/sprint-3/openapi-sprint-3.yaml` (18 đường dẫn). Không dùng đường dẫn trong `api-specification-sprint-3.md` hay `tich-hop-frontend-sprint-3.md` ngoài repo. | Mọi task UI và API |
| D8 | Endpoint và cơ chế ngoài phạm vi | `/verified-loss`, `verify-topup` ("Xác minh lại khoản thu"), `ETag`/`If-Match` (`428`/`412`) trên quyết định khiếu nại, và **Admin chỉnh/hạ mức thiệt hại đã xác minh (AC-13.3)** không có trong `S3-01`. Chuyển sang danh sách nợ. Muốn thêm thì phải sửa OpenAPI và DTO trước. | S3-08, S3-10, S3-19 |
| D9 | Popup "Điều chỉnh ví" | Component dùng chung `DieuChinhViModal`, do **Khánh** làm trong **S3-08** (PR #62, đã gắn ở `UserManagementPage` và `ComplaintResolutionPage`). S3-10 (đối soát, Khoa Phạm) dùng lại. | S3-08, S3-10 |
| D10 | Bucket ảnh | Đưa cấu hình bucket riêng tư `anh-bang-chung` (commit S2-06 `6cfa85d`, chưa vào `main`) vào `main` qua PR riêng. Ảnh khiếu nại Sprint 3 (`anh_khieu_nai`) **dùng chung bucket này, khác tiền tố** (`complaints/`), để chỉ cấu hình một lần. | Supabase local, S2-06, S3-07 |
| D11 | Mốc quá hạn 5 phút | **Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan`**. Thanh toán đúng lúc `hanThanhToan` vẫn trong hạn. Theo code `S3-02` và `TS3-007`. | S3-03, S3-05, S3-06 |
| D12 | Viết hoa enum trạng thái nguồn đối soát | **Giữ nguyên hai kiểu, có chủ đích:** API JSON và cột `phien_doi_soat.trang_thai_nguon_cong` dùng **VIẾT HOA** (`SAN_SANG`…); file xuất (`NguonDoiSoatXuatJson`) dùng mã viết thường (`san_sang`…). Không sửa. | S3-10, S3-12 |
| D13 | Loại bút toán `giao_dich_vi.loai` | Bồi hoàn ghi **`hoan_tien`**, điều chỉnh ghi **`dieu_chinh_admin`**. Không ghi mới `boi_hoan`/`dieu_chinh` vào `giao_dich_vi.loai`. Cột `boi_hoan_dieu_chinh_vi.loai` (`boi_hoan`/`dieu_chinh`) là loại xử lý của bảng liên kết, không phải loại bút toán. | S3-07, S3-08, S3-10, S3-11 |
| D14 | Idempotency | **`ma_y_dinh` + `UNIQUE` trên từng bảng tài chính**, giống cách V4 (QD-S2-03) và PR #56/#57: `yeu_cau_nap_vi (vi_id, ma_y_dinh)`, `khieu_nai_giao_dich (nguoi_gui_id, ma_y_dinh)`, quyết định khiếu nại theo `ma_y_dinh_quyet_dinh` + dữ liệu băm của quyết định, `anh_khieu_nai (nguoi_tai_id, ma_y_dinh)`, điều chỉnh ví theo **(Admin, `ma_y_dinh`)**, `phien_doi_soat (nguoi_chay_id, ma_y_dinh)`. **Không dùng `yeu_cau_ghi`** cho luồng Sprint 3, nên không cần nới CHECK của `yeu_cau_ghi`. | S3-03, S3-05, S3-07, S3-08, S3-10 |
| D15 | Mức thiệt hại và bù vượt | Khi chưa có `/verified-loss`, **mức thiệt hại tối đa = số tiền của giao dịch gốc** (khớp TS3-018, TS3-026, PR #57). `QuyetDinhKhieuNaiRequest` chỉ có `quyetDinh`, `soTienBuVnd`, `lyDo`; `thietHaiXacMinhToiDaVnd` chỉ có trong response `ChiTietKhieuNaiResponse`. Bù vượt phần chưa bù thì trả **`409 VUOT_THIET_HAI_CHUA_BU`**, không tự cắt số tiền. | S3-07, S3-08, S3-09 |
| D16 | Biên 24 giờ gửi báo cáo vi phạm (TS2-02, [Nợ S2 - P6]) | **Cửa sổ đóng `[t − 24h, t]`**: báo cáo đúng 24h00m00s trước vẫn tính, 24h00m01s không tính. Giữ nguyên mã; sửa câu kỳ vọng của TS2-02 và KV-BC-02 (c). | S2-12, hồi quy S2 |
| D17 | Báo giá lại khi giá gói đổi (TS2-12, [Nợ S2 - P6]) | **Không áp dụng trong phạm vi đồ án**: giá gói cố định `49.000`/`179.000` theo `AC-11.6`. Bỏ biến thể "giá đổi" khỏi TS2-12. Muốn đổi giá phải mở yêu cầu mới. | S2-16, hồi quy S2 |

Chi tiết thứ tự khóa: [s3-03-thu-tu-khoa.md](s3-03-thu-tu-khoa.md).

## Chi tiết

### D0. Vì sao bộ tài liệu ngoài repo không còn là chuẩn

Bộ `SE214_Documents` được lập trước khi merge `S3-01`, `S3-02`, `S3-04` và trước PR `#55` (`V12`, `V13`). Nó giả định thứ tự Flyway Sprint 2 khác với repo (`V2` = audit/replay, `V4` = ví…), gắn cứng payOS, dùng đường dẫn API và kiểu dữ liệu khác `S3-01` (VND dạng chuỗi, lọc kỳ `tu`/`den` ISO-8601), và có TSP 23 ca thay vì 36 ca. Dùng các tài liệu đó để viết code sẽ không biên dịch được hoặc không khớp DTO.

### D1–D2. Migration Sprint 3

**Các lỗi đã xác minh trong bản nháp `V6`–`V8` (không được lặp lại ở `V14+`):**

| Lỗi | Chi tiết | Cách đúng |
|---|---|---|
| Khóa ngoại sai cột | `V7` nháp khai `FOREIGN KEY (nguoi_gui_id, giao_dich_goc_id) REFERENCES giao_dich_vi(vi_id, id)`. `nguoi_gui_id` là ID tài khoản, còn `V4` sinh `vi_dien_tu.id` từ `md5('se214_vi_' \|\| tai_khoan.id)`, nên ID ví khác ID tài khoản. | Thêm `UNIQUE (id, tai_khoan_id)` trên `vi_dien_tu` và `UNIQUE (vi_id, id)` trên `giao_dich_vi`, rồi khóa ngoại kép qua `vi_id` (PR #56 đã làm). |
| Sai tên cột thời gian | Tài liệu dùng `giao_dich_vi.tao_luc`, `lan_mua_goi.tao_luc`. | Tên thật: `giao_dich_vi.thoi_diem_ghi_nhan`, `lan_mua_goi.thoi_diem_mua`. |
| Không nới CHECK audit | `V3` đóng cứng `ck_nhat_ky_hanh_dong`, `ck_nhat_ky_ly_do` và `ck_nhat_ky_doi_tuong` (`tin_id IS NOT NULL OR tai_khoan_muc_tieu_id IS NOT NULL`). | Nới `ck_nhat_ky_hanh_dong`, `ck_nhat_ky_ly_do` cho hành động Sprint 3 (PR #56 đã làm). **Nới thêm `ck_nhat_ky_doi_tuong`** để audit hành động chạy đối soát (không có `tin_id` hay `tai_khoan_muc_tieu_id`) không lỗi `23514` (PR #56 còn thiếu). |
| Thiếu GRANT | Không có quyền cho runtime role. | Cập nhật `backend/scripts/database/cap-quyen-runtime.sql` cho `se214_runtime` trên mọi bảng `V14+` (và sequence nếu có; repo sinh UUID ở backend nên thường không có). Bảng chỉ ghi thêm chỉ cấp `SELECT, INSERT` và **không được `FOR UPDATE`** (lỗi `42501`). |
| Thiếu cột theo DTO `S3-01` | Phiếu thiếu `can_cu_bo_sung`. Ảnh thiếu `ten_tep_goc`, trạng thái `cho_tai`, SHA-256 cho idempotency. Phiên đối soát thiếu các tổng (`tongSoDuDauKyVnd`, `tongNapTrongKyVnd`, `tongHoanTrongKyVnd`, `tongDieuChinhRongVnd`, `tongMuaGoiTrongKyVnd`, `tongSoDuCuoiKyVnd`, `tongThuCongVnd`), `trangThaiNguonCong`, `lyDoThieuNguon`, `laMoPhong`, `checksumNguonCong`. | Đối chiếu từng field của `ChiTietKhieuNaiResponse`, `KhieuNaiItemResponse`, `AnhBangChungKhieuNaiResponse`, `ChiTietPhienDoiSoatResponse`, `PhienDoiSoatTomTatResponse`. |
| Mốc quá hạn `>=` | `V6` nháp: `thu_luc >= han_thanh_toan`. | Theo D11: `>`. |

**Danh sách kiểm tra trước khi merge `V14+`:**

- [ ] Đánh số từ `V14__`.
- [ ] Khóa ngoại đi qua `vi_dien_tu` như bảng trên.
- [ ] Đủ cột theo DTO `S3-01`/`S3-02`, tên trung tính theo D4.
- [ ] Nới `ck_nhat_ky_hanh_dong`, `ck_nhat_ky_ly_do`, **`ck_nhat_ky_doi_tuong`**.
- [ ] Idempotency theo D14 (`ma_y_dinh` + `UNIQUE` trên từng bảng).
- [ ] GRANT cho `se214_runtime` trong `cap-quyen-runtime.sql`. Bảng chỉ ghi thêm không có `UPDATE`.
- [ ] `FlywayMigrationTests`: nâng từ `V13` có dữ liệu mẫu (ví, bút toán, lần mua gói, báo cáo) lên `V14+` trên PostgreSQL 17.
- [ ] Backend CI xanh.

### D3–D4. Cổng thanh toán và tên cột

- `CongThanhToanMoPhongAdapter` là adapter mặc định, giao diện hiện nhãn **[MÔ PHỎNG]** (OPEN-01 chưa chốt).
- `giao_dich_vi.ma_thu_tien_cong` đã có `UNIQUE` từ `V4`. Dùng lại làm khóa chống cộng tiền hai lần.
- Báo cáo AC/NFR và hồ sơ SE113 ghi rõ: *"Cổng thanh toán chạy chế độ mô phỏng (OPEN-01 chưa chốt)."*
- Không đổi chế độ mặc định khỏi `mo_phong`. Test S3-06 và S3-09 dựa trên kịch bản giả lập.

### D5–D6. Thứ tự khóa

- **D5:** chọn theo tài liệu thiết kế CSDL. Đã sửa cả ghi chú cũ "Giao dịch gốc → Phiếu → Ví" trong TP-S3 và trong mô tả endpoint quyết định khiếu nại của `openapi-sprint-3.yaml`.
- **Giao dịch gốc không `FOR UPDATE`:** `se214_runtime` chỉ có `SELECT, INSERT` trên `giao_dich_vi`; `FOR UPDATE` cần quyền `UPDATE` nên sẽ lỗi `42501`. Mọi thao tác trên cùng giao dịch gốc được tuần tự hóa nhờ khóa `[1]` chủ ví và `[4]` ví.
- **D6:** code mua gói Sprint 2 khóa ví `[4]` rồi mới khóa tin `[6]`. Luồng Sprint 3 không khóa tin.

### D7–D8. Đối chiếu hợp đồng API

| Ngoài repo — **không dùng** | Repo `S3-01` — **dùng** |
|---|---|
| `/api/me/wallet/topups`, `/topups/{napId}` | `/api/me/wallet/deposits`, `/deposits/{depositId}` |
| `POST /api/payments/payos/webhook` | `POST /api/payments/webhook/{providerCode}` |
| `/api/complaint-evidence` (field `tep`) | `/api/complaint-images` (field `file`, bắt buộc `Idempotency-Key`) |
| Gửi lại khiếu nại chỉ cần `phieuTruocId` + `lyDo` | Bắt buộc `phieuTruocId` + `canCuBoSung` + `anhBangChungIds` (`GuiKhieuNaiRequest`) |
| Quyết định khiếu nại có `ETag`/`If-Match` | Không có (D8) |
| `/api/admin/wallet/transactions/{id}/verified-loss` | Không có (D8). Request quyết định chỉ có `quyetDinh`, `soTienBuVnd`, `lyDo`. Mức thiệt hại tối đa theo D15, trả trong `ChiTietKhieuNaiResponse.thietHaiXacMinhToiDaVnd` |
| `POST /api/admin/accounts/{id}/wallet/adjustments` (`chieu = tang/giam`) | `GET/POST /api/admin/wallets/{accountId}/adjustments` (`chieuBienDong = cong/tru`, `laBuThietHai`, `giaoDichGocId`) |
| `POST /api/admin/reconciliations` (`202`), `/discrepancies`, `/verify-topup` | `POST /api/admin/reconciliations/run`, `GET /reconciliations`, `GET /{id}`, `GET /{id}/export` |
| `/statistics/revenue/compensations`, `/statistics/operations`, `/monitoring` | `/statistics/revenue` (có `truyVetBoiHoanLienQuanGoi`), `/statistics/listings`, `/monitoring/overview` |
| VND dạng chuỗi, lọc kỳ `tu`/`den` ISO-8601 | VND dạng `int64`, lọc kỳ `tuNgay`/`denNgay` (`LocalDate`). Riêng file xuất đối soát dùng chuỗi. |

Type TypeScript: `frontend/src/types/adminFinance.ts`, `frontend/src/types/wallet.ts`, `frontend/src/types/complaint.ts`.

### D9. Component "Điều chỉnh ví"

- **Người làm:** **Khánh**, trong **S3-08** (UI Admin khiếu nại, bồi hoàn và điều chỉnh ví), đúng phạm vi backlog.
- **Vị trí:** `frontend/src/components/admin/DieuChinhViModal.tsx` (đã có trong PR #62).
- **Props (`DieuChinhViModalProps`):** `accountId`, `accountEmail?`, `accountName?`, `defaultGiaoDichGocId?`, `defaultLaBuThietHai?`, `defaultReason?`, `onClose`, `onAdjusted?` (nhận `DieuChinhViResponse`).
- **Hai chế độ:** điều chỉnh thường (`cong`/`tru`, số tiền, lý do bắt buộc) và cộng bù (cố định `cong`, `laBuThietHai = true`, gắn giao dịch gốc).
- **API:** `POST /api/admin/wallets/{accountId}/adjustments`. Mỗi lần mở popup tạo khóa ý định mới bằng `generateAdminFinanceIntentKey()` trong `frontend/src/services/adminFinanceService.ts`. Lỗi `409 VUOT_THIET_HAI_CHUA_BU` hiển thị phần còn được bù.
- **Dùng ở:** `UserManagementPage` (`/admin/tai-khoan`) và `ComplaintResolutionPage` (đã gắn trong PR #62), `ReconciliationPage` (S3-10).
- **S3-10** gắn nút mở popup sau khi PR #62 merge, truyền `defaultGiaoDichGocId` và `defaultLaBuThietHai` từ dòng sai lệch.

### D12. Viết hoa enum trạng thái nguồn

Hai kiểu viết là **có chủ đích**, không phải lỗi. Mỗi kiểu đã thống nhất ở mọi chỗ:

| Chỗ | File xuất (`NguonDoiSoatXuatJson`) | API phiên đối soát (`PhienDoiSoatTomTatResponse`, `ChiTietPhienDoiSoatResponse`) |
|---|---|---|
| OpenAPI | dòng 1657: `[san_sang, thieu_nguon, loi_ket_noi_cong]` | dòng 1539, 1577: `[SAN_SANG, THIEU_NGUON, LOI_KET_NOI_CONG]` |
| Java | `XuatNguonDoiSoatDocLapAdapter` ghi `trangThaiNguon().getMa()` | tên enum `TrangThaiNguonDoiSoat` |
| TypeScript (`adminFinance.ts`) | `"san_sang" \| "thieu_nguon" \| "loi_ket_noi_cong"` | `TrangThaiNguonCong = "SAN_SANG" \| …` |
| DB (PR #56) | — | `phien_doi_soat.trang_thai_nguon_cong` viết hoa |
| Test | `OpenApiSprint3ContractTest` khẳng định `"thieu_nguon"` | — |

- **Không đổi bên nào.** Muốn đổi thì phải sửa code, OpenAPI, type TS và contract test trong cùng một PR.

### D13–D15. Bút toán, idempotency, mức thiệt hại

- **D13:** `V4` cho phép cả `hoan_tien`/`dieu_chinh_admin` và `boi_hoan`/`dieu_chinh` trong `giao_dich_vi.loai`. `S3-01`, `TSP-S3` và PR #57 (`DieuChinhViService.LOAI_GIAO_DICH = "dieu_chinh_admin"`) dùng cặp đầu. Phân biệt bồi hoàn với điều chỉnh cộng bù bằng bảng liên kết `boi_hoan_dieu_chinh_vi`.
- **D14:** gửi lại cùng `Idempotency-Key` và cùng dữ liệu băm thì trả lại kết quả cũ; khác dữ liệu thì `409`. Phạm vi khóa:
  - **Điều chỉnh ví (UC-24):** theo **Admin** thực hiện, không theo ví. Cùng Admin, cùng khóa mà khác tài khoản đích hoặc khác dữ liệu thì `409` (góp ý PR #57). Không dựa riêng vào `UNIQUE (vi_id, loai, ma_y_dinh)` của `giao_dich_vi`, vì hai tài khoản khác nhau sẽ lọt qua.
  - **Quyết định khiếu nại (UC-23):** lưu và so **dữ liệu băm của quyết định** cùng `ma_y_dinh_quyet_dinh`, cho cả `da_chap_thuan` và `da_tu_choi` (góp ý PR #56: V14 hiện mới có `du_lieu_bam` cho lúc gửi khiếu nại).
  - **Tạo yêu cầu nạp (UC-10):** nếu yêu cầu cũ còn `cho_thanh_toan`, còn hạn mà chưa có URL thanh toán thì gọi lại cổng (lũy đẳng) để phục hồi link.
- **D15:** `phanChuaBu = mucThietHaiToiDa − tongDaBu`, tính khi đang giữ khóa `[1]` chủ ví; `tongDaBu` gồm mọi bút toán bù liên kết cùng giao dịch gốc (bồi hoàn và điều chỉnh cộng bù). Chỉ chấp nhận `1 ≤ soTienBuVnd ≤ phanChuaBu`.

### D16–D17. Hai điểm lệch của [Nợ S2 - P6]

- **Ngày chốt:** 19/12/2026 · **Người chốt:** Khoa Phạm (phương án A: giữ nguyên mã production, cập nhật đặc tả/tài liệu và bổ sung 2 ca test biên đúng `24h00m00s`).
- **D16 (TS2-02 — biên 24 giờ):** Mã, SQL, Bảng 4.3 của ma trận Sprint 2 và unit test đều dùng cửa sổ đóng `[t − 24h, t]`; chỉ câu trong TSP-S2 ngoài repo viết ngược. Bổ sung 2 ca test biên `24h00m00s` (API in-memory và PostgreSQL thật) để lấp chỗ trống.
- **D17 (TS2-12 — báo giá lại khi giá gói đổi):** Nguyên văn tiêu chí nghiệm thu (`tieu-chi-nghiem-thu.md:75-76`):
  - **AC-11.5:** "Hai lần mua đồng thời không âm ví/không tạo hai gói chưa kết thúc; cùng ý định mua chỉ trừ một lần; mua mới có xác nhận cộng dồn mới tăng thêm."
  - **AC-11.6:** "Gói còn 7 ngày mua 30 ngày cộng thành thời lượng tương ứng; giá 49.000/179.000 không bị áp bội 10.000."
  - Không có yêu cầu đổi giá hay báo giá lại; hệ thống gắn cứng giá gói ở 5 vị trí và schema `MuaGoi` chỉ có `maGoi`, `maYDinh`, `dongYCongDon`.

| Chủ đề | Nguồn dẫn chứng trên `origin/main` | Nội dung |
|---|---|---|
| D16 | `backend/src/main/java/com/realestates/backend/report/domain/QuyTacGuiBaoCaoViPham.java:54` | `!guiLuc.isBefore(mocBatDau) && !guiLuc.isAfter(mocHienTai)` |
| D16 | `backend/src/main/java/com/realestates/backend/report/infrastructure/PostgreSqlBaoCaoViPhamRepository.java:66-72` | `AND gui_luc >= ? AND gui_luc <= ?` |
| D16 | `docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md:224` | Bảng 4.3 (UC-09): đếm trong `[mocHienTai - 24h, mocHienTai]` |
| D16 | `backend/src/test/java/com/realestates/backend/unit/GuiBaoCaoViPhamUnitTest.java:95-96` | Đúng `t0 − 24h00m00s` → `isTrue()` |
| D16 | `backend/src/test/java/com/realestates/backend/report/GuiBaoCaoViPhamApiTests.java:524-537` | Trước đây chỉ kiểm `24h00m01s`; nay thêm ca biên đúng `24h00m00s` |
| D16 | `backend/src/test/java/com/realestates/backend/integration/PostgreSqlGuiBaoCaoTests.java:445-507` | `demLaiBien24GioSauKhiChoKhoaTin` gửi tại `T0 + 1s`; nay thêm ca biên đúng `T0 − 24h` |
| D17 | `backend/src/main/java/com/realestates/backend/wallet/domain/LoaiGoiDayTin.java:7-8` | Enum giá cố định `49000` và `179000` |
| D17 | `backend/src/main/resources/db/migration/V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql:101, 105-106` | `CHECK (gia_da_mua IN (49000, 179000))` |
| D17 | `backend/src/main/java/com/realestates/backend/wallet/infrastructure/PostgreSqlDoiSoatRepository.java:131-132` | SQL đối soát suy thời lượng từ giá `49000`/`179000` |
| D17 | `frontend/src/pages/user/MyPropertiesPage.tsx:472-480` | Giá hiển thị gắn cứng `49000`/`179000` |
| D17 | `frontend/src/pages/user/WalletPage.tsx:562-570` | Giá hiển thị gắn cứng `49000`/`179000` |
| D17 | `docs/ban-giao/p8/03_Hop-dong-va-SQL/openapi-sprint-2.yaml:1353-1371` | Schema `MuaGoi` chỉ có `maGoi`, `maYDinh`, `dongYCongDon` |

## Tài liệu trong repo đã sửa cùng đợt

| File | Sửa |
|---|---|
| `docs/sprint-3/s3-01-hop-dong-openapi-va-dto.md` | `V12+` → `V14+` |
| `docs/sprint-3/s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md` | `V1..V11` → `V1..V13` |
| `docs/sprint-3/openapi-sprint-3.yaml` | Mô tả endpoint quyết định khiếu nại: thứ tự khóa theo D5, vượt phần chưa bù trả `409` (chỉ sửa `description`) |
| `docs/kiem-thu/test-plan-sprint-3.md` | `V1..V11`/`V12+` → `V1..V13`/`V14+`; thứ tự khóa theo D5 |
| `scripts/nfr/README.md`, `scripts/nfr/seed-nfr-sprint-3.sql` | Chú thích phiên bản Flyway `V1..V13` / `V14+` |
| `docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md` | Thêm trạng thái `cho_tai` của `anh_bang_chung` (`V13`) |
| `docs/kiem-thu/du-lieu-ky-vong-bao-cao-vi-pham-canh-tranh-s2.md` | Đợt 19/12/2026: cập nhật KV-BC-02 (c) và mục 9 điểm 1 theo D16 (cửa sổ đóng `[t0 − 24 giờ, t0]`) |
| `docs/ban-giao/p8/01_Tai-lieu/06_Kiem-thu/s2-18-ho-so-se113.md` | Đợt 19/12/2026: cập nhật trạng thái P6 theo D16, D17 và dẫn chiếu PR bổ sung 2 ca test biên 24h00m00s |

Chưa sửa: tên người phụ trách trong `s3-01-hop-dong-openapi-va-dto.md` (dòng 15, 24–29) và `test-plan-sprint-3.md` (dòng 54). Cập nhật khi chốt hồ sơ SE113.

## Việc cần làm theo task

| Task | Việc |
|---|---|
| S3-03 Migration (PR #56) | Theo D1–D2, D4, D14. **Bổ sung nới `ck_nhat_ky_doi_tuong`** và cột dữ liệu băm của quyết định khiếu nại. Không dùng lại file nháp `V6`–`V8`. |
| S3-05 Nạp ví (API, callback, worker) | Thứ tự khóa mục 4.1 trong `s3-03-thu-tu-khoa.md`. Quá hạn theo D11. Chế độ `mo_phong`. |
| S3-05 UI nạp ví | `/api/me/wallet/deposits`. Giữ nhãn [MÔ PHỎNG] theo `ThongTinNhaCungCapCong`. |
| S3-07 Khiếu nại (API, ảnh) | Mục 4.2. Ảnh khiếu nại dùng chung bucket `anh-bang-chung`, tiền tố `complaints/` (D10). |
| S3-08 API bồi hoàn, điều chỉnh (PR #57) | Mục 4.3. Không `FOR UPDATE` trên giao dịch gốc. Vượt phần chưa bù trả `409` (D15). Loại bút toán theo D13. Điều chỉnh ví replay theo (Admin, `ma_y_dinh`); quyết định khiếu nại so dữ liệu băm của quyết định (D14). |
| S3-08 UI Admin (Khánh, PR #62) | `DieuChinhViModal` theo D9. |
| S3-09 Kiểm thử đồng thời | Ca LO-01 → LO-07 trong `s3-03-thu-tu-khoa.md`, chạy dưới quyền `se214_runtime`. |
| S3-10 Đối soát (API, UI) | Mục 4.4. Đường dẫn theo D7. Không làm `verify-topup` (D8). Dùng lại `DieuChinhViModal`. Giữ kiểu viết enum theo D12. |
| S3-11 Thống kê | Đường dẫn theo D7. Doanh thu theo D13. |
| S3-13 Chốt RC | Dry-run Flyway `V1`–`V14+`. Chế độ cổng `mo_phong`. |
| S3-17, S3-19 Báo cáo | Ghi chế độ mô phỏng (D3). Ghi D8 vào danh sách nợ kỹ thuật. |
