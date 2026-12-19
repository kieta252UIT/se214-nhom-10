# S3-09 — Kết quả kiểm thử chức năng và biên

> **Cập nhật 19/12/2026.** Xem [kết quả bổ sung TS3-017, TS3-021, TS3-022 và TS3-025](ket-qua-kiem-thu-s3-09-dong-thoi-retry.md) sau khi ghép main@9830bfe. Báo cáo gồm hai kích thước màn hình, ca trừ xen nạp và kết quả tìm kiếm tiếng Việt theo locale PostgreSQL. Các trạng thái và giới hạn bên dưới phản ánh những lần chạy trước.

**Commit đã chạy** `83005fd52225936472f774b81190be7ffabe29ea` trên nhánh `test/s3-09-chuc-nang-bien`, sau `2770acb`, nền `main` tại `1e9f271f`. **Ngày chạy** 18/12/2026.

**Kết luận tại thời điểm chạy** Đạt các kiểm tra backend đã chạy. Chưa đủ bằng chứng đóng S3-09. Cần kiểm tra lại sau khi tích hợp S3-08 vào main, bổ sung các điểm lỗi còn thiếu, luồng nạp đồng thời và kiểm tra giao diện.

## Môi trường và kết quả cục bộ

Windows, JDK 21.0.6, Maven 3.9.16 offline, Spring MockMvc, Docker PostgreSQL 17.12. Mỗi bộ dùng cơ sở dữ liệu thử riêng. Các số dưới đây là kết quả Maven cục bộ, không cộng dồn các lần chạy trùng và không đại diện cho CI.

- **A · Nhánh S3-09** đạt 48/48, gồm KiemTraAnhUnitTest (13), DieuChinhViApiTests (1), PostgreSqlDieuChinhViTests (11), PostgreSqlKhieuNaiTests (21) và InMemoryKhieuNaiHttpTests (2).
- **B · Bản ghép thử** đạt 76/76. Ghép sạch A với [#79](https://github.com/kieta252UIT/se214-nhom-10/pull/79) tại `3f74773f088a692499ffe26f9faa6628ba00731d` (chứa main `ebe8b5c6`) bằng Git merge-tree, cây `364906e116162ccad0e75fa67b30053bdbbdc727`. InMemoryKhieuNaiHttpTests tăng lên 4, thêm PostgreSqlGiaiQuyetKhieuNaiTests (17), InMemoryGiaiQuyetKhieuNaiTests (2) và PostgreSqlMuaGoiDongThoiVaLoiTests (7). Chỉ chạy từ bản trích xuất, chưa ghép vào nhánh.
- **Kiểm tra riêng trên A** đạt 1/1 với `FRONTEND_ORIGIN=https://frontend.pr77.example`. PostgreSqlDieuChinhViTests cố định `app.security.allowed-origins=https://localhost` và gửi Origin localhost. Lượt này chỉ xác nhận test vẫn chạy khi có biến môi trường. Chưa kiểm tra CORS với origin triển khai.
- Cả ba lượt đều có 0 thất bại, 0 lỗi và 0 bỏ qua.

## Đối chiếu TSP-S3, AC-12 đến AC-14 và thứ tự khóa S3-03

| Mã ca | A · Nhánh S3-09 | B · Ghép thử với #79 | Kết quả và giới hạn |
|---|---|---|---|
| TS3-011 | Đạt | Đạt | Tạo phiếu cho giao dịch của người khác trả 404. |
| TS3-012 | Đạt | Đạt | Hai yêu cầu đồng thời cho cùng giao dịch trả 201 và 409, chỉ một phiếu chờ giải quyết. |
| TS3-013 | Đạt | Đạt | Gửi lại sau từ chối hoặc bù một phần cần liên kết phiếu trước và căn cứ mới. Chặn căn cứ toàn khoảng trắng, giữ tổng đã bù. |
| TS3-014 | Đạt | Đạt | Tạo phiếu với 0, 1, 5, 6 ảnh lần lượt trả 400, 201, 201, 400. |
| TS3-015 | Đạt | Đạt | Kiểm tra ảnh dùng chung và HTTP. Nhận JPG, PNG, WebP, chặn PDF giả ảnh, tệp rỗng và ảnh hỏng. Nhận 10.000.000 byte, trả 413 với 10.000.001 byte. |
| TS3-016 | Đạt | Đạt | Gửi lại ảnh và phiếu cùng khóa, cùng nội dung trả 200, đổi nội dung trả 409. |
| TS3-017 | Đạt API | Đạt API | Chủ phiếu và Admin đọc ảnh được, có no-store. Người khác và kiểm duyệt viên nhận 404. Chưa chạy UI. |
| TS3-018 | Bị chặn bởi S3-08 | Đạt | LO-02, hai Admin bồi hoàn 120.000 và điều chỉnh bù 100.000 theo cả hai thứ tự. Trần 179.000, một lệnh thành công, lệnh kia trả 409. |
| TS3-019 | Bị chặn bởi S3-08 | Đạt | Phiếu đã xử lý trả 409 với khóa mới. Replay đúng khóa trả kết quả cũ dù số dư thay đổi. LO-01 chỉ cộng một lần khi hai Admin cùng quyết định. |
| TS3-020 | Bị chặn bởi S3-08 | Đạt | Bù 100.000 rồi 79.000, hạn gói giữ nguyên. |
| TS3-021 | Bị chặn bởi S3-08 | Đạt một phần | Tiêm lỗi sau ghi audit và sau cập nhật phiếu, kiểm tra rollback. Chưa tiêm lỗi riêng tại từng bước ghi ví và sổ giao dịch. |
| TS3-022 | Bị chặn bởi S3-08 | Đạt API | Lý do không hợp lệ trả 400. Từ chối hợp lệ trả 200, phiếu chuyển sang da_tu_choi, ví giữ nguyên. Chưa chạy UI. |
| TS3-023 | Đạt | Đạt | MockMvc và PostgreSQL kiểm tra đầu vào, trừ vượt, trừ hết, cộng và gửi lại. Chi tiết bên dưới. |
| TS3-024 | Đạt | Đạt | HTTP 400 khi trừ kèm cờ bù bật, cộng bù thiếu giao dịch gốc hoặc gửi cờ null. |
| TS3-025 | Đạt một phần | Đạt một phần | A chạy hai điều chỉnh đồng thời. B có thêm LO-04 từ #78, điều chỉnh +200.000 xen mua gói −179.000 theo cả hai thứ tự, số dư từ 500.000 thành 521.000, kiểm tra replay và audit. Chưa chạy xen nạp ví do thiếu API nạp thực trên nền này. |
| TS3-026 | Đạt phần điều chỉnh, quyết định bị chặn bởi S3-08 | Đạt | A kiểm tra trần bù giữa các điều chỉnh cùng giao dịch gốc. B điều chỉnh bù 100.000 rồi duyệt bù 80.000 trả 409 vì chỉ còn 79.000. |

## Bằng chứng TS3-023 và TS3-024

`PostgreSqlDieuChinhViTests#kiemTraBienSoDuQuaApi` gửi POST tới `/api/admin/wallets/{id}/adjustments` với phiên Admin, CSRF, Origin và Idempotency-Key trừ ca cố ý thiếu khóa.

- HTTP 400 `DU_LIEU_KHONG_HOP_LE` với tiền 0, −5, 1.5, chuỗi "1000" hoặc "abc", chiều sai, thiếu lý do, lý do 4 ký tự, chỉ có U+2003, U+00A0 hoặc U+0085, chứa NUL, thiếu khóa và các tổ hợp sai của TS3-024.
- Trừ 500.001 trên ví 500.000 trả 409 `SO_DU_KHONG_DU`. Sau nhóm yêu cầu bị chặn, số dư vẫn 500.000, không có bút toán điều chỉnh hay audit điều chỉnh.
- Trừ đúng 500.000 trả 201, ví về 0. Cộng 12.345 trả 201, gửi lại cùng khóa trả 200. Đọc lại vi_dien_tu, giao_dich_vi và nhat_ky_kiem_toan cho thấy số dư 12.345, một bút toán cộng và hai audit cho hai biến động.

## Tái lập bằng PowerShell

Chạy từ thư mục gốc tại commit A, dùng JDK 21 và Maven 3.9.16 có sẵn trong PATH, đã có phụ thuộc trong cache. Chỉ bật ALLOW_TEST_SCHEMA_RESET cho DB thử dùng một lần. Tạo bản B trong thư mục tạm mới.

```powershell
$tree = git merge-tree --write-tree 83005fd52225936472f774b81190be7ffabe29ea 3f74773f088a692499ffe26f9faa6628ba00731d
if ($LASTEXITCODE -ne 0 -or $tree -ne '364906e116162ccad0e75fa67b30053bdbbdc727') { throw 'Sai cây ghép' }
$tmp = New-Item -ItemType Directory -Path (Join-Path $env:TEMP ([guid]::NewGuid().ToString()))
git archive --format=zip -o "$tmp/mix.zip" $tree backend frontend/src/types docs/sprint-3
Expand-Archive "$tmp/mix.zip" "$tmp/mix"
$tests = 'KiemTraAnhUnitTest,DieuChinhViApiTests,PostgreSqlDieuChinhViTests,PostgreSqlKhieuNaiTests,InMemoryKhieuNaiHttpTests'
$extra = 'PostgreSqlGiaiQuyetKhieuNaiTests,InMemoryGiaiQuyetKhieuNaiTests,PostgreSqlMuaGoiDongThoiVaLoiTests'
foreach ($port in 56177,56178) {
    $id = docker run --rm -d -p "127.0.0.1:${port}:5432" -e POSTGRES_DB=se214_test -e POSTGRES_USER=se214_test -e POSTGRES_PASSWORD=local-ci-only postgres:17-alpine
    if (!$id) { throw 'Docker' }
    try {
        Start-Sleep -Seconds 4
        if ((docker port $id 5432/tcp) -ne "127.0.0.1:$port") { throw 'Sai cổng DB' }
        $env:DB_TEST_URL = "jdbc:postgresql://127.0.0.1:$port/se214_test"
        $env:DB_TEST_USERNAME = 'se214_test'
        $env:DB_TEST_PASSWORD = 'local-ci-only'
        $env:ALLOW_TEST_SCHEMA_RESET = 'true'
        if ($port -eq 56177) {
            mvn -f backend/pom.xml -o -ntp "-Dtest=$tests" test
            if ($LASTEXITCODE) { throw 'A' }
            $oldOrigin = $env:FRONTEND_ORIGIN
            try {
                $env:FRONTEND_ORIGIN = 'https://frontend.pr77.example'
                mvn -f backend/pom.xml -o -ntp '-Dtest=PostgreSqlDieuChinhViTests#kiemTraBienSoDuQuaApi' test
            } finally { $env:FRONTEND_ORIGIN = $oldOrigin }
        } else {
            mvn -f "$tmp/mix/backend/pom.xml" -o -ntp "-Dtest=$tests,$extra" test
        }
        if ($LASTEXITCODE) { throw 'Maven' }
    } finally {
        $env:ALLOW_TEST_SCHEMA_RESET = $null
        docker stop $id
    }
}
```
