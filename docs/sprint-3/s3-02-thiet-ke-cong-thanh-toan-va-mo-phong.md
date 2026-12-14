# Thiết kế Port/Adapter Cổng thanh toán, Cơ chế xác minh chữ ký Callback và Cổng mô phỏng `[MÔ PHỎNG]` (S3-02)

- **Mã gói Sprint 3:** `S3-02` (Task 5 & Task 6 — nhánh `Khoa-Nguyen/task5,6-spr3-11/12`)
- **Module nghiệp vụ:** `M05 — Tài chính và dịch vụ` (`com.realestates.backend.wallet`)
- **Căn cứ đặc tả:** `SRS 3.1` (`FR-11`, `FR-13`, `UC-10`, `UC-22`, `Q08`, `Q09`, `Q10`, `Q30`, `Q35`, `Q40`), `SDD 0.16` (`ADR-0003`, `ADR-0004`, `ADR-0005`, `ADR-0015`, `SDD-20`, `SDD-21`, `SDD-30`, **`OPEN-01`**), tiêu chí nghiệm thu `AC-11.1..AC-11.4`, `AC-13.1`, `AC-13.2`, sơ đồ `seq-nap-tien.mmd`, `seq-doi-soat-giao-dich.mmd`, `state-giao-dich-nap.mmd`, `class.mmd`.

---

## 1. Phạm vi và ranh giới không ảnh hưởng task khác

Gói `S3-02` thiết kế và hiện thực trọn vẹn lớp biên thanh toán (Port/Adapter + xác minh chữ ký + cổng mô phỏng có nhãn + xuất nguồn đối soát độc lập) theo nguyên tắc **không xâm lấn** các nhánh Sprint 3 song song:

- **Không** sửa migration `V1..V13` hay thêm bảng CSDL (thuộc `S3-03` — Sang).
- **Không** sửa API/dịch vụ ví & mua gói Sprint 2 (`ViDienTuApplicationService`, `QuanLyGoiDayTinApplicationService`, `ViDienTuController`, `QuanLyGoiDayTinController`).
- **Không** tạo trước endpoint nạp ví/callback/đối soát chưa chốt hợp đồng OpenAPI ở `S3-01`/`S3-05`/`S3-10`.
- Cung cấp sẵn các Port sạch để `S3-05` (nạp ví & callback) và `S3-10` (job đối soát 02:00 `Asia/Ho_Chi_Minh` & chạy tay) inject trực tiếp qua Spring DI.

---

## 2. Kiến trúc Port/Adapter (Hexagonal) & Trạng thái OPEN-01

Theo `ADR-0004`, `ADR-0005`, `ADR-0015` và `SDD-30`, thành phần thanh toán nằm trong module `wallet` và tách chặt theo 3 tầng:

| Tầng | Package | Thành phần chính | Quy tắc phụ thuộc |
|---|---|---|---|
| **Domain** | `wallet.domain.payment` | `CheDoCongThanhToan`, `NguonXacNhanThanhToan`, `TrangThaiKetQuaCong`, `LyDoTuChoiXacMinhCallback`, `QuyTacChuKyCallbackHmacSha256`, `DoiChieuKhoanThuNapVi` | **100% Java thuần** — tuyệt đối không import Spring, JPA/Hibernate, Jackson hay Servlet/HTTP. |
| **Application (Ports)** | `wallet.application.payment` | `CongThanhToanPort`, `XuatNguonDoiSoatDocLapPort`, `CongThanhToanKhongKhaDungException` và các record hợp đồng (`YeuCauTaoPhienThanhToan`, `KetQuaPhienThanhToan`, `ThongBaoCallbackTho`, `KetQuaXacMinhCallback`, `BangChungThuTienCong`, `NguonDoiSoatDocLap`, `KhoanThuDoiSoatDocLap`, `ThongTinNhaCungCapCong`) | Chỉ phụ thuộc `wallet.domain.payment` và Java chuẩn; không phụ thuộc nhà cung cấp cụ thể. |
| **Infrastructure (Adapters)** | `wallet.infrastructure.payment` | `CongThanhToanProperties`, `CongThanhToanMoPhongAdapter`, `CongThanhToanChuaCauHinhAdapter`, `CongThanhToanFallbackConfig`, `XuatNguonDoiSoatDocLapAdapter`, `KichBanGiaLapCallback`, `TuyChonGiaLapCallback` | Hiện thực Port, cấu hình Spring, parsing JSON và quản lý sổ thu tiền độc lập của cổng mô phỏng. |

### Xử lý câu hỏi mở `OPEN-01` (Chưa chọn cổng thanh toán thực tế)

1. `OPEN-01` vẫn ở trạng thái **Quyết định sau**: hệ thống không tự ấn định VNPay/MoMo/ZaloPay/Stripe hay giả lập giao dịch tiền thật.
2. Mọi đầu ra của `CongThanhToanMoPhongAdapter` (`ThongTinNhaCungCapCong`, `KetQuaPhienThanhToan`, `BangChungThuTienCong`, `NguonDoiSoatDocLap`, `KhoanThuDoiSoatDocLap`, file JSON/CSV đối soát) đều bắt buộc gắn cờ `laMoPhong = true` và nhãn **`[MÔ PHỎNG]`**.
3. Khi chuyển `app.payment.mode` sang giá trị khác `mo_phong` (ví dụ `unconfigured` hoặc tên cổng thật chưa có adapter triển khai), `CongThanhToanFallbackConfig` tự kích hoạt **`CongThanhToanChuaCauHinhAdapter` (fail-closed)**:
   - Chặn tạo phiên với `CONG_THANH_TOAN_CHUA_CAU_HINH`;
   - Từ chối mọi callback với `CONG_CHUA_CAU_HINH_BI_MAT`;
   - Trả `TrangThaiNguonDoiSoat.THIEU_NGUON` khi đối soát (không bao giờ báo khớp giả).
4. Khi chủ dự án chốt `OPEN-01` về sau, chỉ cần bổ sung một adapter mới hiện thực `CongThanhToanPort` dùng Spring `RestClient` (`SDD-21`), không sửa mã Domain/Application.

---

## 3. Cơ chế xác minh nguồn và chữ ký thông báo Callback (`AC-11.2`, `AC-11.3`)

### 3.1. Nguyên tắc bất biến: Không tin Redirect URL hay dữ liệu Client

- `YeuCauTaoPhienThanhToan.urlQuayLaiHienThi` chỉ phục vụ chuyển hướng UX về trang tra cứu trạng thái thực từ server.
- `ThongBaoCallbackTho` bắt buộc mang `NguonXacNhanThanhToan`:
  - **Đáng tin cậy:** `WEBHOOK_CONG_THANH_TOAN`, `TRA_CUU_TRUC_TIEP_CONG`.
  - **Bị từ chối tuyệt đối:** `REDIRECT_URL_CLIENT`, `DU_LIEU_CLIENT_TU_KHAI` → trả ngay `NGUON_KHONG_DANG_TIN_CAY` ở **cả hai lớp** (Adapter xác minh và Domain `DoiChieuKhoanThuNapVi`), kể cả khi payload có chữ ký trùng khớp.
- Theo `SDD-20`, endpoint callback (sẽ gắn ở `S3-05`) xác thực độc lập bằng chữ ký cổng, không dựa cookie phiên người dùng (đáp ứng `AC-11.4`: tài khoản bị khóa vẫn nhận tiền hợp lệ).

### 3.2. Đặc tả chữ ký HMAC-SHA256 (`QuyTacChuKyCallbackHmacSha256`)

- **Headers chuẩn:**
  - `X-Payment-Signature`: `v1=<64 ký tự hex chữ thường của HMAC-SHA256>`
  - `X-Payment-Timestamp`: thời điểm ký (epoch seconds UTC hoặc ISO-8601 UTC)
  - `X-Payment-Event-Id`: mã sự kiện webhook phục vụ truy vết `su_kien_thanh_toan`
  - `X-Payment-Provider`: mã nhà cung cấp
- **Chuỗi ký chuẩn (Canonical Signing Input):**
  ```text
  v1.<thoiDiemKyEpochSeconds>.<rawPayload>
  ```
  Ký trực tiếp trên `rawPayload` nguyên bản (UTF-8) gắn chặt `thoiDiemKyEpochSeconds` để chống sửa nội dung, chống tráo timestamp và chống sai khác khi chuẩn hóa lại JSON.
- **Bảo mật mật mã:**
  - So sánh hằng thời gian `MessageDigest.isEqual(...)` chống timing attack.
  - Từ chối ngay nếu thiếu cấu hình `webhookSecret` (`CONG_CHUA_CAU_HINH_BI_MAT`) — không bao giờ hạ cấp về chế độ không ký.
  - Hỗ trợ xoay khóa không gián đoạn qua `previousWebhookSecret`.
  - Chặn timestamp vượt tương lai (`signatureMaxFutureSkewSeconds`, mặc định `300s`).
  - Tham số `signatureMaxAgeSeconds` mặc định `0` (không bác bỏ webhook đến muộn/retry chỉ vì tuổi chữ ký), kết hợp tra cứu chéo nguồn cổng để tuân thủ tuyệt đối `AC-11.3` (webhook đến muộn sau 5 phút vẫn phải xác minh và cộng đúng 1 lần).

### 3.3. Quy trình xác minh 2 lớp khớp `seq-nap-tien.mmd`

1. **Lớp 1 — Ngoài transaction CSDL (`CongThanhToanPort.xacMinhNguonVaTraCuuKhoanThu`):**
   - Kiểm tra `nguonGui.laNguonDangTinCay()`.
   - Xác minh chữ ký `HMAC-SHA256` trên `rawPayload`.
   - Kiểm tra cú pháp JSON, bắt buộc `donViTienTe == "VND"`, `soTienVnd` nguyên dương, có `maYeuCauNap`, và với `thanh_cong` bắt buộc có `maThuTienCong` duy nhất + `thoiDiemThanhToanTaiCong`.
   - Tra cứu chéo với bản ghi phiên và sổ thu tiền độc lập phía cổng (`KHONG_TIM_THAY_BANG_CHUNG_CONG`, `SAI_MA_YEU_CAU_NAP`, `SAI_SO_TIEN_THANH_TOAN`, `KHOAN_THU_CONG_KHONG_KHOP`).
2. **Lớp 2 — Trong transaction CSDL dưới khóa yêu cầu nạp và ví (`DoiChieuKhoanThuNapVi.doiChieu`):**
   - Đối chiếu lại `maYeuCauNap`, `soTienYeuCauVnd`, `"VND"`, `maThuTienCong` với bản ghi đã khóa.
   - Chặn cộng lặp: nếu `maThuTienCong` đã được ghi nhận → trả `DA_GHI_NHAN_BO_QUA_LAP` (không cộng lại); nếu yêu cầu đã `thanh_cong` với mã thu tiền khác → trả `XUNG_DOT_MA_THU_TIEN`.
   - Xét quá hạn theo `thoiDiemThanhToanTaiCong.isAfter(hanThanhToan)` (`Q09`, `Q10`, `AC-11.3`):
     - Thanh toán `<= hanThanhToan`, callback đến muộn → `CONG_VI_MOT_LAN`, `thanhToanQuaHan = false`.
     - Thanh toán `> hanThanhToan` (kể cả sau khi yêu cầu đã `da_huy`/`that_bai`) → `CONG_VI_MOT_LAN`, `thanhToanQuaHan = true`.
   - Callback `da_huy`/`that_bai` đến sau khi giao dịch đã `thanh_cong` → `GIU_NGUYEN_THANH_CONG` (không ghi đè trạng thái thực).

---

## 4. Adapter cổng mô phỏng `[MÔ PHỎNG]` & Nguồn đối soát độc lập

### 4.1. Đầy đủ kịch bản giả lập callback (`KichBanGiaLapCallback`)

| Kịch bản | Mục đích kiểm thử (`AC` / `UC`) | Hành vi mong đợi |
|---|---|---|
| `DUNG_HAN` | `UC-10`, `AC-11.2` | Thanh toán trong hạn, chữ ký hợp lệ → `CONG_VI_MOT_LAN`, `thanhToanQuaHan = false`. |
| `THANH_TOAN_TRONG_HAN_CALLBACK_MUON` | `Q09`, `AC-11.3` | Thanh toán `<= hanThanhToan`, webhook đến sau hạn → `CONG_VI_MOT_LAN`, `thanhToanQuaHan = false`. |
| `THANH_TOAN_QUA_HAN` | `Q10`, `AC-11.3` | Thanh toán `> hanThanhToan` → `CONG_VI_MOT_LAN`, `thanhToanQuaHan = true`. |
| `TRUNG_LAP` | `AC-11.2` | Phát lại cùng `maThuTienCong`, không nhân đôi bản ghi trên sổ cổng → miền trả `DA_GHI_NHAN_BO_QUA_LAP`. |
| `SAI_CHU_KY` | `AC-11.2` | Hỏng chữ ký HMAC-SHA256 → từ chối `CHU_KY_KHONG_HOP_LE`. |
| `SAI_MA_YEU_CAU` | `AC-11.2` | Lệch `maYeuCauNap` → từ chối `SAI_MA_YEU_CAU_NAP`. |
| `SAI_SO_TIEN` | `AC-11.2` | Lệch `soTienVnd` → từ chối `SAI_SO_TIEN_THANH_TOAN`. |
| `SAI_DON_VI_TIEN_TE` | `AC-11.2` | Đơn vị khác `VND` (ví dụ `USD`) → từ chối `SAI_DON_VI_TIEN_TE`. |
| `THAT_BAI` / `DA_HUY` | `UC-10`, `state-giao-dich-nap` | Chữ ký hợp lệ, không ghi khoản thu thành công; không ghi đè nếu giao dịch đã `thanh_cong`. |
| `NGUON_REDIRECT_URL` / `NGUON_CLIENT_TU_KHAI` | `S3-02`, `AC-11.2` | Từ chối ngay `NGUON_KHONG_DANG_TIN_CAY` dù payload mang chữ ký hợp lệ. |
| `ghiNhanThuTienDocLapKhongGuiCallback(...)` | `UC-10`, `AC-13.2` | Ghi khoản thu trên sổ độc lập cổng với `daGuiCallback = false` để kiểm thử đối soát phát hiện thiếu cộng ví & tra cứu khôi phục. |

### 4.2. Nguồn đối soát độc lập (`layNguonThuTienDocLapTheoKy` & `XuatNguonDoiSoatDocLapAdapter`)

- Dữ liệu phiên và sổ thu tiền được lưu bền vững ra tệp JSON độc lập (`app.payment.simulator-store-path`, mặc định theo `providerCode` trong thư mục tạm hệ thống), hoàn toàn tách biệt với `se214.giao_dich_vi` và được khôi phục lại qua các lần khởi động lại. Mọi thao tác đọc/ghi đều khóa theo đường dẫn (JVM `ReentrantLock` + `FileChannel.lock()` xuyên tiến trình), nạp lại bản mới nhất trong vùng khóa và **chỉ cập nhật RAM sau khi ghi tệp thành công** (lỗi I/O không làm nhiễm trạng thái RAM, retry ghi lại an toàn).
- Lưu mốc bắt đầu có dữ liệu đầy đủ (`mocBatDauDuLieuDayDu`): chỉ trả `TrangThaiNguonDoiSoat.SAN_SANG` khi kỳ đối soát được bao phủ hoàn toàn (`tuLuc >= mocBatDauDuLieuDayDu`) hoặc đã được xác nhận khôi phục (`xacNhanDuLieuDayDuTuMoc` / `datTrangThaiNguonDoiSoat(SAN_SANG, null)`). Nếu sổ bị mất/chưa xác nhận hoặc tệp sổ bị hỏng/rỗng/JSON `null`, dữ liệu cũ trong RAM bị vô hiệu hóa ngay, đối soát trả `TrangThaiNguonDoiSoat.THIEU_NGUON` và **chặn các thao tác ghi thông thường** để giữ nguyên tệp phục vụ khôi phục.
- Ảnh chụp đối soát lấy dưới cùng khóa đồng bộ với các lần ghi và lọc đúng kỳ nửa mở **`[tuLuc, denLuc)`** đồng thời không vượt quá **`mocChot`** (`thoiDiemThanhToanTaiCong <= mocChot`), kèm `tongSoKhoanThuThanhCong`, `tongSoTienVnd`, `checksumSha256` và nhãn `[MÔ PHỎNG]`.
- Hỗ trợ chuyển trạng thái `THIEU_NGUON` / `LOI_KET_NOI_CONG` (`datTrangThaiNguonDoiSoat(...)`) để `S3-10` và `S3-12` kiểm chứng bất biến `AC-13.2`: **thiếu nguồn cổng bắt buộc ghi `co_sai_lech`, không bao giờ báo `khop_hoan_toan`**.
- Xuất đầy đủ 2 định dạng chuẩn độc lập qua `XuatNguonDoiSoatDocLapPort`:
  - `xuatJson(nguon)` — JSON chứa đầy đủ siêu dữ liệu (`maNguon`, `tenNguon`, `laMoPhong`, `nhanMoPhong`, `tuLuc`, `denLuc`, `mocChot`, `trangThaiNguon`, `checksumSha256`) và `danhSachKhoanThu`;
  - `xuatCsv(nguon)` — CSV tuân thủ chặt **RFC-4180** (bắt đầu ngay bằng dòng tiêu đề 11 cột, phân tách bản ghi bằng `CRLF`, escape chuẩn dấu phẩy/ngoặc kép/xuống dòng, bảo toàn cột `la_mo_phong` và `nhan_nguon` chứa `[MÔ PHỎNG]`).

---

## 5. Hợp đồng bàn giao cho các nhánh kế tiếp

- **Cho `S3-05` (Nạp ví & Callback):**
  - Inject `CongThanhToanPort`.
  - Tạo phiên thanh toán **ngoài khóa CSDL** bằng `taoHoacTraCuuPhienThanhToan(...)`.
  - Xác minh webhook **ngoài khóa CSDL** bằng `xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho.tuWebhookHttp(...))`.
  - Vào transaction khóa yêu cầu nạp và ví rồi gọi `DoiChieuKhoanThuNapVi.doiChieu(...)` để quyết định `CONG_VI_MOT_LAN` / `DA_GHI_NHAN_BO_QUA_LAP` / `GIU_NGUYEN_THANH_CONG`.
- **Cho `S3-10` (Đối soát 02:00 & Thủ công):**
  - Inject `CongThanhToanPort` và `XuatNguonDoiSoatDocLapPort`.
  - Gọi `layNguonThuTienDocLapTheoKy(tuLucUtc, denLucUtc)`: nếu `nguon.laThieuNguonHoacLoi()` thì ghi ngay phiên đối soát `co_sai_lech` kèm `lyDoThieuNguon` và `mocChot`.
  - Có thể lưu/xuất ảnh chụp nguồn đối soát qua `xuatJson` / `xuatCsv` để kiểm toán.
