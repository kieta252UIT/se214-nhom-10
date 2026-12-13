# Hợp đồng OpenAPI, DTO & Vị trí UI — Sprint 3 (`S3-01`)

- **Mã gói Sprint 3:** `S3-01` (Nhánh `Khoa-Nguyen/task5(notion)-spr3-11/12` — Khoa Nguyễn)
- **Tệp OpenAPI chuẩn:** [openapi-sprint-3.yaml](openapi-sprint-3.yaml)
- **Căn cứ đặc tả:** `SRS 3.1` (`FR-10..FR-14`, `UC-10`, `UC-12`, `UC-19..UC-24`), `SDD 0.16` (`ADR-0014`, `SDD-12`, `SDD-20`, `SDD-25`, `OPEN-01`), `tieu-chi-nghiem-thu.md` (`AC-10..AC-14`), [S3-02 Thiết kế cổng thanh toán](s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md) và [Ma trận quyền Sprint 2](../ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md).

---

## 1. Ranh giới và nguyên tắc không xung đột với các nhánh khác

Gói `S3-01` chỉ khóa hợp đồng OpenAPI, tài liệu bàn giao, các DTO Java (`record`) và TypeScript types để các nhánh FE/BE tách làm song song:

- **Không** tạo hoặc sửa Flyway migration `V12+` (thuộc `S3-03` — Sang).
- **Không** tạo Controller, ApplicationService, DomainService, Repository hay Scheduler của `S3-05`, `S3-07`, `S3-08`, `S3-10`, `S3-11`.
- **Không** sửa các trang UI (`WalletPage.tsx`, `ComplaintResolutionPage.tsx`, `ReconciliationPage.tsx`, `AdminDashboardPage.tsx`, `ActivityMonitoringPage.tsx`) — thuộc nhánh Khánh & Khôi.
- **Không** sửa hợp đồng `Port/Adapter` đã chốt ở `S3-02` (`CongThanhToanPort`, `XuatNguonDoiSoatDocLapPort`).

---

## 2. Chốt vị trí UI Khiếu nại & các màn hình Sprint 3

| Luồng nghiệp vụ | Route React đã chốt | Thành phần UI & Vị trí thao tác | API sử dụng | Nhánh thực hiện |
|---|---|---|---|---|
| **Nạp ví & Đếm ngược 5 phút** (`UC-10`) | `/vi-tien` (`WalletPage`) | Khối **Nạp tiền vào ví** trên `WalletPage`: chọn/nhập số tiền (10.000–10.000.000 VND, bội 10.000), hiển thị nhãn `[MÔ PHỎNG]` khi `laMoPhong=true`, bộ đếm ngược 5 phút theo `hanThanhToan` server, tra cứu trạng thái thật từ `GET /api/me/wallet/deposits/{depositId}` (không tin redirect URL). | `POST /api/me/wallet/deposits`<br>`GET /api/me/wallet/deposits`<br>`GET /api/me/wallet/deposits/{depositId}` | `S3-05` (Khánh) |
| **Gửi & Gửi lại khiếu nại giao dịch** (`UC-12`) | `/vi-tien` (`WalletPage`) | **Chốt vị trí chính tại `WalletPage` (`/vi-tien`):**<br>1. Trên từng dòng trong bảng **Lịch sử giao dịch ví**, nút **"Khiếu nại"** (nếu chưa có phiếu `cho_giai_quyet`) mở modal/drawer gửi khiếu nại gắn sẵn `giaoDichGocId` + tải 1–5 ảnh bằng chứng.<br>2. Khối/Tab **"Khiếu nại của tôi"** ngay trên `WalletPage` hiển thị danh sách phiếu, tổng tiền đã bù, chi tiết lịch sử phiếu trước và nút **"Gửi lại khiếu nại"** (`phieuTruocId` + `canCuBoSung` + ảnh mới) với các phiếu đã giải quyết (`da_chap_thuan` / `da_tu_choi`).<br>*(Kháng cáo khóa tài khoản đi qua email ngoài hệ thống, không qua UI này).* | `POST /api/complaint-images`<br>`GET /api/complaint-images/{imageId}/content`<br>`POST /api/me/complaints`<br>`GET /api/me/complaints`<br>`GET /api/me/complaints/{complaintId}` | `S3-07` (Khôi) |
| **Admin giải quyết khiếu nại & bồi hoàn** (`UC-23`) | `/admin/khieu-nai` (`ComplaintResolutionPage`) | Danh sách phiếu lọc theo trạng thái, xem ảnh bằng chứng qua `GET /api/complaint-images/{imageId}/content`, xem `thietHaiXacMinhToiDaVnd`, `tongDaBuGiaoDichGocVnd`, `phanThietHaiChuaBuVnd`, nhập quyết định `da_chap_thuan` / `da_tu_choi`, `soTienBuVnd` và `lyDo`. | `GET /api/admin/complaints`<br>`GET /api/admin/complaints/{complaintId}`<br>`POST /api/admin/complaints/{complaintId}/decision` | `S3-08` (Khôi) |
| **Admin điều chỉnh ví** (`UC-24`) | `/admin/doi-soat` (`ReconciliationPage`) & `/admin/tai-khoan` (`UserManagementPage`) | Modal **"Điều chỉnh số dư ví"** trên `ReconciliationPage` (khi xử lý dòng sai lệch) và thao tác trên từng tài khoản ở `UserManagementPage`: chọn `cong`/`tru`, `soTienVnd`, `lyDo` bắt buộc, tùy chọn `laBuThietHai` + `giaoDichGocId`. | `POST /api/admin/wallets/{accountId}/adjustments`<br>`GET /api/admin/wallets/{accountId}/adjustments` | `S3-08` (Khôi) |
| **Admin đối soát giao dịch** (`UC-22`) | `/admin/doi-soat` (`ReconciliationPage`) | Chọn kỳ `tuNgay`–`denNgay` (`Asia/Ho_Chi_Minh`) chạy đối soát thủ công, xem danh sách phiên (tự động 02:00 VN & thủ công), chi tiết số dư đầu/cuối kỳ, `mocChot`, `trangThaiNguonCong`, từng dòng sai lệch và nút xuất JSON/CSV. | `POST /api/admin/reconciliations/run`<br>`GET /api/admin/reconciliations`<br>`GET /api/admin/reconciliations/{id}`<br>`GET /api/admin/reconciliations/{id}/export` | `S3-10` (Khôi) |
| **Admin thống kê & giám sát** (`UC-19..21`) | `/admin/thong-ke` (`AdminDashboardPage`)<br>`/admin/giam-sat` (`ActivityMonitoringPage`) | Dashboard thống kê 3 số doanh thu gói + tiền nạp ví tách riêng + bảng truy vết bồi hoàn khác kỳ; thống kê tin/vi phạm; bảng giám sát độ sẵn sàng, tỷ lệ lỗi API, P95, tuổi điểm gợi ý và phiên đối soát gần nhất. | `GET /api/admin/statistics/revenue`<br>`GET /api/admin/statistics/listings`<br>`GET /api/admin/monitoring/overview` | `S3-11` (Khôi) |

---

## 3. Quy ước phân quyền, Idempotency & Mã lỗi chuẩn

### 3.1. Phân quyền theo vai trò
- **Khách / `kiem_duyet_vien`:** Bị chặn toàn bộ các endpoint tài chính Sprint 3 (`401 CHUA_DANG_NHAP` hoặc `403 KHONG_DU_QUYEN`; riêng đọc ảnh `/api/complaint-images/{imageId}/content` trả `404 KHONG_TIM_THAY` theo quy tắc chống IDOR).
- **`nguoi_dung` (`hoat_dong` + `email_da_xac_minh`):** Chỉ truy cập `/api/me/wallet/deposits*`, `/api/complaint-images*`, `/api/me/complaints*` thuộc chính mình (`404 KHONG_TIM_THAY` khi đọc tài nguyên của người khác).
- **`quan_tri_vien` (`hoat_dong` + `email_da_xac_minh`):** Truy cập `/api/admin/complaints*`, `/api/admin/wallets/{accountId}/adjustments`, `/api/admin/reconciliations*`, `/api/admin/statistics/*`, `/api/admin/monitoring/overview` và đọc `/api/complaint-images/{imageId}/content` (ảnh đã gắn phiếu).
- **Webhook cổng thanh toán (`POST /api/payments/webhook/{providerCode}`):** Không dùng cookie phiên (`security: []`, miễn CSRF), xác thực bằng chữ ký `X-Payment-Signature` HMAC-SHA256 (`S3-02`), cho phép cộng tiền hợp lệ ngay cả khi tài khoản chủ ví đang `bi_khoa` (`AC-11.4`).

### 3.2. Mã lỗi nghiệp vụ bổ sung cho Sprint 3 (trả về theo `LoiApiResponse`)
- `400 DU_LIEU_KHONG_HOP_LE`: Số tiền nạp ngoài `[10.000, 10.000.000]` hoặc không chia hết `10.000`; thiếu `Idempotency-Key`; thiếu `lyDo`; số lượng ảnh khiếu nại không nằm trong `1..5`; sai định dạng ảnh (không phải JPG/PNG/WebP); thiếu `phieuTruocId`/`canCuBoSung` khi gửi lại; `tuNgay > denNgay`.
- `401 CHU_KY_WEBHOOK_KHONG_HOP_LE`: Sai/thiếu chữ ký HMAC-SHA256 hoặc nguồn callback không đáng tin cậy (`REDIRECT_URL_CLIENT`, `DU_LIEU_CLIENT_TU_KHAI`).
- `409 XUNG_DOT_MA_Y_DINH`: Gửi lại cùng `Idempotency-Key` nhưng khác payload/số tiền/giao dịch gốc hoặc khác nội dung tệp ảnh khiếu nại (`POST /api/complaint-images`).
- `POST /api/complaint-images` bắt buộc `Idempotency-Key`: retry cùng nội dung tệp trả `200 OK` với ID ảnh cũ; khác nội dung tệp trả `409 XUNG_DOT_MA_Y_DINH`.
- `409 DA_CO_PHIEU_CHO_GIAI_QUYET`: Giao dịch gốc đang có một phiếu `cho_giai_quyet` (`AC-12.1`).
- `409 PHIEU_DA_XU_LY`: Admin quyết định lại phiếu đã `da_chap_thuan`/`da_tu_choi` với `Idempotency-Key` khác.
- `409 VUOT_THIET_HAI_CHUA_BU`: Số tiền bồi hoàn vượt `phanThietHaiChuaBuVnd` (`AC-13.3`, `AC-14.3`).
- `409 SO_DU_KHONG_DU`: Admin điều chỉnh trừ vượt số dư hiện tại của ví (`AC-14.1`).
- `413 NOI_DUNG_QUA_LON`: Tệp ảnh bằng chứng vượt `10.000.000` byte (`AC-12.3`).
- `503 CONG_THANH_TOAN_CHUA_CAU_HINH` / `503 TAM_GIAN_DOAN`: Cổng thanh toán chưa cấu hình (`OPEN-01`) hoặc lỗi kết nối/CSDL tạm thời.

---

## 4. Danh sách DTO Java & TypeScript đã khóa theo gói

### 4.1. Backend DTO (`com.realestates.backend`)
- **Gói `wallet.dto` (cho `S3-05`):**
  - `TaoYeuCauNapViRequest`, `YeuCauNapViResponse`, `TrangYeuCauNapViResponse`, `KetQuaWebhookThanhToanResponse`
- **Gói `complaint.dto` (cho `S3-07` & `S3-08`):**
  - `AnhBangChungKhieuNaiResponse`, `GuiKhieuNaiRequest`, `KhieuNaiItemResponse`, `ChiTietKhieuNaiResponse`, `TrangKhieuNaiResponse`
- **Gói `admin.dto` (cho `S3-08`, `S3-10`, `S3-11`):**
  - Khiếu nại & bồi hoàn: `QuyetDinhKhieuNaiRequest`, `KetQuaQuyetDinhKhieuNaiResponse`
  - Điều chỉnh ví: `DieuChinhViRequest`, `DieuChinhViResponse`, `TrangDieuChinhViResponse`
  - Đối soát: `ChayDoiSoatRequest`, `DongSaiLechDoiSoatDto`, `PhienDoiSoatTomTatResponse`, `ChiTietPhienDoiSoatResponse`, `TrangPhienDoiSoatResponse`
  - Thống kê & giám sát: `ChuoiThongKeDoanhThuItemDto`, `TruyVetBoiHoanKhacKyDto`, `ThongKeDoanhThuResponse`, `ThongKeTinVaViPhamResponse`, `GiamSatHeThongResponse`

### 4.2. Frontend TypeScript (`frontend/src/types`)
- [wallet.ts](../../frontend/src/types/wallet.ts): Bổ sung types Nạp ví (`TaoYeuCauNapViRequest`, `YeuCauNapViResponse`, `TrangYeuCauNapViResponse`, `TrangThaiGiaoDichVi`).
- [complaint.ts](../../frontend/src/types/complaint.ts): Types Khiếu nại & ảnh bằng chứng (`TrangThaiKhieuNai`, `AnhBangChungKhieuNaiResponse`, `GuiKhieuNaiRequest`, `KhieuNaiItemResponse`, `ChiTietKhieuNaiResponse`, `TrangKhieuNaiResponse`).
- [adminFinance.ts](../../frontend/src/types/adminFinance.ts): Types Admin giải quyết khiếu nại, điều chỉnh ví, đối soát, thống kê 3 số doanh thu & giám sát.
