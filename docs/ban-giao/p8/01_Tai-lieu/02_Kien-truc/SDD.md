# Thiết kế phần mềm SDD cho hệ thống bất động sản SE214

**Phiên bản:** 0.16 + P8 — 17/12/2026.
SDD hiện ghi nhận các quyết định đã chốt và phần cần thiết kế tiếp; chưa là thiết kế chi tiết hoàn chỉnh hoặc bằng chứng đã hiện thực.

**Đồng bộ Flyway Sprint 1 (13/11/2026):** runbook database và bằng chứng kiểm là nguồn trạng thái triển khai. Flyway sở hữu schema `se214`, Hibernate `validate`, fixture sau migration, quyền migrator/runtime tách riêng. V1 giữ cấu trúc 12 bảng; không thay kiến trúc sáu module/bốn tầng hoặc Class/ERD. DB ứng dụng được chủ dự án xác nhận trống; chưa chạy migration vào DB triển khai trong lần đồng bộ này.

**Phạm vi phiên bản.** Mục 1–10 lưu baseline thiết kế ngày 13/11/2026. Mục 12–13 ghi trạng thái triển khai theo mốc đối chiếu `afcd072` với Spring Boot `4.1.2`.

## 1 Mục đích và căn cứ

Chuyển các yêu cầu trong SRS 3.1 thành cấu trúc module, hợp đồng, dữ liệu, thuật toán và cơ chế vận hành có thể hiện thực/kiểm thử. Bảo toàn 40 quyết định và bổ sung.

Căn cứ định hướng môn học: bài giới thiệu SE214, Slide 02 trang 4, yêu cầu giải thích lựa chọn kiến trúc, lý do thiết kế, đánh đổi, khả năng mở rộng, kiểm thử và bảo trì. Cấu trúc SDD này là cấu trúc làm việc của dự án, chưa được xác nhận là mẫu mục lục bắt buộc của giảng viên.

## 2 Kiến trúc nền đã chốt

- React frontend riêng; backend Modular Monolith có bốn tầng Presentation/API, Application, Domain, Infrastructure theo ADR-0002 và làm rõ ADR-0005. Xem sơ đồ tầng.
- PostgreSQL, giao dịch nhất quán và bảo vệ bất biến theo ADR-0001.
- Phiên bản tin, thời lượng gói và idempotency theo ADR-0003.
- Sáu module nghiệp vụ theo ADR-0004, quyết định SDD-01 chọn A.
- Backend Spring Boot + Java theo ADR-0015, thay lựa chọn framework ở ADR-0006 và truy cập dữ liệu ở ADR-0007. Nhóm đã xác nhận vững Java/OOP hơn. Domain thuần Java, không nhập Spring, JPA/Hibernate hoặc kiểu persistence; SDD-14 đã chọn Spring Data JPA/Hibernate tại Infrastructure theo ADR-0016, entity persistence tách Domain.
- Supabase Auth giữ danh tính; backend Spring Boot quản lý quyền/khóa/phiên theo ADR-0008/0009 đã cập nhật. Phiên lưu PostgreSQL (ADR-0010), duy trì đăng nhập trên browser/profile còn credential hợp lệ (ADR-0012), không áp idle/absolute buộc đăng nhập lại định kỳ.
- React/API cùng origin HTTPS, API dưới /api (ADR-0013); REST/JSON và hợp đồng OpenAPI (ADR-0014). SDD-15 đã chọn @Transactional ở use case theo ADR-0017; SDD-16–30 chọn baseline công nghệ theo bảng quyết định. Chi tiết protocol cookie/refresh/rotation, bản vá/driver, nhà cung cấp bản đồ/email, nơi host/domain và thiết kế vật lý còn phải làm. Sprint 3 dùng payOS theo quyết định OPEN-01. Chưa cài dependency hoặc tạo backend.

C4 Context và C4 Container là đầu vào hiện có. Ranh giới module chi tiết không được tự suy ra thành microservice hoặc CSDL riêng.

## 3 Phân chia module nghiệp vụ

| Mã | Module | Phạm vi chính đã chốt | Truy vết SRS |
|---|---|---|---|
| M01 | Tài khoản và xác thực | Danh tính, xác minh, phiên/quyền, quản lý tài khoản/khóa/mở | FR-09, FR-15; UC-15–18, UC-25–29 |
| M02 | Tin đăng và phiên bản nội dung | Đăng, sửa, xóa, xem/liên hệ/yêu thích, quản lý phiên bản | FR-01, FR-04, FR-05; UC-01, UC-04–08 |
| M03 | Tìm kiếm và gợi ý | Bộ lọc/giá chuẩn, xếp hạng, điểm nền, lựa chọn khu vực tài trợ | FR-02, FR-03; UC-02–03; quy tắc hiển thị FR-11 |
| M04 | Kiểm duyệt và báo cáo vi phạm | Thẩm định, nhận/xử lý báo cáo, vi phạm và đề xuất khóa | FR-06, FR-07, FR-08; UC-09, UC-13–14 |
| M05 | Tài chính và dịch vụ | Ví, thanh toán, gói, khiếu nại, bồi hoàn, điều chỉnh và đối soát | FR-11–14; UC-10–12, UC-22–24 |
| M06 | Thống kê và giám sát | Tổng hợp doanh thu/bồi hoàn, tin/báo cáo và chỉ số vận hành | FR-10; UC-19–21 |

Quyền thực hiện vẫn được kiểm tra tại chức năng/module sở hữu nghiệp vụ; bảng trên không cấp quyền mới cho vai trò nào. Phạm vi sở hữu dữ liệu, interface và hướng phụ thuộc chính xác sẽ được chốt tiếp. Phần tài chính được phân thành các trách nhiệm nội bộ, chưa ấn định tên lớp triển khai.

### Đánh giá quyết định SDD-01

| Góc đánh giá | Căn cứ chọn sáu module |
|---|---|
| Hiệu quả | Ít hợp đồng giữa module hơn phương án tám module, thuận tiện phối hợp luồng tiền. Không suy ra đã nhanh hơn hay đạt NFR. |
| Đánh đổi | Module tài chính lớn hơn, cần phân chia nội bộ và kiểm soát phạm vi. |
| Kiểm thử | Unit test từng luật, integration test tài chính và test transaction xuyên module; không thay test thật bằng mock toàn bộ CSDL. |
| Bảo trì | Tập trung thay đổi tài chính, tách adapter khỏi luật; theo dõi kích thước thành phần và coupling. |

## 4 Hợp đồng và phụ thuộc giữa module

Application điều phối use case/transaction đã chốt ở ADR-0005/0017; còn thiết kế interface cụ thể và phạm vi đọc/ghi của module. Spring quản lý ngữ cảnh transaction cho các repository cùng use case qua bean/proxy. Giữ UI qua API, Domain không phụ thuộc HTTP/SQL/UI/framework. Các bất biến nhiều bước trong cùng CSDL phải dùng chung transaction phù hợp; không giữ transaction chờ người dùng/provider và không giả định ACID với provider ngoài.

### Trạng thái câu transaction SDD-13 sau chuyển Java

Các phương án truyền tường minh qua Unit of Work hoặc context async ngầm ở câu SDD-13 cũ chưa được chủ dự án chọn. Ngày 08/11/2026, chuyển backend sang Spring Boot/Java; dừng áp dụng so sánh riêng cho runtime cũ. SDD-14 đã chọn JPA/Hibernate; SDD-15 bên dưới chọn @Transactional cho use case Java/Spring. Quyết định này không suy ra từ phương án SDD-13 cũ.

Application vẫn điều phối qua ranh giới/interface đã chốt; Domain Java thuần. UC-11 mua gói vẫn yêu cầu kiểm tra tài khoản/tin, trừ ví, ghi ledger/lần mua và cộng thời lượng cùng commit/rollback. Tương tự với báo cáo/kiểm duyệt/khóa/bồi hoàn: cùng transaction CSDL ở các bước cần nguyên tử, khóa phạm vi ổn định và idempotency; không commit độc lập một bước con.

Spring hỗ trợ transaction khai báo và lập trình; khi chọn phải kiểm tra rollback, propagation, lời gọi qua proxy và khóa thực tế, không kéo transaction qua request tới provider. Cơ chế transaction của Spring không tạo ACID chung với Supabase Auth hoặc cổng thanh toán. Nguồn: [Spring transactions](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html).

### Quyết định transaction Spring SDD-15

Cùng ví dụ mua gói UC-11, các bước kiểm tra tài khoản/tin, trừ ví, ghi ledger/lần mua và cộng thời lượng phải cùng một transaction. Application sở hữu ranh giới use case; Controller và Domain không mở/commit transaction. Câu này chọn cơ chế tạo ranh giới transaction, không hỏi lại yêu cầu nguyên tử của SRS.

A (đã chọn): dùng @Transactional tại phương thức use case của Application Service (hoặc bean bọc use case phù hợp). Lời gọi qua bean/proxy Spring tạo phạm vi chung cho các repository tham gia; Domain giữ Java thuần. Cần cấu hình manager/rollback/propagation tương thích JPA, không dựa annotation riêng ở từng repository để bảo đảm toàn use case.

B: Application gọi interface chạy giao dịch; adapter Infrastructure dùng TransactionTemplate để bao khối xử lý. Phạm vi transaction biểu đạt bằng lời gọi/callback, không đưa TransactionTemplate/EntityManager vào Domain. Không mở các transaction độc lập cho từng bước bắt buộc nguyên tử.

| Tiêu chí | A — @Transactional ở use case | B — Interface và TransactionTemplate |
|---|---|---|
| Hiệu quả | Ít mã điều khiển giao dịch, thuận tiện bao trọn use case và kết hợp Spring Data JPA. | Phạm vi giao dịch hiện rõ bằng khối xử lý; dễ đặt ranh giới cụ thể trong code. |
| Đánh đổi | Cần hiểu proxy/self-invocation, rollback và propagation; Application hoặc lớp bọc gắn annotation Spring. | Thêm interface/adapter/callback; phải tránh chia nhỏ làm mất tính nguyên tử. |
| Kiểm thử | Test thật qua bean/proxy và PostgreSQL: lỗi ở từng bước phải rollback toàn use case, kiểm tra commit/idempotency. | Test interface/adapter và PostgreSQL: callback lỗi/commit/rollback, phạm vi đóng đúng, không ghi ngoài transaction. |
| Bảo trì | Khai báo ngắn; review annotation và đường gọi, quy tắc rollback tập trung. | Phạm vi rõ nhưng thêm mã điều phối; giữ Spring API trong adapter để lõi dễ thay đổi. |

Cả hai phải dùng cùng manager/resource JPA phù hợp cho các repository tham gia, không commit riêng bước con, không giữ transaction chờ provider hoặc UI. ORM flush không là commit; phải xử lý lỗi commit và tra kết quả theo mã ý định khi mất phản hồi. Đã chọn A theo ADR-0017: REQUIRED là mặc định cho bước cùng use case, rollback mọi exception theo cấu hình phiên bản Spring phù hợp hoặc rollbackFor=Exception.class tại phương thức cần thiết; không tự dùng REQUIRES_NEW cho bước phải cùng rollback. Chưa thiết kế hết lock order/isolation riêng của từng UC, và chưa có test thực thi. Nguồn: [Spring declarative transactions](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html), [Spring programmatic transactions](https://docs.spring.io/spring-framework/reference/data-access/transaction/programmatic.html), [Spring Data JPA transaction boundary](https://docs.spring.io/spring-data/jpa/reference/jpa/transactions.html).

### Các lựa chọn công nghệ SDD-16–30

Theo ủy quyền ngày 08/11/2026, trợ lý tự chọn phần công nghệ còn mở theo năng lực nhóm đang học: Java 21/Spring Boot 4.1.x/Maven, Web MVC, Flyway, Spring Security, Supabase Storage, RestClient, lịch nền đơn giản, React/TypeScript/Vite, bộ kiểm thử và cách triển khai. Bảng trả lời đầy đủ ghi từng câu cùng hiệu quả, đánh đổi, kiểm thử và bảo trì. Nền Flyway Sprint 1 đã được hiện thực theo ủy quyền ngày 13/11/2026; các phần còn lại vẫn phân biệt thiết kế với bằng chứng chạy.

## 5 Thiết kế dữ liệu

Đầu vào: mô hình logic, ERD Sprint 1, class Sprint 1, state tin, state gói, state nạp.

Sprint 1 đã có Database Design 12 bảng và migration Flyway V1 trong repo. Chi tiết ngoài Sprint 1 và mapping JPA đầy đủ vẫn cần hoàn thiện; xem cập nhật triển khai bên dưới.

## 6 API và tích hợp

### Đầu vào công nghệ SDD-02

Chủ dự án cho biết nhóm chưa từng xây backend riêng, trước đây chủ yếu dùng BaaS; ưu tiên React frontend và Supabase database, muốn backend riêng bốn tầng. Sau giai đoạn chọn công nghệ ngày 07/11, nhóm xác nhận vững Java/OOP hơn và ngày 08/11/2026 chủ dự án yêu cầu chuyển sang Spring Boot/Java. Các lựa chọn framework/persistence cũ được thay theo ADR-0015, còn Supabase Auth, phiên backend/cookie, PostgreSQL, cùng origin và REST/OpenAPI tiếp tục áp dụng.

Supabase cung cấp PostgreSQL và cho backend riêng kết nối bằng giao thức PostgreSQL; vì vậy hướng dùng database trên Supabase không mâu thuẫn lựa chọn PostgreSQL hiện có. Cách kết nối trực tiếp hoặc pooler phải được chọn theo môi trường triển khai và driver, chưa ấn định cấu hình khi chưa biết hạ tầng. Nguồn: [Supabase Database](https://supabase.com/docs/guides/database/overview), [kết nối PostgreSQL](https://supabase.com/docs/guides/database/connecting-to-postgres).

SDD-03 đã chốt A ngày 07/11/2026: React riêng và bốn tầng backend Presentation/API, Application, Domain, Infrastructure. Controller gọi Application Service; Domain thuần, Infrastructure hiện thực adapter/interface. Phương án này thay cách tính React là một trong bốn tầng ở bản mô tả cũ; luật nghiệp vụ và sáu module giữ nguyên.

### Quyết định framework SDD-04 — đã chuyển sang Spring Boot/Java

Ngày 08/11/2026, chủ dự án yêu cầu chuyển backend sang Spring Boot/Java sau khi xác nhận nhóm vững Java/OOP hơn. ADR-0015 thay `ADR-0006` (lịch sử); nội dung cũ giữ làm lịch sử. Giữ React riêng, backend Modular Monolith bốn tầng/sáu module và PostgreSQL. Domain thuần Java, không nhập Spring, annotation/kiểu JPA/Hibernate hoặc SQL/HTTP.

| Tiêu chí | Spring Boot/Java — đã chọn | Hướng backend cũ — đã thay |
|---|---|---|
| Hiệu quả | Tận dụng nền Java/OOP nhóm đã xác nhận; có cơ chế DI/transaction/test trong hệ sinh thái Spring. | Có lợi thế JS/TS xuyên frontend/backend khi nhóm quen hệ ngôn ngữ đó. |
| Đánh đổi | Cần học Spring DI, persistence, security và semantics transaction; frontend/backend dùng hai ngôn ngữ. | Nhóm phải học thêm hệ sinh thái backend JS/TS và tổ chức transaction theo runtime đó. |
| Kiểm thử | Domain Java test thuần; test Application/API qua ranh giới, integration transaction/khóa/rollback trên PostgreSQL thật. | Nguyên tắc kiểm thử nghiệp vụ tương tự; test/mocking framework và adapter khác. |
| Bảo trì | Tận dụng kiến thức Java/OOP của nhóm, giữ Domain và interface độc lập framework. | Cùng hệ ngôn ngữ frontend nhưng lợi ích phụ thuộc độ thành thạo thực tế. |

Spring không tự áp đặt bốn tầng; nhóm phải giữ hướng phụ thuộc và tổ chức sáu module đúng thiết kế. SDD-16–30 đã chọn baseline Java 21, Boot 4.1.x stable patch, Maven, Web MVC, security/migration/test/OpenAPI theo bảng công nghệ; bản vá và phiên bản dependency cụ thể kiểm tra khi dựng project. Repo đã có khung backend và dependency/cấu hình Flyway/JPA cho Sprint 1; chưa có đầy đủ use case/entity. Chưa có benchmark/NFR. Nguồn: [Spring code structure](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html), [Spring transaction](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html), [Spring testing](https://docs.spring.io/spring-boot/reference/testing/index.html).

### Trạng thái truy cập dữ liệu SDD-05

Lựa chọn TypeORM trong `ADR-0007` (lịch sử) đã bị ADR-0015 thay thế khi chuyển sang Java; SDD-14 ngày 08/11/2026 đã chọn Spring Data JPA/Hibernate theo ADR-0016. PostgreSQL, migration có phiên bản, tiền/giá chính xác, repository/adapter tách Domain và yêu cầu transaction/khóa/idempotency vẫn có hiệu lực. Câu SDD-14 bên dưới ghi quyết định persistence Java; không dùng tự đồng bộ schema trên dữ liệu triển khai.

### Quyết định persistence Java SDD-14

Ngày 08/11/2026, chủ dự án chọn A theo ADR-0016: Spring Data JPA với Hibernate cho ánh xạ persistence/CRUD; dùng query/SQL tham số hóa khi cần. Entity/annotation/mapping JPA thuộc Infrastructure, tách Domain Java thuần. Phương án B đã so sánh, không được chọn làm hướng persistence chính: Spring JDBC (JdbcTemplate hoặc JdbcClient) với SQL tham số hóa và mapping tự viết trong adapter/repository; chưa chọn API JDBC cụ thể.

| Tiêu chí | A — Spring Data JPA/Hibernate | B — Spring JDBC/SQL |
|---|---|---|
| Hiệu quả | Tái sử dụng repository/CRUD và mapping cho nhiều thực thể; tích hợp hệ sinh thái Spring. | SQL rõ, kiểm soát truy vấn và mapping trực tiếp; Spring hỗ trợ quản lý tài nguyên JDBC. |
| Đánh đổi | Học entity state, flush/lazy loading và kiểm soát N+1/SQL sinh ra; mapping tách Domain tăng mã chuyển đổi. | Tự viết nhiều SQL/mapping/CRUD hơn; cần giữ chúng đồng bộ với schema. |
| Kiểm thử | Contract repository và integration PostgreSQL kiểm tra mapping, SQL/khóa/rollback, idempotency và migration. | Các ca tương tự, thêm kiểm tra SQL/mapping tự viết và tham số hóa đúng. |
| Bảo trì | CRUD ít mã lặp; cô lập ORM/mapping khỏi luật, kiểm soát nâng Hibernate/JPA và query plan. | SQL dễ truy vết; nhóm tự bảo trì mapping và câu lệnh khi schema thay đổi. |

Cả hai phải dùng cùng transaction thực ở các bước cần nguyên tử, số tiền chính xác và migration được review. ORM hoặc JDBC không tự chứng minh chống race, không âm ví hoặc đạt NFR. Đã chọn Spring Data JPA/Hibernate; SDD-15 chọn transaction annotation, SDD-16 chọn Maven/Boot BOM, SDD-18 chọn Flyway; bản vá/driver cụ thể kiểm tra khi dựng project. Repository JPA/entity/mapping thuộc Infrastructure; interface lõi không extends JpaRepository hoặc nhập kiểu ORM. Dùng migration có phiên bản, không tự đồng bộ schema trên dữ liệu triển khai. Đã có dependency/cấu hình migration trong backend; persistence entity/repository đầy đủ chưa hiện thực. Nguồn: [Spring Data JPA](https://docs.spring.io/spring-data/jpa/reference/jpa/locking.html), [Spring JDBC](https://docs.spring.io/spring-framework/reference/data-access/jdbc/core.html).

### Quyết định xác thực SDD-06

Ngày 07/11/2026, chủ dự án chọn A theo ADR-0008: dùng Supabase Auth cho danh tính email/mật khẩu, xác minh email và khôi phục mật khẩu; Spring Boot quản lý hồ sơ nghiệp vụ, vai trò, trạng thái khóa và hiệu lực phiên/quyền truy cập ứng dụng. B: tự hiện thực các luồng xác thực trong Spring Boot bằng thư viện chuyên dụng và dịch vụ email. Bảng sau lưu hai phương án đã so sánh; Storage được chọn ở SDD-22.

| Tiêu chí | A — Supabase Auth và phân quyền tại backend | B — Xác thực do backend tự quản lý |
|---|---|---|
| Hiệu quả | Tận dụng luồng danh tính có sẵn, tập trung thời gian xây backend nghiệp vụ. | Chủ động toàn bộ luồng danh tính/phiên, học sâu hơn phần xác thực. |
| Đánh đổi | Phụ thuộc provider và phải nối danh tính/phiên với dữ liệu nghiệp vụ; không chỉ xác minh chữ ký JWT rồi cho qua. | Tăng khối lượng xử lý mật khẩu, token, liên kết email, chống lạm dụng và phục hồi lỗi. |
| Kiểm thử | Contract test adapter và integration các luồng email/khôi phục/thu hồi; thử lại token cũ sau khóa/mở và đặt lại mật khẩu. | Cùng các ca nghiệp vụ, thêm kiểm thử lưu/so khớp mật khẩu, token dùng một lần và refresh/session tự quản. |
| Bảo trì | Cô lập provider trong Infrastructure; theo dõi SDK/cấu hình và hợp đồng phiên. | Kiểm soát triển khai nhưng nhóm tự duy trì nhiều mã và phụ thuộc bảo mật hơn. |

Supabase hỗ trợ email/mật khẩu, xác minh và email khôi phục, nhưng access JWT của phiên đã thu hồi vẫn có thể còn hạn. Với cả hai phương án, backend phải kiểm tra quyền/khóa/thu hồi hiện tại cho mỗi yêu cầu cần quyền; mở khóa không khôi phục phiên cũ và đặt lại mật khẩu vô hiệu mọi phiên cũ. Với A đã chọn, phải thiết kế rõ đồng bộ thay đổi mật khẩu, session_id, ánh xạ danh tính, chống đăng ký lại phiên đã thu hồi và xử lý lỗi giữa provider/CSDL trước hiện thực; SDD-07 đã chọn React gọi Spring Boot, Spring Boot tích hợp Auth và cấp cookie phiên; hợp đồng/thu hồi/refresh chi tiết tiếp tục thiết kế. Email thực tế/SMTP cũng cần cấu hình riêng, chưa chọn nhà cung cấp.

Nguồn chính thức: [Supabase password auth](https://supabase.com/docs/guides/auth/passwords), [Supabase sessions](https://supabase.com/docs/guides/auth/sessions), [Supabase signout](https://supabase.com/docs/guides/auth/signout). Quyết định chọn provider không thay đổi yêu cầu SRS và chưa là cấu hình dịch vụ đang chạy. Mật khẩu/bản băm thuộc Supabase Auth; CSDL nghiệp vụ lưu ánh xạ danh tính với tài khoản, vai trò, trạng thái và hiệu lực phiên. Backend không tin vai trò từ dữ liệu người dùng tự sửa. Provider và CSDL nghiệp vụ không có transaction chung; protocol đăng ký/đặt lại/thu hồi phải xử lý lỗi từng bước và kiểm chứng trước triển khai. Sơ đồ xác thực thể hiện trách nhiệm logic; cơ chế phiên theo SDD-07, hợp đồng API và phục hồi lỗi chưa hoàn chỉnh.

### Quyết định phiên đăng nhập SDD-07

Ngày 07/11/2026, chủ dự án chọn A theo ADR-0009: React gọi Spring Boot để xác thực; Spring Boot dùng Supabase Auth qua adapter rồi cấp phiên ứng dụng với mã ngẫu nhiên không mang dữ liệu quyền, lưu trong cookie HttpOnly/Secure. Dữ liệu phiên bền vững nằm phía server; token Supabase nếu cần giữ để refresh chỉ ở backend. Backend tra phiên, tài khoản và quyền hiện tại khi nhận yêu cầu cần quyền. Không phát hành thêm JWT ứng dụng chỉ để thay mã phiên.

Phương án B đã so sánh, không được chọn: React dùng Supabase Auth SDK, gửi access JWT qua Authorization tới Spring Boot. Backend xác minh token, tình trạng phiên provider và quyền/thu hồi hiện tại từ CSDL; chỉ kiểm tra chữ ký/hết hạn không đủ. Không mặc định chọn localStorage hoặc chính sách lưu token trước thiết kế chi tiết.

| Tiêu chí | A — Phiên ứng dụng qua cookie | B — JWT Supabase từ frontend |
|---|---|---|
| Hiệu quả | Tập trung quản lý đăng nhập/thu hồi ở backend, phù hợp web và backend riêng; cần tra phiên trên server. | Tận dụng SDK refresh phía React, giảm phần giữ token provider trên server; vẫn cần tra quyền/thu hồi hiện tại. |
| Đánh đổi | Thêm session store, quản lý refresh phía server và bảo vệ CSRF; phải chọn cấu hình cookie/CORS theo deployment. | Frontend tham gia vòng đời token; phải ngăn tái sử dụng/đăng ký lại phiên cũ và nối luồng khôi phục với backend. |
| Kiểm thử | Kiểm tra cookie, CSRF, fixation/rotation, thu hồi, refresh đồng thời và restart không mất trạng thái thu hồi. | Kiểm tra JWT giả/hết hạn, refresh đồng thời, thu hồi provider/app, reset và replay token sau mở khóa. |
| Bảo trì | Một đầu mối xác thực web, cô lập Supabase SDK ở adapter; thêm mã quản lý phiên và phục hồi lỗi. | Ít mã phiên riêng hơn nhưng cần giữ hợp đồng và SDK React/backend nhất quán. |

Cả hai phải bảo đảm khóa mất quyền ngay, mở khóa không phục hồi phiên cũ, đăng xuất vô hiệu phiên tương ứng và đặt lại mật khẩu vô hiệu mọi phiên cũ. Spring Boot là đầu mối xác thực; React không giữ access/refresh token Supabase và không gửi JWT provider làm credential cho API nghiệp vụ. Cookie chỉ mang mã ngẫu nhiên, không nhúng vai trò/danh tính; backend lưu giá trị kiểm tra an toàn của mã cookie, không ghi credential vào log. Phiên chưa biết, hết hạn hoặc đã thu hồi không được tự tái tạo từ token cũ; không dùng memory của một process làm nguồn quyền duy nhất. Phải kiểm tra lại quyền/trạng thái trong transaction khi thao tác nghiệp vụ yêu cầu, tránh khoảng đua giữa kiểm tra đầu request và commit. Cần thiết kế thêm protocol lỗi provider/CSDL, recovery session bị giới hạn đúng mục đích và vòng đời phiên; SDD-08 đã chọn nơi lưu là PostgreSQL; SDD-09 sửa lại: giữ đăng nhập trên browser/profile, không tự hết phiên theo idle/absolute; SDD-19–20 đã chọn Spring Security, phiên riêng ở PostgreSQL và CSRF token/header; chi tiết cấu hình cookie và protocol session còn thiết kế. Với cookie, HttpOnly hạn chế JavaScript đọc mã phiên nhưng không ngăn mọi tác động XSS; SameSite không thay thế đầy đủ cơ chế chống CSRF. Nguồn: [OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html), [Supabase sessions](https://supabase.com/docs/guides/auth/sessions).

### Quyết định nơi lưu phiên SDD-08

Ngày 07/11/2026, chủ dự án chọn A theo ADR-0010: lưu phiên ứng dụng bền vững trong PostgreSQL hiện có, truy vấn có chỉ mục theo mã kiểm tra của cookie và tài khoản. Có thể ghi nhận thu hồi cùng thay đổi trạng thái tài khoản trong một transaction của CSDL nghiệp vụ; không mở rộng ACID sang Supabase Auth. Không thêm Redis cho phiên ở giai đoạn này.

Phương án B đã so sánh, không được chọn: dùng Redis làm session store, PostgreSQL vẫn giữ tài khoản/vai trò và mốc thu hồi quyền bền vững. Redis có TTL, nhưng thêm cấu hình persistence/eviction/phục hồi và sự phối hợp giữa hai kho; dữ liệu phục hồi hoặc cache cũ không được làm phiên đã thu hồi sống lại. Không chỉ xóa key Redis rồi coi việc thu hồi bền vững đã hoàn tất.

| Tiêu chí | A — PostgreSQL | B — Redis và quyền bền vững ở PostgreSQL |
|---|---|---|
| Hiệu quả | Dùng PostgreSQL hiện có và JPA/Hibernate đã chọn; thuận tiện ghi trạng thái và thu hồi cùng transaction. | Tra cứu key/TTL phù hợp dữ liệu phiên; lợi ích tải thực tế phải đo, vẫn cần kiểm tra quyền hiện tại. |
| Đánh đổi | Thêm truy vấn và công việc dọn phiên, cần index/pool và tránh cập nhật mỗi request không cần thiết. | Thêm dịch vụ, client, persistence và xử lý mất kết nối/khôi phục/không nhất quán giữa hai kho. |
| Kiểm thử | Integration khóa/thu hồi đồng thời, nhiều backend instance, hết hạn, restart và độ trễ truy vấn. | Thêm Redis outage/eviction/restart/phục hồi dữ liệu cũ và kiểm tra không hồi sinh phiên bị thu hồi. |
| Bảo trì | Một nguồn dữ liệu bền vững cho tài khoản và phiên, ít cấu hình vận hành hơn. | Thêm cấu hình/version/giám sát và hợp đồng phối hợp PostgreSQL–Redis. |

Quyết định A dựa trên độ đơn giản với nhóm mới và hạ tầng đã chọn, không khẳng định PostgreSQL đã đáp ứng tải. NFR chưa được đo. Cả hai từ chối yêu cầu cần quyền khi không xác minh được phiên/quyền; không dùng trạng thái cache cũ để tiếp tục cho phép. Nguồn: [PostgreSQL transaction isolation](https://www.postgresql.org/docs/current/transaction-iso.html), [Redis EXPIRE](https://redis.io/docs/latest/commands/expire/), [Redis persistence](https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/).

### Quyết định duy trì đăng nhập SDD-09 — đã sửa theo chủ dự án

Ngày 07/11/2026, chủ dự án trả lời lại câu 9: giữ đăng nhập trên cùng trình duyệt/profile cho đến khi người dùng đăng xuất hoặc dữ liệu đăng nhập phía trình duyệt không còn. ADR-0012 thay thế `ADR-0011` (lịch sử); lựa chọn B trước đó không còn hiệu lực. Không áp dụng idle/absolute bắt người dùng đăng nhập lại định kỳ; giữ phạm vi chung mọi vai trò như câu 9 trước, không tự thêm chính sách riêng cho KDV/Admin.

- Dùng cookie phiên ứng dụng được lưu qua lần đóng/mở trình duyệt thường; backend giữ dữ liệu phiên bền vững trong PostgreSQL. Cookie còn và phiên/quyền còn hợp lệ thì tiếp tục đăng nhập, kể cả nghỉ lâu hoặc khởi động lại browser/backend.
- Xóa cookie/dữ liệu của trang, reset trình duyệt hoặc mất profile khiến browser không còn credential thì cần đăng nhập lại. Xóa cache đơn thuần mà còn cookie không mặc định làm mất đăng nhập. Server không nhất thiết nhận được thông báo khi dữ liệu browser bị xóa và không dùng fingerprint để dựng lại credential đã mất.
- Trình duyệt hoặc profile khác ban đầu không có cookie của phiên cũ nên phải đăng nhập tại đó. Không tự thêm quy tắc đăng nhập browser mới sẽ thu hồi browser cũ hoặc giới hạn số phiên.
- Đăng xuất thu hồi phiên tương ứng trên server rồi xóa cookie. Tài khoản bị khóa hoặc đặt lại mật khẩu vẫn thu hồi theo SRS; mở khóa không phục hồi phiên cũ. Duy trì đăng nhập không bỏ kiểm tra danh tính/quyền hiện tại.
- Access token Supabase vẫn có vòng đời kỹ thuật; hết access token không đồng nghĩa phiên ứng dụng phải kết thúc. Backend xử lý refresh/rotation cho credential còn hợp lệ, không dùng token cũ để hồi sinh phiên đã thu hồi. Không tự cấu hình provider timeout làm phát sinh giới hạn đăng nhập định kỳ trái quyết định này.

| Tiêu chí | Đánh giá quyết định sửa SDD-09 |
|---|---|
| Hiệu quả | Ít gián đoạn, người dùng quay lại cùng browser/profile tiếp tục sử dụng nếu credential còn hợp lệ. |
| Đánh đổi | Không có giới hạn idle/absolute tự kết thúc phiên; credential bị lộ hoặc máy dùng chung có thể giữ quyền lâu hơn cho đến khi bị thu hồi. |
| Kiểm thử | Đóng/mở browser, restart server, bỏ dùng lâu và qua các mốc của chính sách cũ vẫn giữ đăng nhập; xóa cookie/reset/profile mới cần đăng nhập; logout/khóa/reset mật khẩu và replay credential bị từ chối. |
| Bảo trì | Cô lập chính sách cookie/refresh/rotation và thu hồi tại backend; không cần phân loại request để tính idle, nhưng phải vận hành dữ liệu phiên lâu dài và xử lý lỗi refresh an toàn. |

Không cam kết cookie tồn tại vô hạn trên mọi browser: cookie lưu lâu vẫn chịu hạn kỹ thuật, giới hạn lưu giữ, chế độ riêng tư và lựa chọn xóa dữ liệu của browser. Cần chốt cấu hình Expires/Max-Age, renewal/rotation và refresh tương thích khi triển khai; hạn kỹ thuật này không được trình bày như một giới hạn phiên nghiệp vụ mới đã được chủ dự án chấp thuận. Không tự thêm một số ngày/phút buộc đăng nhập lại. Hiện mới cập nhật tài liệu, chưa triển khai hoặc chứng minh bằng test browser/backend. Nguồn: [MDN cookie lifetime](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/Cookies), [Supabase sessions](https://supabase.com/docs/guides/auth/sessions).

### Trạng thái câu SDD-10 về ghi nhận hoạt động

Không còn áp dụng sau khi SDD-09 được trả lời lại: không dùng idle timeout nên không cần lựa chọn request tương tác hay mọi request để kéo dài idle. Câu SDD-10 chưa từng được chủ dự án chọn; không tự ghi A/B hoặc coi là yêu cầu theo dõi thao tác người dùng. Hợp đồng request, refresh và bảo vệ CSRF vẫn cần thiết kế theo mục đích riêng.

### Quyết định địa chỉ truy cập SDD-11

Ngày 07/11/2026, chủ dự án chọn A: React và API Spring Boot được truy cập qua cùng origin HTTPS (cùng giao thức/host/cổng), API ở /api. Lớp định tuyến/reverse proxy chuyển yêu cầu API tới Spring Boot, phần giao diện tới nơi phục vụ React. React và backend vẫn có mã/build/deployment riêng; không tự gộp React vào một trong bốn tầng backend hoặc bắt chạy chung một process/máy. Chi tiết theo ADR-0013.

| Tiêu chí | A — Cùng origin, đã chọn | B — Hai origin, đã so sánh |
|---|---|---|
| Hiệu quả | Giảm cấu hình gọi API/cookie ở trình duyệt; có thể dùng đường dẫn /api tương đối. | Thuận tiện dùng hai dịch vụ hosting có địa chỉ riêng mà browser gọi trực tiếp. |
| Đánh đổi | Cần hosting/router/proxy hỗ trợ định tuyến /api và HTTPS; phải cấu hình lỗi/fallback đúng. | Thêm cấu hình CORS, gửi credential và cookie theo deployment. |
| Kiểm thử | Định tuyến, deep link React, cookie/CSRF, lỗi API và callback qua HTTPS thực. | Thêm preflight, origin allowlist và cookie giữa hai origin thực. |
| Bảo trì | Một địa chỉ công khai, ít địa chỉ API cần đồng bộ ở frontend; vẫn bảo trì cấu hình định tuyến. | Theo dõi hai địa chỉ/cấu hình được phép khi đổi môi trường. |

Cùng origin không thay thế xác thực/phân quyền hoặc chống CSRF. Không cache response riêng tư/Set-Cookie ở proxy dùng chung; /api lỗi hoặc không tồn tại không được fallback thành HTML của React. Giữ header/status/cookie đúng và chỉ tin header chuyển tiếp từ proxy đã cấu hình tin cậy. Callback provider có xác thực độc lập theo SRS, không bắt đăng nhập qua cookie người dùng. Môi trường phát triển có thể dùng proxy/rewrite để browser gọi /api; không nới CORS toàn cục. SDD-28 chọn Caddy làm HTTPS proxy cho bản triển khai/demo, chưa mua domain hoặc chọn nhà cung cấp hosting. Nguồn: [MDN same origin](https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Same-origin_policy), [Spring CORS](https://docs.spring.io/spring-framework/reference/web/webmvc-cors.html), [OWASP CSRF](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html).

### Quyết định hợp đồng API SDD-12

Ngày 07/11/2026, chủ dự án chọn A theo ADR-0014: REST qua HTTPS/JSON, đặc tả hợp đồng OpenAPI để frontend/backend thống nhất endpoint, dữ liệu và lỗi. Ví dụ endpoint minh họa /api/tin-dang cho tra cứu/đăng tin; chưa là danh sách endpoint đã duyệt. Phương án B đã so sánh, không được chọn: GraphQL với schema/query/mutation, frontend chọn trường dữ liệu cần lấy; dùng resolver ở biên Presentation và giữ Application/Domain độc lập. Cả hai giữ cùng origin /api, cookie phiên, quyền tài nguyên, transaction/idempotency và các quy tắc SRS; không tự coi GraphQL bỏ được các hợp đồng callback/upload riêng của provider.

| Tiêu chí | A — REST và OpenAPI | B — GraphQL |
|---|---|---|
| Hiệu quả | Endpoint rõ theo tài nguyên/use case, dễ kiểm tra bằng HTTP và chia việc với nhóm mới. | Frontend chọn trường và ghép dữ liệu theo query, thuận tiện nhiều nhu cầu đọc khác nhau. |
| Đánh đổi | Có thể cần nhiều endpoint hoặc payload theo màn hình; phải giữ OpenAPI khớp implementation. | Thêm schema/resolver, giới hạn truy vấn và xử lý N+1/quyền từng đường đọc. |
| Kiểm thử | Contract test schema/HTTP/mã lỗi, phân quyền và idempotency; integration transaction vẫn trên PostgreSQL thật. | Contract schema/query/mutation, lỗi và quyền theo trường/tài nguyên, độ phức tạp query và số truy vấn DB. |
| Bảo trì | Hợp đồng tập trung, theo dõi tương thích khi thay DTO/endpoint. | Schema tập trung, cần quản lý thay đổi resolver/type và query của frontend. |

Quyết định A dựa trên mục tiêu và kinh nghiệm nhóm, không khẳng định nhanh hơn hoặc đã đạt NFR. OpenAPI mô tả hợp đồng, không tự thực thi runtime validation/phân quyền. Đặc tả endpoint/DTO/status/lỗi/cookie/CSRF/idempotency cần khớp implementation và được kiểm chứng bằng contract test; DTO không là Domain hoặc persistence entity. Chưa có đặc tả OpenAPI đầy đủ; SDD-25 chọn OpenAPI 3.1 YAML review thủ công, lỗi JSON có mã ổn định và phân trang offset/sắp xếp ổn định. Tên endpoint, status/payload/lỗi cụ thể, giới hạn trang và version policy còn phải ghi trong hợp đồng; chưa cài package. Nguồn hiện hành: [Spring Controllers](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller.html), [OpenAPI Specification](https://spec.openapis.org/oas/latest.html). Chưa cần công cụ Java sinh/hiển thị OpenAPI; không dùng thư viện sinh đặc tả của framework cũ.

### Hợp đồng API và adapter

Backend Spring Boot/Java, REST/JSON/OpenAPI và Spring Data JPA/Hibernate đã chốt; SDD-15–30 chọn baseline transaction/công nghệ, nhưng API request/response/mã lỗi cụ thể, hợp đồng callback và adapter provider vẫn cần thiết kế chi tiết. Bốn nhóm tích hợp theo SRS gồm thanh toán, bản đồ, ảnh và email; Supabase Auth là provider danh tính đã chọn ở SDD-06, không thêm chức năng người dùng mới. Kháng cáo khóa ngoài hệ thống qua email; username@example.com là mẫu cần thay trước triển khai.

### Câu hỏi mở về nhà cung cấp và địa chỉ vận hành

Theo xác nhận của chủ dự án ngày 08/11/2026, sáu mục dưới đây **chưa có lựa chọn**. Không suy ra nhà cung cấp từ lựa chọn RestClient, Caddy, Supabase Auth hoặc Supabase Storage; không ghi địa chỉ minh họa là địa chỉ vận hành.

| Mã | Câu hỏi còn mở | Trạng thái |
|---|---|---|
| OPEN-01 | Chọn cổng thanh toán thực tế nào? | Chủ dự án chốt payOS cho Sprint 3 ngày 27/11/2026. Điều kiện thực thi xem tài liệu tích hợp. |
| OPEN-02 | Chọn nhà cung cấp bản đồ/địa lý thực tế nào? | Quyết định sau |
| OPEN-03 | Chọn nhà cung cấp gửi email/SMTP vận hành nào? | Quyết định sau |
| OPEN-04 | Host frontend/backend thực tế ở đâu? | Quyết định sau |
| OPEN-05 | Dùng domain công khai nào? | Quyết định sau |
| OPEN-06 | Địa chỉ email kháng cáo khóa tài khoản thật là gì? | Quyết định sau; `username@example.com` chỉ là mẫu |

OPEN-01 đã chốt cho Sprint 3. OPEN-02–06 vẫn là câu hỏi mở.

## 7 Thiết kế hành vi và thuật toán

Đầu vào là các sequence liên kết trong ma trận SRS. Cần cụ thể hóa transaction/idempotency/khóa, xếp hạng cá nhân hóa, query giá/địa lý, điểm nền, tạm dừng/chạy gói và phục hồi job. Những luật đã chốt không được thay đổi chỉ để thuận tiện hiện thực.

## 8 Bảo mật và vận hành

Đã chọn phiên backend qua cookie (SDD-07); phiên lưu PostgreSQL (SDD-08); duy trì đăng nhập trên browser/profile còn credential hợp lệ theo SDD-09 sửa lại (ADR-0012). SDD-19–20 chọn Spring Security/CSRF và SDD-28–29 chọn cấu trúc triển khai/quan sát; cần hoàn thiện protocol thu hồi/refresh/rotation, hạn liên kết email và giới hạn chống lạm dụng, bảo vệ bằng chứng, bí mật cấu hình, backup/restore và số đo thực tế. Không tự thêm yêu cầu rút tiền, chuyển tiền hoặc kháng cáo trong ứng dụng.

## 9 Kiểm chứng thiết kế và NFR

Dùng tiêu chí nghiệm thu và kế hoạch NFR, giữ baseline 10.000 tin/1.000 tài khoản và các ngưỡng đã chốt. Mọi quyết định kiến trúc tiếp theo phải giải thích hiệu quả, đánh đổi, kiểm thử và bảo trì, kèm phân biệt giả thuyết thiết kế với số đo thực tế. Sơ đồ cần render/soát ngữ nghĩa trước bản nộp; chưa có kết quả test backend/NFR.

## 10 Nhật ký quyết định SDD

| Mã | Quyết định | Trạng thái | Hồ sơ |
|---|---|---|---|
| SDD-01 | Chọn A: sáu module; nhóm tài chính chung một module, có các trách nhiệm nội bộ | Đã chốt | ADR-0004 |
| SDD-02 | Nhóm chưa có kinh nghiệm backend riêng; ưu tiên React frontend, Supabase database; muốn backend riêng | Đầu vào đã dùng cho SDD-04/06/14/22 | Mục 6 |
| SDD-03 | Chọn A: React riêng, backend bốn tầng Presentation/API–Application–Domain–Infrastructure | Đã chốt ngày 07/11/2026 | ADR-0005 |
| SDD-04 | Đã chuyển sang Spring Boot/Java theo yêu cầu chủ dự án | Quyết định hiện hành 08/11/2026, thay lựa chọn cũ | ADR-0015 |
| SDD-05 | Persistence runtime cũ đã được thay; giữ PostgreSQL và các bất biến | Đã chọn JPA/Hibernate ở SDD-14 | ADR-0015 |
| SDD-06 | Chọn A: Supabase Auth cho danh tính, Spring Boot quản lý quyền nghiệp vụ và hiệu lực phiên | Đã chốt ngày 07/11/2026 | ADR-0008 |
| SDD-07 | Chọn A: Spring Boot quản lý phiên ứng dụng, cookie HttpOnly/Secure; token provider ở backend | Đã chốt ngày 07/11/2026 | ADR-0009 |
| SDD-08 | Chọn A: lưu phiên ứng dụng bền vững trong PostgreSQL hiện có | Đã chốt ngày 07/11/2026 | ADR-0010 |
| SDD-09 | Đã trả lời lại: duy trì đăng nhập trên cùng browser/profile còn cookie/phiên hợp lệ; không dùng idle/absolute buộc đăng nhập lại | Quyết định hiện hành 07/11/2026, thay lựa chọn B cũ | ADR-0012 |
| SDD-10 | Phân loại hoạt động để kéo dài idle | Không còn áp dụng sau sửa SDD-09; chưa có lựa chọn A/B | Mục 6 |
| SDD-11 | Chọn A: cùng origin HTTPS, API dưới /api, React/backend vẫn riêng | Đã chốt ngày 07/11/2026 | ADR-0013 |
| SDD-12 | Chọn A: REST qua HTTPS/JSON, đặc tả hợp đồng OpenAPI | Đã chốt ngày 07/11/2026 | ADR-0014 |
| SDD-13 | Cách truyền/điều phối transaction của runtime cũ | Không áp dụng; SDD-15 đã chọn cơ chế Spring | Mục 4 |
| SDD-14 | Chọn A: Spring Data JPA/Hibernate, persistence entity tách Domain Java | Đã chốt ngày 08/11/2026 | ADR-0016 |
| SDD-15 | Chọn A: @Transactional ở use case Application Service; rollback/REQUIRED theo ADR | Trợ lý tự chọn theo ủy quyền 08/11/2026 | ADR-0017 |
| SDD-16 | Java 21 LTS, Spring Boot 4.1.x stable patch, Maven Wrapper | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-17 | Spring Web MVC/servlet | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-18 | Flyway SQL migration và Hibernate schema validate | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-19 | Spring Security và phiên opaque PostgreSQL do backend kiểm tra mỗi request | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-20 | CSRF token/header, Origin check cho request đổi trạng thái | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-21 | RestClient qua adapter cho dịch vụ ngoài | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-22 | Supabase Storage private, ảnh qua backend kiểm tra quyền | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-23 | Spring scheduled job + PostgreSQL lease/idempotency | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-24 | React/TypeScript/Vite, React Router và fetch wrapper | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-25 | OpenAPI 3.1 YAML, lỗi JSON thống nhất, phân trang offset ổn định | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-26 | PostgreSQL/index/query plan/điểm nền, chưa thêm search engine | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-27 | JUnit, Spring test, Testcontainers PostgreSQL, UI/browser test và k6 | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-28 | Caddy HTTPS + React static + Spring Boot, Compose để demo | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-29 | Actuator/log/uptime check/k6 cho quan sát và NFR | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |
| SDD-30 | Package theo sáu module, mỗi module bốn tầng | Trợ lý tự chọn theo ủy quyền | Bảng công nghệ |

## 11 Lịch sử cập nhật SDD

| Ngày | Phiên bản | Thay đổi |
|---|---|---|
| 08/11/2026 | 0.12 | Chuyển Spring Boot/Java theo chủ dự án và nền Java/OOP của nhóm; thay framework/persistence cũ, chờ SDD-14; giữ SRS, kiến trúc và chính sách phiên ADR-0012. Các bản trước có snapshot trong work/sdd-design. |
| 08/11/2026 | 0.13 | Chọn Spring Data JPA/Hibernate theo SDD-14; cập nhật adapter/session và trạng thái persistence, mở SDD-15 về cơ chế transaction; giữ chính sách đăng nhập ADR-0012. |
| 08/11/2026 | 0.14 | Trợ lý tự trả lời SDD-15–30 theo ủy quyền: transaction tại use case, nền Spring/React, security, migration, storage, job, test và triển khai; chưa hiện thực hay đo NFR. |
| 08/11/2026 | 0.15 | Ghi rõ OPEN-01–06 về cổng thanh toán, bản đồ, email vận hành, hosting, domain và email kháng cáo thật đều quyết định sau theo chủ dự án. |
| 13/11/2026 | 0.16 | Đồng bộ triển khai Flyway V1 Sprint 1, cấu hình JPA validate, env/role, fixture, CI và kiểm thử PostgreSQL tạm; không sửa backlog hoặc nhận toàn bộ backend đã hoàn thành. |
| 17/12/2026 | 0.16 + P8 | Đối chiếu Sprint 2 tại afcd072 và liên kết API, ERD, sequence, hồ sơ nghiệm thu. |

## 12 Phụ lục triển khai Sprint 2

Thiết kế Sprint 2 bổ sung nhật ký quyết định về báo cáo, quản trị, ví/gói và gợi ý theo phạm vi sprint. Hợp đồng mới và cách kiểm liên module được liên kết từ phụ lục này.

**Đối chiếu triển khai P8 ngày 17/12/2026 tại afcd072.**

- Backend Spring Boot phục vụ API dưới /api. Backend kiểm cookie phiên và Origin/CSRF. Ảnh bằng chứng và ảnh của tin đi qua controller kiểm quyền theo ngữ cảnh.
- UC-14 sử dụng bản đã duyệt gần nhất. API quyết định đối chiếu ETag và ID phiên bản đã xem, kiểm replay theo key và cập nhật báo cáo, tin, gói, vi phạm, thông báo và audit theo transaction.
- UC-11 sử dụng boost-quote và boost-purchases. Service kiểm quyền và trạng thái dưới khóa trước lần mua mới. Bút toán ví, lần mua, trạng thái gói và kết quả replay phải nhất quán khi commit.
- ERD Sprint 2 phản ánh các liên kết của schema se214 từ Flyway. Trong afcd072, V12 chuẩn hóa tìm kiếm, V13 bổ sung trạng thái tải ảnh bằng chứng, V14–V16 bổ sung dữ liệu và ràng buộc tài chính Sprint 3. Đã dựng DB thử sạch đến V16 trong lượt hồi quy chọn lọc.
- Xem [API](../03_Backend/api-specification-sprint-2.md), [ERD Sprint 2](../../02_Diagram/03_Class-ERD/Sprint-2/erd-sprint-2.mmd) và [hồ sơ S2-18](../06_Kiem-thu/s2-18-ho-so-se113.md).

## 13 Phụ lục triển khai Sprint 3

Thiết kế Sprint 3 ghi quyết định payOS, hạn nạp, ví nội bộ, khiếu nại, bồi hoàn, đối soát và thống kê. Đọc cùng hợp đồng và SQL được dẫn từ phụ lục. Kết quả tích hợp và đo tải ghi theo từng lần chạy.
