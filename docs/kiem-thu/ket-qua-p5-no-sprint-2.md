# P5 — Hồi quy Sprint 2 trên SE214

**604/604 test backend đạt trong một lượt**, gồm cả năm biến thể KV-VP-05. Frontend đạt 1/1 test phiên, lint và build thành công. Vite cảnh báo kích thước chunk vượt 500 kB.

- Lượt chạy `P5-20261215-SE214-R2` ngày 15/12/2026, UTC+7. Mã nguồn SE214 tại [f9da33a](https://github.com/kieta252UIT/se214-nhom-10/commit/f9da33a).
- Windows, JDK 21, Maven 3.9.16, PostgreSQL 17.12 riêng, Flyway V1–V13. [Log backend](bang-chung-p5/backend.txt) và [log frontend](bang-chung-p5/frontend.txt).
- [Bảng HTTP](bang-chung-p5/http.md) ghi 284 phản hồi trên 23 cặp phương thức và đường dẫn. **N03 và N16 còn mở** ở phần đối chiếu YAML ngoài repo và QA email. P5 thuộc backlog Sprint 3.

Phạm vi theo [danh sách chốt nợ Sprint 1 & hồi quy Sprint 2](../sprint-2/s2-01-chot-no-sprint-1.md).

## Phiên bản tin và báo cáo

[KV-VP-05](du-lieu-ky-vong-bao-cao-vi-pham-canh-tranh-s2.md#kv-vp-05--bản-được-xét-khi-tin-đã-sửa) dùng báo cáo tham chiếu V1. Test chèn báo cáo chờ vào PostgreSQL, sau đó gọi nghiệp vụ sửa tin, duyệt/từ chối và MockMvc đọc, quyết định báo cáo. Mỗi dòng dùng dữ liệu riêng.

| Biến thể | Bản KDV thấy và dùng để kết luận | Kết quả cần kiểm tra | Kết quả |
|---|---|---|---|
| a. V2 chờ, V1 vi phạm | V1 | Xác nhận, gỡ tin, kết thúc gói, 1 sự kiện | PASS |
| b. V2 chờ, V1 sạch | V1 | Bác bỏ, tin tiếp tục chờ, gói còn 5 ngày tạm dừng, 0 sự kiện | PASS |
| c. V2 được duyệt, sạch | V2 | Bác bỏ, tin vẫn được duyệt, 0 sự kiện | PASS |
| d. V2 được duyệt, vi phạm | V2 | Xác nhận, gỡ tin, 1 sự kiện | PASS |
| e. V2 bị từ chối, V1 vi phạm | V1 | Xác nhận, kết thúc gói, chỉ 1 sự kiện | PASS |

`p5BanSuaChoVaBanMoiDuocDuyet` kiểm V1 và ảnh trước khi duyệt V2. Sau đó cả ETag cũ và ETag mới kèm ID V1 đều trả 412 `PHIEN_BAN_CU`, không sinh sự kiện. Tải lại trả V2 và ảnh V2, quyết định với V2 thành công. Các test hồi quy khác kiểm 428 khi thiếu If-Match và hai lịch commit giữa gửi báo cáo với sửa tin. BR-02 cấm sửa tiếp tin đang chờ. QuanLyTinApiTests.suaTinSaiTrangThai xác nhận 409 TRANG_THAI_KHONG_HOP_LE. Chưa ép lịch đồng thời riêng giữa chủ sửa và KDV duyệt.

Cả năm ca kiểm tiêu đề theo phiên bản, trạng thái tin và báo cáo, thông báo của đúng người gửi, audit theo mã báo cáo và số sự kiện theo tin lẫn chủ tin. Ca e kiểm ngay sau từ chối V2 chưa có sự kiện. Ca chuyển bản dùng KDV khác duyệt V2 và kiểm hai ID ảnh khác nhau.

## Fixture G — lưu và bỏ lưu Y

Theo TSP-S2 dòng 24 được trích trong review #60, X có năm ngày xem, Y chỉ được lưu. Theo D0, giữ hành vi của fixture và đổi kết quả kỳ vọng theo công thức đang chạy. Phép cộng cũ 5 + 3 → 5 không còn áp dụng. Hai căn hộ khác khu vực giúp phân biệt đóng góp của Y trong công thức 60% cùng loại + 40% cùng khu vực.

`PostgreSqlGoiYIntegrationTests.p5FixtureGLuuVaBoY` ghi lượt xem X lúc 17 giờ Việt Nam các ngày 19–23/11/2030. Y đăng trước nhịp đầu một giờ. Tọa độ tin và vị trí truy vấn đều là (10.7, 106.7). Test gọi YeuThichService, kiểm danh sách yêu thích và dấu chờ tính trước mỗi nhịp, kiểm dấu đã xóa, đọc điểm Y từ PostgreSQL và gọi GET /api/recommendations với cookie của người dùng.

| Nhịp UTC 24/11/2030 | Sở thích Y | Điểm nền lưu DB | Điểm Y qua API | Kết quả |
|---|---:|---:|---:|---|
| 10:00 sau lưu | 60 + 40/6 ≈ 66,67 | 76,1929 | 83,335 | PASS |
| 10:05 sau bỏ | 60 + 40 × 0/5 = 60 | 71,4286 | 80 | PASS |

Điểm nền = (0,5 × sở thích + 0,2 × 100) / 0,7. API cộng 30% điểm vị trí với 70% điểm nền.

## N03 — TS1-005

Đã ghi HTTP theo phương thức, đường dẫn, status và mã lỗi từ các lớp kiểm thử MockMvc. Xem [bảng đối chiếu](bang-chung-p5/http.md). UUID được thay bằng {id}. Dấu gạch ngang chỉ trường mã lỗi không ghi nhận. Không lưu cookie, token, địa chỉ email hay nội dung request.

- AC-06 kiểm gửi báo cáo, giới hạn, ảnh, quyền và lỗi trường lyDo. Test `p5N03KiemTraLoiCapTruong` kiểm mã lỗi, thông điệp, cấu trúc truongLoi và số bản ghi sau yêu cầu lỗi.
- AC-08 kiểm hàng chờ 51 báo cáo, kích thước trang 50, mở đúng báo cáo thứ 51 và kiểm phiên bản.
- AC-09 kiểm danh sách tài khoản, lọc trạng thái, kích thước 51 bị chặn, phân quyền và trường nội bộ bị ẩn.
- Quyết định báo cáo ghi nhận 200/400/401/403/404/409/412/428. Bảng có cả ảnh theo bản báo cáo, danh sách tin cá nhân và quyền xem phiếu khóa.
- **N03 PARTIAL.** Theo phản hồi reviewer, bộ SE214_Documents có OpenAPI S1 0.3.0-design, S2 2.0.0-local và 2.0.0-design ở 03_Hop-dong-va-SQL. Chưa có bản sao trong workspace để so từng schema. Đã đối chiếu [ma trận](../ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md) và code. Theo D0, khi đồng bộ P8/S3-18 cần giữ `/api/report-images`, `/api/moderation/lock-requests`, `phienBanDaDuyetDaXemId`, `xac_nhan_vi_pham`, `/api/me/wallet` và alias `/api/wallet/me`. Ma trận 52 phản hồi cũ thuộc S3-16.

## N16 — Xác thực

| Ca | Bằng chứng và kết quả |
|---|---|
| TS1-010 | Verify và reset dùng provider giả lập với Clock, ba token độc lập tại 3.599 / 3.600 / 3.601 giây. Mã đầu được chấp nhận, hai mã sau bị từ chối. Với verify, email của hai tài khoản bị từ chối vẫn chưa xác minh. Quy ước hết hạn tại đúng 3.600 giây là giả định trong test. Reset kiểm mốc thu hồi chỉ tăng khi thành công. Adapter verify ánh xạ otp_expired sang InvalidVerificationLinkException. |
| TS1-011 | Gửi lại tại giây 15 bị giới hạn, Retry-After 45. Test hiện có chặn lần thứ 6 trong giờ. Sau khi giả lập SMTP lỗi, verify và reset đều bị chặn 429 ở giây 59, thử lại đúng 60 giây được 202 và ghi nhận một lần gửi thành công ở provider giả. |
| S1-SE347-03 | Giả lập lỗi gửi sau tạo tài khoản. HTTP 503 TAM_GIAN_DOAN, không Set-Cookie, đăng ký lại 409 EMAIL_DA_TON_TAI, gửi lại thành công 202 sau phục hồi, tài khoản vẫn chưa xác minh, không xóa bù tài khoản. |
| TS1-015 | Backend trả 503 khi DB gián đoạn và trả 200 sau phục hồi với cùng cookie. Khi mất mạng, bản cũ đặt isAuthenticated thành false. Sau sửa Axios phân biệt NETWORK_ERROR. Test dùng store và interceptor thực với adapter giả lập, giữ trạng thái qua mất mạng và 500/502/503/504, tải lại hồ sơ ở 200, xóa khi 401 hoặc 403 tài khoản khóa. Frontend CI chạy npm test. |

Adapter resend giữ lỗi giới hạn 429 và báo gián đoạn với 500/503. Lỗi 400/422 khi gửi lại không còn bị coi là liên kết hết hạn.

**Giữ N16 mở ở phần QA.** Dashboard dự án ht_bds_database hiển thị TTL 3.600 giây, OTP 6 chữ số. Chưa xác minh hạn mức gửi thực của dự án, ranh giới hết hạn thực tế hoặc thư đến hộp QA. Lỗi gửi được mô phỏng tại cổng Supabase. Hẹn kiểm hộp thư QA riêng ở S3-16. Chưa gửi email hay thay đổi cấu hình trên dự án dùng chung.

## Tái lập

Chỉ dùng DB cô lập có tên kết thúc bằng _test. Test Flyway có thao tác đặt lại schema. Thiết lập DB_TEST_URL, DB_TEST_USERNAME, DB_TEST_PASSWORD cho DB thử rồi chạy PowerShell từ thư mục backend.

~~~powershell
$env:ALLOW_TEST_SCHEMA_RESET='true'
.\mvnw.cmd -ntp '-Dp5.evidence=true' test
~~~

Trong frontend chạy lần lượt:

~~~powershell
npm.cmd ci
npm.cmd test
npm.cmd run lint
npm.cmd run build
~~~

Bằng chứng đã lọc nằm trong [kết quả backend](bang-chung-p5/backend.txt) và [kết quả frontend](bang-chung-p5/frontend.txt).
