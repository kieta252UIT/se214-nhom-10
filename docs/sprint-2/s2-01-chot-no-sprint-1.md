# S2-01 · Chốt nợ Sprint 1 và phạm vi hồi quy Sprint 2

**Ngày chốt** 27/11/2026. **Đầu mối** Khoa Phạm. **Trạng thái công việc rà nợ** Hoàn thành.

## Phân công thực hiện trên Backlog Sprint 2 · 28/11/2026

Bảng này cập nhật người phụ trách và cách gom việc cho N01–N14 sau đợt rà ngày 27/11. Tổng ước lượng vẫn là 13 giờ. Hai mục N04 + N05 và N08 + N09 là task mới; năm mục còn lại là checklist trong các task Sprint 2 hiện có.

| Nhóm nợ | Người phụ trách | Giờ | Task trên Notion | Phạm vi kiểm |
| --- | --- | ---: | --- | --- |
| N02 + N03 | Kiệt Cao | 2 | [Kiểm migration và hợp đồng API](https://app.notion.com/p/424bd1c55a6d81daa27cec6150e84912) | Đối chiếu dữ liệu và checksum sau nâng từ V1, kiểm mã lỗi, quyền và phân trang của API dùng lại. |
| N04 + N05 | Khoa Nguyễn | 3 | [Sửa quy tắc mật khẩu và kiểm luồng reset](https://app.notion.com/p/426bd1c55a6d814ca19df7ca5f768be4?pvs=204) | Đồng bộ quy tắc mật khẩu giữa form và API. Dùng hộp thư QA để kiểm xác minh, reset và thu hồi cả hai phiên cũ. |
| N06 + N12 | Sang | 1,5 | [Kiểm quyền sau khóa và mở tài khoản](https://app.notion.com/p/424bd1c55a6d8111b531ce68acdefb22) | Kiểm hai phiên, cookie cũ, ảnh riêng và các tuyến UI/API theo vai trò. |
| N07 + N10 | Khoa Phạm | 1,5 | [Kiểm tác động khi sửa, từ chối và xóa tin](https://app.notion.com/p/424bd1c55a6d81ae9ec9ca46d39cf797) | Dùng cùng một tin có gói và báo cáo chờ. Đối chiếu thời lượng gói, số vi phạm, sổ và thông báo sau commit. |
| N08 + N09 | Khoa Phạm | 2 | [Sửa danh sách tin của chủ tin và KDV](https://app.notion.com/p/426bd1c55a6d8131b12ef78338bb1e95?pvs=204) | Chủ tin đọc được tin đã xóa ở chế độ chỉ đọc. KDV mở chi tiết ở trang 2 của hàng chờ 51 tin vẫn thấy đúng ID, phiên bản và kết quả sơ bộ. |
| N11 + N13 | Khánh | 1 | [Kiểm tìm kiếm và yêu thích trên giao diện](https://app.notion.com/p/424bd1c55a6d8167ac7ef6ee4c4282db) | Phân biệt danh sách rỗng với lỗi tải, kiểm ảnh và khu tài trợ. Kiểm request DELETE khi bỏ lưu ở trang sau. |
| N01 + N14 | Khoa Phạm | 2 | [Hồi quy HTTPS và luồng xuyên suốt](https://app.notion.com/p/424bd1c55a6d815d8b9ec2935f1f423d) | Kiểm đăng nhập → F5 → đăng xuất. Trên cùng bản dựng, dùng một ID tin cho luồng đăng → duyệt → tìm → xem ảnh → lưu → bỏ lưu. Ghi commit và Run-ID. |

Khi chốt kết quả, ghi mã TS1, biến thể, commit, Run-ID và bằng chứng theo danh sách hồi quy bên dưới. N15–N20 tiếp tục theo bảng nợ chuyển tiếp.

## Căn cứ và mốc kiểm

Bản ghi này lấy từ hồ sơ S2-01 đã rà ở bộ tài liệu Desktop/Documents ngày 27/11/2026. Các tên tài liệu bên dưới dùng để đối chiếu với bộ bàn giao của nhóm.

- Báo cáo SE347 commit `df0d8a2` có 84 mã. Có 49 đạt, 21 chưa đạt, 12 chưa đủ bằng chứng và 2 chưa kiểm thử. Hai bảng việc mở có 21 và 24 mã, trùng 10 mã, hợp lại **35 mã**. Bảng dưới theo dõi cả biến thể đã thấy lỗi và biến thể chưa đủ dữ liệu. Báo cáo lượt 01–35 · Đối chiếu bằng chứng
- Mã, điều kiện và chuẩn đối chiếu lấy từ TSP-S1-SE347 v1.2, đặc tả SE214 Sprint 1, AC, API Sprint 1 và TSP-S2.
- Mốc SE214 cục bộ là `main` commit `4c42189cefe8945a676b5cdc94f0308fcb3cc3bd`, có thay đổi làm việc ở `README.md, frontend/vite.config.ts, proxy/Caddyfile`. Bằng chứng đợt này gắn mốc local. Chạy lại trên commit tích hợp để chốt kết quả từng repo.
- JAR backend đã build bằng Maven với `-DskipTests`. Frontend đã build sau sửa hai dòng TS2578. Smoke trên Caddy HTTPS cổng 443 dùng frontend Vite dev và backend PostgreSQL. Repo hiện có migration V1, nên vẫn giữ biến thể nâng V5 trong danh sách hồi quy khi ghép.

| Kiểm nhanh ngày 27/11 | Trạng thái | Nội dung | Cache-Control |
| --- | ---: | --- | --- |
| `/` | 200 | `text/html` | `no-cache` |
| `/auth/verify-email` | 200 | `text/html` | `no-cache` |
| `/api/csrf` | 200 | `application/json` | `no-store` |
| `/api/listings` | 200 | `application/json` | `no-store` |
| `/api/__s2_01_missing__` | 404 | `application/json` | `no-store` |
| `/api/me` | 401 | `application/json` | `no-store` |

SHA-256 của file ở mốc kiểm:

- vite.config.ts · `368806860eb235aea2e3f0059048f696d3996bfe338a04539f089be0b0b1c93f`
- Caddyfile nguồn · `fb0d4e34b66da86e7100af2a161804cdfa3f2995b8d0968651e683d6b49b0850`
- Bản build frontend · `ee446b15b1b33276f4dc5906895db2a33d05d72d3bc94940fbd907ae1fea0df7`
- JAR backend · `3aa45f6cbdd759978058d2ec9214e4496273aface95d45c671635069d1e11d5f`

Kiểm tĩnh trên SE214 xác nhận truy vấn chủ tin đang loại `da_xoa` và form đăng ký yêu cầu chữ hoa/số. Các hàng còn lại giữ trạng thái theo nguồn SE347 cho tới khi có Run-ID trên SE214 đúng biến thể.

## Nợ xử lý hoặc kiểm trong Sprint 2

| Nhóm | Mã ca | Truy vết | Người nhận | Giờ còn lại | Ghép vào | Việc và bằng chứng cần có |
| --- | --- | --- | --- | ---: | --- | --- |
| N01 | `TS1-001`, `TS1-004` | SDD-11 · SDD-18 | Khoa Phạm | 1,0 | Nợ build/Caddy | Đã build JAR và frontend trên SE214 local. Chốt bản vá TS2578 và Caddy trên nhánh dùng để test, ghép và kiểm lại hai repo. Chạy bản frontend production cùng HTTPS, kiểm redirect/cookie, đăng nhập → F5 → đăng xuất, lỗi API JSON. Chụp log build, URL và commit. Kiểm DB trống dùng cùng lượt migration của N02. |
| N02 | `TS1-002` | SDD-18 · NFR-04 | Kiệt Cao | 1,0 | S2-02 · TS2-01 | Đối chiếu V2–V5 trong repo và Flyway history. Trên PostgreSQL thử, giữ fixture V1 rồi nâng lên V5. Lưu snapshot ID, liên kết, checksum và kết quả chạy lặp. Repo SE214 hiện có V1, hồ sơ SQL cô lập là bằng chứng chuẩn bị. |
| N03 | `TS1-005` | SDD-12 · AC-06/08/09 với các API được nối | Kiệt Cao | 1,0 | S2-02 · S2-12/13/14 | Chạy lại phần contract của API được tái dùng, ưu tiên mã lỗi, trường lỗi, danh sách/phân trang và quyền. Đối chiếu đúng bản OpenAPI, lưu log từng endpoint. Ma trận 52 phản hồi trên hợp đồng cũ tiếp tục là nợ hồi quy S3-16. |
| N04 | `TS1-009`, `TS1-017`, `TS1-069`, `S1-SE347-04` | AC-15.2–15.4 · AC-09.2 · SRS 3.3.2 | Khoa Nguyễn | 2,0 | Nợ Auth phát sinh · phối hợp S2-14 | Trên hộp thư QA, kiểm template verify/reset và callback đúng route, hồ sơ đã xác minh, hướng dẫn link/OTP thống nhất. Sau reset thành công, hai phiên cũ phải mất quyền và được trả 401 khi trạng thái đã xác định. Kiểm callback theo hợp đồng token hash và không lưu credential trong bằng chứng. Các biến thể bảo mật ngoài Auth ghi cho S3-16. |
| N05 | `S1-SE347-02` | TS1-006/017/063 · đặc tả API Sprint 1 mục 8.2 | Khánh | 1,0 | Nợ đồng bộ form Auth phát sinh | Đối chiếu form đăng ký/reset với chuẩn ít nhất 8 ký tự Unicode, tối đa 72 byte UTF-8, không toàn khoảng trắng. Code form SE214 đang bắt chữ hoa và số, đặc tả đã chốt không bắt. Kiểm FE, API và chính sách provider QA theo cùng chuẩn. |
| N06 | `TS1-019`, `TS1-030` | AC-09.1/09.2 · AC-06.2 · BR-01 | Khoa Phạm | 1,0 | S2-14 · TS2-04/08 | Dùng hai phiên của một tài khoản thử và ảnh đúng quyền. Khóa rồi thử thao tác với cookie cũ, kiểm UI đăng xuất, mở khóa cần phiên mới và người ngoài không đọc ảnh riêng. Phần ảnh khiếu nại được kiểm theo TS3-08. |
| N07 | `TS1-034`, `TS1-037` | AC-05.2/05.4 · AC-07.3 · AC-08.3 · BR-08 | Khoa Phạm | 1,0 | S2-16 · phối hợp S2-13 | Trên fixture có gói, ví, sổ và báo cáo chờ, kiểm sửa/từ chối/duyệt lại giữ thời lượng theo luật. Khi chủ xóa, báo cáo chờ đóng đúng lý do, không phát sinh lần hoàn hoặc vi phạm. Lưu snapshot sổ, gói và audit. |
| N08 | `TS1-040`, `TS1-065` | AC-04.3 · AC-05.1/05.4 | Khoa Phạm | 1,0 | S2-17 · tin và kiểm duyệt | Xử lý chung một nguyên nhân cho hai mã. Truy vấn danh sách chủ tin của SE214 đang loại da_xoa. Kiểm chủ hoạt động đọc được tin xóa/gỡ ở chế độ chỉ đọc, khách/người dùng khác không đọc được và không có thao tác khôi phục. |
| N09 | `TS1-041`, `S1-SE347-08`, `S1-SE347-12` | FR-07 · UC-13 · hàng chờ duyệt tin | Khoa Phạm | 1,0 | S2-08 · phối hợp S2-17 | Kiểm hàng chờ **duyệt tin** (khác hàng chờ báo cáo vi phạm `S2-08` kiểm bằng `TS2-05`). Với `S1-SE347-08`: dùng 51 tin chờ, mở trực tiếp một tin ngoài trang đầu (`openId`) rồi tải lại danh sách, so ID tin và phiên bản trên phiếu với dữ liệu đã chọn (UI có xử lý `openId`, cần chạy lại trên trình duyệt). Với `S1-SE347-12`: mở phiếu có kết quả sơ bộ, so nội dung hiển thị với `ketQuaSoBo` từ API (DTO backend và type frontend đã có, chưa xác nhận màn hình hiển thị đúng giá trị). |
| N10 | `TS1-044`, `TS1-047` | AC-07.1/07.3 · AC-05.2 · NFR-04 | Kiệt Cao | 0,5 | S2-13 · TS2-05/06 | Kiểm từ chối bản sửa có lý do giữ gói và không thay số vi phạm. Kiểm luồng báo cáo có thông báo đã commit, giữ kết quả khi lỗi sau commit. Biến thể gửi thông báo của quyết định duyệt tin chờ điểm gửi tương ứng và kiểm lại trong S3-16. |
| N11 | `TS1-058`, `S1-SE347-06` | AC-02.4 · AC-03.3 · BR-01 | Khoa Nguyễn | 0,5 | S2-17 · gợi ý/tìm kiếm | Trong smoke Trang chủ/tìm kiếm, phân biệt danh sách rỗng hợp lệ với lỗi API, kiểm khu tài trợ độc lập và ảnh thật. Kịch bản map ngắt kết nối chờ adapter. Ghi rõ chế độ bản đồ của lượt chạy. |
| N12 | `S1-SE347-05` | TS1-012/016/032/041 · AC-09 · UC-15/16 | Sang | 0,5 | S2-17 · quản trị | Kiểm tuyến theo vai trò, chặn hành động người dùng ở màn KDV/QTV và lưu response từng cặp vai trò–URL ở lượt chạy hồi quy theo bảng kỳ vọng `origin/main` `aeaf888` bên dưới (`GET /api/me/listings`: KDV `200`, QTV `200`; `GET /api/me/favorites`: KDV `403`, QTV `403`; `GET /api/moderation/listings`: KDV `200`, QTV `403`). Ca 6 phiên trình duyệt cần bằng chứng riêng. |
| N13 | `S1-SE347-11` | TS1-061/062/063 · AC-04.2 · AC-03.2 | Khoa Nguyễn | 0,5 | S2-17 · gợi ý/yêu thích | Tin ở trang sau của danh sách đã lưu. Khi dữ liệu chưa về, thao tác chờ trạng thái. Khi đã lưu, bỏ lưu gửi đúng DELETE. Lưu request và kiểm hồi quy tương tác gợi ý theo API hiện tại. |
| N14 | `TS1-064` | FR-01/02/04/07/15 · tích hợp TS2-14 | Khoa Phạm | 1,0 | S2-17 · điều phối hồi quy | Sau các smoke theo module, dùng cùng tin QA để đăng → duyệt → tìm/xem ảnh → lưu/bỏ lưu. Lưu Run-ID theo commit bản ghép. Chặng email mới của ca đầy đủ chạy cùng N04 khi có hộp thư test. |

**Giờ còn lại ước lượng** 13,0 giờ cho 14 nhóm S2. Trong đó 10,0 giờ thuộc các dòng đã giao, 3,0 giờ là phần Auth phát sinh N04/N05. Các giờ này là thời gian người rà, sửa và kiểm lại sau thời điểm chốt. Tổng kế hoạch gốc 81 giờ vẫn là mốc trước rà. Các giờ phát sinh được ghi riêng để nhóm thấy phần tăng.

### Bảng chốt bổ sung ngày 30/11/2026 cho `N12` và `N09`

#### Kỳ vọng `N12` (`S1-SE347-05`) theo code `origin/main` (`aeaf888`)
*(Với phiên hợp lệ, tài khoản `hoat_dong` và request hợp lệ; lưu response từng cặp vai trò–URL và thu thập riêng bằng chứng 6 phiên trình duyệt).*

| GET | Kiểm duyệt viên | Quản trị viên | Dữ liệu hoặc quyền cần kiểm |
| --- | ---: | ---: | --- |
| `/api/me/listings` | `200` | `200` | Chỉ danh sách tin của chính tài khoản đang đăng nhập, có thể rỗng (`QuanLyTinService.layDanhSachTinCuaToi`). |
| `/api/me/favorites` | `403` | `403` | Quyền xem danh sách yêu thích thuộc vai trò `nguoi_dung`. |
| `/api/moderation/listings` | `200` | `403` | Chỉ `kiem_duyet_vien` có quyền xem hàng chờ duyệt tin. |

#### Chi tiết kiểm `N09` trên hàng chờ duyệt tin
*(Hàng chờ báo cáo vi phạm của `S2-08` kiểm riêng theo `TS2-05`; dùng mô tả dưới đây khi `Test-Specification-Sprint-1-SE347-v1.2.md` chưa có bản gốc xác minh trong repo).*

| Ca | Cách kiểm | Tình trạng bằng chứng (`aeaf888`) |
| --- | --- | --- |
| `S1-SE347-08` | Dùng 51 tin chờ, mở trực tiếp một tin ngoài trang đầu (`openId`) rồi tải lại danh sách. So ID tin và phiên bản trên phiếu với dữ liệu đã chọn. | UI (`ModerationQueuePage.tsx`) có xử lý `openId` và gọi chi tiết theo ID. Cần chạy lại trên trình duyệt. |
| `S1-SE347-12` | Mở phiếu có kết quả sơ bộ, so nội dung hiển thị với trường `ketQuaSoBo` từ API. | DTO backend (`TinQuanLy`) và kiểu dữ liệu frontend (`moderation.ts`) có trường này. Chưa xác nhận màn hình hiển thị đúng giá trị. |

## Nợ chuyển tiếp

| Nhóm | Mã ca | Truy vết | Người nhận | Giờ còn lại | Ghép vào | Việc và bằng chứng cần có |
| --- | --- | --- | --- | ---: | --- | --- |
| N15 | `TS1-003` | SDD · S1-02–05 | Khoa Phạm | 2,0 | S3-01 · kiểm lại tại S3-16 | Rà lại interface Domain Auth tham chiếu DataSource trên baseline hiện hành rồi chốt phần đổi ranh giới. Ưu tiên giữ hồi quy quyền và phiên khi chỉnh tầng, tránh làm chung với nhánh khóa đang ghép. |
| N16 | `TS1-010`, `TS1-011`, `TS1-015`, `S1-SE347-03` | AC-15.3 · ADR-0012 | Khoa Nguyễn | 2,0 | S3-16 | Kiểm chính xác biên TTL, rate limit của cấu hình QA, gửi lại khi SMTP lỗi, và lỗi mạng tạm trên phiên còn hợp lệ. Cần hộp thư, cấu hình provider, đồng hồ hoặc cách mô phỏng lỗi được phép. |
| N17 | `TS1-043` | AC-07.1 · BR-03 | Khoa Phạm | 1,0 | Khi bản đồ thật được cấu hình | Kiểm lại tọa độ hợp lệ hình thức nhưng chưa xác minh theo provider. Dùng chung chuẩn môi trường với biến thể map lỗi của TS1-058. |
| N18 | `TS1-059` | FR-02 · SRS 3.3.2 · SDD-14 | Khoa Phạm | 1,0 | S3-16 | Chạy kiểm phòng vệ bộ lọc tìm kiếm theo đặc tả trên bộ dữ liệu QA riêng, lưu kết quả API/UI và trạng thái dữ liệu. |
| N19 | `TS1-063` | FR-01/02/04/05/07/15 · SRS 3.2.1/3.3.6/3.3.7 | Khánh | 1,0 | S3-16 | Kiểm focus khi mở combobox bằng Enter, lỗi phiên bản, mobile/desktop và trạng thái đang tải. Ca lỗi tương tác KDV/yêu thích có chạy lại riêng trong N09/N13 khi ghép S2. |
| N20 | `TS1-067`, `TS1-068` | NFR-01 · NFR-02 | Khoa Phạm | 3,0 | S3-14 · TS3-16 | Đo trên ứng viên đúng commit và fixture NFR. Tìm kiếm phải ghi tỷ lệ lỗi cùng P95, trang chi tiết ghi đủ các lượt FCP/LCP. Chạy lúc có môi trường tải và tin đủ ảnh, giữ kết quả cục bộ cũ làm mốc so sánh. |

Người nhận ở bảng chuyển tiếp là đầu mối đề xuất theo module. Giờ là ước lượng để sắp lượt chạy. Nhánh tích hợp thiếu provider, migration, tài khoản hay fixture được ghi Bị chặn sau khi đã kiểm điều kiện.

## Danh sách hồi quy bàn giao cho S2-17

Chạy các kiểm thử theo module trong S2-12–16 trước. S2-17 dùng một bản ghép đã khóa commit để chạy lại luồng xuyên module và ca đã được sửa. Có thể chia kiểm trên cùng baseline và gom bằng chứng theo Run-ID.

| Thứ tự | Ca cần chạy | Tiền đề | Bằng chứng cần lưu |
| ---: | --- | --- | --- |
| 1 | TS1-001/002/004/005 · TS2-01 | Build sản phẩm, HTTPS cổng 443, DB thử trống và DB V1 có fixture, V2–V5 trên nhánh tích hợp | Log build, Flyway history/checksum, dữ liệu giữ nguyên, HTTP/Content-Type và đăng nhập → F5 → đăng xuất. Ghi kết quả phân trang và lỗi API theo hợp đồng của các tuyến tái dùng. |
| 2 | TS1-009/012/017/019/069, S1-SE347-02/04/05 · TS2-07/08 | Người dùng thử, quyền QTV/KDV, hai phiên cùng U1, hộp thư QA | Verify/reset theo cấu hình, API quyền theo actor, trạng thái phiên cũ sau reset/khóa/mở và bằng chứng đã che credential. |
| 3 | TS1-029/030/037/040/041/044/047/065, S1-SE347-08/12 · TS2-04/05/06/14 | Tin thử, ảnh riêng, bản chờ, gói và báo cáo chờ, quyền KDV và chính chủ | ID tin/bản, hành động KDV, vai trò truy cập ảnh, lý do và trạng thái sau xóa/gỡ, audit và ảnh UI. |
| 4 | TS1-034/035, TS2-11/12/13/14 | Ví đủ tiền, tin đã duyệt, hai kết nối nếu kiểm đồng thời | Số dư/sổ/lần mua/gói trước–sau và thời lượng qua sửa, từ chối, duyệt lại, khóa, replay. |
| 5 | TS1-049/058/060/061/062/064, S1-SE347-06/11 · TS2-09/10/14 | Tin đủ trạng thái, fixture gợi ý, ảnh và danh sách đã lưu nhiều trang | Kết quả công khai theo quyền, thứ tự tự nhiên/tài trợ, log job khi cần, chế độ bản đồ và thao tác yêu thích. |

Lưu repo, commit, cấu hình provider, Run-ID, TS-ID/biến thể, kết quả thực tế và bằng chứng. Với ca đã sửa, đối chiếu lại đúng bước cũ từng hỏng. Ghi riêng Đạt, Không đạt, Bị chặn, Chưa chạy. Dùng đặc tả TS2-14 và bảng trên để lập lượt hồi quy.

## Đối chiếu từng mã còn mở

| Mã | Tên ca | Trạng thái trong báo cáo SE347 | Biến thể còn thiếu trong báo cáo | Nhóm xử lý |
| --- | --- | --- | --- | --- |
| TS1-001 | Build và migration trên DB trống | Chưa đạt | Chưa kiểm thử | N01 |
| TS1-002 | Nâng migration giữ dữ liệu | Chưa kiểm thử | Chưa kiểm thử · Bị chặn | N02 |
| TS1-003 | Ranh giới Domain và persistence | Chưa đạt | — | N15 |
| TS1-004 | Routing và response riêng tư | Chưa đạt | Chưa kiểm thử | N01 |
| TS1-005 | Contract và input lỗi | Chưa đạt | Chờ hợp đồng | N03 |
| TS1-009 | Xác minh hợp lệ | Chưa đạt | Chưa kiểm thử | N04 |
| TS1-010 | Mã email sai, hết hạn và dùng lại | Chưa đủ bằng chứng | Chưa kiểm thử một phần | N16 |
| TS1-011 | Gửi lại và chống lạm dụng | Chưa đủ bằng chứng | Chưa kiểm thử một phần | N16 |
| TS1-015 | Mất cookie hoặc mạng tạm lỗi | Chưa đạt | — | N16 |
| TS1-017 | Reset mật khẩu và mọi phiên cũ | Chưa đạt | — | N04 |
| TS1-019 | Khóa/mở khóa và request đồng thời | Chưa đạt | — | N06 |
| TS1-030 | Quyền ảnh và lỗi provider | Chưa đủ bằng chứng | Bị chặn một phần | N06 |
| TS1-034 | Tạm dừng, từ chối và duyệt lại gói | Chưa đủ bằng chứng | Bị chặn một phần | N07 |
| TS1-037 | Xóa với gói và báo cáo chờ | Chưa đủ bằng chứng | Bị chặn một phần | N07 |
| TS1-040 | Tin của tôi và trạng thái cuối chỉ đọc | Chưa đạt | — | N08 |
| TS1-041 | Danh sách chờ và đúng phiên bản | Chưa đạt | — | N09 |
| TS1-043 | Thiếu dữ liệu khi phê duyệt | Chưa đủ bằng chứng | Bị chặn một phần | N17 |
| TS1-044 | Từ chối và bắt buộc lý do | Chưa đủ bằng chứng | Bị chặn một phần | N10 |
| TS1-047 | Rollback và lỗi thông báo | Chưa đủ bằng chứng | Bị chặn một phần | N10 |
| TS1-058 | Hai khu rỗng độc lập và map lỗi | Chưa đủ bằng chứng | Bị chặn một phần | N11 |
| TS1-059 | Injection và dữ liệu filter độc hại | Chưa kiểm thử | Chưa kiểm thử | N18 |
| TS1-063 | UI form, phiên bản và bố cục | Chưa đạt | Chưa kiểm thử một phần | N19 |
| TS1-064 | E2E tạo–duyệt–tìm–lưu | Chưa đủ bằng chứng | Chưa kiểm thử một phần | N14 |
| TS1-065 | E2E sửa–từ chối–nộp lại–duyệt–xóa | Chưa đạt | — | N08 |
| TS1-067 | NFR-01 tìm kiếm | Chưa đạt | Chưa kiểm thử | N20 |
| TS1-068 | NFR-02 trang chi tiết | Chưa đạt | Chưa kiểm thử một phần | N20 |
| TS1-069 | Baseline HTTPS/cookie/XSS và bí mật | Chưa đạt | Chưa kiểm thử một phần | N04 |
| S1-SE347-02 | Quy tắc mật khẩu trên giao diện và API | Chưa đủ bằng chứng | Chờ hợp đồng | N05 |
| S1-SE347-03 | Đăng ký khi gửi thư xác minh gặp lỗi | Chưa đủ bằng chứng | Chưa kiểm thử một phần | N16 |
| S1-SE347-04 | Quên và đổi mật khẩu qua email | Chưa đạt | Chưa kiểm thử | N04 |
| S1-SE347-05 | Sáu phiên Chrome và tuyến theo vai trò | Chưa đạt | Chờ hợp đồng | N12 |
| S1-SE347-06 | Ảnh công khai và danh sách khi API lỗi | Chưa đạt | — | N11 |
| S1-SE347-08 | Mở trực tiếp chi tiết ngoài trang đầu | Chưa đạt | — | N09 |
| S1-SE347-11 | Thao tác yêu thích khi trang sau đang tải | Chưa đạt | — | N13 |
| S1-SE347-12 | Hiển thị kết quả sơ bộ trên phiếu duyệt | Chưa đạt | — | N09 |

**Kết luận S2-01.** Đã đối chiếu đủ 35/35 mã còn mở, ghi đầu mối/giờ và phạm vi chạy lại. Bằng chứng của S2-17 và nghiệm thu từng AC sẽ chốt sau khi có bản ghép.
