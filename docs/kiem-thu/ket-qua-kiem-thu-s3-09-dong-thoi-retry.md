# S3-09 — Kết quả kiểm thử đồng thời và rollback/retry

## Kiểm tra lại sau review PR #82 ngày 19/12/2026

Mã kiểm thử `7b76b54` trên nền `main@9830bfe` (bao gồm #80 và #85). Chạy cục bộ trên Windows, JDK 21, Maven 3.9.16 và Flyway V18. Backend và Playwright dùng hai container PostgreSQL 17.12 riêng (`postgres:17-alpine`) và cổng thanh toán mô phỏng.

| Phạm vi | Kết quả |
|---|---|
| Backend `verify` tại `7b76b54` | 1.278/1.278 đạt, 0 lỗi, 0 bỏ qua |
| `PostgreSqlMuaGoiDongThoiVaLoiTests` | 13/13 đạt trong lượt `verify`, gồm 4 ca điều chỉnh xen webhook và 4 ca xen mua gói |
| Frontend | 49/49 đạt, build thành công, Vite cảnh báo có chunk lớn hơn 500 kB |
| Playwright tại `7b76b54` | 2/2 đạt, chạy riêng ngoài `verify` |

**Ghi chú từ lần chạy trước về locale PostgreSQL.** Lượt đầu tại `f57ad5c` với locale `C` đạt 1.277/1.278. Ca `chiAdminXemTimVaQuyetDinh` nhận `tongSo = 0` thay vì 1. Truy vấn tìm kiếm so sánh `lower(p.ly_do)` với `lower(?)`. Kiểm tra trực tiếp `SELECT lower('LỖI GÓI') = 'lỗi gói'` trả về false trên `C` và true trên `C.UTF-8` (provider `builtin`). Đã chạy lại với DB mới hỗ trợ chuyển chữ hoa tiếng Việt, giữ nguyên điều kiện kiểm thử. Môi trường dùng `C` vẫn có rủi ro tìm thiếu phiếu.

Trong lúc Flyway tạo lại schema, tác vụ nền vẫn ghi log thiếu bảng `se214.yeu_cau_nap_vi`. Chưa kiểm tra nâng cấp khi hệ thống đang phục vụ.

### TS3-025 — Điều chỉnh trừ xen webhook

Ví có 500.000 đồng. Hai yêu cầu cùng ví gồm điều chỉnh trừ 550.000 đồng và webhook nạp 100.000 đồng từ cổng mô phỏng. Dùng `pg_blocking_pids()` để xác nhận yêu cầu thứ hai đang chờ khóa của yêu cầu thứ nhất. Mỗi thứ tự dùng một ví mới.

| Thứ tự giữ khóa | Kết quả thực tế | Số dư sau phát lại | Kết luận |
|---|---|---:|---|
| Trừ trước, nạp sau | HTTP 409 `SO_DU_KHONG_DU`, không có bút toán hoặc audit điều chỉnh. Webhook cộng đúng một lần, ví lên 600.000 đồng. Trừ lại cùng khóa trả 201, phát lại trả 200. | 50.000 đồng | Đạt |
| Nạp trước, trừ sau | HTTP 201, audit ghi 600.000 → 50.000 đồng. Gửi lại điều chỉnh cùng khóa trả 200 và cùng JSON. | 50.000 đồng | Đạt |

Cả hai ca đều gửi lại webhook, nhận `DA_GHI_NHAN_BO_QUA_LAP`, có đúng một bút toán nạp thành công và tổng sổ khớp số dư. Với ca 409, kiểm tra tại ba thời điểm trên cùng ví, cùng Admin và cùng `Idempotency-Key` là `ts3-025-dieu-chinh`.

| Thời điểm | Kết quả thực tế |
|---|---|
| Sau 409, nạp và gửi lặp webhook | 600.000 đồng, một bút toán nạp, chưa có bút toán hoặc audit điều chỉnh. |
| Thử lại lệnh trừ 550.000 đồng sau khi đã đủ tiền | HTTP 201, phản hồi ghi số dư 600.000 → 50.000 đồng. Ví và sổ khớp. |
| Phát lại lệnh trừ đã thành công | HTTP 200, JSON giống lần 201. Ví vẫn 50.000 đồng, đúng một bút toán điều chỉnh thành công và một audit ghi 600.000 → 50.000 đồng. |

### TS3-017 và TS3-022 — Giao diện

| Trình duyệt Chromium 145.0.7632.6 | Gửi và xem ảnh (TS3-017) | Từ chối và xem lại (TS3-022) |
|---|---|---|
| Máy tính 1366 × 900 | Đạt. Xem trước PNG, tạo phiếu 201, Admin xem được ảnh. | Đạt. Thiếu lý do bị chặn, nhập đủ trả 200. Chủ phiếu tải lại và xem được lý do cùng ảnh. |
| Điện thoại mô phỏng 390 × 844, bật cảm ứng | Đạt. Xem trước PNG, tạo phiếu 201, Admin xem được ảnh. | Đạt. Thiếu lý do bị chặn, nhập đủ trả 200. Chủ phiếu tải lại và xem được lý do cùng ảnh. |

Trong cả hai lượt, Admin dùng máy tính. Khi thiếu lý do, trình duyệt hiện lỗi và chưa gửi quyết định. Mỗi lượt chỉ có một quyết định, PostgreSQL ghi đúng một phiếu `da_tu_choi` và số dư giữ nguyên 0 đồng. Ảnh phải nằm trong vùng nhìn thấy sau khi cuộn và giải mã được. Dùng phiên thử tạo sẵn và kho ảnh bộ nhớ, chưa kiểm tra thiết bị thật, đăng nhập hoặc Supabase thật.

### Tái lập từ thư mục gốc

Lớp `S309ComplaintE2E` yêu cầu bản build `frontend/dist` và biến môi trường `RUN_S309_E2E=true`. Khi gọi trực tiếp bằng `-Dtest=S309ComplaintE2E` mà không đặt biến, JUnit đã bỏ qua lớp theo thiết kế (1 skipped). Khi bật biến, cả hai lượt trình duyệt đạt. Hai lần kiểm tra này độc lập với số liệu `verify`.

[Kịch bản Playwright](../../backend/src/test/e2e/s309.py) chạy qua [lớp tạo dữ liệu và khởi động Spring Boot](../../backend/src/test/java/com/realestates/backend/integration/S309ComplaintE2E.java). Cần Python có lệnh `python`, cổng `127.0.0.1:48691` trống và DB PostgreSQL **chỉ dùng cho kiểm thử** có tên kết thúc bằng `_test`. Dùng ảnh Docker `postgres:17-alpine` và kiểm tra hỗ trợ chuyển chữ thường tiếng Việt. Đặt `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` trước khi chạy. Bộ test có thể tạo lại schema. Không chạy song song trên cùng DB.

```powershell
python -m pip install playwright==1.58.0
python -m playwright install chromium
Set-Location frontend
npm.cmd ci
npm.cmd test
npm.cmd run build
Set-Location ../backend
$env:ALLOW_TEST_SCHEMA_RESET = 'true'
$env:JAVA_TOOL_OPTIONS = '-XX:TieredStopAtLevel=1'
.\mvnw.cmd "-Dtest=PostgreSqlMuaGoiDongThoiVaLoiTests" test
$env:RUN_S309_E2E = 'true'
try {
    .\mvnw.cmd "-Dtest=S309ComplaintE2E" test
} finally {
    Remove-Item Env:RUN_S309_E2E
}
.\mvnw.cmd --batch-mode verify
```

Xem log giao diện tại `backend/target/s309-desktop.log` và `backend/target/s309-mobile.log`. Kết quả này chưa phải nghiệm thu RC.

## Lượt lịch sử trước review ngày 19/12/2026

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
