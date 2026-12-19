# S3-12 — Kết quả kiểm thử đối soát và thống kê bằng SQL Oracle độc lập

Ngày 19/12/2026 · Nhánh `Khoa-Nguyen/spr3-14/12` (tách sạch từ `origin/main` tại `9830bfe5`, chỉ chứa 2 tệp của S3-12).

## 1. Điều kiện thực hiện và phạm vi
- **Điều kiện đầu vào:** Đã đủ điều kiện thực hiện gói `S3-12` vì `S3-04` (`test-specification-sprint-3.md`), `S3-10` (đối soát, PR #64), `S3-11` (thống kê & giám sát, PR #84) và `S3-04/S3-05` (nạp ví/webhook, PR #80) đều đã hợp nhất vào `main`.
- **Phần bổ sung mới cho S3-12:** [PostgreSqlS312OracleHttpTests.java](../../backend/src/test/java/com/realestates/backend/integration/PostgreSqlS312OracleHttpTests.java) kiểm thử đầu-cuối qua HTTP (`MockMvc`) trên PostgreSQL 17 thật kết hợp **SQL Oracle độc lập** truy vấn trực tiếp bảng gốc (`se214.giao_dich_vi`, `se214.vi_dien_tu`, `se214.lan_mua_goi`, `se214.boi_hoan_dieu_chinh_vi`, `se214.tin_bat_dong_san`, `se214.nhat_ky_kiem_toan`, `se214.su_kien_vi_pham`, `se214.bao_cao_vi_pham`, `se214.phien_doi_soat`, `se214.job_lease`), không gọi lại repository/service cần kiểm.

## 2. Kết quả chạy kiểm thử

| Bộ kiểm thử | Môi trường | Kết quả | Ghi chú |
|---|---|---|---|
| `DoiSoatApiTests`, `ThongKeGiamSatApiTests` + `test-compile` | Cục bộ (Windows, JDK 21) | **11/11 Đạt**, biên dịch sạch toàn bộ lớp test | Chạy trực tiếp bằng `mvnw.cmd` |
| Toàn bộ `./mvnw --batch-mode verify` (gồm `PostgreSqlDoiSoatTests`, `PostgreSqlThongKeTests`, `PostgreSqlS312OracleHttpTests`) | CI GitHub Actions (`Test & Build`, PostgreSQL 17) | **Đạt (`success`)** trên `2e27de48` và `faf68b0` (run `50485808962`) | `Test & Build` (PostgreSQL 17) và `Gitleaks Secret Scan` đều đạt (`success`). Máy local không bật Docker Desktop nên bộ `PostgreSql*` được xác minh qua CI PostgreSQL 17 |

## 3. Ma trận bao phủ TSP-S3 (`TS3-027`..`TS3-036`)

| Mã TS3 | Nội dung kiểm thử & SQL Oracle độc lập | Lớp kiểm thử |
|---|---|---|
| `TS3-027` | Job `02:00 Asia/Ho_Chi_Minh` đối soát đúng kỳ `[00:00, 00:00)` ngày trước; lưu `mocChot`, số dư đầu/cuối và nguồn; chạy lại cùng kỳ không tạo phiên mới | `PostgreSqlDoiSoatTests` |
| `TS3-028` | `POST /api/admin/reconciliations/run` tạo phiên `thu_cong`, replay cùng `Idempotency-Key` trả `200`, đổi payload trả `409 XUNG_DOT_MA_Y_DINH`; xuất JSON/CSV có dòng dữ liệu thực và nhãn `[MÔ PHỎNG]` | `DoiSoatApiTests`, `PostgreSqlDoiSoatTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-029` | Seed khoản thu trên `CongThanhToanMoPhongAdapter` và bút toán ví để phát hiện đủ sai lệch (`CONG_THU_CHUA_CONG_VI`, `VI_CONG_KHONG_CO_CONG`, `LECH_SO_TIEN`, `LECH_SO_DU_KY`, `LECH_THOI_LUONG_GOI`; thêm `CONG_LAP_MA_THU_TIEN` ở `PostgreSqlDoiSoatTests`); đối chiếu `tongThuCongVnd` và 6 chỉ số sổ cái (`dau_ky`, `nap`, `hoan`, `dieu_chinh`, `mua_goi`, `cuoi_ky`) với SQL Oracle; khôi phục `vi_dien_tu.so_du_vnd` và dữ liệu cổng trong `finally` | `PostgreSqlDoiSoatTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-030` | `THIEU_NGUON` bắt buộc ghi `trangThai=co_sai_lech`, `trangThaiNguonCong=THIEU_NGUON`, kèm `lyDoThieuNguon` và dòng `THIEU_NGUON_CONG`; ràng buộc DB chặn `khop_hoan_toan` | `DoiSoatApiTests`, `PostgreSqlDoiSoatTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-031` | Chạy lại đối soát cùng kỳ không sửa `vi_dien_tu.so_du_vnd` và không thêm dòng vào `se214.giao_dich_vi` | `PostgreSqlDoiSoatTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-032` | `GET /api/admin/statistics/revenue` trả đúng 3 số doanh thu (`179.000 / 79.000 / 100.000`), không trừ nhầm hoàn nạp ví (`100.000`), điều chỉnh (`+50.000`), bỏ qua giao dịch `that_bai`, khớp SQL Oracle | `PostgreSqlThongKeTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-033` | `tongTienNapViVnd` tách riêng khỏi doanh thu gói; biên cuối tháng `23:59:59+07:00` vs `00:00:00+07:00`; ví và sổ không đổi | `PostgreSqlThongKeTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-034` | Mua gói tháng T1, bồi hoàn tháng T2 → kỳ T2 trừ bồi hoàn, `truyVetBoiHoanLienQuanGoi` có `lanMuaGocId` và `khacKyMuaVaBoiHoan=true`, khớp SQL Oracle | `PostgreSqlThongKeTests`, `PostgreSqlS312OracleHttpTests` |
| `TS3-035` | Kiểm tra HTTP trên đủ 7 endpoint `/api/admin/statistics/*`, `/api/admin/monitoring/overview`, `/api/admin/reconciliations*`: Khách gọi `GET` → `401`, Khách gọi `POST` thiếu CSRF → `403 CSRF_KHONG_HOP_LE`; `NGUOI_DUNG` và `KIEM_DUYET_VIEN` → `403 KHONG_DU_QUYEN` | `PostgreSqlS312OracleHttpTests` |
| `TS3-036` | `GET /api/admin/statistics/listings` khớp SQL Oracle cho `soTinMoi`, `soQuyetDinhPheDuyet`, `soQuyetDinhTuChoi`, `soTinViPhamDuyNhat` (lọc đúng kỳ trên `su_kien_vi_pham`, vốn có `UNIQUE(tin_id)` theo BR-05) và đủ 4 trạng thái `baoCaoTheoTrangThai`; `GET /api/admin/monitoring/overview` đối chiếu `soJobThatBai24h`, `trangThaiDichVu` (`suy_giam`), `phienDoiSoatGanNhat.id` với SQL Oracle trước và sau khi chèn (và dọn trong `finally`) 1 phiên `tu_dong_02h` `that_bai` trong 24 giờ | `PostgreSqlThongKeTests`, `PostgreSqlS312OracleHttpTests` |

## 4. Lệnh chạy lại trên PostgreSQL thật (khi bật Docker Desktop)

```powershell
$id = docker run --rm -d -p 127.0.0.1:56179:5432 -e POSTGRES_DB=se214_test -e POSTGRES_USER=se214_test -e POSTGRES_PASSWORD=local-ci-only postgres:17-alpine
Start-Sleep -Seconds 4
Set-Location backend
$env:DB_TEST_URL = 'jdbc:postgresql://127.0.0.1:56179/se214_test'
$env:DB_TEST_USERNAME = 'se214_test'
$env:DB_TEST_PASSWORD = 'local-ci-only'
$env:ALLOW_TEST_SCHEMA_RESET = 'true'
.\mvnw.cmd -o -ntp "-Dtest=PostgreSqlS312OracleHttpTests,PostgreSqlDoiSoatTests,PostgreSqlThongKeTests,DoiSoatApiTests,ThongKeGiamSatApiTests" test
docker rm -f $id
```
