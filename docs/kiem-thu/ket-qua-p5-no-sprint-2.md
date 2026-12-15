# P5 — Hồi quy Sprint 2 trên SE214

**593/593 test backend đạt trong một lượt**, gồm cả năm biến thể KV-VP-05. Frontend đạt 1/1 test phiên, lint và build thành công. Vite cảnh báo kích thước chunk vượt 500 kB.

- Lượt chạy `P5-20261215-SE214` ngày 15/12/2026, UTC+7. Mã nguồn SE214 tại [3df6179](https://github.com/kieta252UIT/se214-nhom-10/commit/3df6179).
- Windows, JDK 21, Maven 3.9.16, PostgreSQL 17.12 riêng, Flyway V1–V13. [Log backend](bang-chung-p5/backend.txt) và [log frontend](bang-chung-p5/frontend.txt).
- [Bảng HTTP](bang-chung-p5/http.md) ghi 195 phản hồi trên 14 cặp phương thức và đường dẫn. **N03 và N16 còn mở** do thiếu hợp đồng API cũ và bằng chứng QA thực tế. Điểm 8 → 5 đã tái hiện ở thành phần sở thích với dữ liệu tự dựng.

Phạm vi theo [danh sách nợ Sprint 2](../sprint-2/s2-01-chot-no-sprint-1.md).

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

## Gợi ý 8 → 5

`PostgreSqlGoiYIntegrationTests.p5DiemSoThichTuTamXuongNam` dùng lịch sử thật qua repository PostgreSQL và đồng hồ cố định. Chọn tin đích đất nền, các tin đã xem đều là căn hộ, đúng một tin cùng khu vực. Dùng công thức hiện hành 60 × tỷ lệ cùng loại + 40 × tỷ lệ cùng khu vực.

| Thời điểm UTC ngày 24/11/2026 | Lượt trong cửa sổ | Điểm sở thích kỳ vọng và thực tế | Điểm nền tính bằng thuật toán |
|---|---:|---:|---:|
| 10:00 | 5 | 40/5 = 8 | 34,2857 |
| 10:05 | 8 | 40/8 = 5 | 32,1429 |
| 10:10 | 8 | 5 | 32,1429 |

PASS với bộ dữ liệu tự dựng. Điểm nền = (0,5 × sở thích + 0,2 × 100) / 0,7. Ca này tính bằng thuật toán sau khi đọc DB. Test `twoBeatsKeepQueueMarkerForViewAfterCheckpointAndRecomputeWithNextUser` kiểm job và điểm lưu riêng. Cần đối chiếu bộ dữ liệu TS2 gốc để xác nhận nhóm muốn đo điểm thành phần nào, vì ghi chú backlog chỉ nêu 8 → 5.

## N03 — TS1-005

Đã ghi HTTP theo phương thức, đường dẫn, status và mã lỗi từ các lớp kiểm thử MockMvc. Xem [bảng đối chiếu](bang-chung-p5/http.md). UUID được thay bằng {id}. Dấu gạch ngang chỉ trường mã lỗi không ghi nhận. Không lưu cookie, token, địa chỉ email hay nội dung request.

- AC-06 kiểm gửi báo cáo, giới hạn, ảnh, quyền và lỗi trường lyDo. Test `p5N03KiemTraLoiCapTruong` kiểm mã lỗi, thông điệp, cấu trúc truongLoi và số bản ghi sau yêu cầu lỗi.
- AC-08 kiểm hàng chờ 51 báo cáo, kích thước trang 50, mở đúng báo cáo thứ 51 và kiểm phiên bản.
- AC-09 kiểm danh sách tài khoản, lọc trạng thái, kích thước 51 bị chặn, phân quyền và trường nội bộ bị ẩn.
- [OpenAPI Sprint 3](../sprint-3/openapi-sprint-3.yaml) chỉ mô tả nhóm API mới. Test hợp đồng Sprint 3 không chứng minh các đường dẫn Sprint 2 khớp YAML. Chưa tìm được bản OpenAPI ứng với các API dùng lại. **Giữ N03 mở** đến khi có bản chuẩn để so schema, mã lỗi và quyền. Ma trận 52 phản hồi cũ được tài liệu nợ phân cho S3-16.

## N16 — Xác thực

| Ca | Bằng chứng và kết quả |
|---|---|
| TS1-010 | Provider giả lập với Clock, ba token độc lập tại 3.599 / 3.600 / 3.601 giây. Mã đầu được chấp nhận, hai mã sau bị từ chối, email vẫn chưa xác minh. Quy ước hết hạn tại đúng 3.600 giây là giả định trong test. Ca cũ kiểm mã sai và tái sử dụng. |
| TS1-011 | Gửi lại tại giây 15 bị giới hạn, Retry-After 45. Test hiện có chặn lần thứ 6 trong giờ. Sau khi giả lập SMTP lỗi, thử lại đúng 60 giây được 202 và ghi nhận một lần gửi thành công ở provider giả. |
| S1-SE347-03 | Giả lập lỗi gửi sau tạo tài khoản. Service báo lỗi provider, tài khoản vẫn chưa xác minh, không xóa bù tài khoản. |
| TS1-015 | Backend trả 503 khi DB gián đoạn và trả 200 sau phục hồi với cùng cookie. Khi mất mạng, bản cũ đặt isAuthenticated thành false. Sau sửa Axios phân biệt NETWORK_ERROR. Test dùng store và interceptor thực với adapter giả lập, giữ trạng thái qua mất mạng và 503, tải lại hồ sơ ở 200, xóa khi 401. |

**Giữ N16 mở ở phần QA.** Dashboard dự án ht_bds_database hiển thị TTL 3.600 giây, OTP 6 chữ số. Chưa xác minh hạn mức gửi thực của dự án, ranh giới hết hạn thực tế hoặc thư đến hộp QA. Lỗi gửi được mô phỏng tại cổng Supabase. Chưa gửi email hay thay đổi cấu hình trên dự án dùng chung.

## Tái lập

Chỉ dùng DB cô lập có tên kết thúc bằng _test. Test Flyway có thao tác đặt lại schema. Thiết lập DB_TEST_URL, DB_TEST_USERNAME, DB_TEST_PASSWORD cho DB thử rồi chạy PowerShell từ thư mục backend.

~~~powershell
$env:ALLOW_TEST_SCHEMA_RESET='true'
.\mvnw.cmd -ntp '-Dp5.evidence=true' test
.\mvnw.cmd -ntp '-Dtest=PostgreSqlKiemDuyetBaoCaoTests' test
~~~

Trong frontend chạy lần lượt:

~~~powershell
npm.cmd ci
node --test tests/p5-session.test.mjs
npm.cmd run lint
npm.cmd run build
~~~

Bằng chứng đã lọc nằm trong [kết quả backend](bang-chung-p5/backend.txt) và [kết quả frontend](bang-chung-p5/frontend.txt).
