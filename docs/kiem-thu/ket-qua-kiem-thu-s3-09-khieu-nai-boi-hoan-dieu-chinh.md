# S3-09 — Kết quả kiểm thử chức năng và biên

**Commit đã chạy** `b4dba6e31942c01b66018db2473e046b79a7da89` trên nền `main` tại `1e9f271f` · **Ngày chạy** 18/12/2026

**Môi trường** Windows, JDK 21, Maven 3.9.16, Spring MockMvc và PostgreSQL 17.12 trong container thử riêng, Flyway đến V16.1.

**Kết quả cục bộ** 25 lượt đạt, 0 lỗi, 0 bỏ qua. Gồm 11 test tích hợp PostgreSQL, 1 test API với kho in-memory và 13 test kiểm tra ảnh dùng chung.

| Mã ca | Kết quả thực tế | Phạm vi |
|---|---|---|
| TS3-013 | Chưa chạy biến thể gửi lại thiếu căn cứ mới và liên kết phiếu trước trong lượt này. | API S3-07 đã có trên bản `main` nêu trên. |
| TS3-014 | Chưa chạy tạo phiếu với 0/1/5/6 ảnh trong lượt này. | API S3-07 đã có trên bản `main` nêu trên. |
| TS3-015 | Bộ kiểm tra dùng chung nhận PNG/JPEG/WebP thật, từ chối PDF và tệp rỗng. Kiểm tra kích thước chấp nhận 10.000.000 byte, từ chối 10.000.001 byte. | Đạt ở tầng kiểm tra ảnh. Chưa chạy tải và lưu ảnh qua API khiếu nại trong lượt này. |
| TS3-020 | Chưa kiểm được bồi hoàn 100.000 rồi 79.000 VNĐ và giữ nguyên hạn gói. | Chờ API quyết định phiếu và bồi hoàn S3-08 vào `main`. |
| TS3-022 | Chưa kiểm được Admin từ chối phiếu có lý do hay thiếu lý do. | Chờ API quyết định phiếu S3-08 vào `main`. |
| TS3-023 | Qua HTTP, thiếu lý do, tiền bằng 0, tiền âm, tiền thập phân và chiều sai đều trả **400 DU_LIEU_KHONG_HOP_LE**. Trừ 500.001 từ ví 500.000 trả **409 SO_DU_KHONG_DU**. Sau các request bị từ chối, ví còn **500.000 VNĐ** và có **0** bút toán điều chỉnh mới. Trừ đúng 500.000 trả **201**, số dư API và DB đều về **0**, có **1** bút toán trừ 500.000 và **1** audit điều chỉnh ghi số dư cuối 0. | MockMvc + PostgreSQL. Các test service chạy kèm kiểm tra riêng giá trị `Long.MAX_VALUE + 1` bị từ chối, giá trị `1.000.000.000.001` được chấp nhận, và cộng khiến số dư vượt `Long.MAX_VALUE` trả lỗi xung đột. |

## Chạy lại

Từ thư mục `backend` tại commit đã chạy, cấu hình PostgreSQL thử riêng có tên DB kết thúc bằng `_test` qua `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` và đặt `ALLOW_TEST_SCHEMA_RESET=true`.

```powershell
.\mvnw.cmd "-Dtest=KiemTraAnhUnitTest,DieuChinhViApiTests,PostgreSqlDieuChinhViTests" test
```

Ca HTTP `PostgreSqlDieuChinhViTests#kiemTraBienSoDuQuaApi` cấu hình `app.security.allowed-origins=https://localhost` tại lớp test để khớp với header `Origin` của request.

Lượt kiểm tra Origin chạy riêng với `FRONTEND_ORIGIN=https://frontend.pr77.example` và đạt 1/1. Lượt này không cộng vào tổng 25.
