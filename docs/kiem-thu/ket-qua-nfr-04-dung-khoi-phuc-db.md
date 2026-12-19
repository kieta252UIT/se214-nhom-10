# S3-15 · NFR-04 — Dừng và khôi phục PostgreSQL giữa tải ghi

## Xác nhận sau khi [#85](https://github.com/kieta252UIT/se214-nhom-10/pull/85) vào main

Ngày 19/12/2026 · Nhánh `test/s3-14-nfr-04` · Mã test `ad107a9219f7bd60690f0a5802783091cab8f375` · Nền `main` tại `9830bfe`.

**Đã xác nhận sửa hai lỗi HTTP 500** ở mua gói và gửi khiếu nại. Test yêu cầu cả HTTP 503 và `maLoi = TAM_GIAN_DOAN` cho từng phản hồi khi ngắt kết nối. Hai lượt chạy cục bộ với PostgreSQL 17.12 và cổng mô phỏng đều đạt, 0 lỗi, 0 bỏ qua.

| Chế độ | Giờ log cục bộ (UTC+7) | Ngắt đến JDBC sẵn sàng | Start đến JDBC sẵn sàng | Test |
|---|---|---:|---:|---|
| stop | 14:59:27–15:00:37 | 1838 ms | 717 ms | 1/1 đạt |
| kill | 15:00:38–15:01:42 | 3977 ms | 2864 ms | 1/1 đạt |

| Luồng | Stop | SIGKILL | Retry | Replay | Kết quả cuối mỗi lượt |
|---|---|---|---|---|---|
| Webhook | 503 | 503 | 200 | 200 | Ví 100.000 đồng, một bút toán nạp |
| Mua gói | 503 | 503 | 200 | 200 | Ví 321.000 đồng, một lần mua 179.000 đồng |
| Đăng tin | 503 | 503 | 201 | 201 | Một tin, một phiên bản, một lượt hạn mức |
| Gửi khiếu nại | 503 | 503 | 201 | 200 | Một phiếu, ảnh đã gắn |

Cả hai lượt đều xác nhận 4 giao dịch đang chờ trước khi dừng DB. Sau khôi phục, 10 bản ghi đã commit giữ nguyên và 4 giao dịch dở dang được hoàn tác. Hạn mức đăng tin ở bốn mốc là 0 → 0 → 1 → 1. Các lần gửi lặp giữ nguyên mã định danh từ lần retry. Bộ test riêng `LoiCsdlTamThoiExceptionHandlerTests` đạt 27/27, không bỏ qua ca nào. Đây là kết quả cục bộ trước RC.

Cách đối chiếu và máy thử như đợt trước bên dưới. Hai lượt tích hợp dùng `JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1 -Xms32m -Xmx512m -XX:+UseSerialGC -XX:ActiveProcessorCount=4`. Các lần chuẩn bị thất bại khi Docker Desktop đang dừng, JVM thiếu bộ nhớ hoặc lệnh kiểm tra DB chưa chạy được đều xảy ra trước khi test bắt đầu và không tính vào kết quả.

```text
NFR04 WAL 2026-12-19 08:01:34.522 UTC [30] LOG:  database system was not properly shut down; automatic recovery in progress
NFR04 WAL 2026-12-19 08:01:34.527 UTC [30] LOG:  redo starts at 0/1942CA0
NFR04 WAL 2026-12-19 08:01:34.826 UTC [30] LOG:  redo done at 0/3383EF0 system usage: CPU: user: 0.23 s, system: 0.05 s, elapsed: 0.29 s
```

## Lịch sử trước #85 · hai lượt sau review

Ngày 19/12/2026 · Nhánh `test/s3-14-nfr-04` · Mã test `f6ef0a9a8613dc9b24d33aa1698173620c80dbf6` · Nền `main` tại `34fab47` sau khi ghép #80.

**Hai lượt kiểm tra toàn vẹn, retry và replay đều đạt** trên PostgreSQL 17.12. Mỗi lượt chạy 1 test tích hợp với 4 giao dịch đang ghi, 0 thất bại, 0 lỗi và 0 bỏ qua. Mua gói và gửi khiếu nại vẫn trả `500 LOI_HE_THONG` khi mất kết nối. Kết quả này chưa xác nhận bản sửa [#85](https://github.com/kieta252UIT/se214-nhom-10/pull/85).

### Môi trường và thời gian trước #85

Máy Windows, Intel Core i7-10750H 2,60 GHz, 12 luồng logic, RAM hệ điều hành nhận 15,87 GiB. JDK 21.0.6, Maven Wrapper 3.9.9, Spring Boot 4.1.2, HikariCP tối đa 10 kết nối, Flyway V18, MockMvc và cổng thanh toán mô phỏng. Giờ địa phương UTC+7 tính từ lúc gọi script đến khi dọn xong container.

| Chế độ | Giờ chạy | Mã thoát PostgreSQL | Từ lệnh ngắt đến JDBC sẵn sàng | Từ lệnh start đến JDBC sẵn sàng |
|---|---|---:|---:|---:|
| `stop -t 15` | 13:51:10–13:52:53 | 0 | 1.927 ms | 735 ms |
| `kill --signal=SIGKILL` | 13:52:53–13:53:50 | 137 | 2.969 ms | 2.196 ms |

Mỗi lượt dùng một container riêng, giữ nguyên tiến trình Spring và địa chỉ JDBC qua lần khởi động lại. Trigger AFTER chặn từng lệnh ghi tại điểm nêu trong bảng bên dưới. Chỉ ngắt DB sau khi `pg_locks` xác nhận đủ 4 khóa advisory đang chờ. Lượt SIGKILL kiểm tra log PostgreSQL theo thứ tự tự phục hồi, bắt đầu redo, hoàn tất redo, sẵn sàng nhận kết nối.

```text
NFR04 WAL 2026-12-19 06:53:43.787 UTC [30] LOG:  database system was not properly shut down; automatic recovery in progress
NFR04 WAL 2026-12-19 06:53:43.791 UTC [30] LOG:  redo starts at 0/1942CA0
NFR04 WAL 2026-12-19 06:53:44.008 UTC [30] LOG:  redo done at 0/3383F88 system usage: CPU: user: 0.16 s, system: 0.04 s, elapsed: 0.21 s
```

### Đối chiếu dữ liệu trước #85

Trước khi ngắt và ngay khi khôi phục, test đọc toàn bộ cột của 10 bản ghi đã commit bằng `to_jsonb`, yêu cầu truy vấn trả đúng một bộ liên kết rồi so sánh trước khi retry. Các ID dưới đây thuộc dữ liệu mô phỏng.

| Bản ghi đã commit | Số dòng | Stop | SIGKILL |
|---|---:|---|---|
| Yêu cầu nạp đang chờ | 1 | Không đổi | Không đổi |
| Hai tin đã duyệt của người mua và người khiếu nại | 2 | Không đổi | Không đổi |
| Hai ví và hai bút toán khởi tạo 500.000 đồng mỗi ví | 4 | Không đổi | Không đổi |
| Bút toán mua gốc, lần mua và gói của người khiếu nại | 3 | Không đổi | Không đổi |

```text
stop  NFR04 committed unchanged: deposit=NAP_a3ba5a3f-7e11-45aa-9a7c-bdb619944469 buyerListing=0bc15b67-e70b-4243-8cbd-1349c65b9981 originalPurchase=f801470a-50d4-4d7e-84cb-9e738e53bf8b
kill  NFR04 committed unchanged: deposit=NAP_204d3803-e8b4-4415-916c-d38d92630ea4 buyerListing=321d1e7a-a606-4388-ae1b-b30f6cd48b2a originalPurchase=74cf2058-e71f-4fb1-a2bb-507583f75696
```

| BR-09 · Số tin mới của người đăng thử | Trước ngắt | Khôi phục, chưa retry | Retry | Replay |
|---|---:|---:|---:|---:|
| Stop | 0 | 0 | 1 | 1 |
| SIGKILL | 0 | 0 | 1 | 1 |

Tài khoản đăng tin được tạo mới ở mỗi lượt. Test tính tổng `han_muc_thang.so_tin_moi` của tài khoản này, quy ước chưa có dòng là 0. Gửi lặp không tiêu thêm hạn mức. Kết quả dưới đây giống nhau ở cả hai chế độ.


### Kết quả từng luồng trước #85

Các cột retry và replay lần lượt là lần gửi đầu tiên sau khôi phục và lần gửi lặp sau khi đã nhận thành công. Mỗi luồng sử dụng cùng nội dung và khóa ý định qua các lần gửi. Webhook dùng lại nguyên callback đã ký.

| Luồng và điểm dừng trong giao dịch | Khi dừng | Sau khôi phục, trước retry | Retry | Replay và dữ liệu cuối |
|---|---|---|---|---|
| Nạp 100.000 VND qua webhook, sau INSERT vào `su_kien_thanh_toan` | 503 `TAM_GIAN_DOAN` | Ví 0, yêu cầu `cho_thanh_toan`, 0 bút toán nạp | 200 `CONG_VI_MOT_LAN` | 200 `DA_GHI_NHAN_BO_QUA_LAP`. Ví 100.000, yêu cầu `thanh_cong`, 1 bút toán nạp, 1 sự kiện cộng. |
| Mua gói 30 ngày giá 179.000 VND, sau INSERT vào `lan_mua_goi` | 500 `LOI_HE_THONG` | Ví 500.000, 0 bút toán mua, 0 gói, 0 lần mua | 200, số dư 321.000 | 200, cùng mã giao dịch. Ví 321.000, 1 bút toán mua, 1 gói, 1 lần mua. |
| Đăng tin, sau INSERT vào `yeu_cau_ghi` | 503 `TAM_GIAN_DOAN` | Chủ thử có 0 tin, 0 ý định ghi, ảnh `tam` | 201, tạo 1 tin | 201, cùng ID tin. 1 tin, 1 phiên bản, 1 ý định ghi, ảnh `da_gan`. |
| Gửi khiếu nại cho giao dịch mua riêng, sau UPDATE vào `anh_khieu_nai` | 500 `LOI_HE_THONG` | 0 phiếu cho giao dịch gốc, ảnh `tam` | 201, tạo 1 phiếu | 200, cùng ID phiếu. 1 phiếu, ảnh `da_gan`. |

Tổng bút toán thành công theo chiều cộng và trừ khớp với số dư từng ví được kiểm ở cả bốn mốc. Số liệu trong bảng chỉ tính trên dữ liệu thử của từng luồng.

## Phạm vi Sprint 3 và bằng chứng liên quan

Theo [đối chiếu backlog trong review #83](https://github.com/kieta252UIT/se214-nhom-10/pull/83#pullrequestreview-6422020576), [S3-14](ket-qua-nfr-sprint-3.md) đo NFR-01 đến NFR-03. Hồ sơ này ghi nhận NFR-04 thuộc S3-15. Nhánh `test/s3-14-nfr-04` giữ tên ban đầu để tiếp tục PR #83. Khi lập hồ sơ S3-17, tra theo NFR-04.

Các báo cáo sau cung cấp bằng chứng độc lập. Kết quả của chúng không tính vào số lượt dừng PostgreSQL.

- [S3-06 · PR #81, TS3-006 đến TS3-009](https://github.com/kieta252UIT/se214-nhom-10/blob/d272a5f14331deeca7c25ba5cbc8341d21b97f21/docs/kiem-thu/ket-qua-kiem-thu-s3-06-webhook-nap-vi.md) kiểm callback đồng thời, mô phỏng mất phản hồi sau commit, callback muộn, hủy rồi nhận thanh toán và khóa xen mua. Webhook sau khóa và mua bị chặn dùng hai bộ dữ liệu riêng.
- [S3-09 · PR #82, đồng thời và retry](https://github.com/kieta252UIT/se214-nhom-10/blob/4fb7ee991c6fd667ac431e6c3a94dc8c53835b9c/docs/kiem-thu/ket-qua-kiem-thu-s3-09-dong-thoi-retry.md) và [các ca biên](https://github.com/kieta252UIT/se214-nhom-10/blob/4fb7ee991c6fd667ac431e6c3a94dc8c53835b9c/docs/kiem-thu/ket-qua-kiem-thu-s3-09-khieu-nai-boi-hoan-dieu-chinh.md) kiểm tạo phiếu trùng, hai Admin cùng quyết định, trần bù và rollback tại năm điểm ghi.
- Các lượt NFR-04 chưa ngắt DB khi xóa tin đồng thời với xử lý báo cáo, kiểm duyệt, khóa tài khoản hoặc bồi hoàn nhiều phiếu cho cùng một giao dịch. Chưa kết luận các trường hợp này đạt khi DB gián đoạn.

## Tái lập

Dùng PowerShell 7, JDK 21 và Docker Desktop từ thư mục gốc. [Script](../../scripts/nfr/run-nfr-04.ps1) chạy [Nfr04IT](../../backend/src/test/java/com/realestates/backend/integration/Nfr04IT.java) với [dữ liệu nền](../../scripts/nfr/seed-nfr-sprint-3.sql) gồm 1.000 tài khoản và 10.000 tin trước khi thêm dữ liệu thử. Mặc định là `stop`. Mỗi lượt tự dọn container, volume và file JSON của cổng mô phỏng theo ID container. Sau hai lượt không còn container thử hay file JSON mới.

```powershell
pwsh -NoProfile -File ./scripts/nfr/run-nfr-04.ps1 -Mode stop
pwsh -NoProfile -File ./scripts/nfr/run-nfr-04.ps1 -Mode kill
```

Mốc JDBC là khi kết nối mới vào DB thử hợp lệ. Các số đo trên máy cục bộ chỉ phản ánh một đợt bốn giao dịch mỗi lượt. SIGKILL mô phỏng tiến trình bị dừng đột ngột. Chưa đo mất điện máy chủ, tải liên tục, khôi phục từ sao lưu hay thời gian phục hồi toàn hệ thống.

## Lịch sử trước review · hai lượt stop tại nền #80

Lượt xác nhận dưới đây dùng mã kiểm thử `50f79fb5347656a9c623039e391ff5b3bdfc23e2`. Hai lượt cũ chưa kiểm tra riêng hạn mức, bộ 10 bản ghi và WAL.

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
