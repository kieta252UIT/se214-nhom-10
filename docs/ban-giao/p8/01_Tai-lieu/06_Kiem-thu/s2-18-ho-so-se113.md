# S2-18 — Hồ sơ kiểm thử và truy vết Sprint 2

**Ngày tổng hợp** 17/12/2026 · **Mốc đối chiếu** `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8` · **Trạng thái** chờ nhóm xác nhận.

## Kế hoạch và phạm vi

Dùng TSP Sprint 2 làm danh mục ca. Đối chiếu API theo [hợp đồng cập nhật](../03_Backend/api-specification-sprint-2.md), PostgreSQL riêng cho nhóm ghi/rollback, và trình duyệt độc lập cho các ca hai phiên. Ghi đúng SHA và chế độ nhà cung cấp cho mỗi lần chạy. Giữ kết quả theo ca và theo môi trường.

| Bằng chứng | Kết quả quan sát | Phần còn mở |
|---|---|---|
| S2-12, S2-17 · AC-06/11 · báo cáo, ví/gói | Repo có báo cáo smoke và tranh chấp Sprint 2. Dùng kết quả theo ca và mốc trong báo cáo nguồn. | Hồi quy trên Release Candidate và kiểm UI theo từng ca. [Báo cáo](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/docs/kiem-thu/ket-qua-kiem-thu-s2-12-va-s2-17.md) |
| S2-13, S2-14 · AC-08/09/15 · quyết định báo cáo, quyền và phiên | Báo cáo RUN-S2-20261213-S213-S214-01 ghi 95/95 test Unit/MockMvc. Lượt PostgreSQL mới và smoke hai phiên/email qua HTTPS còn chờ. [Báo cáo S2-13/S2-14](ket-qua-kiem-thu-s2-13-va-s2-14.md). PR #50/#51 đưa luồng kiểm duyệt và test PostgreSQL vào main. | P4 còn retest Z04/E02/F01/F02, R01–R03, hai phiên/trình duyệt và màn hình 390×844. [PR #50](https://github.com/kieta252UIT/se214-nhom-10/pull/50) · [PR #51](https://github.com/kieta252UIT/se214-nhom-10/pull/51) |
| P5 · TS1-005/N03, N16 và Fixture G | PR #60 ghi 604 test đạt ở lần chạy P5 được ghi trong báo cáo nguồn và có bằng chứng Fixture G. P8 đã đối chiếu các điểm lệch ưu tiên của OpenAPI với controller hiện hành. | N03 chưa có ma trận so đủ mọi schema giữa các bản. N16 chưa có bằng chứng email thực tế ở ranh giới hết hạn/hộp QA và hạn mức gửi. [Báo cáo P5](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/docs/kiem-thu/ket-qua-p5-no-sprint-2.md) |
| TS2-11–13 · hồi quy ví/gói trên `afcd072` | 5/5 test mua gói trên PostgreSQL 17.12 đạt trong lần chạy chọn lọc ngày 17/12. Flyway áp dụng V1–V16 trên DB thử. | Số liệu là lần chạy chọn lọc. Ca ghi xen nhiều loại giao dịch và nghiệm thu toàn bộ RC chưa có kết quả. [Lớp test mua gói](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/backend/src/test/java/com/realestates/backend/integration/PostgreSqlMuaGoiDongThoiVaLoiTests.java) |

### Trạng thái gói nợ P1–P8

| Gói | Bằng chứng tại mốc đối chiếu và phần còn mở |
|---|---|
| P1 | Đã merge các sửa Sprint 2 và migration V12–V13. Lượt hồi quy bản ứng viên phát hành còn riêng. [PR #55](https://github.com/kieta252UIT/se214-nhom-10/pull/55) |
| P2 | Có sửa vòng đời tệp ảnh bằng chứng. Kiểm tải và đọc bucket riêng tư trên Storage thật vẫn chờ bằng chứng. [PR #59](https://github.com/kieta252UIT/se214-nhom-10/pull/59) |
| P3 | Main đã có ghi chẩn đoán gián đoạn đăng nhập. Bản vá nguyên nhân kết nối và kiểm với Supabase thật nằm ngoài mốc đối chiếu này. |
| P4 | Còn retest Z04, E02, F01, F02 và giao diện sau sửa, gồm hai trình duyệt và viewport 390×844. |
| P5 | Báo cáo và hồi quy đã merge. N03 còn thiếu ma trận đối chiếu toàn bộ hợp đồng, N16 còn thiếu QA email thật. [PR #60](https://github.com/kieta252UIT/se214-nhom-10/pull/60) |
| P6 | Đã quyết ngày 19/12/2026 (D16, D17 trong `docs/sprint-3/s3-quyet-dinh-ky-thuat.md`): biên đúng 24 giờ vẫn tính (cửa sổ đóng); biến thể "giá đổi" của TS2-12 không áp dụng vì giá gói cố định. Hai ca test biên 24h00m00s: xem PR (đang mở). |
| P7 | R04 sửa quyền đọc ảnh căn cứ trong in-memory tại 8f768fb. R05 sửa dọn tệp khi ghi metadata và xóa bù cùng lỗi. [Commit R04](https://github.com/kieta252UIT/se214-nhom-10/commit/8f768fb) · [PR #59](https://github.com/kieta252UIT/se214-nhom-10/pull/59) |
| P8 | Hồ sơ API, SDD, mô hình và truy vết được cập nhật trong PR #68. Chờ kết quả demo, nghiệm thu và chữ ký. |

### Defect và truy vết còn mở

- P4, N03 và N16 giữ trạng thái theo bằng chứng ở trên. Gắn Run-ID, kết quả retest và SHA sửa vào Defect Log sau mỗi lượt.
- Phần Sprint 3 ghi riêng. Cùng lượt chọn lọc có 7 test PostgreSQL điều chỉnh ví và 1 test API điều chỉnh đạt. Bản vá điều chỉnh bù dưới role triển khai được theo dõi ở PR #67.
- Việc đồng bộ repo SE347 và bản hồi quy trên RC chờ đối chiếu SHA bàn giao giữa hai repo.

Xem [biên bản S2-19](s2-19-bien-ban-ban-giao.md) để ghi quyết định và xác nhận.
