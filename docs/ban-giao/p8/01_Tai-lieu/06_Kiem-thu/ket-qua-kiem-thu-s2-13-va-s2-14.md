# Báo cáo kiểm thử Sprint 2 — Gói Xử lý báo cáo/Đề xuất khóa (`S2-13`) và Gói Quyền QTV/KDV & Phiên (`S2-14`)

- **Ngày lập:** `13/12/2026`
- **Nhánh:** `feature/s2-13-s2-14-kiem-thu-bao-cao-quyen-phien` (tách từ `origin/main` tại commit `06d391e` — sau khi merge PR `#50`, `#51`, `#39`, `#38`, `#37`, `#36`, `#43`, `#44`)
- **Mã lần chạy (Run-ID):** `RUN-S2-20261213-S213-S214-01`
- **Phạm vi Backlog Sprint 2:**
  1. **Task 1 (`S2-13` — `TS2-05`, `TS2-06`):** *"Chạy ca bản cũ/mới, xóa trước, vi phạm trùng và căn cứ đề xuất lại"*
  2. **Task 2 (`S2-14` — `TS2-07`, `TS2-08`, `TS1-017`, `TS1-019`, `S1-SE347-05`):** *"Kiểm quyền QTV/KDV, tự hạ quyền, khóa/mở/reset/replay phiên"*

---

## Đối chiếu với main tại afcd072

Các mục 1–4 bên dưới lưu lần chạy lịch sử trên nhánh S2-13/S2-14 ngày 13/12. Số lượng test và trạng thái trong snapshot chỉ áp dụng cho nhánh và lượt chạy đó.

| Phạm vi | Test hiện hành trên `afcd072` |
|---|---|
| 412 khi đã duyệt bản mới | `PostgreSqlKiemDuyetBaoCaoTests#p5BanSuaChoVaBanMoiDuocDuyet` từ PR #60. |
| Vai trò, tự hạ quyền và khóa | `PostgreSqlQuanTriTests` và `PostgreSqlKhoaTaiKhoanAnhHuongTests` cho các phần có lớp kiểm thử tương ứng. |
| Reset và thu hồi phiên | `AuthPasswordResetAndSessionRevocationTests` và `AuthLogoutAndSessionRevocationTests`. Ca PG tổng hợp `PostgreSqlQuyenVaPhienResetKhoaTests` chỉ có trên nhánh lịch sử. |

Trên `afcd072`, dùng DB thử riêng và biến môi trường ở mục 4.2, sau đó chạy:

```powershell
.\mvnw.cmd --batch-mode test "-Dtest=PostgreSqlKiemDuyetBaoCaoTests#p5BanSuaChoVaBanMoiDuocDuyet,PostgreSqlQuanTriTests,PostgreSqlKhoaTaiKhoanAnhHuongTests,PostgreSqlGuiBaoCaoTests,AuthPasswordResetAndSessionRevocationTests,AuthLogoutAndSessionRevocationTests"
```

Lệnh trên là ánh xạ tái lập cho mốc main.

## 1. Tổng hợp trạng thái thực thi (Bước 1 — Tự động hóa)

| Hạng mục kiểm chứng | Phạm vi & Số lượng ca | Trạng thái trên nhánh này | Ghi chú |
| :--- | :--- | :--- | :--- |
| **Backend Unit & MockMvc (`S2-13` + `S2-14`)** | **95/95 tests** (10 lớp test) | **PASS (chạy local)** | `0 failures`, `0 errors`, `0 skipped` |
| **Biên dịch toàn bộ Test (`test-compile`)** | 67 lớp test (gồm các ca PG mới bổ sung) | **PASS (chạy local)** | Không lỗi biên dịch Java 21 |
| **PostgreSQL 17 Integration Tests** | 5 lớp test PG (`PostgreSqlKiemDuyetBaoCaoTests`, `PostgreSqlQuanTriTests`, `PostgreSqlKhoaTaiKhoanAnhHuongTests`, `PostgreSqlGuiBaoCaoTests`, `PostgreSqlQuyenVaPhienResetKhoaTests`) | **CHỜ CHẠY PG17 (Docker / CI)** | Các ca nền đã PASS trên CI các PR `#36`–`#38`, `#44`, `#50`, `#51`; các ca mới thêm đã biên dịch sạch nhưng máy local chưa bật Docker Desktop. Chạy lệnh ở Mục 4 sau khi bật Docker hoặc mở PR để `Backend CI` chạy PostgreSQL 17. |
| **Frontend Lint (`eslint .`) & Soát Guard/Service** | `RoleGuard`, `routes/index.tsx`, `UserManagementPage`, `ReportHandlingPage`, `ForgotPasswordPage`, `ChangePasswordPage` | **PASS (Lint)** | `npm run lint` đạt `0` lỗi; `npm run build` cần chạy `npm ci` trước trên máy local do `node_modules` thiếu `@types/node` (đã khai báo trong `package.json`). |
| **Smoke thủ công (Bước 2)** | Email reset mật khẩu thật qua Supabase Auth & trình duyệt thật qua HTTPS Reverse Proxy | **CHƯA CHẠY (Thủ công)** | Xem checklist Bước 2 ở Mục 3 để điền kết quả và ảnh bằng chứng. |

---

## 2. Đối chiếu chi tiết từng yêu cầu của 2 Task

### 2.1. Task 1 (`S2-13`): *Chạy ca bản cũ/mới, xóa trước, vi phạm trùng và căn cứ đề xuất lại*

| Ca kiểm thử | Truy vết | Mô tả & Oracle kỳ vọng | Lớp / Hàm kiểm thử | Nguồn PR / Trạng thái |
| :--- | :--- | :--- | :--- | :--- |
| **Bản cũ / Bản mới — Tin có bản sửa chờ hoặc bị từ chối** | `AC-08.2`, `TS2-05` | Báo cáo trên bản đã duyệt `V1`, chủ sửa bản `V2` (`cho_kiem_duyet` / `bi_tu_choi`) $\rightarrow$ chi tiết báo cáo luôn trỏ về `phienBanDaDuyetId = V1`. | `PostgreSqlKiemDuyetBaoCaoTests#danhSachTomTatLocTrangThaiVaChiTietLuonTroDenBanDaDuyet` | PR `#51` (CI PASS) |
| **Bản cũ / Bản mới — Quyền đọc ảnh theo bản duyệt mới nhất** | `AC-08.2`, `Q37` | Báo cáo ở `V1`, sau đó `V2` được duyệt mới và có bản chờ `V3` $\rightarrow$ KDV chỉ đọc được ảnh của `V2`; ảnh `V1`, `V3` và ảnh tin khác trả `404`. | `PostgreSqlKiemDuyetBaoCaoTests#anhChiDocDuocTuBanDaDuyetCuaTinBiBaoCao`, `QuyenDocAnhUnitTest` | PR `#51` (CI PASS); Unit PASS local |
| **Bản cũ / Bản mới — Chặn `412` trên bản cũ `V1`, quyết định thành công trên bản mới `V2`** | `AC-08.3`, `TS2-05` | Báo cáo ở `V1` $\rightarrow$ duyệt `V2` $\rightarrow$ chi tiết giữ `phienBanThamChieuId = V1`, cập nhật `phienBanDaDuyetId = V2` & `ETag` mới; gửi quyết định với `V1` (dù ETag cũ hay mới) đều bị `412 PHIEN_BAN_CU`; gửi lại với `V2` thành công `200`, ghi `phien_ban_ket_luan_id = V2`. | `PostgreSqlKiemDuyetBaoCaoTests#baoCaoTrenBanCuSauKhiDuyetBanMoiChan412VaChoQuyetDinhTrenBanMoi` *(mới bổ sung)* | Nhánh này (đã biên dịch, chờ chạy PG17/CI) |
| **Xóa trước — Chủ xóa tin trước khi KDV xử lý** | `AC-08.3`, `AC-05.4`, `TS2-06` | Chủ xóa tin trước khi KDV quyết định $\rightarrow$ trả `200`, `trangThaiBaoCao = da_dong`, `lyDoDong = tin_da_xoa`, `ketLuan = null`, không tạo `su_kien_vi_pham`, phát lại đúng mốc `dong_luc`, ghi audit `dong_bao_cao_tin_xoa` nếu còn báo cáo chờ. | `PostgreSqlKiemDuyetBaoCaoTests#chuXoaTruocPhatLaiMocDongVaLuuYeuCauGhi`, `tinDaXoaConBaoCaoChoThiDongBaoCaoVaGhiAudit`, `KiemDuyetBaoCaoInMemoryApiTests#dongBaoCaoDoTinDaXoaVaKetThucGoiTamDungTrongInMemory`, `PostgreSqlGuiBaoCaoTests#guiBaoCaoDongThoiVoiChuXoaTin` | PR `#51`, `#44` (In-Memory PASS local; PG CI PASS) |
| **Vi phạm trùng — Nhiều báo cáo trên cùng một tin** | `AC-08.3`, `AC-08.4` | 2 báo cáo trên cùng `tin1` (`baoCao1`, `baoCaoTrung`). Xác nhận `tin1` (2 lần) + `tin2` $\rightarrow$ `coTheDeXuatKhoa = false` (mỗi tin chỉ tính 1 lần trong `su_kien_vi_pham`); xác nhận thêm `tin3` (đủ 3 tin khác nhau) $\rightarrow$ `coTheDeXuatKhoa = true`, `COUNT = 3`. | `PostgreSqlKiemDuyetBaoCaoTests#xacNhanKetThucGoiGhiAuditVaChiDemMoiTinMotLan` | PR `#51` (CI PASS) |
| **Căn cứ đề xuất khóa & Đề xuất lại sau từ chối (`Q03`)** | `AC-08.4`, `Q03`, `TS2-038..042` | Dưới 3 tin vi phạm bị `409`; đủ 3 tin tạo đúng 1 phiếu `cho_admin` kèm `snapshot_can_cu`. Sau khi QTV từ chối (`bi_tu_choi`), đề xuất lại khi chưa có vi phạm mới sau mốc từ chối bị `409 CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA`; có vi phạm mới sau mốc $\rightarrow$ `201`, lưu đủ `soTinViPham`, `suKienViPham`, `mocTuChoiGanNhat`, `baoCaoIds`, replay idempotent dưới role `se214_runtime`. | `MaTranQuyenSprint2UnitTest#evaluateLockProposalEligibilityConsistently`, `QuanTriApiTests#kdvTaoPhieuKhoa`, `QuanTriApiTests#tuChoiVaDeXuatLai`, `PostgreSqlQuanTriTests#deXuatLaiSauTuChoiDuoiRoleRuntime` | PR `#24`, `#37`, `#38` (Unit & MockMvc PASS local; PG CI PASS) |

---

### 2.2. Task 2 (`S2-14`): *Kiểm quyền QTV/KDV, tự hạ quyền, khóa/mở/reset/replay phiên*

| Ca kiểm thử | Truy vết | Mô tả & Oracle kỳ vọng | Lớp / Hàm kiểm thử | Nguồn PR / Trạng thái |
| :--- | :--- | :--- | :--- | :--- |
| **Ma trận quyền QTV / KDV / Người dùng không kế thừa chéo** | `TS2-053..057`, `S2-02`, `S1-SE347-05` | `/api/admin/accounts`: Khách `401`, User `403`, KDV `403`, QTV `200` (`no-store`). `/api/moderation/reports`: QTV `403`, User `403`, KDV `200`. Kiểm RBAC trước allowlist/JSON. Nâng quyền KDV có hiệu lực ngay ở request tiếp theo. | `CurrentPermissionAndCsrfProtectionTests`, `MaTranQuyenSprint2UnitTest`, `QuanTriApiTests` (`danhSachTaiKhoanChiChoAdmin`, `capNhatKiemQuyenTruocAllowlist`, `capVaiTroVaHoSo`, `quyenVaDauVaoQuyetDinh`), `PostgreSqlQuyenVaPhienResetKhoaTests#quyenQtvKdvVaChanTuHaQuyenTrenPostgres` *(mới bổ sung)* | Unit & MockMvc PASS local; PG mới chờ chạy PG17/CI |
| **Chặn QTV tự hạ quyền** | `TS2-059`, `S2-02` | QTV gửi `PATCH /api/admin/accounts/{selfId}` đổi `vaiTro` sang `nguoi_dung` bị `409 KHONG_THE_TU_HA_QUYEN`; vẫn sửa được `hoTen` của chính mình (`200`). | `MaTranQuyenSprint2UnitTest#enforceAdminInvariantsAndStrictAllowlists`, `QuanTriApiTests#khongTuHaQuyen`, `PostgreSqlQuyenVaPhienResetKhoaTests#quyenQtvKdvVaChanTuHaQuyenTrenPostgres` *(mới bổ sung)* | Unit & MockMvc PASS local; PG mới chờ chạy PG17/CI |
| **Khóa tài khoản & Mở khóa có căn cứ email** | `TS2-043`, `TS2-047`, `TS2-08`, `TS1-019` | Chấp thuận khóa $\rightarrow$ `bi_khoa`, `moc_thu_hoi + 1`, thu hồi toàn bộ phiên (`ly_do_thu_hoi = 'khoa_tai_khoan'`), ẩn ảnh/tin/yêu thích/gợi ý nhưng giữ nguyên trạng thái tin & gói; mở khóa bắt buộc `lyDo` + `canCuEmail`, giữ nguyên `moc_thu_hoi`, chạy ổn định dưới role `se214_runtime`. | `QuanTriApiTests#adminChapThuanKhoa`, `QuanTriApiTests#moKhoaCoCanCu`, `PostgreSqlQuanTriTests` (`lapPhieuVaChapThuanKhoa`, `capNhatVaMoKhoaTrenPostgres`, `chapThuanVaMoKhoaDuoiRoleRuntime`), `PostgreSqlKhoaTaiKhoanAnhHuongTests` | PR `#38`, `#50` (MockMvc PASS local; PG CI PASS) |
| **Reset mật khẩu thu hồi toàn bộ phiên cũ & Chặn replay** | `TS1-017`, `AC-15.4`, `UC-29` | Tài khoản có 2 phiên (Browser A & B) $\rightarrow$ hoàn tất `POST /api/auth/password/reset` $\rightarrow$ `moc_thu_hoi + 1`, cả 2 phiên bị thu hồi (`dat_lai_mat_khau`), `trang_thai_dong_bo_auth = 'san_sang'`, replay cả 2 cookie cũ bị `401 CHUA_DANG_NHAP` và không phát `Set-Cookie`. | `AuthPasswordResetAndSessionRevocationTests` (18 ca), `AuthLogoutAndSessionRevocationTests` (11 ca), `PostgreSqlQuyenVaPhienResetKhoaTests#resetMatKhauThuHoiMoiPhienCuVaChanReplayTrenPostgres` *(mới bổ sung)* | PR `#17`, `#43` (29/29 MockMvc PASS local); PG mới chờ chạy PG17/CI |
| **Xuyên suốt Khóa $\rightarrow$ Reset $\rightarrow$ Mở khóa $\rightarrow$ Replay phiên cũ** | `TS1-017`, `TS2-08`, `AC-09.2` | Khóa tài khoản (thu hồi 2 phiên, `moc = 1`) $\rightarrow$ reset mật khẩu khi đang khóa (vẫn `bi_khoa`, `moc = 2`) $\rightarrow$ QTV mở khóa (giữ `moc = 2`) $\rightarrow$ replay cả 2 cookie cũ đều bị `401`; phiên mới cấp ở `moc = 2` hoạt động `200`. | `AuthPasswordResetAndSessionRevocationTests#hoanTatDatLaiMatKhau_taiKhoanBiKhoa_vanGiuKhoaVaKhongHoiSinhPhienCu`, `PostgreSqlKhoaTaiKhoanAnhHuongTests`, `PostgreSqlQuyenVaPhienResetKhoaTests#khoaResetMatKhauMoKhoaKhongHoiSinhPhienCuTrenPostgres` *(mới bổ sung)* | MockMvc PASS local; PG mới chờ chạy PG17/CI |
| **Rà soát tuyến UI theo vai trò & Idempotency Frontend** | `S1-SE347-05`, `PR #39`, `PR #50` | `routes/index.tsx` & `RoleGuard.tsx` tách riêng `/kdv/*` (`KDV`) và `/admin/*` (`ADMIN`), sai vai trò chuyển `/403`. `UserManagementPage` lưu `useIdemIntent` qua `sessionStorage` kể cả sau `401`; `reportService.ts` gắn `If-Match` + `Idempotency-Key`. | Rà soát mã nguồn + `frontend`: `npm run lint` (0 lỗi) | **PASS (Static & Lint)** |

---

## 3. Checklist Bước 2 — Phần cần thực hiện thủ công (nếu nghiệm thu yêu cầu bằng chứng thực tế)

| STT | Hạng mục thủ công | Thao tác cần làm | Kết quả | Bằng chứng (ảnh / log đã che token) |
| :---: | :--- | :--- | :---: | :--- |
| 1 | **Chạy bộ test PostgreSQL 17** | Bật Docker Desktop $\rightarrow$ chạy container `postgres:17` và lệnh Maven ở Mục 4 (hoặc mở PR để `Backend CI` chạy xanh). | `[ ] Chờ chạy` | *(Gắn link run GitHub Actions / log)* |
| 2 | **Reset mật khẩu qua Email Supabase thật (`TS1-017` / `S1-SE347-04`)** | Đăng nhập cùng tài khoản trên 2 cửa sổ trình duyệt (thường + ẩn danh) $\rightarrow$ gửi quên mật khẩu $\rightarrow$ mở hộp thư QA lấy OTP/link thật $\rightarrow$ đặt mật khẩu mới $\rightarrow$ F5 ở cửa sổ còn lại xác nhận bị đá ra `401` / trang đăng nhập. | `[ ] Chờ chạy` | *(Ảnh chụp màn hình / Network đã che cookie & token)* |
| 3 | **Smoke tuyến UI theo vai trò qua HTTPS cổng 443 (`S1-SE347-05`)** | Mở trình duyệt với các vai trò Khách, User, KDV, QTV $\rightarrow$ gõ trực tiếp `/admin/tai-khoan`, `/kdv/bao-cao` $\rightarrow$ xác nhận chuyển hướng `/403` hoặc `/staff/login`, thử QTV tự hạ quyền và khóa/mở tài khoản trên UI. | `[ ] Chờ chạy` | *(Ảnh chụp UI + DevTools Network)* |

---

## 4. Lệnh tái lập kiểm thử

### 4.1. Chạy bộ Unit & MockMvc cho `S2-13` và `S2-14` (đã xác nhận **95/95 PASS**)
```powershell
cd backend
.\mvnw.cmd --batch-mode test "-Dtest=MaTranQuyenSprint2UnitTest,KiemTraQuyetDinhBaoCaoUnitTest,GuiBaoCaoViPhamUnitTest,QuyenDocAnhUnitTest,KiemDuyetBaoCaoInMemoryApiTests,GuiBaoCaoViPhamApiTests,QuanTriApiTests,CurrentPermissionAndCsrfProtectionTests,AuthPasswordResetAndSessionRevocationTests,AuthLogoutAndSessionRevocationTests"
```

### 4.2. Chạy PostgreSQL 17 trên nhánh lịch sử
```powershell
docker run -d --name se214-pg17-test -e POSTGRES_DB=se214_test -e POSTGRES_USER=se214_test -e POSTGRES_PASSWORD=local-ci-only -p 5432:5432 postgres:17

cd backend
$env:ALLOW_TEST_SCHEMA_RESET = "true"
$env:DB_TEST_URL = "jdbc:postgresql://localhost:5432/se214_test"
$env:DB_TEST_USERNAME = "se214_test"
$env:DB_TEST_PASSWORD = "local-ci-only"
.\mvnw.cmd --batch-mode test "-Dtest=PostgreSqlKiemDuyetBaoCaoTests,PostgreSqlQuanTriTests,PostgreSqlKhoaTaiKhoanAnhHuongTests,PostgreSqlGuiBaoCaoTests,PostgreSqlQuyenVaPhienResetKhoaTests"

# Dọn container sau khi kiểm thử xong:
docker rm -f se214-pg17-test
```

### 4.3. Kiểm tra Frontend
```powershell
cd frontend
npm ci
npm run lint
npm run build
```
