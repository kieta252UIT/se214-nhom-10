# Hệ thống tìm kiếm và gợi ý bất động sản

Website đăng, kiểm duyệt và tìm tin bất động sản. Xem [kịch bản demo Sprint 3](docs/ban-giao/kich-ban-demo-sprint-3.md) và [quy trình sao lưu, khôi phục](docs/ban-giao/quy-trinh-khoi-phuc.md).

## Chọn cách chạy

Có hai cách. Cả hai đều chạy trên máy của bạn và dùng chung các bước 1–3, 5–7.

| | Demo mô phỏng | Dịch vụ thật |
|---|---|---|
| Cần tài khoản bên ngoài | Không | Supabase, payOS (tùy chọn) |
| Đăng nhập, email, ảnh | Supabase local chạy bằng Docker (bước 4A) | Dự án Supabase của bạn (bước 4B) |
| Nạp ví | Cổng mô phỏng: tự chọn kết quả thanh toán, không có tiền thật | payOS, chuyển khoản thật (bước 8) |
| Email xác minh | Vào hộp thư thử trên máy | Gửi tới hộp thư thật |

Chưa có tài khoản nào thì làm theo cột **Demo mô phỏng**; phần [Demo mô phỏng](#demo-mô-phỏng) liệt kê những gì chạy được. Đổi sang dịch vụ thật về sau chỉ cần đổi biến môi trường ở bước 5 và 8, không phải dựng lại cơ sở dữ liệu.

Dù chọn cách nào, **dữ liệu ứng dụng (tài khoản, tin đăng, ví, vai trò) luôn nằm trong PostgreSQL trên máy bạn**. Supabase chỉ lo đăng nhập, gửi email và lưu ảnh.

## Dựng sạch trên Windows

Bắt đầu tại thư mục vừa clone, trong PowerShell 5.1 trở lên. Mỗi khối lệnh bắt đầu ở gốc repo, trừ khi có chỉ dẫn khác. **Dừng nếu lệnh báo lỗi**.

Trong lúc dựng bạn tự đặt **ba mật khẩu mới** cho cơ sở dữ liệu: quản trị `postgres` (bước 2), `se214_migrator` và `se214_runtime` (cuối bước 2). Không lấy chúng từ đâu cả, tự nghĩ ra rồi cất riêng, vì các bước sau hỏi lại. Lời nhắc nhập mật khẩu chỉ hiện ra **sau khi chạy lệnh**, và ký tự gõ vào không hiện trên màn hình.

### 1. Kiểm tra công cụ

- [Git](https://git-scm.com/), Docker Desktop đang chạy Linux containers, [JDK 21](https://adoptium.net/) và [Node.js](https://nodejs.org/) 22 từ **22.22.0** kèm npm (theo `react-router` trong lockfile frontend).
- [Backend](backend/pom.xml) dùng Spring Boot 4.1.2. [Maven Wrapper](backend/.mvn/wrapper/maven-wrapper.properties) tự tải Maven 3.9.9. Dùng `psql`, `pg_dump` và `pg_restore` của image PostgreSQL 17.
- Cần mạng để tải thư viện và image lần đầu. VS Code và IntelliJ IDEA đều tùy chọn.

Trong mỗi cửa sổ chạy Maven, đặt `JAVA_HOME` tới **thư mục gốc JDK thật** chứa cả `bin\java.exe` và `bin\javac.exe`. Dán đường dẫn không kèm dấu nháy, không chọn thư mục Android Studio, `jbr` hay `bin`.

```powershell
git --version
node -v
npm.cmd -v
docker version
$env:JAVA_HOME = Read-Host 'Thu muc JDK 21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& "$env:JAVA_HOME\bin\javac.exe" -version
Set-Location backend
.\mvnw.cmd -v
Set-Location ..
```

Cả `javac` và Maven phải báo Java 21. Giữ cửa sổ này cho bước 2–5. Biến `$env:` chỉ có hiệu lực trong phiên và các tiến trình con.

### 2. Tạo PostgreSQL 17 và hai role

Chỉ chạy `docker run` lần đầu. Các ví dụ dùng DB `se214_demo` trên cổng `55432` và DB `se214_test` trên `55499`. Dùng tên và cổng còn trống, không dùng lại volume có dữ liệu. Dòng thứ tư hỏi mật khẩu quản trị: gõ một mật khẩu mới do bạn tự đặt rồi Enter. Hàm ở ba dòng đầu che ký tự lúc nhập.

```powershell
function Read-Se214Secret([string]$Prompt) {
    [Net.NetworkCredential]::new('', (Read-Host $Prompt -AsSecureString)).Password
}
$env:POSTGRES_PASSWORD = Read-Se214Secret 'Mat khau postgres local'
docker run -d --name se214-pg -p 127.0.0.1:55432:5432 -v se214-data:/var/lib/postgresql/data -e POSTGRES_DB=se214_demo -e POSTGRES_PASSWORD postgres:17
Remove-Item Env:POSTGRES_PASSWORD
docker exec se214-pg pg_isready -h 127.0.0.1 -U postgres -d se214_demo
```

Lặp lại `pg_isready` đến khi có `accepting connections`. Chạy [bootstrap](backend/scripts/database/bootstrap-roles.sql) bằng quản trị viên rồi vào `psql`.

```powershell
docker cp ./backend/scripts/database/bootstrap-roles.sql se214-pg:/tmp/bootstrap-roles.sql
docker exec se214-pg psql -X -U postgres -d se214_demo -f /tmp/bootstrap-roles.sql
docker exec -it se214-pg psql -X -U postgres -d se214_demo
```

Role mới là `NOLOGIN`. Lệnh cuối mở **psql** (dấu nhắc đổi thành `se214_demo=#`). Gõ lần lượt từng dòng dưới đây; hai dòng `\password` mỗi dòng hỏi mật khẩu mới hai lần, đặt hai mật khẩu khác nhau. Dòng cuối quay về PowerShell.

```sql
\password se214_migrator
\password se214_runtime
ALTER ROLE se214_migrator LOGIN;
ALTER ROLE se214_runtime LOGIN;
\q
```

### 3. Chạy Flyway rồi cấp quyền runtime

[Plugin Maven](backend/pom.xml) đọc `FLYWAY_DB_*`. Chạy bằng chủ schema, kiểm tra `flyway:info` không còn phiên bản chờ hoặc lỗi (hiện có V1–V19). Flyway quản lý schema `se214` và checksum trong `flyway_schema_history`. Hibernate chỉ kiểm tra cấu trúc.

```powershell
$env:FLYWAY_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/se214_demo'
$env:FLYWAY_DB_USERNAME = 'se214_migrator'
$env:FLYWAY_DB_PASSWORD = Read-Se214Secret 'Mat khau se214_migrator'
Set-Location backend
.\mvnw.cmd flyway:migrate flyway:validate flyway:info
Set-Location ..
```

Sau **mỗi lần migrate thành công**, mở kết nối mới bằng `se214_migrator` để chạy [script phân quyền](backend/scripts/database/cap-quyen-runtime.sql). Các lệnh `docker exec` ở đây dùng socket nội bộ của image local. Kiểm tra có `COMMIT` và truy vấn bằng runtime trả về số dòng.

```powershell
docker cp ./backend/scripts/database/cap-quyen-runtime.sql se214-pg:/tmp/cap-quyen-runtime.sql
docker exec se214-pg psql -X -U se214_migrator -d se214_demo -f /tmp/cap-quyen-runtime.sql
docker exec se214-pg psql -X -U se214_runtime -d se214_demo -c 'SELECT count(*) FROM se214.tai_khoan;'
Remove-Item Env:FLYWAY_DB_PASSWORD
```

### 4. Chuẩn bị Auth, email và ảnh

Làm **một trong hai** mục 4A hoặc 4B. Bỏ qua cả hai thì chỉ xem được trang công khai: đăng ký và đăng nhập sẽ trả lỗi 503, vì ứng dụng không có chế độ đăng nhập giả.

#### 4A. Supabase local (demo mô phỏng, không cần tài khoản)

Dùng [CLI ở gốc](package.json) và [cấu hình Supabase local](supabase/config.toml). Lần đầu tải image mất vài phút.

```powershell
npm.cmd ci
npx.cmd supabase start
```

- Lệnh in ra địa chỉ và các khóa của bộ Supabase trên máy. Xem lại bằng `npx.cmd supabase status`. Bước 5 cần `anon key` và `service_role key` trong đó.
- Vào Studio tại `http://127.0.0.1:54323` → Storage. Kiểm tra và tạo nếu thiếu **hai bucket private** khác nhau là `anh-tin` và `anh-bang-chung`. File cấu hình chỉ khai báo bucket đầu. Script dữ liệu demo ở bước 7 cũng tự tạo hai bucket này.
- Thư xác minh và thư quên mật khẩu không gửi ra ngoài. Mở hộp thư thử tại `http://127.0.0.1:54324` để đọc. Nếu thư chỉ có liên kết, mở liên kết trong thư rồi đăng nhập tại `/dang-nhap` để đồng bộ xác minh. Chỉ nhập OTP tại `/xac-minh-email` khi thư có mã 6 chữ số.

#### 4B. Dự án Supabase của bạn (dịch vụ thật)

Làm một lần trên dashboard của dự án tại [supabase.com](https://supabase.com/dashboard). Không chạy migration của ứng dụng lên Supabase: cơ sở dữ liệu của ứng dụng vẫn là PostgreSQL ở bước 2.

1. **Storage** → tạo hai bucket **private** tên `anh-tin` và `anh-bang-chung`.
2. **Authentication → URL Configuration** → đặt Site URL là `http://localhost:5173`.
3. **Authentication**, phần cài đặt đăng nhập bằng Email → bật xác nhận email (Confirm email).
4. **Project Settings → API** → chép Project URL, khóa `anon` và khóa `service_role`. Backend dùng hai khóa dạng JWT, bắt đầu bằng `eyJ`. Nếu trang chỉ hiện khóa `sb_publishable_…` và `sb_secret_…`, mở phần khóa cũ (Legacy API keys) để lấy.

Thư xác minh do Supabase gửi tới hộp thư thật. Máy chủ thư mặc định của Supabase giới hạn số thư gửi đi; muốn gửi nhiều hơn thì cấu hình SMTP riêng trên dashboard. Backend không có biến SMTP nào.

Khóa `service_role` có toàn quyền trên dự án Supabase. Chỉ nhập nó ở backend, không đưa vào biến `VITE_*`, tệp trong repo hay tin nhắn.

### 5. Chạy backend

Xem [tên biến mẫu](backend/.env.example) và [giá trị mặc định](backend/src/main/resources/application.yaml). Spring không tự nạp toàn bộ `.env`. Riêng `SupabaseAuthProperties` có đọc dự phòng một số biến Supabase. Đặt biến trực tiếp trong PowerShell. Nếu mở phiên mới, chạy lại phần JDK và định nghĩa hàm `Read-Se214Secret` ở bước 2.

```powershell
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:55432/se214_demo'
$env:DB_USERNAME = 'se214_runtime'
$env:DB_PASSWORD = Read-Se214Secret 'Mat khau se214_runtime'
$env:APP_REPOSITORY_TYPE = 'postgres'
$env:FLYWAY_ENABLED = 'false'
$env:PORT = '8080'
$env:FRONTEND_ORIGIN = 'http://localhost:5173'
$env:COOKIE_SECURE = 'false'
$env:SESSION_COOKIE_NAME = 'se214_local_session'
$env:CSRF_COOKIE_NAME = 'se214_local_csrf'
$env:MAP_PROVIDER_MODE = 'sandbox'
```

Chỉ dùng ba dòng cookie trên cho HTTP local. Khi chạy HTTPS, giữ mặc định Secure và tên có tiền tố `__Host-`. Flyway mặc định bật khi khởi động. Ở đây đã migrate riêng nên tắt trong tiến trình runtime, không cấp quyền DDL cho ứng dụng.

Tiếp theo nhập địa chỉ và hai khóa Supabase của bước 4, chỉ ở backend. Hai khóa phải cùng một bộ với địa chỉ.

Nếu làm 4A (Supabase local), lấy hai khóa từ `npx.cmd supabase status`:

```powershell
$env:SUPABASE_URL = 'http://127.0.0.1:54321'
$env:SUPABASE_ANON_KEY = Read-Se214Secret 'Anon key'
$env:SUPABASE_SERVICE_ROLE_KEY = Read-Se214Secret 'Service role key'
```

Nếu làm 4B (dự án Supabase của bạn), dòng đầu hỏi Project URL dạng `https://<mã-dự-án>.supabase.co`:

```powershell
$env:SUPABASE_URL = Read-Host 'Project URL'
$env:SUPABASE_ANON_KEY = Read-Se214Secret 'Anon key'
$env:SUPABASE_SERVICE_ROLE_KEY = Read-Se214Secret 'Service role key'
```

Cổng thanh toán mặc định là cổng mô phỏng, không cần cấu hình gì. Muốn nạp ví bằng tiền thật thì đặt thêm các biến ở [bước 8](#8-nạp-ví-bằng-payos-tùy-chọn) trước khi chạy lệnh dưới.

```powershell
Set-Location backend
.\mvnw.cmd spring-boot:run
```

Chờ `Started BackendApplication`. Những lần chạy sau, nếu container đã dừng, dùng `docker start se214-pg`, kiểm tra lại DB, bật Supabase và chạy bước 5. Khi có migration mới, dừng backend, sao lưu và làm lại bước 3 trước.

### 6. Chạy frontend

Trong **PowerShell thứ hai**, kiểm tra backend rồi chạy [các script frontend](frontend/package.json).

```powershell
Invoke-RestMethod http://localhost:8080/api/hello
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

Kết quả đầu phải là `Hello from Spring Boot!`. Mở **http://localhost:5173**. [Vite](frontend/vite.config.ts) chuyển tiếp `/api` tới `http://localhost:8080`. Giữ mặc định [Axios](frontend/src/services/api.ts), để trống `VITE_API_URL` và `VITE_API_BASE_URL`. Mở `http://localhost:5173/api/hello` để kiểm tra cả proxy. Dừng từng máy chủ bằng Ctrl+C ở cửa sổ tương ứng.

### 7. Nạp dữ liệu demo có sẵn tài khoản

Sau bước 3 và 4, một lệnh ở gốc repo tạo 5 tài khoản đăng nhập được, 25 tin có ảnh ở nhiều trạng thái, ví chủ tin có 500.000 đồng và 3 báo cáo vi phạm chờ xử lý. Chỉ chạy trên DB demo của máy.

```powershell
.\scripts\demo\nap-du-lieu-demo.ps1
```

| Vai trò | Email | Mật khẩu | Đăng nhập tại |
|---|---|---|---|
| Người dùng, chủ tin (ví 500.000 đồng) | `demo.user@test.com` | `123456` | `/dang-nhap` |
| Người dùng, chủ tin thứ hai | `demo.user2@test.com` | `123456` | `/dang-nhap` |
| Người dùng, người xem | `demo.user3@test.com` | `123456` | `/dang-nhap` |
| Kiểm duyệt viên | `demo.mod@test.com` | `123456` | `/staff/login` |
| Quản trị viên | `demo.admin@test.com` | `123456` | `/staff/login` |

- Mật khẩu trên công khai trong repo, chỉ dùng khi chạy trên máy. Nếu người khác truy cập được vào máy chủ, kể cả qua đường hầm ở bước 8, nạp bằng mật khẩu riêng: `.\scripts\demo\nap-du-lieu-demo.ps1 -MatKhau (Read-Host 'Mat khau' -AsSecureString)`.
- Các email này không phải hộp thư của bạn, nên đừng dùng để thử quên mật khẩu khi chạy Supabase thật. Đổi mật khẩu trên giao diện vẫn cần từ 8 ký tự.
- Khóa Supabase lấy từ `SUPABASE_URL` và `SUPABASE_SERVICE_ROLE_KEY` nếu đã đặt, nếu chưa thì lấy từ Supabase local đang chạy. Script tự tạo hai bucket private nếu thiếu.
- Mặc định dùng container `se214-pg` và DB `se214_demo`. Đổi bằng `-DockerContainer`, `-Database`.
- Chạy lần hai sẽ báo đã nạp và dừng. Muốn nạp lại thì dựng DB mới.
- [Dữ liệu](scripts/demo/du-lieu-demo.sql) và [nguồn ảnh](scripts/demo/anh/NGUON-ANH.md) nằm cùng thư mục.

Không dùng dữ liệu demo thì tự đăng ký tài khoản trên giao diện. Tài khoản mới luôn là người dùng thường. Vai trò lưu trong PostgreSQL của ứng dụng (`se214.tai_khoan.vai_tro`), nên đổi vai trò trên dashboard Supabase không có tác dụng. Cách cấp vai trò kiểm duyệt viên và quản trị viên nằm ở [bước chuẩn bị của kịch bản demo](docs/ban-giao/kich-ban-demo-sprint-3.md).

### 8. Nạp ví bằng payOS (tùy chọn)

Bỏ qua bước này để dùng cổng mô phỏng. **payOS không có môi trường thử: mọi giao dịch là chuyển khoản thật.** Số tiền nạp nhỏ nhất của ứng dụng là 10.000 đồng.

1. Tại [my.payos.vn](https://my.payos.vn), mở kênh thanh toán và lấy Client ID, API Key, Checksum Key.
2. Trong cửa sổ backend, dừng backend (Ctrl+C), đặt các biến sau rồi chạy lại lệnh `spring-boot:run` ở bước 5:

```powershell
$env:PAYMENT_GATEWAY_MODE = 'payos'
$env:PAYOS_CLIENT_ID = Read-Se214Secret 'payOS Client ID'
$env:PAYOS_API_KEY = Read-Se214Secret 'payOS API Key'
$env:PAYOS_CHECKSUM_KEY = Read-Se214Secret 'payOS Checksum Key'
$env:PAYOS_RETURN_URL = 'http://localhost:5173/vi-tien'
$env:PAYOS_CANCEL_URL = 'http://localhost:5173/vi-tien'
```

3. payOS báo kết quả bằng cách gọi vào backend, nên backend phải có một địa chỉ `https` truy cập được từ Internet. Trên máy cá nhân, mở một đường hầm tới cổng 8080 bằng công cụ như [cloudflared](https://github.com/cloudflare/cloudflared/releases) và ghi lại địa chỉ `https://…` được cấp:

```powershell
cloudflared tunnel --url http://localhost:8080
```

4. Trong một cửa sổ PowerShell khác, ở gốc repo, định nghĩa lại hàm `Read-Se214Secret` của bước 2, đặt lại hai biến `PAYOS_CLIENT_ID` và `PAYOS_API_KEY` như trên rồi đăng ký địa chỉ đó với payOS:

```powershell
.\scripts\payos\dang-ky-webhook.ps1 -DiaChiCongKhai https://dia-chi-duong-ham
```

5. Vào `/vi-tien`, tạo yêu cầu nạp, bấm **Mở trang thanh toán** và quét mã QR trong 5 phút. Số dư tự cập nhật sau vài giây.

- Địa chỉ đường hầm đổi sau mỗi lần mở lại. Khi đổi, chạy lại mục 4.
- Trong lúc đường hầm mở, ai có địa chỉ đều gọi được vào backend trên máy bạn. Tắt nó khi thử xong.
- Mỗi kênh payOS chỉ giữ một địa chỉ webhook. Đăng ký ở đây sẽ thay địa chỉ kênh đó đang dùng cho ứng dụng khác.
- Yêu cầu nạp tạo ở cổng này không đóng được khi chạy cổng kia. Đừng đổi cổng khi còn yêu cầu đang chờ thanh toán.

## Demo mô phỏng

Làm các bước 1–3, 4A, 5, 6, 7 và bỏ bước 8. Không cần tài khoản Supabase, payOS hay bất kỳ khóa nào từ bên ngoài; mọi thứ chạy trên máy bằng Docker.

| Phần | Chạy thế nào khi mô phỏng |
|---|---|
| Đăng ký, đăng nhập, quên mật khẩu | Chạy đủ qua Supabase local. Thư đọc ở hộp thư thử `http://127.0.0.1:54324`. |
| Tài khoản có sẵn | Bước 7 tạo 5 tài khoản `demo.<vai trò>@test.com`, mật khẩu `123456`: hai chủ tin, một người xem, một kiểm duyệt viên, một quản trị viên. |
| Đăng tin, tải ảnh, kiểm duyệt, tìm kiếm, báo cáo vi phạm | Chạy đủ. Ảnh lưu ở Supabase local. |
| Xác minh địa chỉ trên bản đồ | `MAP_PROVIDER_MODE=sandbox` kiểm tra cục bộ, không gọi dịch vụ ngoài. |
| Mua gói, trừ ví, điều chỉnh ví | Chạy đủ. Ví chủ tin của dữ liệu demo có sẵn 500.000 đồng. |
| Nạp ví | Chạy đủ, không có tiền thật. Tạo yêu cầu nạp ở `/vi-tien`, bấm **Mở trang thanh toán** để sang trang của cổng `[MÔ PHỎNG]`, rồi chọn kết quả: thành công, thất bại hoặc hủy. Chọn thành công thì ví được cộng sau vài giây. Không chọn gì thì yêu cầu hết hạn sau 5 phút. |
| Đối soát | Đối chiếu với sổ thu tiền riêng của cổng mô phỏng, gồm các khoản nạp mô phỏng đã chọn thành công. |

Trình duyệt vẫn cần mạng để tải bản đồ và ảnh minh họa, xem bảng [Thật và mô phỏng](#thật-và-mô-phỏng).

## Chạy kiểm thử

**Cảnh báo xóa dữ liệu.** [Test backend](backend/src/test/java/com/realestates/backend/database/TestDatabaseSettings.java) xóa cả schema `se214` bằng `CASCADE`. Chỉ dùng container riêng mới tạo bên dưới, DB thực tế phải kết thúc bằng `_test`. Dùng cửa sổ mới, thiết lập JDK như bước 1. Nếu tạo container thất bại, dừng ngay, không chạy test trên cổng đã có người dùng.

```powershell
$env:DB_TEST_PASSWORD = [guid]::NewGuid().ToString('N')
$env:POSTGRES_PASSWORD = $env:DB_TEST_PASSWORD
docker run -d --rm --name se214-test-pg -p 127.0.0.1:55499:5432 -e POSTGRES_DB=se214_test -e POSTGRES_PASSWORD postgres:17
Remove-Item Env:POSTGRES_PASSWORD
docker exec se214-test-pg pg_isready -h 127.0.0.1 -U postgres -d se214_test
```

Đợi `accepting connections` như bước 2 rồi chạy từ gốc.

```powershell
$env:DB_TEST_URL = 'jdbc:postgresql://127.0.0.1:55499/se214_test'
$env:DB_TEST_USERNAME = 'postgres'
$env:ALLOW_TEST_SCHEMA_RESET = 'true'
Set-Location backend
.\mvnw.cmd -B -ntp test
Set-Location ..
Remove-Item Env:ALLOW_TEST_SCHEMA_RESET, Env:DB_TEST_PASSWORD
```

Xem `Tests run:` và `BUILD SUCCESS`. **`docker stop se214-test-pg` xóa container thử và dữ liệu tạm do có `--rm`**. Chỉ chạy với container do mình vừa tạo.

Frontend dùng cửa sổ riêng từ gốc. Dừng Vite trước vì `npm ci` cài lại `node_modules`.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd test
npm.cmd run lint
npm.cmd run build
```

## Thật và mô phỏng

Mặc định dưới đây theo [application.yaml](backend/src/main/resources/application.yaml). Các tên lớp tra trong [mã backend](backend/src/main/java/com/realestates/backend/).

| Dịch vụ | Hành vi và cấu hình | Căn cứ |
|---|---|---|
| Dữ liệu nghiệp vụ | `APP_REPOSITORY_TYPE=postgres` lưu thật vào PostgreSQL. Mặc định `in-memory` mất dữ liệu khi khởi động lại và vẫn cần cấu hình datasource. | `PostgreSqlTaiKhoanRepository`, `InMemoryTaiKhoanRepository` |
| Supabase Auth | Gọi REST thật cả khi dùng bộ nhớ. `SUPABASE_URL` và `SUPABASE_ANON_KEY` cho đăng nhập (có thể dùng service role dự phòng). Đăng ký ưu tiên `SUPABASE_SERVICE_ROLE_KEY`. Không có nút bật Auth giả. | `SupabaseAuthRestClientAdapter` |
| Email xác minh, quên mật khẩu | Auth gửi qua nhà cung cấp. Local thu thư thử ở `[local_smtp]`, `enabled=true`. `[auth.email].enable_confirmations=true` yêu cầu xác nhận. Không có biến SMTP của Spring. Kháng cáo mở khóa nhận thủ công ngoài ứng dụng. | [config.toml](supabase/config.toml), `UserManagementPage` |
| Supabase Storage | `postgres` gọi REST bằng `SUPABASE_URL` và `SUPABASE_SERVICE_ROLE_KEY`. `SUPABASE_STORAGE_BUCKET` mặc định `anh-tin`, `SUPABASE_REPORT_STORAGE_BUCKET` mặc định `anh-bang-chung`. `in-memory` lưu ảnh trong RAM. | `SupabaseStorageRestClientAdapter`, `AnhBangChungStorageConfig` |
| Thanh toán | `PAYMENT_GATEWAY_MODE=mo_phong` mặc định, không thu tiền thật; trang `/mo-phong-cong-thanh-toan/pay/…` cho người demo chọn kết quả và chỉ hoạt động ở chế độ này. `payos` thu tiền thật qua payOS, cần ba khóa `PAYOS_*`; thiếu khóa thì báo chưa sẵn sàng. `unconfigured` báo chưa sẵn sàng. Webhook nhận tại `/api/payments/webhook/{mã nhà cung cấp}`. | `CongThanhToanMoPhongAdapter`, `ThanhToanMoPhongController`, `CongThanhToanPayosAdapter`, `CongThanhToanFallbackConfig` |
| Xác minh bản đồ ở backend | `MAP_PROVIDER_MODE=sandbox` kiểm tra cục bộ, `osm` gọi Nominatim thật, `unconfigured` báo chưa cấu hình. `unavailable` giả lập gián đoạn, `fail` trả kết quả xác minh thất bại. | `MacDinhBanDoAdapter`, `OsmBanDoAdapter` |
| Vị trí trình duyệt | Trang chủ hỏi quyền định vị qua `navigator.geolocation`. Từ chối hoặc hết thời gian chờ thì vẫn lấy gợi ý không gửi tọa độ. | [HomePage](frontend/src/pages/public/HomePage.tsx) |
| Bản đồ và ảnh minh họa ở trình duyệt | Leaflet từ unpkg, lớp bản đồ Google, tìm địa chỉ Nominatim và ảnh Unsplash vẫn dùng mạng kể cả khi backend chạy sandbox. Không có biến tắt chung. | [Form đăng tin](frontend/src/components/user/UploadPropertyForm.tsx), [chi tiết tin](frontend/src/pages/public/PropertyDetailPage.tsx) |

## Lỗi hay gặp

| Hiện tượng | Cách xử lý |
|---|---|
| Không tìm thấy Node hoặc npm | Cài Node vào PATH, mở lại PowerShell. Dùng `npm.cmd` nếu PowerShell chặn `npm.ps1`. |
| Maven báo sai Java hoặc thiếu compiler | Kiểm tra lại bước 1 ngay trong cửa sổ chạy Maven. `java -version` trên PATH có thể khác JDK mà `JAVA_HOME` chọn. Chạy `.\mvnw.cmd` trong `backend`. |
| Backend không lên, lỗi quyền hoặc Flyway | Kiểm tra DB, role và lịch sử theo [quy trình khôi phục](docs/ban-giao/quy-trinh-khoi-phuc.md). Đọc quyền thực tế trong SQL, bảng quyền Sprint 1 trong tài liệu cũ chưa liệt kê đủ. |
| API lỗi mạng, CSRF 403, mất phiên | Kiểm tra hai URL `/api/hello`, đúng `localhost:5173` và ba biến cookie ở bước 5. Xóa cookie local cũ sau khi đổi cấu hình. Kiểm tra cổng bằng `Get-NetTCPConnection -State Listen -LocalPort 5173,8080`. Chỉ dừng tiến trình của mình. |
| Đăng nhập trả **503** | Chưa cấu hình Supabase hoặc Auth không truy cập được. Kiểm tra bước 4–5 và khởi động lại backend trong phiên có biến. Chế độ bộ nhớ cũng gọi Auth. |
| `/staff/login` từ chối | Đăng ký mới luôn là `nguoi_dung`. Cần đặt `se214.tai_khoan.vai_tro` thành `kiem_duyet_vien` hoặc `quan_tri_vien` theo [bước chuẩn bị demo](docs/ban-giao/kich-ban-demo-sprint-3.md), đăng nhập lại và chọn đúng vai trò. |
| Đã đổi vai trò trên Supabase nhưng vẫn vào như người dùng thường | Vai trò nằm ở `se214.tai_khoan.vai_tro` trong PostgreSQL của ứng dụng, không nằm trong Supabase. Đổi ở đó rồi đăng nhập lại tại `/staff/login`. |
| Trang thanh toán mô phỏng báo không tìm thấy phiên | Backend đang chạy cổng khác (payOS), hoặc yêu cầu nạp được tạo trước khi đổi cổng. Tạo yêu cầu nạp mới. |
| Chuyển khoản payOS xong nhưng ví chưa cộng | Kiểm tra đường hầm còn mở và địa chỉ webhook đã đăng ký đúng địa chỉ hiện tại (bước 8). Nếu webhook không tới, ví vẫn được cộng khi yêu cầu nạp hết hạn 5 phút, vì backend tự hỏi lại payOS. |
| Nạp ví báo cổng thanh toán chưa sẵn sàng | `PAYMENT_GATEWAY_MODE=payos` nhưng thiếu một trong ba khóa `PAYOS_*`, hoặc khóa sai. Đặt lại rồi khởi động lại backend. |
| Đăng nhập được nhưng tải ảnh lên lỗi | Service role key dán sai, thiếu hoặc khác project sẽ làm upload lỗi. Nhập lại ở backend, kiểm tra hai bucket private và khởi động lại. Không đưa khóa vào `VITE_*`. |

## Cấu trúc và phát triển

- `frontend/src/` chứa `routes/`, `pages/`, `layouts/`, `components/`, `services/`, `hooks/`, `stores/`, `types/` và `utils/`.
- `backend/src/main/java/com/realestates/backend/` chia theo nghiệp vụ. `controller/` nhận HTTP, `application/` xử lý nghiệp vụ, `domain/` chứa mô hình và hợp đồng, `infrastructure/` triển khai adapter.
- [Migration](backend/src/main/resources/db/migration/) dùng Flyway. Thêm phiên bản mới, giữ nguyên file đã áp dụng. Xem [runbook DB](docs/database/README.md), [phân quyền](backend/scripts/database/README.md) và [Supabase local](supabase/README.md).
- Xem thêm [proxy HTTPS](proxy/README.md), [đo NFR](scripts/nfr/README.md) và [hợp đồng Sprint 3](docs/sprint-3/openapi-sprint-3.yaml).

### Các Lệnh npm Có Sẵn Trong Frontend

Chạy các lệnh này từ thư mục `frontend/`:

| Lệnh | Mô tả |
|---|---|
| `npm test` | Chạy kiểm thử Node.js |
| `npm run dev` | Khởi chạy máy chủ phát triển Vite |
| `npm run build` | Kiểm tra kiểu (TypeScript) và đóng gói production (`tsc -b && vite build`) |
| `npm run lint` | Chạy ESLint để quét lỗi cú pháp và quy chuẩn code (`eslint .`) |
| `npm run preview` | Xem trước bản build production trên máy cục bộ |

### Các Thư Viện Quan Trọng Được Cài Đặt

| Thư viện | Mục đích |
|---|---|
| **React 19** | Thư viện xây dựng giao diện người dùng |
| **TypeScript 5.8** | Kiểm soát kiểu dữ liệu tĩnh an toàn |
| **Vite 7** | Công cụ bundler và server phát triển tốc độ cao |
| **React Router 8** | Điều hướng và định tuyến các trang trong ứng dụng |
| **Axios** | Gửi request HTTP lên máy chủ Backend |
| **TanStack React Query 5** | Quản lý caching và đồng bộ dữ liệu từ server |
| **Zustand 5** | Quản lý trạng thái client-side gọn nhẹ |
| **ESLint 9** | Kiểm tra chất lượng và chuẩn mực code |

### Các Lệnh Biên Dịch Và Kiểm Thử

Chạy trong `backend/`. Mọi lệnh dưới đây trừ `compile` đều chạy test, cần DB thử riêng và quyền reset như trên.

| Lệnh trên Windows | Lệnh trên Linux / macOS | Mô tả |
|---|---|---|
| `.\mvnw.cmd compile` | `./mvnw compile` | Biên dịch mã nguồn Java |
| `.\mvnw.cmd test` | `./mvnw test` | Chạy unit/API và migration tests, cần PostgreSQL test riêng cùng `DB_TEST_*` |
| `.\mvnw.cmd package` | `./mvnw package` | Đóng gói ứng dụng thành file JAR |
| `.\mvnw.cmd verify` | `./mvnw verify` | Chạy test và thẩm định chất lượng dự án |
| `.\mvnw.cmd clean package` | `./mvnw clean package` | Dọn dẹp thư mục build cũ và đóng gói lại từ đầu |

### Các Thư Viện Backend Đang Sử Dụng

| Thư viện | Mục đích |
|---|---|
| **spring-boot-starter-webmvc** | Xây dựng RESTful Web APIs |
| **spring-boot-starter-actuator** | Giám sát tình trạng sức khỏe (health metrics) của ứng dụng |
| **spring-boot-starter-validation** | Kiểm tra dữ liệu đầu vào (Validation `@NotNull`, `@Size`,...) |
| **spring-boot-devtools** | Tự động reload ứng dụng khi thay đổi code |
| **Lombok** | Tự động sinh getter, setter, constructor bằng Annotation (`@Data`, `@Builder`) |

## Git và CI

Tách nhánh từ `origin/main`, chỉ thêm tệp đúng phạm vi rồi tạo PR vào `main`. Không đưa bí mật, bản dump, tệp `.env` hoặc cấu hình cá nhân lên Git.

### Những Thư Mục / Tệp Tuyệt Đối KHÔNG Đưa Lên Git

| Đường dẫn | Lý do không đưa lên Git |
|---|---|
| `node_modules/` | Thư viện npm đã cài (tự sinh từ `package-lock.json`) |
| `frontend/node_modules/` | Thư viện frontend cài đặt trên máy cá nhân |
| `backend/target/` | Thư mục chứa các file `.class` và file `.jar` đã build của Maven |
| `.env`, `.env.local` | File chứa mật khẩu, secret key, API key bí mật |
| `.idea/`, `.vscode/` | Cấu hình cài đặt riêng của từng IDE trên máy cá nhân |
| `dist/`, `build/` | Thư mục mã nguồn sau khi build production |

### Những Tệp BẮT BUỘC Phải Commit Lên Git

| Tệp | Lý do phải commit |
|---|---|
| `package-lock.json` | Đảm bảo mọi thành viên cài chính xác phiên bản npm giống nhau |
| `frontend/package-lock.json` | Khóa chính xác phiên bản thư viện giao diện |
| `backend/mvnw`, `backend/mvnw.cmd` | Bộ chạy Maven Wrapper đảm bảo môi trường build đồng nhất |
| `backend/.mvn/wrapper/maven-wrapper.properties` | Khai báo URL và phiên bản Maven tương thích |
| `supabase/config.toml` | Cấu hình chung cho môi trường database Supabase |
| `backend/src/main/resources/db/migration/V*.sql` | Lịch sử Flyway của schema ứng dụng |

[Gitleaks](.github/workflows/secret-scan.yml) quét bí mật. [Frontend CI](.github/workflows/frontend-ci.yml) và [Backend CI](.github/workflows/backend-ci.yml) lọc theo thư mục tương ứng hoặc chính file workflow.

### Nội Dung Các Bước Kiểm Tra Trong CI

**Frontend CI**
1. Khởi tạo môi trường Node.js 22 trên máy chủ Ubuntu ảo.
2. Cài đặt chính xác các gói dependencies (`npm ci`) dựa trên `frontend/package-lock.json`.
3. Chạy `npm test` rồi kiểm tra lỗi chuẩn code bằng ESLint (`npm run lint`).
4. Kiểm tra kiểu TypeScript và đóng gói thử nghiệm (`npm run build`).

**Backend CI**
1. Khởi tạo môi trường Java JDK 21 (Temurin) có sẵn bộ nhớ đệm Maven cache.
2. Cấp quyền thực thi cho script Maven Wrapper (`chmod +x mvnw`).
3. Khởi tạo PostgreSQL 17 riêng cho CI, cấp `DB_TEST_*` và quyền reset schema test; chạy toàn bộ test và đóng gói (`./mvnw --batch-mode verify`).
4. Lưu báo cáo Surefire để xem kết quả các ca migration và backend.

### Xử Lý Khi CI Bị Báo Lỗi (Đánh Dấu ✗ Đỏ)

Nếu một bước nào đó thất bại, GitHub sẽ hiển thị dấu chéo đỏ ✗ ở cạnh commit hoặc Pull Request:

1. Vào tab **Actions** trên giao diện kho chứa GitHub.
2. Bấm vào lần chạy workflow bị báo đỏ.
3. Bấm vào job gặp sự cố để xem log chi tiết.
4. Đọc kỹ dòng thông báo lỗi (thường là lỗi type TypeScript, lỗi cú pháp ESLint, hoặc test JUnit bị fail).
5. Sửa lỗi trên máy cá nhân, commit và đẩy lại lên nhánh. CI sẽ tự động kích hoạt chạy lại.

## Tài Liệu Tham Khảo Thêm

- [Tài liệu chính thức React](https://react.dev/)
- [Tài liệu chính thức Vite](https://vite.dev/)
- [Tài liệu Spring Boot](https://docs.spring.io/spring-boot/)
- [Tài liệu Supabase](https://supabase.com/docs)
- [Tài liệu GitHub Actions](https://docs.github.com/en/actions)
- [Hướng Dẫn Quản Lý Database Supabase](supabase/README.md)

---

## Giấy Phép & Mục Đích (License)

Dự án phục vụ mục đích học tập tại trường đại học.
