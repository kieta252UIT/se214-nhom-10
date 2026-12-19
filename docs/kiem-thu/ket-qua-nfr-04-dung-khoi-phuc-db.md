# S3-14 · NFR-04 — Dừng và khôi phục PostgreSQL giữa tải ghi

Ngày 19/12/2026 · Nhánh `test/s3-14-nfr-04` · Mã bài kiểm thử `50f79fb5347656a9c623039e391ff5b3bdfc23e2`

**Đạt kiểm tra toàn vẹn và retry ở cả bốn luồng trong hai lượt dừng DB.** Ngay sau khôi phục, cả bốn giao dịch chưa commit đều được hoàn tác. Mỗi yêu cầu gửi lại thành công đúng một lần. Hai API mua gói và gửi khiếu nại trả `500 LOI_HE_THONG` lúc mất DB ở cả hai lượt. Cần rà lại cách báo gián đoạn cho client trước khi chốt RC.

## Kết quả từng luồng

Các cột retry và replay lần lượt là lần gửi đầu tiên sau khôi phục và lần gửi lặp sau khi đã nhận thành công. Mỗi luồng sử dụng cùng nội dung và khóa ý định qua các lần gửi. Webhook dùng lại nguyên callback đã ký.

| Luồng và điểm dừng trong giao dịch | Khi dừng | Sau khôi phục, trước retry | Retry | Replay và dữ liệu cuối |
|---|---|---|---|---|
| Nạp 100.000 VND qua webhook, sau INSERT vào `su_kien_thanh_toan` | 503 `TAM_GIAN_DOAN` | Ví 0, yêu cầu `cho_thanh_toan`, 0 bút toán nạp | 200 `CONG_VI_MOT_LAN` | 200 `DA_GHI_NHAN_BO_QUA_LAP`. Ví 100.000, yêu cầu `thanh_cong`, 1 bút toán nạp, 1 sự kiện cộng. |
| Mua gói 30 ngày giá 179.000 VND, sau INSERT vào `lan_mua_goi` | 500 `LOI_HE_THONG` | Ví 500.000, 0 bút toán mua, 0 gói, 0 lần mua | 200, số dư 321.000 | 200, cùng mã giao dịch. Ví 321.000, 1 bút toán mua, 1 gói, 1 lần mua. |
| Đăng tin, sau INSERT vào `yeu_cau_ghi` | 503 `TAM_GIAN_DOAN` | Chủ thử có 0 tin, 0 ý định ghi, ảnh `tam` | 201, tạo 1 tin | 201, cùng ID tin. 1 tin, 1 phiên bản, 1 ý định ghi, ảnh `da_gan`. |
| Gửi khiếu nại cho giao dịch mua riêng, sau UPDATE vào `anh_khieu_nai` | 500 `LOI_HE_THONG` | 0 phiếu cho giao dịch gốc, ảnh `tam` | 201, tạo 1 phiếu | 200, cùng ID phiếu. 1 phiếu, ảnh `da_gan`. |

Tổng bút toán thành công theo chiều cộng và trừ khớp với số dư từng ví được kiểm ở cả bốn mốc. Số liệu trong bảng chỉ tính trên dữ liệu thử của từng luồng.

## Môi trường và cách gây gián đoạn

- Mã ứng dụng của [PR #80](https://github.com/kieta252UIT/se214-nhom-10/pull/80) tại `f812afedd6b13bd4664cd9fb762bb6ac71af3864`, đã chứa `main` tại `0d9c146`. Đây là lượt đo trước RC.
- Windows, JDK 21.0.6, Maven Wrapper 3.9.9, Spring Boot 4.1.2, MockMvc, PostgreSQL 17.12 Docker, Flyway V18, cổng thanh toán mô phỏng. Mỗi lượt dùng container mới, cổng loopback riêng và kho mô phỏng riêng.
- Seed [bộ dữ liệu S3-13](../../scripts/nfr/seed-nfr-sprint-3.sql) và xác nhận 1.000 tài khoản, 10.000 tin trước khi thêm bốn tài khoản người dùng, một KDV và dữ liệu chuẩn bị. Dùng ảnh tạm dạng bản ghi DB. Giao dịch gốc của phiếu được tạo qua API mua gói.
- Bốn request MockMvc chạy song song. Trigger AFTER của từng bảng chờ một khóa advisory riêng. Chỉ gọi `docker stop -t 15` khi `pg_locks` ghi nhận đủ 4 khóa đang chờ. Xác nhận container đã dừng, thu phản hồi và gọi `docker start` trên chính container đó. Giữ nguyên tiến trình Spring. Sau khi kết nối lại, gỡ trigger, kiểm DB, retry song song rồi replay song song.
- Mỗi lượt có một test tích hợp gồm 4 luồng. Maven báo 1/1 đạt, 0 lỗi, 0 bỏ qua ở mỗi lượt. Lượt xác nhận dùng mã test đã commit, bổ sung kiểm đếm phiên bản tin, sự kiện cộng tiền và kiểm mã lỗi HTTP khi ngắt. Một lần chuẩn bị trước đó dừng ở kiểm tra nhãn Docker, trước khi gây gián đoạn, được loại khỏi hai lượt đo.

| Lượt | Từ gọi stop đến JDBC sẵn sàng | Từ gọi start đến JDBC sẵn sàng | Số giao dịch đang ghi | Kết quả |
|---|---:|---:|---:|---|
| Đầu | 1.608 ms | 655 ms | 4 | Rollback, retry, replay đạt |
| Xác nhận | 2.304 ms | 1.045 ms | 4 | Rollback, retry, replay đạt |

Mốc sẵn sàng là khi kết nối JDBC mới vào đúng DB thử và kiểm tra hợp lệ. Khoảng từ stop bao gồm thời gian Docker dừng, thu kết quả 4 request và khởi động lại. Hai số đo này chỉ mô tả máy thử. Bài thử dùng một đợt bốn giao dịch đồng thời mỗi lượt, chưa đo tải liên tục, mất điện, phục hồi từ bản sao lưu hay thời gian phục hồi toàn hệ thống.

## Điểm chuyển cho S3-15

Cả hai lượt ghi nhận HTTP 500 khi PostgreSQL cắt kết nối giữa giao dịch ở `POST /api/listings/{id}/boost-purchases` và `POST /api/me/complaints`. Client nhận lỗi chung nên khó phân biệt tình huống có thể thử lại. Đề nghị kiểm tra ánh xạ lỗi mất kết nối và lỗi rollback của Spring sang `503 TAM_GIAN_DOAN` cho hai đường dẫn này, giữ nguyên mã lỗi nghiệp vụ. Chạy lại với cùng khóa để kiểm tra số bút toán và số phiếu. Test hiện chấp nhận 500 hoặc 503 ở thời điểm ngắt để đánh giá riêng tính toàn vẹn. Mã lỗi cần thống nhất với nhóm trước khi chốt nghiệm thu.

## Tái lập và bằng chứng

Từ thư mục gốc của nhánh, dùng PowerShell 7, JDK 21 và Docker Desktop đang chạy. Script tạo DB `s3_nfr_04_test` trong container dùng một lần rồi xóa chính container và volume thử khi kết thúc. [Script chạy](../../scripts/nfr/run-nfr-04.ps1) · [Test tích hợp](../../backend/src/test/java/com/realestates/backend/integration/Nfr04IT.java)

```powershell
pwsh -NoProfile -File ./scripts/nfr/run-nfr-04.ps1
```

Trích log Maven cục bộ lượt xác nhận, ngày 19/12/2026. ID được sinh lại ở mỗi lượt.

```text
NFR04 before credit=0 buyer=500000 deposits=0 purchases=0 listings=0 complaints=0
NFR04 waiting=4
NFR04 interrupted webhook HTTP=503 TAM_GIAN_DOAN
NFR04 interrupted purchase HTTP=500 LOI_HE_THONG
NFR04 interrupted listing HTTP=503 TAM_GIAN_DOAN
NFR04 interrupted complaint HTTP=500 LOI_HE_THONG
NFR04 stop_to_ready_ms=2304 start_to_ready_ms=1045
NFR04 recovered credit=0 buyer=500000 deposits=0 purchases=0 listings=0 complaints=0
NFR04 retry webhook HTTP=200 id="SIM_COL_7b68a7d881e34c8c"
NFR04 retry complaint HTTP=201 id="f1aceec2-0805-4c76-b1cb-7c777a04d121"
NFR04 retry listing HTTP=201 id="a321b536-57bd-48a0-9d21-06606af655d3"
NFR04 retry purchase HTTP=200 id="55af3de8-99f8-4ab8-b1c9-f9862ae18955"
NFR04 retry credit=100000 buyer=321000 deposits=1 purchases=1 listings=1 complaints=1
NFR04 replay listing HTTP=201 id="a321b536-57bd-48a0-9d21-06606af655d3"
NFR04 replay webhook HTTP=200 id="SIM_COL_7b68a7d881e34c8c"
NFR04 replay purchase HTTP=200 id="55af3de8-99f8-4ab8-b1c9-f9862ae18955"
NFR04 replay complaint HTTP=200 id="f1aceec2-0805-4c76-b1cb-7c777a04d121"
NFR04 replay credit=100000 buyer=321000 deposits=1 purchases=1 listings=1 complaints=1
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```
