# Sao lưu và khôi phục PostgreSQL local

Dùng PowerShell từ gốc repo, container PostgreSQL 17 `se214-pg`, DB `se214_demo` và hai role theo [README](../../README.md). Chỉ thao tác trên máy local. Nếu đã từng phục hồi, thay `se214_demo` trong mọi lệnh bằng tên DB đang dùng, đối chiếu với `DB_URL` trước khi sao lưu. **Dừng ngay nếu lệnh trả lỗi**. Khi chuyển DB, dừng các backend của mình bằng Ctrl+C, ngừng ghi và phối hợp với người chạy job khác trước khi tiếp tục.

**Cảnh báo mất dữ liệu.** `DROP DATABASE` xóa cả DB, `DROP SCHEMA ... CASCADE` xóa schema và đối tượng phụ thuộc, `pg_restore --clean` xóa đối tượng trước khi phục hồi, `docker volume rm` xóa volume. Test backend cũng xóa schema. Không dùng các lệnh này trên DB demo. Quy trình dưới đây giữ DB cũ và phục hồi sang DB mới.

## 1. Sao lưu trước khi thay đổi

Dừng ghi để đối chiếu số liệu ở cùng một thời điểm. Chọn ổ an toàn ngoài repo, giới hạn quyền đọc vì bản dump chứa dữ liệu tài khoản, phiên và giao dịch. Ghi lại mã commit, mã băm file và kết quả truy vấn dưới đây cùng bản sao lưu.

```powershell
git rev-parse HEAD
$thuMuc = Join-Path $HOME 'se214-backups'
New-Item -ItemType Directory -Force -Path $thuMuc | Out-Null
$ten = 'se214-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.dump'
$banSao = Join-Path $thuMuc $ten
$kiemTra = 'SELECT current_database(), (SELECT count(*) FROM se214.tai_khoan) AS accounts, (SELECT count(*) FROM se214.tin_bat_dong_san) AS listings, (SELECT count(*) FROM se214.giao_dich_vi) AS entries, (SELECT sum(so_du_vnd) FROM se214.vi_dien_tu) AS balance;'
docker exec se214-pg psql -X -U se214_runtime -d se214_demo -c $kiemTra
if ($LASTEXITCODE -ne 0) { throw 'Kiem tra lai DB nguon' }
docker exec se214-pg pg_dump -U se214_migrator -d se214_demo -n se214 -Fc -f "/tmp/$ten"
if ($LASTEXITCODE -ne 0) { throw 'pg_dump failed' }
docker exec se214-pg pg_restore -l "/tmp/$ten" | Select-String 'flyway_schema_history|TABLE DATA se214 tai_khoan'
docker cp "se214-pg:/tmp/$ten" "$banSao"
if ($LASTEXITCODE -ne 0) { throw 'docker cp failed' }
Get-FileHash -Algorithm SHA256 -LiteralPath $banSao
```

Phải thấy cả lịch sử Flyway và dữ liệu bảng tài khoản trong danh mục. Dùng `-f` và `docker cp` để tránh PowerShell chuyển mã dữ liệu nhị phân. Chép bản sao ra nơi lưu độc lập. Chỉ phục hồi thử mới xác nhận được nội dung. Bảo vệ cả bản tạm trong `/tmp` của container.

Bản sao chỉ chứa schema `se214`. Role và mật khẩu, cấu hình mã hóa phiên, danh tính Supabase Auth và tệp Storage cần bảo quản riêng. Khôi phục metadata ảnh không khôi phục tệp đã mất.

## 2. Phục hồi sang DB trống

Dùng bản dump đáng tin cậy. Nếu mở PowerShell khác, đặt lại `$banSao` bằng đường dẫn đầy đủ tới file và chép dòng `$kiemTra` ở mục 1. So sánh SHA-256 với bản ghi khi sao lưu. Nếu mất cả container, dựng lại PostgreSQL và hai role có LOGIN theo bước 2 README trước. Không chạy Flyway vào DB đích trước khi restore.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath $banSao
docker cp "$banSao" se214-pg:/tmp/se214-restore.dump
if ($LASTEXITCODE -ne 0) { throw 'docker cp failed' }
docker exec se214-pg pg_restore -l /tmp/se214-restore.dump | Select-String 'SCHEMA - se214|flyway_schema_history'
```

Tạo tên DB mới mỗi lần thử. Cấp quyền tạo schema trên **DB mới** cho migrator bằng [bootstrap-roles.sql](../../backend/scripts/database/bootstrap-roles.sql). `--no-owner --no-privileges` để migrator sở hữu đối tượng và cấp lại quyền từ repo. `--single-transaction` giúp rollback nếu restore lỗi.

```powershell
$dbMoi = 'se214_restore_' + (Get-Date -Format 'yyyyMMdd_HHmmss')
docker exec se214-pg createdb -U postgres -T template0 $dbMoi
if ($LASTEXITCODE -ne 0) { throw 'Khong tao duoc DB moi' }
docker cp ./backend/scripts/database/bootstrap-roles.sql se214-pg:/tmp/bootstrap-roles.sql
docker exec se214-pg psql -X -U postgres -d $dbMoi -f /tmp/bootstrap-roles.sql
if ($LASTEXITCODE -ne 0) { throw 'Bootstrap failed' }
docker exec se214-pg pg_restore -U se214_migrator -d $dbMoi --no-owner --no-privileges --single-transaction --exit-on-error /tmp/se214-restore.dump
if ($LASTEXITCODE -ne 0) { throw 'Restore failed' }
docker exec se214-pg psql -X -U se214_migrator -d $dbMoi -c $kiemTra
```

Đối chiếu số liệu với bản ghi ở mục 1, trừ tên DB. Dùng JDK 21 và đúng phiên bản mã nguồn. Không cho ứng dụng ghi vào hai DB cùng lúc. Kiểm tra lịch sử trước khi nâng cấp.

```powershell
$env:FLYWAY_DB_URL = "jdbc:postgresql://127.0.0.1:55432/$dbMoi"
$env:FLYWAY_DB_USERNAME = 'se214_migrator'
$env:FLYWAY_DB_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host 'Mat khau migrator' -AsSecureString)).Password
Set-Location backend
.\mvnw.cmd flyway:info
```

Nếu chỉ có các migration mới `Pending` đã được duyệt, chạy `.\mvnw.cmd flyway:migrate` trong `backend`. Nếu thiếu file, sai checksum hoặc có `Failed`, dừng và xem mục 3. Khi đã khớp, tiếp tục từ `backend`.

```powershell
.\mvnw.cmd flyway:validate flyway:info
if ($LASTEXITCODE -ne 0) { throw 'Flyway validation failed' }
Set-Location ..
Remove-Item Env:FLYWAY_DB_PASSWORD
docker cp ./backend/scripts/database/cap-quyen-runtime.sql se214-pg:/tmp/cap-quyen-runtime.sql
docker exec se214-pg psql -X -U se214_migrator -d $dbMoi -f /tmp/cap-quyen-runtime.sql
if ($LASTEXITCODE -ne 0) { throw 'Grant failed' }
docker exec se214-pg psql -X -U se214_runtime -d $dbMoi -c $kiemTra
```

Kiểm tra `COMMIT`, số dòng và tổng số dư dưới role runtime. Giữ lại tên `$dbMoi`.

**Trước khi bật backend thử**, ghi lại tên hai bucket gốc trên Supabase local. Sao chép ảnh tin và ảnh bằng chứng vào hai bucket private mới, mỗi loại một bucket, giữ nguyên khóa tệp. Mặc định, cả hai job dọn ảnh bắt đầu quét sau 60 giây. Nếu dùng chung bucket, job có thể xóa ảnh còn tạm trong DB phục hồi dù DB nguồn đã gắn ảnh vào báo cáo sau khi sao lưu.

Trong **cùng cửa sổ**, làm bước 5 README, **thay dòng `DB_URL` bằng cả ba dòng dưới đây**. Dùng đúng tên hai bản sao vừa tạo. Giữ `DB_USERNAME=se214_runtime` và `FLYWAY_ENABLED=false`. Nếu chưa xác nhận cả hai bucket đều tách khỏi nguồn, không khởi động backend.

```powershell
$env:DB_URL = "jdbc:postgresql://127.0.0.1:55432/$dbMoi"
$env:SUPABASE_STORAGE_BUCKET = 'anh-tin-restore'
$env:SUPABASE_REPORT_STORAGE_BUCKET = 'anh-bang-chung-restore'
```

- Trước khi cho ghi trở lại, kiểm tra `/api/hello`, đăng nhập mới, tìm tin, mở ảnh và so sánh sổ ví. Kiểm tra riêng Auth, tài khoản bị khóa và phiên đã thu hồi vì bản sao có thể cũ hơn trạng thái hiện tại.
- Trước khi dùng lại Storage gốc, dừng backend. So sánh khóa tệp và trạng thái ảnh giữa hai DB trong `se214.anh_tin` (ảnh gốc và ảnh hiển thị) và `se214.anh_bang_chung`. Đối chiếu từng khóa với tệp trong bucket gốc tương ứng. Nếu còn chênh lệch chưa xử lý, tiếp tục dùng hai bucket sao chép cho DB phục hồi. Các lần khởi động và migrate sau cũng phải dùng đúng DB đích.
- Nếu kiểm tra thất bại, dừng backend, trả `DB_URL` và `FLYWAY_DB_URL` về DB cũ còn tốt, đặt lại cả hai biến bucket về tên gốc rồi chạy bản ứng dụng tương ứng. Nếu đã có giao dịch sau khi chuyển DB, ngừng ghi và đối chiếu trước khi quay lại. Không tự chép đè sổ ví.

**Kiểm tra bảo toàn ảnh trên máy local.** Sao lưu khi ảnh bằng chứng còn tạm, rồi gắn ảnh vào báo cáo ở DB nguồn trước khi hết hạn. Sau hơn 1 giờ kể từ lúc tạo ảnh, phục hồi và chạy thử với hai bucket sao chép như trên. Chờ một lượt quét, xác nhận tệp đã bị dọn ở bản sao. Dừng backend thử, quay lại DB nguồn cùng hai bucket gốc và kiểm tra báo cáo vẫn mở được ảnh.

## 3. Migration hỏng giữa chừng

1. Dừng các tiến trình migrate và backend của mình. Lưu lỗi SQL đầu tiên cùng phiên bản, thời điểm và commit, che thông tin kết nối nhạy cảm. Giữ bản sao tốt trước sự cố.
2. Từ gốc, xem lịch sử bằng chủ schema. Thay `se214_demo` bằng tên đích nếu đang phục hồi. Đối chiếu với `.\mvnw.cmd flyway:info` trong `backend` với `FLYWAY_DB_*` trỏ chính DB đó.

```powershell
docker exec se214-pg psql -X -U se214_migrator -d se214_demo -c 'SELECT installed_rank, version, description, success FROM se214.flyway_schema_history ORDER BY installed_rank DESC LIMIT 10;'
```

3. Nếu chưa có bảng lịch sử, kiểm tra đúng DB, quyền tạo schema và lỗi đầu tiên. Nếu phiên bản lỗi đã rollback hoàn toàn, các phiên bản thành công trước đó vẫn còn. Sửa nguyên nhân môi trường (quyền, dung lượng, kết nối), chạy lại bước 3 README trên đúng DB rồi cấp quyền runtime.
4. Nếu có DDL dở, `Failed`, checksum lệch hoặc thiếu phiên bản, kiểm tra lại nhánh và file gốc. Không sửa migration đã áp dụng, xóa lịch sử, ép `repair`, `baseline` hoặc tắt kiểm tra. Nếu chưa xác định được trạng thái nhất quán, dùng bản sao tốt ở mục 2 và báo người phụ trách DB.

## 4. Backend không lên

```powershell
docker ps -a --filter 'name=se214-pg'
docker exec se214-pg pg_isready -h 127.0.0.1 -U postgres -d se214_demo
Test-NetConnection 127.0.0.1 -Port 55432
Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
```

- Nếu container của mình đang dừng, chạy `docker start se214-pg`. Nếu 8080 bận, xác định tiến trình đang nghe. Không dừng dịch vụ khác.
- Đọc `Caused by` đầu tiên liên quan đến lỗi. Kiểm tra JDK, tên DB, `APP_REPOSITORY_TYPE` và mật khẩu đã nhập ở đúng cửa sổ.
- Kiểm tra mật khẩu từ **máy Windows có cài `psql`** qua cổng PostgreSQL mà backend sử dụng. Trong container, PostgreSQL có thể cho phép kết nối tới `127.0.0.1` mà không kiểm tra mật khẩu. Cờ `-W` chỉ buộc hiện lời nhắc.

```powershell
psql -X -h 127.0.0.1 -p 55432 -W -U se214_runtime -d se214_demo -c 'SELECT count(*) FROM se214.tai_khoan;'
$LASTEXITCODE
```

- Lần đầu cố ý nhập sai. Chỉ khi thấy lỗi dự kiến `password authentication failed` và mã thoát khác 0 mới chạy lại với mật khẩu đúng. Lần này phải thấy số dòng và mã thoát 0. Nếu nhập sai vẫn đọc được bảng, dừng và kiểm tra cấu hình xác thực PostgreSQL.
- Nếu thiếu bảng, kiểm tra Flyway trước. Nếu `permission denied`, chạy lại [script cấp quyền](../../backend/scripts/database/cap-quyen-runtime.sql) bằng migrator. Không chạy ứng dụng bằng superuser. Khởi động lại theo README, xác nhận `Invoke-RestMethod http://localhost:8080/api/hello`. Nếu chỉ đăng nhập lỗi 503, kiểm tra Supabase.

## 5. Job kẹt

Thay tên DB nếu đã chuyển sang bản phục hồi. Chạy hai lần cách nhau hơn một phút, so sánh với log backend.

```powershell
docker exec se214-pg psql -X -U se214_runtime -d se214_demo -c 'SELECT now(), job_name, instance_id, lease_until, last_heartbeat, last_processed_at, last_failed_at FROM se214.job_lease;'
docker exec se214-pg psql -X -U se214_runtime -d se214_demo -c 'SELECT count(*), min(cap_nhat_luc) FROM se214.goi_y_tai_khoan_can_tinh;'
docker exec se214-pg psql -X -U postgres -d se214_demo -c 'SELECT pid, state, wait_event_type, wait_event, pg_blocking_pids(pid) AS blockers FROM pg_stat_activity WHERE datname=current_database() AND pid <> pg_backend_pid();'
```

| Dấu hiệu | Xử lý |
|---|---|
| `JOB_TINH_DIEM_GOI_Y` bị bỏ qua | [Job gợi ý](../../backend/src/main/java/com/realestates/backend/recommendation/application/JobTinhDiemGoiYNenService.java) mặc định chạy lại sau 60 giây, giữ quyền chạy (lease) 2 phút, gia hạn mỗi 30 giây. Nếu tiến trình khác đang gia hạn, kiểm tra tiến độ và truy vấn bị chặn trước. |
| Hàng đợi tồn lâu, `last_processed_at` đứng yên | Kiểm tra quyền, lỗi DB và `last_failed_at`. Nếu tiến trình giữ lease đã chết, đợi qua `lease_until` và nhịp chạy kế tiếp. Nếu cần, khởi động lại một backend của mình. Xác nhận mốc xử lý tiến lên và hàng đợi giảm khi không có lượt xem mới. Không xóa dòng lease, sửa token hoặc đẩy mốc xử lý bằng SQL. |
| Ảnh tạm còn tồn | `AnhTinService` và `AnhBangChungService` mặc định quét sau 1 phút rồi cách 5 phút. Ảnh tin mặc định hết hạn sau 1.440 phút (`IMAGE_TEMP_TTL_MINUTES`), ảnh bằng chứng sau 1 giờ. Kiểm tra Storage, bucket và log lần quét sau. Không xóa bản ghi giữ khóa tệp. |
| Tài khoản kẹt khi đặt lại mật khẩu | `AuthPasswordResetReconciliationService` quét lúc khởi động và định kỳ mỗi phút. Kiểm tra Auth và service role. Nếu mã thao tác không khớp, giữ nguyên trạng thái, chuyển người phụ trách đối chiếu. Không tự đặt `san_sang`. |
