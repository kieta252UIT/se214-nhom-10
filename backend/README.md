# Backend Spring Boot

Java 21, Maven Wrapper, Spring Boot; PostgreSQL và migration Flyway cho schema `se214`.

## Chuẩn bị và chạy

1. Chuẩn bị database theo [runbook Flyway](../docs/database/README.md), tạo role migration/runtime theo [hướng dẫn phân quyền](scripts/database/README.md).
2. Cấu hình biến môi trường dựa trên [.env.example](.env.example). Spring Boot/Maven không tự đọc `.env`. Bắt buộc thiết lập `APP_REPOSITORY_TYPE=postgres` cho môi trường tích hợp, staging và production (do [application.yaml](src/main/resources/application.yaml) mặc định fallback về `in-memory` nếu thiếu biến này).
3. Chạy migration bằng credential migrator, rồi cấp quyền runtime. Nếu đã migrate riêng, đặt `FLYWAY_ENABLED=false` cho ứng dụng.
4. Từ thư mục `backend/`, chạy:

```powershell
.\mvnw.cmd spring-boot:run
```

Chạy JAR đã đóng gói:

```powershell
java -Duser.timezone=UTC -jar target/backend-0.0.1-SNAPSHOT.jar
```

Maven, test JVM và `spring-boot:run` đã đặt UTC. Tháng hạn mức nghiệp vụ vẫn tính bằng `Asia/Ho_Chi_Minh` tại Application. Frontend và `/api` truy cập qua HTTPS cùng nguồn theo [hướng dẫn proxy](../proxy/README.md).

## Tạo tài khoản và phân quyền (UC-18)

Tại **Quản lý tài khoản → Tạo tài khoản**, quản trị viên nhập email, họ tên, mật khẩu ban đầu, vai trò và số điện thoại nếu có. Người nhận phải xác minh email trước khi đăng nhập. Nếu email không đến, người nhận có thể yêu cầu gửi lại ở trang xác minh.

- Chạy Flyway đến **V20**, sau đó chạy lại [script cấp quyền runtime](scripts/database/cap-quyen-runtime.sql) bằng chủ schema. View `se214.yeu_cau_tao_tai_khoan_mo` giới hạn quyền ghi vào các yêu cầu tạo tài khoản chưa hoàn tất.
- Backend cần `SUPABASE_URL` và `SUPABASE_SERVICE_ROLE_KEY` cho Supabase Admin API. Chỉ đặt các khóa bí mật ở máy chủ. Có thể đặt biến môi trường `ADMIN_ACCOUNT_REPLAY_KEY` riêng để tạo HMAC cho yêu cầu. Khi thiếu biến này, backend dùng khóa service role với tiền tố riêng cho UC-18. Giữ khóa ổn định giữa các máy chủ và trong thời gian thử lại.
- `POST /api/admin/accounts` yêu cầu phiên admin, CSRF và `Idempotency-Key`. JSON chỉ nhận `email`, `hoTen`, `soDienThoai` (tùy chọn), `matKhau` và `vaiTro` (`nguoi_dung`, `kiem_duyet_vien`, `quan_tri_vien`). Đăng ký công khai vẫn chỉ tạo người dùng.
- Khi nhận HTTP 201, hồ sơ, ví 0 đồng và nhật ký kiểm toán đã được lưu. Header `X-Verification-Resend-Needed: true` báo lần gửi email thất bại. Khi mất kết nối, thử lại sau 30 giây với cùng mã và cùng dữ liệu. Nếu quản trị viên mất quyền trong lúc tạo, backend đánh dấu danh tính Auth chưa có hồ sơ để thu hồi và thử lại mỗi phút khi cần.

## Kiểm thử

Chuẩn bị PostgreSQL thử riêng với tên database kết thúc `_test`, cấu hình `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD`, `ALLOW_TEST_SCHEMA_RESET=true` rồi chạy:

```powershell
.\mvnw.cmd verify
```

Bộ test migration xóa/tạo lại schema `se214` trong database thử; không dùng DB chứa dữ liệu cần giữ. Các test không tự dùng kết nối `DB_URL` của ứng dụng. CI tự dựng PostgreSQL 17 riêng và lưu báo cáo Surefire.

Migration V1 tạo 12 bảng đã thiết kế cho Sprint 1; Hibernate chỉ `validate`. Khi cấu hình `APP_REPOSITORY_TYPE=postgres`, ứng dụng kích hoạt các repository PostgreSQL (`PostgreSqlTaiKhoanRepository`, `PostgreSqlPhienXacThucRepository`, `PostgreSqlAnhTinRepository`, `PostgreSqlTinDangRepository`) và `SupabaseStorageRestClientAdapter`; nếu bỏ trống biến này, hệ thống chạy trên chế độ `in-memory` để thử nghiệm cục bộ. Test PostgreSQL không thay kiểm thử Supabase Auth/Storage thật.
