# Nhật ký quyết định kỹ thuật Sprint 3

- **Ngày chốt:** 15/12/2026 (cập nhật 03:30 sau rà soát độ lệch tài liệu và repo)
- **Người chốt:** Khoa Phạm
- **Phạm vi:** các điểm lệch giữa bộ tài liệu ngoài repo (`Desktop\Documents`, bản 27–30/11), backlog trong Notion và repo `main` (`5cf6d45`).

Mọi thành viên đọc bảng tóm tắt và mục **Việc cần làm** của task mình trước khi code tiếp.

## Tóm tắt

| # | Chủ đề | Quyết định | Ảnh hưởng tới |
|---|---|---|---|
| D0 | Nguồn đúng duy nhất | **Repo** là chuẩn cho code, API và test: Flyway `V1`–`V13`, `S3-01` (OpenAPI và DTO), `S3-02` (Port/Adapter cổng), `S3-04` (TP-S3, TSP-S3). Bộ `Desktop\Documents` chỉ dùng để tham khảo quy tắc nghiệp vụ. **Không chép nguyên văn DDL hay endpoint từ đó.** | Mọi task |
| D1 | Migration Sprint 3 | **Viết mới từ `V14__`** trên nền `V1`–`V13`. Gợi ý chia: `V14` nạp ví, `V15` khiếu nại, bồi hoàn và điều chỉnh, `V16` đối soát cùng phần nới audit và replay. Ba file nháp `V6`–`V8` trên Desktop **không dùng lại**, vì có lỗi khóa ngoại, thiếu cột, thiếu nới CHECK và thiếu GRANT (xem D1 chi tiết). | S3-03, S3-13 |
| D2 | Điều kiện merge migration | Đạt đủ danh sách kiểm tra ở mục D1–D2 chi tiết, có test nâng cấp từ `V13` có dữ liệu, và Backend CI xanh. | S3-03 |
| D3 | Cổng thanh toán | **Cổng mô phỏng** (`app.payment.mode=mo_phong`). Không nối payOS thật trong Sprint 3. | S3-05, S3-10, S3-17, S3-19 |
| D4 | Tên cột liên quan cổng | **Tên trung tính theo DTO `S3-01`**: `ma_yeu_cau_nap`, `ma_phien_cong`, `ma_nha_cung_cap`, `ma_thu_tien_cong`, `la_mo_phong`. **Không** dùng `kenh_payos`, `ma_don_payos`, `ma_link_payos`, `khoan_thu_payos`. | S3-03, S3-05 |
| D5 | Thứ tự khóa phiếu khiếu nại | Giao dịch gốc → ví → gói → **phiếu**. | S3-05, S3-07, S3-08, S3-09 |
| D6 | Thứ tự tin và ví | Giữ như Sprint 2: **ví trước tin**. | Mọi luồng ghi |
| D7 | Hợp đồng API | Theo `docs/sprint-3/openapi-sprint-3.yaml` (18 đường dẫn). Không dùng đường dẫn trong `api-specification-sprint-3.md` hay `tich-hop-frontend-sprint-3.md` ngoài repo. | Mọi task UI và API |
| D8 | Endpoint và cơ chế ngoài phạm vi | `/verified-loss`, `verify-topup` ("Xác minh lại khoản thu") và `ETag`/`If-Match` (`428`/`412`) trên quyết định khiếu nại **không có trong `S3-01`**. Chuyển sang danh sách nợ. Muốn thêm thì phải sửa OpenAPI và DTO trước. | S3-08, S3-10, S3-19 |
| D9 | Popup "Điều chỉnh ví" | Một component dùng chung, do **Khoa Phạm** làm trong S3-10. S3-08 mở lại component này. | S3-08, S3-10 |
| D10 | Bucket ảnh bằng chứng | Đưa cấu hình bucket `anh-bang-chung` (commit S2-06 `6cfa85d`, chưa vào `main`) vào `main` qua PR riêng. | Supabase local, S2-06 |
| D11 | Mốc quá hạn 5 phút | **Quá hạn khi `thoiDiemThanhToanTaiCong > hanThanhToan`**. Thanh toán đúng lúc `hanThanhToan` vẫn tính là trong hạn. Theo code `S3-02` và `TS3-007`; không theo `>=` của bản nháp `V6`. | S3-03, S3-05, S3-06 |
| D12 | Viết hoa enum trạng thái nguồn đối soát | **Giữ nguyên hai kiểu, có chủ đích:** API JSON dùng tên enum **VIẾT HOA** (`SAN_SANG`, `THIEU_NGUON`, `LOI_KET_NOI_CONG`); file xuất nguồn đối soát (`NguonDoiSoatXuatJson`) dùng mã lưu DB **viết thường** (`san_sang`, `thieu_nguon`, `loi_ket_noi_cong`). Không sửa. | S3-10, S3-12 |
| D13 | Giá trị `giao_dich_vi.loai` cho Sprint 3 | Bồi hoàn ghi **`hoan_tien`**, điều chỉnh ghi **`dieu_chinh_admin`**. Không dùng `boi_hoan` và `dieu_chinh` (vẫn để trong CHECK của `V4` cho tương thích, không ghi mới). | S3-07, S3-08, S3-10, S3-11 |

Chi tiết thứ tự khóa: [s3-03-thu-tu-khoa.md](s3-03-thu-tu-khoa.md).

## Chi tiết

### D0. Vì sao bộ tài liệu ngoài repo không còn là chuẩn

Bộ `Desktop\Documents` được lập trước khi merge `S3-01`, `S3-02`, `S3-04` và trước PR `#55` (`V12`, `V13`). Nó giả định thứ tự Flyway Sprint 2 khác với repo (`V2` = audit/replay, `V4` = ví…), gắn cứng payOS, dùng đường dẫn API và kiểu dữ liệu khác `S3-01` (VND dạng chuỗi, lọc kỳ `tu`/`den` ISO-8601), và có TSP 23 ca thay vì 36 ca. Dùng các tài liệu đó để viết code sẽ không biên dịch được hoặc không khớp DTO.

### D1–D2. Migration Sprint 3

**Các lỗi đã xác minh trong bản nháp `V6`–`V8` (không được lặp lại ở `V14+`):**

| Lỗi | Chi tiết | Cách đúng |
|---|---|---|
| Khóa ngoại sai cột | `V7` nháp khai `FOREIGN KEY (nguoi_gui_id, giao_dich_goc_id) REFERENCES giao_dich_vi(vi_id, id)`. `nguoi_gui_id` là ID tài khoản, còn `V4` sinh `vi_dien_tu.id` từ `md5('se214_vi_' \|\| tai_khoan.id)`, nên ID ví khác ID tài khoản. | Thêm cột `vi_id` vào phiếu. Thêm `UNIQUE (id, tai_khoan_id)` trên `vi_dien_tu` và `UNIQUE (vi_id, id)` trên `giao_dich_vi`. Khóa ngoại kép `(vi_id, nguoi_gui_id) → vi_dien_tu(id, tai_khoan_id)` và `(vi_id, giao_dich_goc_id) → giao_dich_vi(vi_id, id)`. |
| Sai tên cột thời gian | Tài liệu dùng `giao_dich_vi.tao_luc`, `lan_mua_goi.tao_luc`. | Tên thật: `giao_dich_vi.thoi_diem_ghi_nhan`, `lan_mua_goi.thoi_diem_mua`. |
| Không nới CHECK audit và replay | `V3` đóng cứng `ck_nhat_ky_hanh_dong`, `ck_nhat_ky_ly_do`, `ck_yeu_cau_loai_thao_tac`, `ck_yeu_cau_ket_qua_theo_nhom`. | `ALTER TABLE ... DROP/ADD CONSTRAINT` để thêm hành động và loại thao tác Sprint 3 (nạp ví, khiếu nại, quyết định khiếu nại, điều chỉnh ví, chạy đối soát). |
| Thiếu GRANT | Không có quyền cho runtime role. | Cập nhật `backend/scripts/database/cap-quyen-runtime.sql` cho `se214_runtime` trên mọi bảng và sequence `V14+`. |
| Thiếu cột theo DTO `S3-01` | Phiếu thiếu `can_cu_bo_sung`. Ảnh bằng chứng thiếu `ten_tep_goc`, trạng thái `cho_tai`, khóa idempotency SHA-256. Phiên đối soát thiếu các tổng (`tongSoDuDauKyVnd`, `tongNapTrongKyVnd`, `tongHoanTrongKyVnd`, `tongDieuChinhRongVnd`, `tongMuaGoiTrongKyVnd`, `tongSoDuCuoiKyVnd`, `tongThuCongVnd`), `trangThaiNguonCong`, `lyDoThieuNguon`, `laMoPhong`, `checksumNguonCong`. | Đối chiếu từng field của `ChiTietKhieuNaiResponse`, `KhieuNaiItemResponse`, `AnhBangChungKhieuNaiResponse`, `ChiTietPhienDoiSoatResponse`, `PhienDoiSoatTomTatResponse`. |
| Mốc quá hạn `>=` | `V6` nháp: `thu_luc >= han_thanh_toan`. | Theo D11: `>`. |

**Danh sách kiểm tra trước khi merge `V14+`:**

- [ ] Đánh số từ `V14__`. Migration sau đó dùng từ `V17`.
- [ ] Khóa ngoại đi qua `vi_dien_tu` như bảng trên.
- [ ] Đủ cột theo DTO `S3-01`/`S3-02`, tên trung tính theo D4.
- [ ] Nới 4 CHECK audit và replay.
- [ ] GRANT cho `se214_runtime` trong `cap-quyen-runtime.sql`.
- [ ] `FlywayMigrationTests`: nâng từ `V13` có dữ liệu mẫu (ví, bút toán, lần mua gói, báo cáo) lên `V14+` trên PostgreSQL 17.
- [ ] Backend CI xanh.

### D3–D4. Cổng thanh toán và tên cột

- `CongThanhToanMoPhongAdapter` là adapter mặc định, giao diện hiện nhãn **[MÔ PHỎNG]** (OPEN-01 chưa chốt).
- `giao_dich_vi.ma_thu_tien_cong` đã có `UNIQUE` từ `V4`. Dùng lại làm khóa chống cộng tiền hai lần thay vì tạo cột tương tự ở bảng khác.
- Báo cáo AC/NFR và hồ sơ SE113 ghi rõ: *"Cổng thanh toán chạy chế độ mô phỏng (OPEN-01 chưa chốt)."*
- Không đổi chế độ mặc định khỏi `mo_phong`. Test S3-06 và S3-09 dựa trên kịch bản giả lập.

### D5–D6. Thứ tự khóa

- **D5:** chọn theo tài liệu thiết kế CSDL thay cho ghi chú cũ trong task S3-03 và dòng "Tài khoản/Giao dịch gốc -> Phiếu -> Ví" trong TP-S3 (đã sửa).
- **D6:** code mua gói Sprint 2 khóa ví `[4]` rồi mới khóa tin `[6]`. Luồng Sprint 3 không khóa tin.

### D7–D8. Đối chiếu hợp đồng API

| Ngoài repo — **không dùng** | Repo `S3-01` — **dùng** |
|---|---|
| `/api/me/wallet/topups`, `/topups/{napId}` | `/api/me/wallet/deposits`, `/deposits/{depositId}` |
| `POST /api/payments/payos/webhook` | `POST /api/payments/webhook/{providerCode}` |
| `/api/complaint-evidence` (field `tep`) | `/api/complaint-images` (field `file`, bắt buộc `Idempotency-Key`) |
| Gửi lại khiếu nại chỉ cần `phieuTruocId` + `lyDo` | Bắt buộc `phieuTruocId` + `canCuBoSung` + `anhBangChungIds` (`GuiKhieuNaiRequest`) |
| Quyết định khiếu nại có `ETag`/`If-Match` | Không có (D8) |
| `/api/admin/wallet/transactions/{id}/verified-loss` | Không có (D8). Mức thiệt hại tối đa gửi trong request quyết định (`thietHaiXacMinhToiDaVnd`) |
| `POST /api/admin/accounts/{id}/wallet/adjustments` (`chieu = tang/giam`) | `GET/POST /api/admin/wallets/{accountId}/adjustments` (`chieuBienDong = cong/tru`, `laBuThietHai`, `giaoDichGocId`) |
| `POST /api/admin/reconciliations` (`202`), `/discrepancies`, `/verify-topup` | `POST /api/admin/reconciliations/run`, `GET /reconciliations`, `GET /{id}`, `GET /{id}/export` |
| `/statistics/revenue/compensations`, `/statistics/operations`, `/monitoring` | `/statistics/revenue` (có `truyVetBoiHoanLienQuanGoi`), `/statistics/listings`, `/monitoring/overview` |
| VND dạng chuỗi, lọc kỳ `tu`/`den` ISO-8601 | VND dạng `int64`, lọc kỳ `tuNgay`/`denNgay` (`LocalDate`). Riêng file xuất đối soát dùng chuỗi. |

Type TypeScript: `frontend/src/types/adminFinance.ts`.

### D9. Component "Điều chỉnh ví"

- **Vị trí:** `frontend/src/components/admin/DieuChinhViModal.tsx`.
- **Đầu vào:** `accountId`, `giaoDichGocId` (không bắt buộc), `onSuccess`.
- **Hai chế độ:** điều chỉnh thường (`cong`/`tru`, số tiền, lý do bắt buộc) và cộng bù (cố định `cong`, `laBuThietHai = true`, gắn giao dịch gốc).
- **API:** `POST /api/admin/wallets/{accountId}/adjustments`. Mỗi lần mở popup tạo `idempotencyKey` mới bằng `generateIdempotencyKey()` trong `adminService.ts`.
- **Dùng ở:** `ReconciliationPage` (S3-10), `ComplaintResolutionPage` (S3-08).

### D12. Viết hoa enum trạng thái nguồn

Hai kiểu viết là **có chủ đích**, không phải lỗi. Mỗi kiểu đã thống nhất ở mọi chỗ:

| Chỗ | File xuất (`NguonDoiSoatXuatJson`) | API phiên đối soát (`PhienDoiSoatTomTatResponse`, `ChiTietPhienDoiSoatResponse`) |
|---|---|---|
| OpenAPI | dòng 1656: `[san_sang, thieu_nguon, loi_ket_noi_cong]` | dòng 1538, 1576: `[SAN_SANG, THIEU_NGUON, LOI_KET_NOI_CONG]` |
| Java | `XuatNguonDoiSoatDocLapAdapter` ghi `trangThaiNguon().getMa()` | tên enum `TrangThaiNguonDoiSoat` |
| TypeScript (`adminFinance.ts`) | `"san_sang" \| "thieu_nguon" \| "loi_ket_noi_cong"` | `TrangThaiNguonCong = "SAN_SANG" \| …` |
| Test | `OpenApiSprint3ContractTest` khẳng định `"thieu_nguon"` | — |

- File xuất dùng mã lưu DB cho mọi trường (ví dụ `cheDo: "mo_phong"`), API dùng tên enum.
- **Không đổi bên nào.** Khi làm S3-10, không "sửa cho đồng bộ". Muốn đổi thì phải sửa code, OpenAPI, type TS và contract test trong cùng một PR.

### D13. Loại giao dịch

- `V4` cho phép cả `hoan_tien`/`dieu_chinh_admin` và `boi_hoan`/`dieu_chinh`. `S3-01` và `TSP-S3` dùng cặp đầu.
- Phân biệt bồi hoàn khiếu nại với điều chỉnh cộng bù bằng bảng liên kết bù của `V15` (giao dịch gốc, nguồn), không bằng `loai`.

## Tài liệu trong repo đã sửa cùng đợt

| File | Sửa |
|---|---|
| `docs/sprint-3/s3-01-hop-dong-openapi-va-dto.md` | `V12+` → `V14+` |
| `docs/sprint-3/s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md` | `V1..V11` → `V1..V13` |
| `docs/kiem-thu/test-plan-sprint-3.md` | `V1..V11`/`V12+` → `V1..V13`/`V14+`; thứ tự khóa theo D5 |
| `scripts/nfr/README.md`, `scripts/nfr/seed-nfr-sprint-3.sql` | Chú thích phiên bản Flyway `V1..V13` / `V14+` |
| `docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md` | Thêm trạng thái `cho_tai` của `anh_bang_chung` (`V13`) |

Chưa sửa: tên người phụ trách trong `s3-01-hop-dong-openapi-va-dto.md` (dòng 15, 24–29) và `test-plan-sprint-3.md` (dòng 54). Cập nhật khi chốt hồ sơ SE113.

## Việc cần làm theo task

| Task | Việc |
|---|---|
| S3-03 Migration | Viết `V14+` theo D1–D2 và D4. Không dùng lại file nháp `V6`–`V8`. |
| S3-05 Nạp ví (API, callback) | Thứ tự khóa UC-10 và webhook trong `s3-03-thu-tu-khoa.md`. Quá hạn theo D11. Chế độ `mo_phong`. |
| S3-05 UI nạp ví | `/api/me/wallet/deposits`. Giữ nhãn [MÔ PHỎNG] theo `ThongTinNhaCungCapCong`. |
| S3-07, S3-08 API khiếu nại, bồi hoàn, điều chỉnh | Thứ tự khóa D5. Tính tổng đã bù khi đang giữ khóa giao dịch gốc. Loại giao dịch theo D13. |
| S3-08 UI Admin khiếu nại | Mở `DieuChinhViModal` (D9). |
| S3-09 Kiểm thử đồng thời | Ca LO-01 → LO-06 trong `s3-03-thu-tu-khoa.md`. |
| S3-10 Đối soát (API, UI) | Đường dẫn theo D7. Không làm `verify-topup` (D8). Giữ nguyên kiểu viết enum theo D12. |
| S3-11 Thống kê | Đường dẫn theo D7. Doanh thu theo D13. |
| S3-13 Chốt RC | Dry-run Flyway `V1`–`V16`. Chế độ cổng `mo_phong`. |
| S3-17, S3-19 Báo cáo | Ghi chế độ mô phỏng (D3). Ghi D8 vào danh sách nợ kỹ thuật. |
