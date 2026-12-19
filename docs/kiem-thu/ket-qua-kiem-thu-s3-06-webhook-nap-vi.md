# S3-06 — Kết quả kiểm thử webhook nạp ví

## Chạy lại sau khi PR #80 đã gộp vào main — 19/12/2026

**89/89 test đạt**, 0 lỗi, 0 bỏ qua. Lượt chạy cục bộ tại `401a103` của PR #81 dùng mã backend giống hệt [main tại 9830bfe](https://github.com/kieta252UIT/se214-nhom-10/commit/9830bfe58812c0bb13de6e3a51c4169c0cbb61ca). Hai phiên bản chỉ khác báo cáo này. Kết quả chỉ tính bảy lớp có trong repo.

- **Môi trường** Windows, JDK 21, Maven 3.9.16, Spring MockMvc, PostgreSQL 17.12 trong container thử riêng, Flyway đến V18 và cổng thanh toán mô phỏng với kho dữ liệu tạm.

Các ca tích hợp xác nhận worker khôi phục khoản thu khi mất webhook, worker và webhook xử lý đồng thời chỉ cộng một lần, lỗi ghi sự kiện hoàn tác dữ liệu và gửi lại sau lỗi chỉ cộng một lần. Chưa thử giao diện WalletPage, cổng thật hoặc ngắt TCP.

### Bộ test đã chạy

| Bộ test | Số đạt |
|---|---:|
| PostgreSqlNapViIntegrationTests | 13 |
| PostgreSqlMuaGoiDongThoiVaLoiTests | 7 |
| NapViControllerMockMvcTest | 37 |
| NapViApplicationServiceTest | 4 |
| CongThanhToanMoPhongAdapterTest | 18 |
| DoiChieuKhoanThuNapViTest | 5 |
| QuyTacChuKyCallbackHmacSha256Test | 5 |
| **Tổng** | **89** |

### Cách chạy lại

Từ `backend` tại commit nêu trên, dùng PostgreSQL thử riêng với tên DB kết thúc bằng `_test`. Đặt `DB_TEST_URL`, `DB_TEST_USERNAME`, `DB_TEST_PASSWORD` và `ALLOW_TEST_SCHEMA_RESET=true` cho DB thử đó. Chạy bảy lớp trên đúng commit đã ghi để tái lập số lượt. Số ca có thể thay đổi khi các PR khác bổ sung kiểm thử.

```powershell
.\mvnw.cmd --batch-mode "-Dtest=PostgreSqlNapViIntegrationTests,NapViControllerMockMvcTest,NapViApplicationServiceTest,CongThanhToanMoPhongAdapterTest,DoiChieuKhoanThuNapViTest,QuyTacChuKyCallbackHmacSha256Test,PostgreSqlMuaGoiDongThoiVaLoiTests" test
```

[Đặc tả TSP-S3 tại commit kiểm thử](https://github.com/kieta252UIT/se214-nhom-10/blob/9830bfe58812c0bb13de6e3a51c4169c0cbb61ca/docs/kiem-thu/test-specification-sprint-3.md)

### Ghi chú lịch sử về 11 lượt tạm trên PR #80

Tại `f812afe` ngày 19/12/2026, ngoài 89 test có trong repo còn có 11 lượt MockMvc và PostgreSQL chạy trên bản trích riêng của `PostgreSqlNapViIntegrationTests`. Các ca tạm không nằm trong Git, không được chạy lại và không tính vào 89/89 ở trên.

- Lượt đầu có **97/99** lượt đạt. Hai mẫu TS3-004 trả `400` trong khi ca kiểm thử tạm giả định `401`. TSP-S3 yêu cầu chặn nguồn và giữ nguyên ví, còn mã `NGUON_KHONG_DANG_TIN_CAY` được kiểm ở adapter/domain. Lượt sau xác nhận thêm mã lỗi HTTP thực tế và kiểm lại trạng thái DB. Không sửa mã backend của PR.

### Kết quả chi tiết của lượt cũ tại `f812afe`

Bảng này giữ lại bằng chứng từ cả hai nhóm của lượt cũ, bao gồm các phản hồi HTTP và số dư đo bằng ca tạm. Lệnh chạy lại ở trên không tái lập toàn bộ bảng.

| Mã ca | Biến thể | Phản hồi thực tế và trạng thái PostgreSQL | Kết luận |
|---|---|---|---|
| TS3-004 | Nguồn redirect | Adapter và domain từ chối nguồn không tin cậy. Mẫu tương ứng qua HTTP trả **400 DU_LIEU_KHONG_HOP_LE**, yêu cầu vẫn `cho_thanh_toan`, số dư **0 VNĐ**, **0** bút toán. | Đạt điều kiện từ chối và không cộng ví. |
| TS3-004 | Nguồn client tự khai | Adapter và domain từ chối nguồn không tin cậy. Mẫu tương ứng qua HTTP trả **400 DU_LIEU_KHONG_HOP_LE**, yêu cầu vẫn `cho_thanh_toan`, số dư **0 VNĐ**, **0** bút toán. | Đạt điều kiện từ chối và không cộng ví. |
| TS3-005 | Sai chữ ký | **401 CHU_KY_WEBHOOK_KHONG_HOP_LE**. Yêu cầu 50.000 VNĐ vẫn `cho_thanh_toan`, ví **0 VNĐ**, **0** bút toán. Ca MockMvc với kho in-memory cũng xác nhận dữ liệu bị sửa trả 401. | Đạt. |
| TS3-005 | Sai mã yêu cầu | **400 DU_LIEU_KHONG_HOP_LE**. Yêu cầu gốc vẫn `cho_thanh_toan`, ví **0 VNĐ**, **0** bút toán. | Đạt. |
| TS3-005 | Sai số tiền | **400 DU_LIEU_KHONG_HOP_LE**. Yêu cầu vẫn `cho_thanh_toan`, ví **0 VNĐ**, **0** bút toán. | Đạt. |
| TS3-005 | Đơn vị tiền khác VND | **400 DU_LIEU_KHONG_HOP_LE**. Yêu cầu vẫn `cho_thanh_toan`, ví **0 VNĐ**, **0** bút toán. | Đạt. |
| TS3-005 | Khoản thu không có trên sổ cổng | Adapter mô phỏng từ chối với `KHONG_TIM_THAY_BANG_CHUNG_CONG`. | Đạt ở adapter. Chưa chạy biến thể riêng này qua HTTP/PostgreSQL. |
| TS3-006 | Hai callback cùng khoản thu chạy đồng thời | Cổng mô phỏng và service PostgreSQL trả đúng một `CONG_VI_MOT_LAN` và một `DA_GHI_NHAN_BO_QUA_LAP`. Ví kết thúc ở **10.000.000 VNĐ**, đúng **1** bút toán `nap_tien` thành công. | Đạt ở tầng service/DB. |
| TS3-006 | Mất phản hồi sau commit rồi gửi lại | MockMvc mô phỏng phía gọi mất phản hồi sau khi xử lý. DB đã ghi **100.000 VNĐ** và **1** bút toán. Gửi lại trả **200 DA_GHI_NHAN_BO_QUA_LAP**, cả số dư lẫn số bút toán giữ nguyên. | Đạt với mô phỏng. Chưa thử ngắt kết nối TCP. |
| TS3-007 | Thanh toán trong hạn, callback đến sau hạn | Worker đã đóng phiên. Callback trả **200**, `thanhToanQuaHan=false`. Yêu cầu chuyển sang `thanh_cong`, ví **10.000 VNĐ**, **1** bút toán. Ca trả tiền đúng mốc hết hạn cũng lưu cờ `false` trong DB. | Đạt. |
| TS3-008 | Thanh toán thật sự quá hạn sau khi worker hủy | Callback trả **200**, `thanhToanQuaHan=true`. DB lưu `thanh_cong`, giữ lý do đóng `het_han`, ví **10.000 VNĐ**, **1** bút toán. | Đạt với hủy do worker. |
| TS3-008 | Thanh toán quá hạn sau callback báo hủy | Callback hủy trả **200**, trạng thái `da_huy`. Callback thanh toán trả **200**, cờ quá hạn `true`. DB giữ cả sự kiện `CAP_NHAT_THAT_BAI_HOAC_HUY` và `CONG_VI_MOT_LAN`, ví **10.000 VNĐ**, **1** bút toán. | Đạt với hủy từ cổng. |
| TS3-009 | Khóa tài khoản sau khi tạo yêu cầu nạp | Webhook hợp lệ trả **200**, cộng **10.000 VNĐ**. Gửi lại trả **200** với cờ đã ghi nhận và DB vẫn có **1** bút toán. Ca hồi quy mua gói độc lập trên PostgreSQL trả **403 TAI_KHOAN_BI_KHOA** khi mua xen lúc khóa và khi dùng phiên cũ gửi lại. | Hai hành vi đạt ở hai fixture riêng. Chưa chạy nối tiếp trên cùng một tài khoản. |

---

## Lượt kiểm thử ban đầu — 13/12/2026

**Ngày chạy:** 13/12/2026

**Mã nguồn:** `kieta252UIT/se214-nhom-10`, `main` tại `13cb0bc13437bc2ae59d672a3805761caeafffc3`

**Môi trường:** Windows, JDK 21.0.6, Maven 3.9.16, JUnit 5, cổng thanh toán mô phỏng và PostgreSQL 17.12 trên cơ sở dữ liệu thử riêng.

**Kết quả:** 11 test thành phần hoặc hồi quy liên quan đạt. Sáu nhóm ca trong bảng có bằng chứng một phần, còn kiểm thử webhook qua HTTP và đối chiếu bút toán nạp ví bị chặn.

### Kết quả theo ca

| Mã | Ca kiểm thử | Kết quả thực tế | Còn bị chặn |
|---|---|---|---|
| TS3-004 | Dữ liệu từ redirect và client tự khai | Adapter và domain đều từ chối với `NGUON_KHONG_DANG_TIN_CAY`. | Gọi API và đối chiếu ví trước/sau. |
| TS3-005 | Sai chữ ký, sai mã yêu cầu, sai số tiền, sai đơn vị tiền tệ, khoản thu không có trên sổ cổng | Adapter trả lần lượt `CHU_KY_KHONG_HOP_LE`, `SAI_MA_YEU_CAU_NAP`, `SAI_SO_TIEN_THANH_TOAN`, `SAI_DON_VI_TIEN_TE`, `KHONG_TIM_THAY_BANG_CHUNG_CONG`. Test HMAC cũng từ chối nội dung bị sửa hoặc chữ ký sai. | Xác minh mã HTTP, trạng thái yêu cầu nạp và số bút toán sau từng request. |
| TS3-006 | Gửi lặp đồng thời và gửi lại sau khi mất phản hồi | 8 luồng đồng bộ bằng `CountDownLatch` ở adapter cùng xác minh một mã thu. Sổ cổng mô phỏng sau khi mở lại có đúng **1 khoản thu 500.000 VNĐ**. Domain trả `DA_GHI_NHAN_BO_QUA_LAP` cho cùng mã thu của yêu cầu đã thành công. | Gửi webhook đồng thời trên PostgreSQL, mô phỏng mất phản hồi **sau commit**, gửi lại và đếm bút toán `nap_tien` thực tế. Sổ cổng mô phỏng chỉ xác nhận khoản thu tại cổng. |
| TS3-007 | Thanh toán trong hạn nhưng callback đến muộn | Adapter xác minh callback đến sau hạn cho khoản được thanh toán trong hạn. Ca domain đúng mốc hạn, trên yêu cầu `cho_thanh_toan`, trả `CONG_VI_MOT_LAN` và `thanhToanQuaHan=false`. | Xác minh trạng thái đã lưu, cờ quá hạn trả về qua API và số tiền tăng trong ví. |
| TS3-008 | Thanh toán thực sự quá hạn khi yêu cầu đã hủy | Adapter xác minh được khoản thu sau hạn. Ca domain với `da_huy`, thanh toán sau hạn 1 giây, trả `CONG_VI_MOT_LAN` và `thanhToanQuaHan=true`. | Xác minh yêu cầu chuyển trạng thái sau commit, giữ lịch sử hủy và ghi đúng một bút toán nạp ví. |
| TS3-009 | Khóa tài khoản giữa lúc tạo nạp và nhận tiền, đồng thời chặn mua gói | Ca hồi quy mua gói trên PostgreSQL trả HTTP **403** `TAI_KHOAN_BI_KHOA` cho cả yêu cầu mua xen lúc khóa và lần phát lại sau khóa. Số dư giữ **451.000 VNĐ**, chỉ có **1 bút toán mua gói** phát sinh trước khi khóa. | Nhận webhook thanh toán hợp lệ sau khi khóa và xác minh ví vẫn được ghi có đúng một lần. |

### Bằng chứng và điều kiện chạy tiếp

| Bộ test đã chạy | Số đạt |
|---|---:|
| `CongThanhToanMoPhongAdapterTest` — callback mô phỏng, mã thu không tồn tại, đồng thời 8 luồng | 3 |
| `DoiChieuKhoanThuNapViTest` — nguồn, khớp dữ liệu, thời hạn, lặp và hai biến thể tại mốc hạn | 6 |
| `QuyTacChuKyCallbackHmacSha256Test` — nội dung thay đổi và chữ ký sai | 1 |
| `PostgreSqlMuaGoiDongThoiVaLoiTests` — mua và phát lại khi tài khoản bị khóa | 1 |
| **Tổng** | **11** |

Một test chẩn đoán chạy riêng trên ứng dụng Spring MVC không tìm thấy handler cho `/wallet/deposits` hoặc `/payments/webhook`, trong khi route mua gói có mặt. Vì vậy chưa thể ghi nhận kết quả webhook HTTP hay kết luận số lần cộng số dư trên DB. Ca tích hợp cần SHA triển khai **S3-05**. Khi có SHA, dùng cùng một mã thu cho hai request đồng thời, chạy riêng ca mất phản hồi sau commit, rồi chụp trạng thái yêu cầu, số dư và ledger trước/sau.

[Đặc tả kiểm thử Sprint 3](https://github.com/kieta252UIT/se214-nhom-10/blob/13cb0bc13437bc2ae59d672a3805761caeafffc3/docs/kiem-thu/test-specification-sprint-3.md) · [Hợp đồng OpenAPI Sprint 3](https://github.com/kieta252UIT/se214-nhom-10/blob/13cb0bc13437bc2ae59d672a3805761caeafffc3/docs/sprint-3/openapi-sprint-3.yaml)
