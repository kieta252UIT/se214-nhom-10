# Hệ thống tìm kiếm và gợi ý bất động sản

Website đăng, kiểm duyệt và tìm tin bất động sản. Xem [kịch bản demo Sprint 3](docs/ban-giao/kich-ban-demo-sprint-3.md) và [quy trình sao lưu, khôi phục](docs/ban-giao/quy-trinh-khoi-phuc.md).

## Dựng sạch trên Windows

Bắt đầu tại thư mục vừa clone, trong PowerShell 5.1 trở lên. Mỗi khối lệnh bắt đầu ở gốc repo, trừ khi có chỉ dẫn khác. **Dừng nếu lệnh báo lỗi**. Dùng PostgreSQL riêng trên máy cho dữ liệu ứng dụng. Supabase local cung cấp Auth và Storage trên cụm khác.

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

Chỉ chạy `docker run` lần đầu. Các ví dụ dùng DB `se214_demo` trên cổng `55432` và DB `se214_test` trên `55499`. Dùng tên và cổng còn trống, không dùng lại volume có dữ liệu. Nhập mật khẩu quản trị mới tại lời nhắc và cất riêng. Hàm dưới đây che ký tự lúc nhập.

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

Role mới là `NOLOGIN`. Trong **psql**, gõ lần lượt từng dòng, đặt hai mật khẩu riêng khi được hỏi. Dòng cuối quay về PowerShell.

```sql
\password se214_migrator
\password se214_runtime
ALTER ROLE se214_migrator LOGIN;
ALTER ROLE se214_runtime LOGIN;
\q
```

### 3. Chạy Flyway rồi cấp quyền runtime

[Plugin Maven](backend/pom.xml) đọc `FLYWAY_DB_*`. Chạy bằng chủ schema, kiểm tra `flyway:info` không còn phiên bản chờ hoặc lỗi (hiện có V1–V16). Flyway quản lý schema `se214` và checksum trong `flyway_schema_history`. Hibernate chỉ kiểm tra cấu trúc.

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

Có thể bỏ qua bước này nếu chỉ kiểm tra máy chủ và tìm kiếm công khai. Để demo, dùng [CLI ở gốc](package.json) và [cấu hình Supabase local](supabase/config.toml). Không chạy migration ứng dụng trên Supabase của nhóm.

```powershell
npm.cmd ci
npx.cmd supabase start
```

- Chỉ xem kết quả CLI trên máy riêng. Nếu cần xem lại thông tin kết nối, dùng `npx.cmd supabase status`. Không chia sẻ đầu ra có khóa.
- Vào Studio tại `http://127.0.0.1:54323` → Storage. Kiểm tra và tạo nếu thiếu **hai bucket private** khác nhau là `anh-tin` và `anh-bang-chung`. File cấu hình chỉ khai báo bucket đầu.
- Mở hộp thư thử tại `http://127.0.0.1:54324`. Supabase local bật xác nhận email. Nếu thư mặc định chỉ có liên kết, mở liên kết trong thư rồi đăng nhập tại `/dang-nhap` để đồng bộ xác minh. Chỉ nhập OTP tại `/xac-minh-email` khi thư có mã 6 chữ số.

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

Nếu đã làm bước 4, nhập hai khóa **cùng bộ Supabase local** từ CLI, chỉ ở backend. Dùng khóa `anon` và `service_role` dạng JWT tương ứng với adapter.

```powershell
$env:SUPABASE_URL = 'http://127.0.0.1:54321'
$env:SUPABASE_ANON_KEY = Read-Se214Secret 'Anon local'
$env:SUPABASE_SERVICE_ROLE_KEY = Read-Se214Secret 'Service role local'
```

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

### 7. Nạp dữ liệu demo (tùy chọn)

Sau bước 3 và 4, một lệnh ở gốc repo tạo 5 tài khoản đăng nhập được, 25 tin có ảnh ở nhiều trạng thái, ví chủ tin có 500.000 đồng và 3 báo cáo vi phạm chờ xử lý. Chỉ chạy trên DB demo của máy.

```powershell
.\scripts\demo\nap-du-lieu-demo.ps1
```

- Script hỏi một mật khẩu dùng chung cho 5 tài khoản rồi in danh sách email. Người dùng vào `/dang-nhap`, KDV và QTV vào `/staff/login`.
- Khóa Supabase lấy từ `SUPABASE_URL` và `SUPABASE_SERVICE_ROLE_KEY` nếu đã đặt, nếu chưa thì lấy từ Supabase local đang chạy. Script tự tạo hai bucket private nếu thiếu.
- Mặc định dùng container `se214-pg` và DB `se214_demo`. Đổi bằng `-DockerContainer`, `-Database`.
- Chạy lần hai sẽ báo đã nạp và dừng. Muốn nạp lại thì dựng DB mới.
- [Dữ liệu](scripts/demo/du-lieu-demo.sql) và [nguồn ảnh](scripts/demo/anh/NGUON-ANH.md) nằm cùng thư mục.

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
| Thanh toán | `PAYMENT_GATEWAY_MODE=mo_phong` mặc định, không thu tiền thật. `unconfigured` báo chưa sẵn sàng. Chưa có controller nạp ví hay webhook. | `CongThanhToanMoPhongAdapter`, `CongThanhToanFallbackConfig` |
| Xác minh bản đồ ở backend | `MAP_PROVIDER_MODE=sandbox` kiểm tra cục bộ, `osm` gọi Nominatim thật, `unconfigured` báo chưa cấu hình. `unavailable` giả lập gián đoạn, `fail` trả kết quả xác minh thất bại. | `MacDinhBanDoAdapter`, `OsmBanDoAdapter` |
| Vị trí trình duyệt | Trang chủ hỏi quyền định vị qua `navigator.geolocation`. Từ chối hoặc hết thời gian chờ thì vẫn lấy gợi ý không gửi tọa độ. | [HomePage](frontend/src/pages/public/HomePage.tsx) |
| Bản đồ và ảnh minh họa ở trình duyệt | Leaflet từ unpkg, lớp bản đồ Google, tìm địa chỉ Nominatim, nhúng OpenStreetMap và ảnh Unsplash vẫn dùng mạng kể cả khi backend chạy sandbox. Không có biến tắt chung. | [Form đăng tin](frontend/src/components/user/UploadPropertyForm.tsx), [chi tiết tin](frontend/src/pages/public/PropertyDetailPage.tsx) |

## Lỗi hay gặp

| Hiện tượng | Cách xử lý |
|---|---|
| Không tìm thấy Node hoặc npm | Cài Node vào PATH, mở lại PowerShell. Dùng `npm.cmd` nếu PowerShell chặn `npm.ps1`. |
| Maven báo sai Java hoặc thiếu compiler | Kiểm tra lại bước 1 ngay trong cửa sổ chạy Maven. `java -version` trên PATH có thể khác JDK mà `JAVA_HOME` chọn. Chạy `.\mvnw.cmd` trong `backend`. |
| Backend không lên, lỗi quyền hoặc Flyway | Kiểm tra DB, role và lịch sử theo [quy trình khôi phục](docs/ban-giao/quy-trinh-khoi-phuc.md). Đọc quyền thực tế trong SQL, bảng quyền Sprint 1 trong tài liệu cũ chưa liệt kê đủ. |
| API lỗi mạng, CSRF 403, mất phiên | Kiểm tra hai URL `/api/hello`, đúng `localhost:5173` và ba biến cookie ở bước 5. Xóa cookie local cũ sau khi đổi cấu hình. Kiểm tra cổng bằng `Get-NetTCPConnection -State Listen -LocalPort 5173,8080`. Chỉ dừng tiến trình của mình. |
| Đăng nhập trả **503** | Chưa cấu hình Supabase hoặc Auth không truy cập được. Kiểm tra bước 4–5 và khởi động lại backend trong phiên có biến. Chế độ bộ nhớ cũng gọi Auth. |
| `/staff/login` từ chối | Đăng ký mới luôn là `nguoi_dung`. Cần đặt `se214.tai_khoan.vai_tro` thành `kiem_duyet_vien` hoặc `quan_tri_vien` theo [bước chuẩn bị demo](docs/ban-giao/kich-ban-demo-sprint-3.md), đăng nhập lại và chọn đúng vai trò. |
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
