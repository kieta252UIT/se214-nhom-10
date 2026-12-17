# S3-09 — Kết quả kiểm thử chức năng và biên

**Mã nguồn đối chiếu** `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8` · **Ngày chạy** 17/12/2026
**Môi trường** Windows, JDK 21, Maven 3.9.16, Spring MockMvc, PostgreSQL 17.12 và Flyway đến V16 trên DB thử riêng.
**Kết quả** 22 lượt đạt, 0 lỗi, 0 bỏ qua. Gồm 8 test tích hợp PostgreSQL, 1 test API với kho in-memory và 13 test ảnh dùng chung.

| Mã ca | Kết quả thực tế | Phạm vi |
|---|---|---|
| TS3-013 | Chưa chạy biến thể gửi lại thiếu căn cứ mới và liên kết phiếu trước. | Bị chặn bởi backend gửi/gửi lại khiếu nại S3-07. |
| TS3-014 | Chưa chạy tạo phiếu với 0/1/5/6 ảnh. | Bị chặn bởi backend tạo khiếu nại S3-07. |
| TS3-015 | Bộ kiểm tra dùng chung nhận PNG/JPEG/WebP thật, từ chối PDF và tệp rỗng. Kiểm tra kích thước chấp nhận 10.000.000 byte, từ chối 10.000.001 byte. | Đạt ở tầng kiểm tra ảnh. Chưa xác minh HTTP và việc lưu ảnh khiếu nại vì thiếu API S3-07. |
| TS3-020 | Chưa kiểm được bồi hoàn 100.000 rồi 79.000 VNĐ và giữ nguyên hạn gói. | Bị chặn bởi backend quyết định phiếu/bồi hoàn S3-08. |
| TS3-022 | Chưa kiểm được Admin từ chối phiếu có lý do hay thiếu lý do. | Bị chặn bởi backend quyết định phiếu S3-08. |
| TS3-023 | Thiếu lý do trả **400 DU_LIEU_KHONG_HOP_LE**. Trừ 500.001 từ ví 500.000 trả **409 SO_DU_KHONG_DU**. Sau cả hai request, ví vẫn là **500.000 VNĐ** và số bút toán điều chỉnh mới là **0**. Trừ đúng 500.000 trả **201**, số dư API và DB đều về **0**, có **1** bút toán trừ 500.000 và **1** audit điều chỉnh ghi số dư cuối 0. | Đạt qua HTTP MockMvc và PostgreSQL. Bộ test service chạy kèm cũng kiểm số tiền 0/âm, ngoài miền, thập phân và chiều sai. |

## Chạy lại

Từ thư mục `backend`, cấu hình DB PostgreSQL thử riêng có tên kết thúc bằng `_test` qua `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` và đặt `ALLOW_TEST_SCHEMA_RESET=true`.

```powershell
.\mvnw.cmd "-Dtest=KiemTraAnhUnitTest,DieuChinhViApiTests,PostgreSqlDieuChinhViTests" test
```

Test mới `PostgreSqlDieuChinhViTests#kiemTraBienSoDuQuaApi`. Các kết quả PostgreSQL dùng tài khoản DB thử. Phạm vi điều chỉnh bù dưới role triển khai được theo dõi ở PR #67.
