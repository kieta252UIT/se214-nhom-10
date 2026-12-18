# S3-09 — Kết quả kiểm thử đồng thời và rollback/retry

**Mã nguồn đối chiếu** `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8` · **Ngày chạy** 17/12/2026

**Kết quả** 14 test PostgreSQL đạt, 0 lỗi, 0 bỏ qua. Chạy trên PostgreSQL 17.12, Flyway đến V16, Spring MockMvc, JDK 21 và Maven 3.9.16. Sử dụng DB thử riêng.

## TS3-025 — Điều chỉnh xen mua gói

Bắt đầu với ví 500.000 VNĐ và tin đã duyệt. Admin cộng 200.000 VNĐ qua API điều chỉnh và chủ tin mua gói 30 ngày giá 179.000 VNĐ. Test dùng hai luồng PostgreSQL. Sau thao tác đầu, transaction kiểm thử giữ khóa ví. Trước khi nhả khóa, `pg_blocking_pids()` xác nhận thao tác thứ hai đang chờ transaction đó.

| Thứ tự | Điều chỉnh | Mua gói | Kết quả cuối |
|---|---|---|---|
| Điều chỉnh trước | HTTP 201, ví 500.000 → 700.000 | HTTP 200, ví 700.000 → 521.000 | 521.000 VNĐ, đạt |
| Mua gói trước | HTTP 201, ví 321.000 → 521.000 | HTTP 200, ví 500.000 → 321.000 | 521.000 VNĐ, đạt |

Cả hai thứ tự có đúng một bút toán điều chỉnh cộng 200.000 VNĐ, một bút toán mua gói và một bản ghi lần mua. Đối chiếu tổng sổ với số dư ví thành công. Gửi lại từng request với key và nội dung cũ trả HTTP 200 và đúng JSON kết quả đã lưu. Số dư, số bút toán và số audit điều chỉnh giữ nguyên. Có đúng một audit điều chỉnh.

## Các ca liên quan

| Mã | Kết quả hoặc điều kiện còn thiếu |
|---|---|
| TS3-012, TS3-019 | Bị chặn. Cần backend tạo phiếu S3-07 và quyết định phiếu S3-08 để kiểm cạnh tranh hai phiếu hoặc hai Admin. |
| TS3-018, TS3-026 | Bộ test điều chỉnh xác nhận bù 100.000 theo giao dịch gốc 179.000, từ chối điều chỉnh bù thêm 80.000 và chấp nhận 79.000. Ca xen với quyết định bồi hoàn vẫn chờ backend S3-08. |
| TS3-021 | Bị chặn ở luồng quyết định phiếu. Test hồi quy mua gói chạy kèm đã xác nhận lỗi ghi lần mua trước commit rollback ví và gói, sau đó phát lại sau commit giữ kết quả và chỉ trừ tiền một lần. |
| Ca mở rộng có nạp ví | Bị chặn. Cần API tạo yêu cầu nạp và webhook S3-05 để chạy chung với mua gói, điều chỉnh và bồi hoàn. |

## Chạy lại

Từ `backend`, cấu hình DB PostgreSQL thử riêng có tên kết thúc bằng `_test` qua `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` và đặt `ALLOW_TEST_SCHEMA_RESET=true`.

```powershell
.\mvnw.cmd "-Dtest=PostgreSqlMuaGoiDongThoiVaLoiTests,PostgreSqlDieuChinhViTests" test
```

Ca mới `PostgreSqlMuaGoiDongThoiVaLoiTests#dieuChinhXenMuaGoiVaPhatLai` gồm hai biến thể.
