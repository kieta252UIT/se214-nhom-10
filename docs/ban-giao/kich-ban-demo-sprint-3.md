# Kịch bản demo Sprint 3

Đối chiếu [route React](../../frontend/src/routes/index.tsx), [lời gọi API](../../frontend/src/services/) và [controller](../../backend/src/main/java/com/realestates/backend/) tại `origin/main` bản `5897fd0`. Chạy theo số thứ tự trên **dữ liệu local**. Mọi URL giao diện bắt đầu bằng `http://localhost:5173`.

## Chuẩn bị bốn tài khoản

Dựng đủ [README, bước 1–6](../../README.md), dùng `postgres`, Auth, hai bucket private và mạng để tải bản đồ. Chuẩn bị một ảnh JPEG nhỏ tự có. Dùng hồ sơ trình duyệt riêng cho mỗi vai trò hoặc đăng xuất trước khi đổi tài khoản.

| Vai trò và màn hình | Thao tác | Kết quả mong đợi |
|---|---|---|
| Khách · `/`, `/tim-kiem` | Từ chối chia sẻ vị trí, xem mục **Bất động sản gợi ý cho bạn** rồi tìm `Demo214`. | Trang vẫn lấy gợi ý theo vị trí mặc định. DB sạch có thể chưa có tin hay gợi ý. |
| Khách · `/dang-ky` | Đăng ký lần lượt hai người dùng A (chủ tin), B (người xem) và hai tài khoản dự định làm KDV, QTV. Dùng bốn email thử khác nhau. | Mỗi lần thành công chuyển tới `/xac-minh-email`. Cả bốn đều là `nguoi_dung`. |
| Từng tài khoản · `http://127.0.0.1:54324`, `/xac-minh-email`, `/dang-nhap` | Mở thư tương ứng, theo liên kết xác nhận hoặc nhập OTP nếu thư có mã. Đăng nhập thường một lần rồi đăng xuất. | Xác minh thành công, mỗi tài khoản vào được ứng dụng. |

**Chỉ trên DB demo**. Lệnh sau thay đổi quyền hai tài khoản thử. Từ PowerShell mở `psql` bằng `docker exec -it se214-pg psql -X -U postgres -d se214_demo`. Trong `psql` gõ từng dòng, nhập email đã đăng ký ở hai lời nhắc. Kiểm tra mỗi lệnh trả đúng một dòng và đúng vai trò. Nếu sai, dừng để kiểm tra email và DB.

```sql
\prompt 'Email KDV: ' kdv
\prompt 'Email QTV: ' qtv
UPDATE se214.tai_khoan SET vai_tro='kiem_duyet_vien'
WHERE email=lower(:'kdv') AND vai_tro='nguoi_dung' AND email_da_xac_minh
RETURNING email, vai_tro;
UPDATE se214.tai_khoan SET vai_tro='quan_tri_vien'
WHERE email=lower(:'qtv') AND vai_tro='nguoi_dung' AND email_da_xac_minh
RETURNING email, vai_tro;
\q
```

## Lượt 1 · Đăng, duyệt và tìm tin

| Bước · Vai trò | Màn hình | Thao tác | Kết quả mong đợi |
|---|---|---|---|
| 1 · A | `/dang-nhap` → `/dang-tin` | Đăng nhập. Đặt tiêu đề “Căn hộ Demo214 gần công viên”, nhập mô tả, loại, giá và diện tích dương. Chọn tỉnh/thành, phường/xã, nhập địa chỉ, bấm bản đồ rồi **Ghim vị trí này**. Tải ảnh, đợi thành công rồi **Gửi duyệt tin**. | Báo gửi thành công. `/quan-ly-tin` có tin chờ kiểm duyệt. |
| 2 · Khách | `/tim-kiem` | Tìm lại `Demo214`. | Tin mới chưa công khai. |
| 3 · KDV | `/staff/login` → `/kdv/tham-dinh` | Chọn **Kiểm duyệt viên**, đăng nhập. Tìm đúng tin, chọn **Xem và thẩm định**, kiểm tra ảnh và nội dung rồi **Phê duyệt hiển thị công khai**. | Tin rời hàng chờ. A tải lại trang quản lý thấy tin đã duyệt. |
| 4 · Khách | `/tim-kiem` → `/tin-dang/:id` | Tìm lại, mở kết quả vừa duyệt. Giữ URL có UUID do máy chủ cấp. | Có tiêu đề, giá, diện tích và ảnh của tin A. Dùng URL này cho các bước sau. |
| 5 · B | `/dang-nhap` → `/tin-dang/:id` → `/tin-da-luu` | Đăng nhập, mở URL trên, chọn **Lưu vào danh sách yêu thích**, mở danh sách rồi tải lại. | Tin A vẫn nằm trong danh sách của B. |

Đối chiếu `AuthRegistrationController`, `AuthEmailVerificationController`, `AuthLoginController`, `AnhTinController`, `TinDangController`, `DanhSachTinCuaToiController`, `KiemDuyetController`, `GoiYController`, `TimKiemTinController`, `ChiTietTinController` và `YeuThichController`.

## Lượt 2 · Điều chỉnh ví và mua gói

Dùng ví mới của A. Đây là bút toán điều chỉnh có ghi sổ trong DB demo. Trang ví mặc định mở tab nạp. Chọn **Mua gói đẩy tin** để rời tab này, xem sổ ở phần dưới.

| Bước · Vai trò | Màn hình | Thao tác | Kết quả mong đợi |
|---|---|---|---|
| 6 · A | `/vi-tien` | Ghi số dư và mở **Sổ giao dịch ví**. | Ví mới có 0 đồng. Nếu dùng lại ví, tính chênh lệch từ số dư vừa ghi. |
| 7 · QTV | `/staff/login` → `/admin/tai-khoan` | Chọn **Quản trị viên**, đăng nhập, tìm email A rồi chọn **Điều chỉnh ví**. | Mở đúng tài khoản A, có lựa chọn điều chỉnh thông thường và lịch sử. |
| 8 · QTV | `/admin/tai-khoan` | Chọn **Điều chỉnh ví thông thường** → **Cộng tiền vào ví**, nhập `100000`. Thử để trống lý do rồi xác nhận. | Giao diện báo thiếu lý do, chưa ghi tiền. |
| 9 · QTV | `/admin/tai-khoan` · Hộp thoại điều chỉnh | Nhập “Cấp số dư demo mua gói”, **Xác nhận điều chỉnh ví** một lần. Mở **Lịch sử điều chỉnh & Audit**. | Số dư tăng 100.000 đồng. Có một dòng mới với lý do và số dư trước/sau. Nếu mất phản hồi, kiểm tra lịch sử trước khi thử lại. |
| 10 · A | `/vi-tien` → `/quan-ly-tin` | Tải lại ví, kiểm tra bút toán cộng. Chọn biểu tượng tên lửa trên tin đã duyệt, xem báo giá gói 7 ngày. | Ví có 100.000 đồng, báo giá 49.000 đồng cho 7 ngày. |
| 11 · A | `/quan-ly-tin` → `/vi-tien` | Chọn gói 7 ngày, **Xác nhận Mua gói** một lần. Kiểm tra trạng thái gói và sổ giao dịch. | Gói hoạt động, có một khoản trừ 49.000 đồng. Ví ban đầu bằng 0 còn **51.000 đồng**. |

Đối chiếu [DieuChinhViModal](../../frontend/src/components/admin/DieuChinhViModal.tsx), [DieuChinhViController](../../backend/src/main/java/com/realestates/backend/admin/controller/DieuChinhViController.java) (GET và POST `/api/admin/wallets/{accountId}/adjustments`), `QuanTriTaiKhoanController`, `ViDienTuController` và `QuanLyGoiDayTinController`.

## Lượt 3 · Báo cáo và xử lý

| Bước · Vai trò | Màn hình | Thao tác | Kết quả mong đợi |
|---|---|---|---|
| 12 · B | `/tin-dang/:id` | Mở lại tin A, chọn **Báo cáo vi phạm**, chọn lý do, nhập mô tả thử, đính kèm ảnh rồi **Gửi báo cáo**. | Báo cáo được tiếp nhận. |
| 13 · KDV | `/kdv/bao-cao` | Mở báo cáo, đối chiếu ảnh với phiên bản đã duyệt, nhập lý do “Ảnh thử chưa chứng minh vi phạm” rồi **Bác bỏ báo cáo**. | Báo cáo đã bác bỏ. Khách vẫn xem được tin. |

**Nhánh tùy chọn có gỡ tin và khóa tài khoản.** Dùng chủ tin thử riêng, thực hiện bước 1–4 và 12 cho **ba tin khác nhau** của cùng chủ. Không dùng tin đã mua gói ở lượt 2.

| Bước · Vai trò | Màn hình | Thao tác | Kết quả mong đợi |
|---|---|---|---|
| 14 · KDV | `/kdv/bao-cao` | Với từng báo cáo thử, nhập lý do rồi chọn **Gỡ tin vi phạm**. | Tin bị gỡ khỏi danh sách công khai. Sau ba tin vi phạm đã xác nhận, có thể đề xuất khóa nếu chưa có phiếu chờ. Sau lần bị từ chối phải có vi phạm mới. |
| 15 · KDV | `/kdv/bao-cao` | Chọn đề xuất khóa chủ tin, nhập lý do, gửi và xác nhận. | Phiếu chờ quản trị viên quyết định. |
| 16 · QTV | `/admin/tai-khoan` | Mở danh sách phiếu đề xuất khóa, chọn đúng chủ tin thử, **Chấp thuận khóa**, nhập lý do và xác nhận. | Tài khoản bị khóa, đăng nhập lại bị từ chối. |
| 17 · QTV | `/admin/tai-khoan` | Tìm lại tài khoản, chọn **Mở khóa**, ghi lý do và tham chiếu thư kháng cáo thử rồi xác nhận. | Trạng thái về hoạt động, chủ tin đăng nhập lại được. |

Đối chiếu `AnhBangChungController`, `BaoCaoViPhamController`, `KiemDuyetBaoCaoController`, `KdvYeuCauKhoaController`, `QuanTriYeuCauKhoaController` và `QuanTriTaiKhoanController`.

## Chưa demo được trên main

[OpenAPI Sprint 3](../sprint-3/openapi-sprint-3.yaml) mô tả hợp đồng. Ở bản trên, trong 18 đường dẫn chỉ đường dẫn điều chỉnh ví có controller.

| Màn hình hoặc luồng | Lý do |
|---|---|
| `/vi-tien` · Nạp ví, lịch sử nạp, callback | Có UI và adapter cổng mô phỏng. Thiếu controller `/api/me/wallet/deposits`, chi tiết và webhook. `seed-test-balance` là API tạo số dư thử, không có nút tương ứng. |
| `/vi-tien` và `/admin/khieu-nai` · Gửi, xử lý, bồi hoàn theo phiếu | Thiếu controller ảnh khiếu nại, phiếu người dùng và quyết định của QTV. Điều chỉnh ví độc lập ở lượt 2 vẫn dùng được. |
| `/admin/doi-soat` | Thiếu controller chạy, liệt kê, xem và xuất phiên đối soát. |
| `/admin/thong-ke`, `/admin/giam-sat` | Trang dùng dữ liệu mẫu. Chưa có controller thống kê và giám sát. Không dùng số trên dashboard để chứng minh giao dịch. |

Trên trang ví, các phần nạp và khiếu nại có thể báo lỗi API. Kiểm tra riêng `GET /api/me/wallet` và sổ giao dịch ở lượt 2.
