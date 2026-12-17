# S2-18 — Hồ sơ kiểm thử và truy vết Sprint 2

**Ngày tổng hợp** 17/12/2026 · **Mốc đối chiếu** `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8` · **Trạng thái** chờ nhóm xác nhận.

## Kế hoạch và phạm vi

Dùng TSP Sprint 2 làm danh mục ca. Đối chiếu API theo [hợp đồng cập nhật](../03_Backend/api-specification-sprint-2.md), PostgreSQL riêng cho nhóm ghi/rollback, và trình duyệt độc lập cho các ca hai phiên. Ghi đúng SHA và chế độ nhà cung cấp cho mỗi lần chạy. Giữ kết quả theo ca và theo môi trường.

| Bằng chứng | Kết quả quan sát | Phần còn mở |
|---|---|---|
| S2-12, S2-17 · AC-06/11 · báo cáo, ví/gói | Repo có báo cáo smoke và tranh chấp Sprint 2. Dùng kết quả theo ca và mốc trong báo cáo nguồn. | Hồi quy trên Release Candidate và kiểm UI theo từng ca. [Báo cáo](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/docs/kiem-thu/ket-qua-kiem-thu-s2-12-va-s2-17.md) |
| S2-13, S2-14 · AC-08/09/15 · quyết định báo cáo, quyền và phiên | Báo cáo RUN-S2-20261213-S213-S214-01 ghi 95/95 test Unit/MockMvc. Lượt PostgreSQL mới và smoke hai phiên/email qua HTTPS còn chờ. [Báo cáo S2-13/S2-14](ket-qua-kiem-thu-s2-13-va-s2-14.md). PR #50/#51 đưa luồng kiểm duyệt và test PostgreSQL vào main. | P4 còn retest Z04/E02/F01/F02, R01–R03, hai phiên/trình duyệt và màn hình 390×844. [PR #50](https://github.com/kieta252UIT/se214-nhom-10/pull/50) · [PR #51](https://github.com/kieta252UIT/se214-nhom-10/pull/51) |
| P5 · TS1-005/N03, N16 và Fixture G | PR #60 ghi 604 test đạt ở lần chạy P5 được ghi trong báo cáo nguồn và có bằng chứng Fixture G. P8 đã đối chiếu các điểm lệch ưu tiên của OpenAPI với controller hiện hành. | N03 chưa có ma trận so đủ mọi schema giữa các bản. N16 chưa có bằng chứng email thực tế ở ranh giới hết hạn/hộp QA và hạn mức gửi. [Báo cáo P5](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/docs/kiem-thu/ket-qua-p5-no-sprint-2.md) |
| TS2-11–13 · hồi quy ví/gói trên `afcd072` | 5/5 test mua gói trên PostgreSQL 17.12 đạt trong lần chạy chọn lọc ngày 17/12. Cùng lượt có 7 test PostgreSQL điều chỉnh ví và 1 test API điều chỉnh, tổng 13 đạt. Flyway áp dụng V1–V16 trên DB thử. | Số liệu là lần chạy chọn lọc. Ca ghi xen nhiều loại giao dịch và nghiệm thu toàn bộ RC chưa có kết quả. [Lớp test mua gói](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/backend/src/test/java/com/realestates/backend/integration/PostgreSqlMuaGoiDongThoiVaLoiTests.java) |

### Defect và truy vết còn mở

- P4, N03 và N16 giữ trạng thái theo bằng chứng ở trên. Gắn Run-ID, kết quả retest và SHA sửa vào Defect Log sau mỗi lượt.
- Kết quả hợp đồng Sprint 3 và kiểm thử cổng mô phỏng phục vụ bàn giao Sprint 3. Chúng không được tính vào nghiệm thu Sprint 2.
- Việc đồng bộ repo SE347 và bản hồi quy trên RC chờ đối chiếu SHA bàn giao giữa hai repo.

Xem [biên bản S2-19](s2-19-bien-ban-ban-giao.md) để ghi quyết định và xác nhận.
