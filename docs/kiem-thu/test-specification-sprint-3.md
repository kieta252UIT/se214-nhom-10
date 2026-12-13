# Test Specification — Sprint 3, SE214 (`TSP-S3`)

- **Mã:** `TSP-S3` | **Phiên bản:** `1.0` | **Ngày:** `12/12/2026`
- **Gói công việc:** `S3-04` (Nhánh `Khoa-Nguyen/task12,14-spr3-12/12` — Khoa Nguyễn)
- **Trạng thái mặc định của mọi ca:** **`Chưa thực hiện` (Not Run)** — tuyệt đối không ghi `Đạt` khi chưa có bằng chứng chạy thật.
- **Tài liệu tham chiếu:** [TP-S3](test-plan-sprint-3.md), [Bảng quyết định & Bộ dữ liệu S3](bang-quyet-dinh-phan-lop-bien-va-du-lieu-thu-s3.md), [OpenAPI Sprint 3](../sprint-3/openapi-sprint-3.yaml), [Hợp đồng S3-01](../sprint-3/s3-01-hop-dong-openapi-va-dto.md), [Thiết kế cổng S3-02](../sprint-3/s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md).

---

## 1. Quy ước thực thi & Mã `TS3` ổn định

- Bộ đặc tả gồm **36 ca logic ổn định (`TS3-001` .. `TS3-036`)** bao phủ toàn bộ `AC-10.1..10.3`, `AC-11.1..11.4`, `AC-12.1..12.3`, `AC-13.1..13.4`, `AC-14.1..14.3`.
- Mỗi lần chạy ghi nhận theo `Run-ID`, `TS3-ID/biến thể`, `mức kiểm thử`, `chế độ cổng` (`mo_phong` / `that`), `kết quả` (`Đạt` / `Không đạt` / `Bị chặn` / `Chưa thực hiện`) và `bằng chứng` (response, DB readback sau commit trên connection mới, audit diff, screenshot).

---

## 2. Danh sách ca kiểm thử chi tiết (`TS3-001` .. `TS3-036`)

### 2.1. Nhóm Nạp ví & Callback cổng thanh toán (`FR-11`, `UC-10`, `AC-11.1..11.4`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-001** | Biên số tiền nạp hợp lệ (`10.000`, `10.000.000`) & không giới hạn trần ví | `U1`, `W_HIGH` (`9.500.000`) | Gọi `POST /api/me/wallet/deposits` với `10.000`, `10.000.000`; nạp `1.000.000` vào `W_HIGH` | Trả `201`, gắn `[MÔ PHỎNG]`, `hanThanhToan = taoLuc + 5 phút`; sau callback `W_HIGH = 10.500.000` | API / DB | Chưa thực hiện |
| **TS3-002** | Chặn biên & định dạng sai khi nạp ví (`9.999`, `10.001`, `10.000.001`, `0`, âm, thập phân, chuỗi) | `U1` | Gửi lần lượt từng giá trị sai tới `POST /api/me/wallet/deposits` | Trả `400 DU_LIEU_KHONG_HOP_LE`, không tạo yêu cầu nạp và không đổi ví | Unit / API | Chưa thực hiện |
| **TS3-003** | Không áp bội `10.000` cho giá gói `49.000` / `179.000` (`AC-11.6`) | `U1`, tin `da_duyet` | Mua gói `49.000` và `179.000` qua `POST /api/listings/{id}/boost-purchases` | Trừ đúng `49.000` / `179.000`, không bị chặn bởi quy tắc bội `10.000` | API / DB | Chưa thực hiện |
| **TS3-004** | Chặn nguồn không tin cậy (`REDIRECT_URL_CLIENT`, `DU_LIEU_CLIENT_TU_KHAI`) | `U1`, phiên nạp `cho_thanh_toan` | Gửi callback gắn nguồn redirect/client tự khai (kể cả mang chữ ký khớp) | Từ chối `NGUON_KHONG_DANG_TIN_CAY` ở cả Adapter & Domain; số dư ví không đổi | Unit / API | Chưa thực hiện |
| **TS3-005** | Chặn webhook giả/sai chữ ký/sai mã yêu cầu/sai tiền/sai `VND` | Phiên nạp `50.000` VND | Gọi `POST /api/payments/webhook/{provider}` với kịch bản `SAI_CHU_KY`, `SAI_MA_YEU_CAU`, `SAI_SO_TIEN`, `SAI_DON_VI_TIEN_TE` | Trả `401`/`400`/`409` tương ứng; không cộng ví, giữ nguyên `cho_thanh_toan` | Unit / API / DB | Chưa thực hiện |
| **TS3-006** | Webhook lặp cùng `maThuTienCong` & mất phản hồi sau commit | Phiên nạp `100.000` | Gửi webhook hợp lệ lần 1 (giả lập mất response client), gửi lại lần 2 cùng `maThuTienCong` | Lần 1 cộng `100.000`; lần 2 trả `200 DA_GHI_NHAN_BO_QUA_LAP`, ví chỉ cộng đúng 1 lần | API / DB | Chưa thực hiện |
| **TS3-007** | Thanh toán trong hạn nhưng webhook đến muộn (`> hanThanhToan`) | `t_pay <= hanThanhToan`, `t_recv > hanThanhToan` | Xác nhận kịch bản `THANH_TOAN_TRONG_HAN_CALLBACK_MUON` | Tự cộng ví 1 lần (`nap_tien`/`thanh_cong`), `thanhToanQuaHan = false` | Unit / API / DB | Chưa thực hiện |
| **TS3-008** | Thanh toán thực sự quá hạn (`t_pay > hanThanhToan`, kể cả sau `da_huy`) | Phiên đã quá hạn hoặc `da_huy` | Xác nhận kịch bản `THANH_TOAN_QUA_HAN` | Tự cộng ví 1 lần sau xác minh, `thanhToanQuaHan = true`, giữ sự kiện `da_huy` trước đó | Unit / API / DB | Chưa thực hiện |
| **TS3-009** | Tài khoản bị khóa sau tạo nạp vẫn nhận tiền hợp lệ nhưng không mua được gói (`AC-11.4`) | `U1` tạo nạp xong bị khóa thành `UK` | Gửi webhook hợp lệ cho phiên của `UK`; dùng cookie cũ của `UK` gọi mua gói | Webhook trả `200` cộng ví bình thường; request mua gói bị chặn `403 TAI_KHOAN_BI_KHOA` | API / DB | Chưa thực hiện |
| **TS3-010** | Worker phục hồi hạn 5 phút sau restart & UI `WalletPage` đếm ngược/lấy trạng thái thật | Phiên nạp `cho_thanh_toan` | Restart backend trước `hanThanhToan`, chờ quá hạn kiểm worker đóng `da_huy`; kiểm UI `WalletPage` | Worker khôi phục lịch từ DB, đóng `da_huy` khi hết hạn; UI polling `GET /api/me/wallet/deposits/{id}` | DB / E2E | Chưa thực hiện |

### 2.2. Nhóm Khiếu nại giao dịch (`FR-12`, `UC-12`, `AC-12.1..12.3`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-011** | Chặn gửi khiếu nại trên giao dịch của người khác (`AC-12.1`) | `U2` gọi trên `TX_GOI_179` của `U1` | `U2` gửi `POST /api/me/complaints` với `giaoDichGocId = TX_GOI_179` | Trả `404 KHONG_TIM_THAY`, không tạo phiếu, không lộ giao dịch | API / DB | Chưa thực hiện |
| **TS3-012** | Tối đa một phiếu `cho_giai_quyet` trên cùng giao dịch gốc (kể cả đồng thời) | `U1`, `TX_GOI_179`, 2 ảnh hợp lệ | Bắn 2 request `POST /api/me/complaints` đồng thời qua `CountDownLatch` | Đúng 1 request `201`, request còn lại `409 DA_CO_PHIEU_CHO_GIAI_QUYET` | DB / API | Chưa thực hiện |
| **TS3-013** | Gửi lại phiếu đã giải quyết kèm căn cứ mới & liên kết phiếu cũ (`AC-12.2`) | Hai bộ dữ liệu độc lập: (a) `P1` đã `da_tu_choi` (`tongDaBu = 0`), (b) `P1` đã `da_chap_thuan` một phần (`tongDaBu = 100.000`) | Với mỗi bộ: thử gửi lại thiếu `canCuBoSung` / `null` / khoảng trắng; sau đó gửi hợp lệ kèm căn cứ mới & ảnh mới | Thiếu/rỗng bị chặn `400`; gửi hợp lệ trả `201`, liên kết đúng `phieuTruocId = P1`, và giữ nguyên `tongDaBuGiaoDichGocVnd` (`0` ở bộ (a), `100.000` ở bộ (b)) | API / DB | Chưa thực hiện |
| **TS3-014** | Kiểm tra ảnh khiếu nại bắt buộc: số lượng `0/1/5/6` | `U1`, reset chưa có phiếu chờ trước mỗi biến thể (hoặc dùng 4 giao dịch độc lập, ảnh tạm riêng và `Idempotency-Key` mới) | Gửi lần lượt các yêu cầu độc lập với `0`, `1`, `5`, `6` ảnh | `0` và `6` trả `400`; `1` và `5` trả `201`; chỉ hai biến thể `1` và `5` tạo phiếu mới | API / DB | Chưa thực hiện |
| **TS3-015** | Kiểm tra định dạng thật & dung lượng ảnh (`JPG/PNG/WebP`, `PDF` giả, `10.000.000` vs `10.000.001` byte) | `U1`, `DS-S3-FILES` | Upload từng tệp qua `POST /api/complaint-images` với `Idempotency-Key` | `E-JPG-OK`, `E-PNG-10M`, `E-WEBP-OK` → `201`; `E-FAKE-PDF`/`E-EMPTY` → `400`; `E-OVER-10M` → `413` | API | Chưa thực hiện |
| **TS3-016** | Replay `Idempotency-Key` khi upload ảnh & khi gửi phiếu khiếu nại | `U1` | Gửi lại cùng `Idempotency-Key` + cùng tệp/payload; đổi tệp/payload với cùng `Idempotency-Key` | Cùng nội dung trả `200` với ID cũ; khác nội dung trả `409 XUNG_DOT_MA_Y_DINH` | API / DB | Chưa thực hiện |
| **TS3-017** | Bảo mật đọc ảnh bằng chứng (`GET /api/complaint-images/{id}/content`) & UI `WalletPage` | Ảnh thuộc phiếu của `U1` | Khách, `U2`, `K1` (KDV) đọc URL ảnh trực tiếp; `U1` và `Admin1` đọc; kiểm UI `WalletPage` | Khách/`U2`/`K1` → `404 KHONG_TIM_THAY`; `U1`/`Admin1` → `200` + `no-store`; UI `WalletPage` gửi/xem lịch sử | API / E2E | Chưa thực hiện |

### 2.3. Nhóm Giải quyết khiếu nại & Bồi hoàn (`FR-13`, `UC-23`, `AC-13.3..13.4`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-018** | Hai Admin cạnh tranh bù cùng một thiệt hại (`AC-13.3`) | `TX_GOI_179` (`179k`), 1 phiếu chờ (`P1`) xin bù `120k` và 1 lệnh điều chỉnh `laBuThietHai=true` xin bù `100k` với 2 `Idempotency-Key` riêng | Đồng bộ `Admin1` duyệt `P1` (`120k`) và `Admin2` điều chỉnh bù (`100k`) qua `CountDownLatch`; kiểm tra cả hai thứ tự lấy khóa | Nếu quyết định phiếu thắng trả `200`, điều chỉnh trả `409 VUOT_THIET_HAI_CHUA_BU`; nếu điều chỉnh thắng trả `201`, quyết định phiếu trả `409 VUOT_THIET_HAI_CHUA_BU`. Sau commit chỉ có đúng 1 bút toán, mức tăng ví và `tongDaBuGiaoDichGocVnd` bằng đúng khoản thắng (`<= 179.000`) | DB / API | Chưa thực hiện |
| **TS3-019** | Xử lý lại phiếu đã giải quyết với `Idempotency-Key` khác không cộng tiếp | Phiếu `P1` đã `da_chap_thuan` | `Admin1` gọi lại `POST /api/admin/complaints/{P1}/decision` với key mới | Trả `409 PHIEU_DA_XU_LY`, số dư ví và tổng đã bù không đổi | API / DB | Chưa thực hiện |
| **TS3-020** | Bồi hoàn một phần hoặc toàn bộ không làm giảm thời hạn gói (`AC-13.4`) | `TX_GOI_179`, gói 30 ngày còn 20 ngày | Chấp thuận bồi hoàn `100.000`, rồi bồi hoàn tiếp `79.000` | Ví tăng đủ `179.000`; `goi_day_tin.het_han_luc` và `thoi_luong_con_lai` giữ nguyên 100% | API / DB | Chưa thực hiện |
| **TS3-021** | Tính nguyên tử & rollback khi lỗi từng bước khi giải quyết khiếu nại (`NFR-04`) | `P1` `cho_giai_quyet` | Inject lỗi ở bước ghi audit/phiếu sau khi cộng ví trong transaction | Toàn bộ transaction rollback: ví, ledger, phiếu và audit không thay đổi dở dang | DB | Chưa thực hiện |
| **TS3-022** | Từ chối phiếu lưu `da_tu_choi` + lý do; UI Admin `/admin/khieu-nai` | `P2` `cho_giai_quyet` | `Admin1` từ chối kèm `lyDo` (và thử thiếu `lyDo`); kiểm trên `/admin/khieu-nai` | Thiếu lý do → `400`; hợp lệ → `200` `da_tu_choi`, ví không đổi | API / E2E | Chưa thực hiện |

### 2.4. Nhóm Điều chỉnh ví bởi Admin (`FR-14`, `UC-24`, `AC-14.1..14.3`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-023** | Chặn điều chỉnh thiếu lý do, `soTienVnd <= 0`, chiều sai, `tru` vượt số dư (`AC-14.1`) | `W_U1` (`500.000`) | Gửi các biến thể sai + trừ `500.001` và trừ đúng `500.000` | Các biến thể sai → `400`; trừ `500.001` → `409 SO_DU_KHONG_DU`; trừ `500.000` → `201` về `0` | API / DB | Chưa thực hiện |
| **TS3-024** | Chặn `laBuThietHai=true` khi `chieuBienDong=tru` hoặc thiếu `giaoDichGocId`, và chặn `laBuThietHai=null` | `U1`, `TX_GOI_179` | Gửi `tru + laBuThietHai=true`, `cong + laBuThietHai=true` thiếu `giaoDichGocId`, và `cong + laBuThietHai=null` | Cả 3 biến thể bị từ chối `400 DU_LIEU_KHONG_HOP_LE`; số dư ví và `se214.giao_dich_vi` không đổi | Contract / API | Chưa thực hiện |
| **TS3-025** | Điều chỉnh xen kẽ đồng thời với nạp ví/mua gói & audit trước/sau (`AC-14.2`) | `W_U1` (`500.000`) | Chạy đồng thời điều chỉnh `+200.000` và mua gói `-179.000` + retry cùng `Idempotency-Key` | Không mất cập nhật (`500k + 200k - 179k = 521k`); retry không cộng 2 lần; audit ghi rõ trước/sau | DB / API | Chưa thực hiện |
| **TS3-026** | Điều chỉnh bù gắn `giaoDichGocId` được tính vào phần đã bù của FR-13 (`AC-14.3`) | `TX_GOI_179` (`179k`) | Admin điều chỉnh `cong` `100.000` với `laBuThietHai=true`, `giaoDichGocId=TX_GOI_179`; sau đó giải quyết khiếu nại bù `80.000` | Điều chỉnh `100k` thành công; khiếu nại bù `80k` bị chặn `409 VUOT_THIET_HAI_CHUA_BU` (chỉ còn `79k`) | API / DB | Chưa thực hiện |

### 2.5. Nhóm Đối soát giao dịch (`FR-13`, `UC-22`, `AC-13.1..13.2`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-027** | Job 02:00 `Asia/Ho_Chi_Minh` đối soát đúng kỳ ngày trước `[00:00, 00:00)` | Giao dịch tại `23:59:59+07:00` ngày N và `00:00:00+07:00` ngày N+1 | Kích hoạt job đối soát với clock `02:00+07:00` ngày N+1 | Kỳ đối soát khớp chính xác ngày N; lưu `mocChot`, số dư đầu/cuối và nguồn | Unit / DB | Chưa thực hiện |
| **TS3-028** | Admin chạy đối soát thủ công theo kỳ & xuất JSON/CSV độc lập (`AC-13.1`) | `Admin1` | Gọi `POST /api/admin/reconciliations/run`, rồi gọi hai lượt `GET .../export?format=json` và `GET .../export?format=csv`; kiểm trên `/admin/doi-soat` | Tạo phiên `thu_cong`, xuất JSON khớp `NguonDoiSoatXuatJson` và CSV RFC-4180 có `[MÔ PHỎNG]` | API / E2E | Chưa thực hiện |
| **TS3-029** | Phát hiện cổng đã thu nhưng ví chưa cộng, ledger trùng, sai số dư, sai thời lượng gói (`AC-13.2`) | Seed 4 loại sai lệch có kiểm soát | Chạy đối soát kỳ chứa 4 sai lệch | Trả `co_sai_lech` kèm đủ 4 dòng chi tiết (`CONG_THU_CHUA_CONG_VI`, `CONG_LAP_MA_THU_TIEN`, `LECH_SO_DU_KY`, `LECH_THOI_LUONG_GOI`) | DB / API | Chưa thực hiện |
| **TS3-030** | Thiếu nguồn cổng bắt buộc ghi `co_sai_lech`, không bao giờ báo khớp (`AC-13.2`) | `datTrangThaiNguonDoiSoat(THIEU_NGUON)` | Chạy đối soát thủ công hoặc job 02:00 | Trả `trangThai=co_sai_lech`, `trangThaiNguonCong=THIEU_NGUON`, có `lyDoThieuNguon` | API / DB | Chưa thực hiện |
| **TS3-031** | Chạy lại đối soát cùng kỳ không tự sửa tiền ví và không nhân đôi bút toán | Kỳ đã có phiên đối soát | Chạy lại đối soát cho cùng kỳ | Số dư ví và `se214.giao_dich_vi` giữ nguyên 100% | DB / API | Chưa thực hiện |

### 2.6. Nhóm Thống kê & Giám sát (`FR-10`, `UC-19..21`, `AC-10.1..10.3`)

| Mã TS3 | Tên ca & Biến thể | Tiền đề (`DS-S3`) | Bước thực hiện chính | Kết quả mong đợi & Oracle | Mức | Trạng thái |
|---|---|---|---|---|---|---|
| **TS3-032** | Đúng 3 số doanh thu gói & không trừ nhầm hoàn nạp ví / điều chỉnh (`AC-10.1`) | Mua gói `179k`, bù gói `79k`, hoàn nạp ví `100k`, điều chỉnh `+50k` | Gọi `GET /api/admin/statistics/revenue` và đối chiếu `DS-S3-ORACLE` | `tongMua=179.000`, `tongBoiHoanGoi=79.000`, `doanhThuSauBoiHoan=100.000`; khớp SQL Oracle độc lập | API / DB | Chưa thực hiện |
| **TS3-033** | Tiền nạp ví thống kê riêng & không thay đổi số dư ví | `nap_tien` `500k` | Gọi `GET /api/admin/statistics/revenue` | `tongTienNapViVnd=500.000` tách riêng khỏi doanh thu gói; ví không đổi | API / DB | Chưa thực hiện |
| **TS3-034** | Bồi hoàn khác kỳ với lần mua gốc ghi rõ kỳ và truy vết liên kết (`AC-10.2`) | Mua gói ở tháng T1, bồi hoàn ở tháng T2 | Gọi `GET /api/admin/statistics/revenue` cho kỳ T2 | `truyVetBoiHoanLienQuanGoi` hiển thị `lanMuaGocId`, `thoiDiemMuaGoc` (T1), `thoiDiemGhiNhanBoiHoan` (T2), `khacKyMuaVaBoiHoan=true` | API / E2E | Chưa thực hiện |
| **TS3-035** | Phân quyền chặt: Khách, `nguoi_dung`, `kiem_duyet_vien` bị chặn khỏi thống kê/giám sát (`AC-10.3`) | `Guest`, `U1`, `K1` | Gọi `/api/admin/statistics/*`, `/api/admin/monitoring/overview`, `/api/admin/reconciliations*` | `Guest` → `401`; `U1`, `K1` → `403 KHONG_DU_QUYEN` | API | Chưa thực hiện |
| **TS3-036** | Thống kê tin/vi phạm & chỉ số giám sát vận hành trên UI Admin | `Admin1` | Gọi `GET /api/admin/statistics/listings`, `GET /api/admin/monitoring/overview`; kiểm UI `/admin/thong-ke`, `/admin/giam-sat` | Đủ số tin mới, quyết định duyệt/từ chối, tin vi phạm duy nhất, P95, tỷ lệ lỗi API, phiên đối soát gần nhất | API / E2E | Chưa thực hiện |

---

## 3. Ma trận truy vết yêu cầu (RTM — Requirements Traceability Matrix)

| FR | UC | AC | Mã TS3 | Endpoint OpenAPI (`openapi-sprint-3.yaml`) | Oracle độc lập | Trạng thái mặc định |
|---|---|---|---|---|---|---|
| FR-10 | UC-19..21 | AC-10.1 | TS3-032 | `GET /api/admin/statistics/revenue` | `DS-S3-ORACLE` (SQL trực tiếp `giao_dich_vi` + `lan_mua_goi`) | Chưa thực hiện |
| FR-10 | UC-19 | AC-10.2 | TS3-033, TS3-034 | `GET /api/admin/statistics/revenue` | Tách `nap_tien` và truy vết `khacKyMuaVaBoiHoan` | Chưa thực hiện |
| FR-10 | UC-19..21 | AC-10.3 | TS3-035, TS3-036 | `GET /api/admin/statistics/*`, `GET /api/admin/monitoring/overview` | `401`/`403` cho non-Admin; `200` cho Admin | Chưa thực hiện |
| FR-11 | UC-10 | AC-11.1 | TS3-001, TS3-002 | `POST /api/me/wallet/deposits` | Biên `[10.000, 10.000.000]` bội `10.000`, ví không trần | Chưa thực hiện |
| FR-11 | UC-10 | AC-11.2 | TS3-004, TS3-005, TS3-006 | `POST /api/payments/webhook/{providerCode}` | HMAC-SHA256 + `DoiChieuKhoanThuNapVi` cộng đúng 1 lần | Chưa thực hiện |
| FR-11 | UC-10 | AC-11.3 | TS3-007, TS3-008, TS3-010 | `POST /api/payments/webhook/{providerCode}`, `GET /api/me/wallet/deposits/{id}` | So `thoiDiemThanhToanTaiCong` với `hanThanhToan` | Chưa thực hiện |
| FR-11 | UC-10 | AC-11.4 | TS3-009 | `POST /api/payments/webhook/{providerCode}`, `POST /api/listings/{id}/boost-purchases` | Tài khoản khóa vẫn cộng ví hợp lệ, chặn mua gói | Chưa thực hiện |
| FR-11 | UC-11 | AC-11.6 | TS3-003 | `POST /api/listings/{id}/boost-purchases` | Giá gói `49.000`/`179.000` không áp bội `10.000` | Chưa thực hiện |
| FR-12 | UC-12 | AC-12.1 | TS3-011, TS3-012 | `POST /api/me/complaints` | `404` khác chủ; tối đa 1 phiếu `cho_giai_quyet` dưới khóa | Chưa thực hiện |
| FR-12 | UC-12 | AC-12.2 | TS3-013 | `POST /api/me/complaints`, `GET /api/me/complaints/{id}` | Bắt buộc `phieuTruocId` + `canCuBoSung`, giữ tổng đã bù | Chưa thực hiện |
| FR-12 | UC-12 | AC-12.3 | TS3-014..TS3-017 | `POST /api/complaint-images`, `GET /api/complaint-images/{id}/content`, `POST /api/me/complaints` | 1–5 ảnh JPG/PNG/WebP `<= 10.000.000` byte, replay `Idempotency-Key` | Chưa thực hiện |
| FR-13 | UC-22 | AC-13.1 | TS3-027, TS3-028 | `POST /api/admin/reconciliations/run`, `GET /api/admin/reconciliations*` | Kỳ `[00:00, 00:00)` VN, lưu `mocChot`, JSON/CSV chuẩn `S3-02` | Chưa thực hiện |
| FR-13 | UC-22 | AC-13.2 | TS3-029, TS3-030, TS3-031 | `GET /api/admin/reconciliations/{id}` | Thiếu nguồn → `co_sai_lech`; chạy lại không tự sửa tiền | Chưa thực hiện |
| FR-13 | UC-23 | AC-13.3 | TS3-018, TS3-019 | `POST /api/admin/complaints/{id}/decision` | Tổng bù qua phiếu + điều chỉnh bù `<= thietHaiXacMinhToiDaVnd` | Chưa thực hiện |
| FR-13 | UC-23 | AC-13.4 | TS3-020, TS3-021, TS3-022 | `POST /api/admin/complaints/{id}/decision` | Giữ nguyên `het_han_luc` gói; commit/rollback nguyên tử | Chưa thực hiện |
| FR-14 | UC-24 | AC-14.1 | TS3-023, TS3-024 | `POST /api/admin/wallets/{accountId}/adjustments` | Chặn thiếu lý do, `<= 0`, `tru` âm ví, `tru + laBuThietHai=true` | Chưa thực hiện |
| FR-14 | UC-24 | AC-14.2 | TS3-025 | `POST /api/admin/wallets/{accountId}/adjustments` | Khóa ví tránh mất cập nhật, `Idempotency-Key`, audit trước/sau | Chưa thực hiện |
| FR-14 | UC-24 | AC-14.3 | TS3-026 | `POST /api/admin/wallets/{accountId}/adjustments`, `POST /api/admin/complaints/{id}/decision` | Điều chỉnh `laBuThietHai=true` cộng vào tổng đã bù FR-13 | Chưa thực hiện |
