# S3-09 — Kết quả kiểm thử đồng thời và rollback/retry

## Bổ sung ngày 19/12/2026

**Mã kiểm thử** `6bc37a4620bb05c6d4e711b860563ddd418c878d`, nhánh `test/s3-09-bo-sung-dong-thoi`. Nền [PR #80](https://github.com/kieta252UIT/se214-nhom-10/pull/80) tại `f812afe` chứa `main@0d9c146` và các PR #77, #78, #79. Phần nạp phụ thuộc API và migration V18 của #80.

**Kết quả cục bộ.** Backend `verify` đạt 1.207/1.207, không lỗi, không bỏ qua. Hai lớp `PostgreSqlGiaiQuyetKhieuNaiTests` (21) và `PostgreSqlMuaGoiDongThoiVaLoiTests` (11) đều đạt khi chạy riêng và nằm trong tổng trên. Frontend đạt 47/47, build thành công. Một lượt kiểm tra giao diện riêng đạt cả hai ca bên dưới.

Bộ hồi quy đã chạy lại các ca có sẵn về hai yêu cầu cùng tạo phiếu (TS3-012), hai Admin quyết định (LO-01), bồi hoàn xen điều chỉnh theo cả hai thứ tự (TS3-018/LO-02) và giới hạn tổng bù (TS3-026). Xem thêm [báo cáo chức năng và biên](ket-qua-kiem-thu-s3-09-khieu-nai-boi-hoan-dieu-chinh.md).

Trong lúc Flyway tạo lại schema thử, log tác vụ nền có báo thiếu bảng `yeu_cau_nap_vi` hoặc cột `thu_lai_sau`. Bộ migration đạt 30/30. Lượt này chưa đánh giá tác vụ nền khi nâng cấp hệ thống đang phục vụ.

### TS3-021 — Bồi hoàn 120.000 VNĐ và thử lại cùng khóa

Mỗi biến thể tạo một ví số dư 0, giao dịch gốc 179.000 VNĐ và một phiếu chờ. Test chạy với quyền `se214_runtime`, phát sinh ngoại lệ sau khi lệnh ghi PostgreSQL tương ứng thực thi trong transaction. Sau mỗi lỗi, test kiểm tra ví, sổ, liên kết bồi hoàn, audit và phiếu. Sau đó Admin thử lại rồi phát lại cùng quyết định và cùng `Idempotency-Key`.

| Chèn lỗi ngay sau khi ghi | Sau rollback | Sau retry và replay | Kết quả |
|---|---|---|---|
| Số dư ví | 0 VNĐ, phiếu chờ | 120.000 VNĐ, 1 bút toán | Đạt |
| Sổ giao dịch | 0 VNĐ, phiếu chờ | 120.000 VNĐ, 1 bút toán | Đạt |
| Liên kết bồi hoàn | 0 VNĐ, phiếu chờ | 120.000 VNĐ, 1 bút toán | Đạt |
| Nhật ký kiểm toán | 0 VNĐ, phiếu chờ | 120.000 VNĐ, 1 bút toán | Đạt |
| Quyết định trên phiếu | 0 VNĐ, phiếu chờ | 120.000 VNĐ, 1 bút toán | Đạt |

Ở cả năm ca, sau lỗi có 0 bút toán cộng, 0 liên kết bồi hoàn và 0 audit. Retry trả HTTP 200, phiếu chuyển thành `da_chap_thuan`. Replay trả 200 với cùng JSON. Sau từng lần thành công có đúng 1 liên kết bồi hoàn và 1 audit.

### TS3-025 và LO-04 — Hai thao tác trên cùng ví

Ví khởi đầu 500.000 VNĐ. Test giữ transaction của thao tác trước, dùng `pg_blocking_pids()` xác nhận thao tác sau đang chờ khóa rồi mới commit. Mỗi hàng chạy trên dữ liệu riêng. Cột audit ghi số dư trước và sau **thao tác điều chỉnh**.

| Thứ tự | Audit điều chỉnh (VNĐ) | Số dư cuối sau phát lại (VNĐ) | Kết quả |
|---|---|---|---|
| Điều chỉnh +200.000 → webhook +100.000 | 500.000 → 700.000 | 800.000 | Đạt |
| Webhook +100.000 → điều chỉnh +200.000 | 600.000 → 800.000 | 800.000 | Đạt |
| Điều chỉnh +200.000 → mua gói −179.000 | 500.000 → 700.000 | 521.000 | Đạt |
| Mua gói −179.000 → điều chỉnh +200.000 | 321.000 → 521.000 | 521.000 | Đạt |
| Điều chỉnh −200.000 → mua gói −179.000 | 500.000 → 300.000 | 121.000 | Đạt |
| Mua gói −179.000 → điều chỉnh −200.000 | 321.000 → 121.000 | 121.000 | Đạt |

Lần điều chỉnh đầu trả 201, phát lại trả 200 cùng JSON. Cổng mô phỏng gửi cùng webhook hai lần, lần đầu trả `CONG_VI_MOT_LAN`, lần sau trả `DA_GHI_NHAN_BO_QUA_LAP`. Mỗi ví có một audit điều chỉnh. Mỗi ca nạp có một bút toán nạp thành công, mỗi ca mua có một lần mua. Tổng sổ khớp số dư.


### TS3-017 và TS3-022 — Kiểm tra giao diện

Một lượt Playwright trên Chromium 145.0.7632.6, 1366 × 900, dùng bản build frontend và máy chủ Spring Boot cục bộ nối PostgreSQL riêng. Dùng hai phiên thử tạo sẵn và kho ảnh trong bộ nhớ. Kịch bản trình duyệt chạy tạm ngoài bộ test trong Git. Có thể kiểm tra thủ công theo thứ tự sau.

| Ca | Thao tác | Kết quả thực tế |
|---|---|---|
| TS3-017 | Chủ ví chọn giao dịch trừ 179.000 VNĐ, đính kèm PNG, xem trước và gửi khiếu nại | Đạt. Tạo phiếu trả 201. Admin xem được ảnh, API nội dung trả 200. |
| TS3-022 | Admin chọn từ chối, để trống lý do rồi bấm gửi | Đạt. Hiện “Lý do quyết định bắt buộc từ 5 đến 2.000 ký tự.” và không gửi yêu cầu quyết định. |
| TS3-022 | Nhập “Chưa đủ bằng chứng đối chiếu” và gửi lại | Đạt. HTTP 200, đúng một phiếu `da_tu_choi`, ví giữ nguyên 0 VNĐ. |
| TS3-017, TS3-022 | Chủ ví tải lại trang, chọn “Khiếu nại của tôi” → “Xem chi tiết” | Đạt. Hiện đúng lý do, trình duyệt tải và giải mã được ảnh. |

Chưa kiểm tra đăng nhập, Supabase thật hoặc trình duyệt khác trong lượt này. Các kiểm tra quyền của người ngoài và kiểm duyệt viên thuộc bộ API, không tính là kết quả giao diện.

### Môi trường và cách chạy lại

PostgreSQL 17.12 (`postgres:17-alpine`), Flyway đến V18, JDK 21.0.6, Maven 3.9.16, Spring MockMvc và cổng thanh toán mô phỏng. Trên PowerShell, đặt `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` cho **DB thử dùng riêng** có tên kết thúc bằng `_test`. Các test tạo lại schema.

```powershell
Set-Location backend
$env:ALLOW_TEST_SCHEMA_RESET = 'true'
$env:JAVA_TOOL_OPTIONS = '-XX:TieredStopAtLevel=1'
.\mvnw.cmd -o "-Dtest=PostgreSqlGiaiQuyetKhieuNaiTests,PostgreSqlMuaGoiDongThoiVaLoiTests" test
.\mvnw.cmd -o --batch-mode verify
Set-Location ../frontend
npm.cmd ci
npm.cmd test
npm.cmd run build
```

Chế độ Maven `-o` cần có sẵn dependency trong bộ nhớ đệm. Các số liệu trên là kết quả cục bộ, chưa xác minh CI hoặc bản RC.

## Lượt lịch sử ngày 17/12/2026

**Mã nguồn đối chiếu** `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8` · **Ngày chạy** 17/12/2026

**Kết quả** 14 test PostgreSQL đạt, 0 lỗi, 0 bỏ qua. Chạy trên PostgreSQL 17.12, Flyway đến V16, Spring MockMvc, JDK 21 và Maven 3.9.16. Sử dụng DB thử riêng.

### TS3-025 — Điều chỉnh xen mua gói

Bắt đầu với ví 500.000 VNĐ và tin đã duyệt. Admin cộng 200.000 VNĐ qua API điều chỉnh và chủ tin mua gói 30 ngày giá 179.000 VNĐ. Test dùng hai luồng PostgreSQL. Sau thao tác đầu, transaction kiểm thử giữ khóa ví. Trước khi nhả khóa, `pg_blocking_pids()` xác nhận thao tác thứ hai đang chờ transaction đó.

| Thứ tự | Điều chỉnh | Mua gói | Kết quả cuối |
|---|---|---|---|
| Điều chỉnh trước | HTTP 201, ví 500.000 → 700.000 | HTTP 200, ví 700.000 → 521.000 | 521.000 VNĐ, đạt |
| Mua gói trước | HTTP 201, ví 321.000 → 521.000 | HTTP 200, ví 500.000 → 321.000 | 521.000 VNĐ, đạt |

Cả hai thứ tự có đúng một bút toán điều chỉnh cộng 200.000 VNĐ, một bút toán mua gói và một bản ghi lần mua. Đối chiếu tổng sổ với số dư ví thành công. Gửi lại từng request với key và nội dung cũ trả HTTP 200 và đúng JSON kết quả đã lưu. Số dư, số bút toán và số audit điều chỉnh giữ nguyên. Có đúng một audit điều chỉnh.

### Các ca liên quan

| Mã | Kết quả hoặc điều kiện còn thiếu |
|---|---|
| TS3-012, TS3-019 | Bị chặn. Cần backend tạo phiếu S3-07 và quyết định phiếu S3-08 để kiểm cạnh tranh hai phiếu hoặc hai Admin. |
| TS3-018, TS3-026 | Bộ test điều chỉnh xác nhận bù 100.000 theo giao dịch gốc 179.000, từ chối điều chỉnh bù thêm 80.000 và chấp nhận 79.000. Ca xen với quyết định bồi hoàn vẫn chờ backend S3-08. |
| TS3-021 | Bị chặn ở luồng quyết định phiếu. Test hồi quy mua gói chạy kèm đã xác nhận lỗi ghi lần mua trước commit rollback ví và gói, sau đó phát lại sau commit giữ kết quả và chỉ trừ tiền một lần. |
| Ca mở rộng có nạp ví | Bị chặn. Cần API tạo yêu cầu nạp và webhook S3-05 để chạy chung với mua gói, điều chỉnh và bồi hoàn. |

### Chạy lại

Từ `backend`, cấu hình DB PostgreSQL thử riêng có tên kết thúc bằng `_test` qua `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` và đặt `ALLOW_TEST_SCHEMA_RESET=true`.

```powershell
.\mvnw.cmd "-Dtest=PostgreSqlMuaGoiDongThoiVaLoiTests,PostgreSqlDieuChinhViTests" test
```

Ca mới `PostgreSqlMuaGoiDongThoiVaLoiTests#dieuChinhXenMuaGoiVaPhatLai` gồm hai biến thể.
