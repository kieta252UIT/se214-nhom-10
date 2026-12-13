# Bảng quyết định (Decision Table), Phân lớp biên và Bộ dữ liệu thử S3 cô lập (`S3-04`)

- **Mã gói Sprint 3:** `S3-04` (Nhánh `Khoa-Nguyen/task12,14-spr3-12/12` — Khoa Nguyễn)
- **Tài liệu liên kết:** [TP-S3](test-plan-sprint-3.md), [TSP-S3](test-specification-sprint-3.md), [OpenAPI Sprint 3](../sprint-3/openapi-sprint-3.yaml), [Hợp đồng S3-01](../sprint-3/s3-01-hop-dong-openapi-va-dto.md), [Thiết kế cổng S3-02](../sprint-3/s3-02-thiet-ke-cong-thanh-toan-va-mo-phong.md).
- **Trạng thái:** Thiết kế chuẩn hóa đầu vào và oracle độc lập; **chưa là kết quả thực thi**.

---

## 1. Phân lớp tương đương (EP) và Giá trị biên (BVA)

### 1.1. Nạp ví & Bội số tiền (`FR-11`, `UC-10`, `AC-11.1`, `AC-11.6`)

| Tham số | Phân lớp hợp lệ | Phân lớp không hợp lệ | Giá trị biên bắt buộc |
|---|---|---|---|
| `soTienVnd` (Nạp ví) | Số nguyên VND thuộc `[10.000, 10.000.000]` và `soTienVnd % 10.000 == 0` | `< 10.000`, `> 10.000.000`, không chia hết `10.000`, `<= 0`, số thập phân, chuỗi không phải số, `null`, `NaN`, `Infinity` | `9.999` (400), `10.000` (201), `10.001` (400), `20.000` (201), `9.990.000` (201), `9.999.999` (400), `10.000.000` (201), `10.000.001` (400), `0` (400), `-10.000` (400) |
| Số dư ví sau nạp | `soDuSau >= 0` (không giới hạn trần) | `soDuSau < 0` (bị chặn bởi domain & DB `CHECK`) | Ví có `9.500.000`, nạp `1.000.000` → `10.500.000` (hợp lệ, không chặn trần 10M) |
| Giá gói / Bồi hoàn / Điều chỉnh | Không áp bội `10.000` | Không áp bội `10.000` | Giá gói `49.000` / `179.000`, bồi hoàn `12.345`, điều chỉnh `1` (đều hợp lệ) |
| Thời hạn phiên nạp | `taoLuc < hanThanhToan = taoLuc + 5 phút` | `hanThanhToan <= taoLuc` | `t = hanThanhToan` (trong hạn), `t = hanThanhToan + 1ms` (quá hạn) |

### 1.2. Ảnh bằng chứng khiếu nại (`FR-12`, `UC-12`, `AC-12.3`)

| Tham số | Phân lớp hợp lệ | Phân lớp không hợp lệ | Giá trị biên bắt buộc |
|---|---|---|---|
| Số lượng ảnh / phiếu | `1..5` ảnh `tam` thuộc chính `nguoi_gui_id` | `0` ảnh, `> 5` ảnh, ảnh `tam` của người khác, ảnh đã gắn phiếu khác | `0` (400), `1` (201), `5` (201), `6` (400) |
| Định dạng tệp (Magic bytes) | `JPG/JPEG`, `PNG`, `WebP` thật | `PDF`, `GIF`, `SVG`, văn bản/PDF đổi đuôi `.jpg` | Ảnh thật 3 định dạng (201), PDF đổi đuôi `.jpg` (400) |
| Kích thước tệp (`10 MB = 10.000.000 byte`) | `1 .. 10.000.000` byte | `0` byte, `> 10.000.000` byte | `0` (400), `1` (201), `9.999.999` (201), `10.000.000` (201), `10.000.001` (413 `NOI_DUNG_QUA_LON`) |

### 1.3. Bồi hoàn & Điều chỉnh ví (`FR-13`, `FR-14`, `AC-13.3`, `AC-14.1`, `AC-14.3`)

| Tham số | Phân lớp hợp lệ | Phân lớp không hợp lệ | Giá trị biên bắt buộc |
|---|---|---|---|
| `soTienBuVnd` (Khiếu nại chấp thuận) | Nguyên dương `[1, phanThietHaiChuaBuVnd]` | `<= 0`, `null`, `> phanThietHaiChuaBuVnd` | `0` (400), `1` (200), `phanThietHaiChuaBuVnd` (200), `phanThietHaiChuaBuVnd + 1` (409 `VUOT_THIET_HAI_CHUA_BU`) |
| `soTienVnd` (Điều chỉnh ví) | Nguyên dương `>= 1`; nếu `tru` thì `soTienVnd <= soDu` | `<= 0`, `null`, nếu `tru` mà `soTienVnd > soDu` | `0` (400), `1` (201), `soDu` khi `tru` (về `0`, 201), `soDu + 1` khi `tru` (409 `SO_DU_KHONG_DU`) |
| `lyDo` (Bồi hoàn / Điều chỉnh) | Chuỗi khác rỗng, đủ độ dài tối thiểu (`>= 5` ký tự) | Thiếu, `null`, `""`, toàn khoảng trắng `"   "` | `"   "` (400), `"Lý do"` (hợp lệ biên) |
| `laBuThietHai` & `chieuBienDong` | `(laBuThietHai=true, chieuBienDong=cong, giaoDichGocId=UUID)` hoặc `(bỏ trường hoặc laBuThietHai=false, chieuBienDong: cong hoặc tru)` | `(laBuThietHai=true, chieuBienDong=tru)`, `(laBuThietHai=true, giaoDichGocId=null)`, hoặc `laBuThietHai=null` | Cặp `tru + true` (400/từ chối schema), `laBuThietHai=null` (400/từ chối schema), `cong + true + UUID` (201), `tru + false` (201) |

### 1.4. Kỳ đối soát & Thống kê (`FR-10`, `FR-13`, `AC-10.1..10.2`, `AC-13.1`)

| Tham số | Phân lớp hợp lệ | Phân lớp không hợp lệ | Giá trị biên bắt buộc |
|---|---|---|---|
| Kỳ đối soát ngày (`Asia/Ho_Chi_Minh`) | Nửa mở `[00:00:00 ngày tuNgay, 00:00:00 ngày denNgay+1)` | `tuNgay > denNgay`, thiếu `tuNgay`/`denNgay` | `23:59:59.999+07:00` ngày `N` (thuộc kỳ `N`), `00:00:00.000+07:00` ngày `N+1` (thuộc kỳ `N+1`) |

---

## 2. Bảng quyết định (Decision Tables)

### DT-01 — Xử lý Callback / Nạp ví (`UC-10`, `AC-11.2..11.4`)

| Điều kiện / Kết quả | R1 | R2 | R3 | R4 | R5 | R6 | R7 | R8 |
|---|---|---|---|---|---|---|---|---|
| Nguồn gửi đáng tin cậy (`WEBHOOK` / `TRA_CUU`) | F | T | T | T | T | T | T | T |
| Chữ ký `HMAC-SHA256` hợp lệ | — | F | T | T | T | T | T | T |
| Khớp `maYeuCauNap`, `soTienVnd`, `VND`, `maThuTienCong` | — | — | F | T | T | T | T | T |
| Trạng thái cổng | — | — | — | `thanh_cong` | `thanh_cong` | `thanh_cong` | `thanh_cong` | `that_bai`/`da_huy` |
| Đã ghi nhận `maThuTienCong` trước đó | — | — | — | T | F | F | F | F |
| `thoiDiemThanhToanTaiCong <= hanThanhToan` | — | — | — | — | T | F | T | — |
| Tài khoản chủ ví đang `bi_khoa` | — | — | — | — | F | F | T | — |
| **Hành vi mong đợi** | Từ chối `NGUON_KHONG_DANG_TIN_CAY` (401/403), không cộng | Từ chối `CHU_KY_KHONG_HOP_LE` (401), không cộng | Từ chối sai mã/tiền/VND (400/409), không cộng | `200` `DA_GHI_NHAN_BO_QUA_LAP`, không cộng lại | `200` `CONG_VI_MOT_LAN`, `thanhToanQuaHan=false` | `200` `CONG_VI_MOT_LAN`, `thanhToanQuaHan=true` | `200` `CONG_VI_MOT_LAN` (vẫn cộng ví, token cũ vẫn bị chặn mua gói) | Không cộng; nếu ví đã `thanh_cong` → `GIU_NGUYEN_THANH_CONG` |

### DT-02 — Gửi và gửi lại khiếu nại (`UC-12`, `AC-12.1..12.3`)

| Điều kiện / Kết quả | R1 | R2 | R3 | R4 | R5 | R6 | R7 |
|---|---|---|---|---|---|---|---|
| Chủ sở hữu giao dịch gốc (`hoat_dong`, `email_da_xac_minh`) | F | T | T | T | T | T | T |
| Replay cùng `Idempotency-Key` | — | T (cùng payload) | F | F | F | F | F |
| Đã có phiếu `cho_giai_quyet` trên giao dịch gốc | — | — | T | F | F | F | F |
| Gửi lại (`phieuTruocId != null`) | — | — | — | F | T | T | T |
| `canCuBoSung` khác khoảng trắng & `phieuTruocId` đã giải quyết | — | — | — | — | F | T | T |
| Số ảnh `1..5` định dạng & dung lượng hợp lệ | — | — | — | T | — | F | T |
| **Hành vi mong đợi** | `404` (khác chủ) / `401` / `403` | `200` trả phiếu cũ, không tạo lặp | `409 DA_CO_PHIEU_CHO_GIAI_QUYET` | `201` tạo phiếu mới `cho_giai_quyet` | `400 DU_LIEU_KHONG_HOP_LE` | `400` / `413` | `201` tạo phiếu mới liên kết `phieuTruocId`, giữ lịch sử đã bù |

### DT-03 — Giải quyết khiếu nại & Điều chỉnh ví (`UC-23`, `UC-24`, `AC-13.3..13.4`, `AC-14.1..14.3`)

| Điều kiện / Kết quả | R1 | R2 | R3 | R4 | R5 | R6 |
|---|---|---|---|---|---|---|
| Quyền `quan_tri_vien` (`hoat_dong`) | F | T | T | T | T | T |
| Thao tác | — | Quyết định phiếu `da_tu_choi` | Quyết định phiếu `da_chap_thuan` | Quyết định phiếu `da_chap_thuan` | Điều chỉnh `cong` (`laBuThietHai=true`) | Điều chỉnh `tru` |
| Kiểm tra giới hạn (`soTienBu <= chuaBu` / `tru <= soDu`) | — | — | `soTienBu <= chuaBu` | `soTienBu > chuaBu` | `soTien <= chuaBu` (nếu gắn giao dịch gốc) | `soTien <= soDu` |
| **Hành vi mong đợi** | `401`/`403` | `200` `da_tu_choi`, không đổi ví | `200` cộng ví, ghi `hoan_tien`/`thanh_cong`, audit, giữ nguyên hạn gói | `409 VUOT_THIET_HAI_CHUA_BU`, rollback | `201` cộng ví, tính vào tổng đã bù FR-13 | `201` trừ ví (hoặc `409 SO_DU_KHONG_DU` nếu vượt) |

### DT-04 — Đối soát giao dịch (`UC-22`, `AC-13.1..13.2`)

| Điều kiện / Kết quả | R1 | R2 | R3 | R4 |
|---|---|---|---|---|
| Trạng thái nguồn cổng | `THIEU_NGUON` / `LOI_KET_NOI_CONG` | `SAN_SANG` | `SAN_SANG` | `SAN_SANG` |
| Cổng thu khớp 1-1 với `nap_tien` | — | F (thiếu cộng ví / trùng ledger) | T | T |
| `dau + nap + hoan ± dieu_chinh - mua == cuoi` & thời lượng gói đúng | — | — | F | T |
| **Kết quả phiên đối soát** | `co_sai_lech` + `lyDoThieuNguon` (không bao giờ báo khớp) | `co_sai_lech` + chi tiết dòng lệch (không tự sửa tiền) | `co_sai_lech` + dòng `LECH_SO_DU_KY`/`LECH_THOI_LUONG_GOI` | `khop_hoan_toan` + lưu `mocChot` |

### DT-05 — Thống kê 3 số doanh thu (`UC-19`, `AC-10.1..10.3`)

| Giao dịch / Điều kiện | `tongTienMuaGoiThanhCongVnd` | `tongBoiHoanLienQuanGoiVnd` | `doanhThuSauBoiHoanVnd` | `tongTienNapViVnd` |
|---|---|---|---|---|
| `mua_goi` `thanh_cong` trong kỳ | `+ soTien` | `0` | `+ soTien` | `0` |
| `hoan_tien` liên kết `lan_mua_goi` trong kỳ (kể cả mua ở kỳ trước) | `0` | `+ soTien` | `- soTien` | `0` |
| `hoan_tien` liên kết `nap_tien` (hoàn nạp ví) | `0` | `0` (không trừ nhầm) | `0` | `0` |
| `dieu_chinh_admin` không gắn lần mua gói | `0` | `0` | `0` | `0` |
| `nap_tien` `thanh_cong` trong kỳ | `0` | `0` | `0` | `+ soTien` |

---

## 3. Bộ dữ liệu thử S3 cô lập (`DS-S3`)

> Mọi dữ liệu dưới đây là dữ liệu thử giả lập cô lập trên môi trường `_test`, không dùng thông tin/tài khoản/tiền thật và không ghi secret thật vào tài liệu.

### 3.1. `DS-S3-ACCOUNT` — Tài khoản & Vai trò
| Ký hiệu | Vai trò | Trạng thái | Mục đích sử dụng |
|---|---|---|---|
| `U1`, `U2` | `nguoi_dung` | `hoat_dong`, `email_da_xac_minh=true` | Chủ ví chính (`U1`) và người dùng khác (`U2`) kiểm tra IDOR / ownership |
| `UV` | `nguoi_dung` | `hoat_dong`, `email_da_xac_minh=false` | Kiểm tra chặn `403 EMAIL_CHUA_XAC_MINH` |
| `UK` | `nguoi_dung` | `bi_khoa`, `email_da_xac_minh=true` | Kiểm tra `AC-11.4` (webhook vẫn cộng tiền sau khóa, token cũ không mua gói) |
| `K1` | `kiem_duyet_vien` | `hoat_dong`, `email_da_xac_minh=true` | Kiểm tra từ chối `403` với các API ví/khiếu nại/đối soát/thống kê |
| `Admin1`, `Admin2` | `quan_tri_vien` | `hoat_dong`, `email_da_xac_minh=true` | Hai Admin cạnh tranh xử lý cùng phiếu/thiệt hại (`AC-13.3`) |

### 3.2. `DS-S3-WALLET` — Ví, Giao dịch gốc & Gói đẩy tin
- `W_U1`: Số dư đầu kỳ `500.000` VND.
- `W_HIGH`: Số dư `9.500.000` VND (dùng để nạp `1.000.000` VND kiểm tra vượt trần `10.000.000` VND).
- `TX_GOI_179`: Giao dịch `mua_goi` `179.000` VND của `U1` (gắn `lan_mua_goi` 30 ngày đang chạy), dùng làm `giaoDichGocId` cho khiếu nại và bồi hoàn nhiều lần (`100.000` + `79.000`, chặn lần thứ ba `1`).
- `TX_NAP_100`: Giao dịch `nap_tien` `100.000` VND của `U1` (dùng để kiểm chứng `AC-10.1`: hoàn tiền nạp ví không trừ nhầm doanh thu gói).

### 3.3. `DS-S3-FILES` — Tệp bằng chứng cô lập
- `E-JPG-OK` (JPEG thật, 2 KB), `E-PNG-10M` (PNG thật, đúng `10.000.000` byte), `E-WEBP-OK` (WebP thật, 4 KB).
- `E-OVER-10M` (`10.000.001` byte), `E-EMPTY` (`0` byte), `E-FAKE-PDF` (nội dung `%PDF-1.4` đổi đuôi `.jpg`).

### 3.4. `DS-S3-GATEWAY` — Kịch bản cổng thanh toán `[MÔ PHỎNG]` (`S3-02`)
- Sử dụng `KichBanGiaLapCallback` trong `CongThanhToanMoPhongAdapter`: `DUNG_HAN`, `THANH_TOAN_TRONG_HAN_CALLBACK_MUON`, `THANH_TOAN_QUA_HAN`, `TRUNG_LAP`, `SAI_CHU_KY`, `SAI_MA_YEU_CAU`, `SAI_SO_TIEN`, `SAI_DON_VI_TIEN_TE`, `THAT_BAI`, `DA_HUY`, `NGUON_REDIRECT_URL`, `NGUON_CLIENT_TU_KHAI`, `ghiNhanThuTienDocLapKhongGuiCallback`, `datTrangThaiNguonDoiSoat(THIEU_NGUON)`.

### 3.5. `DS-S3-ORACLE` — Oracle tính toán độc lập
- **Oracle đối soát kỳ:** Công thức kiểm chứng độc lập bằng SQL thuần:
  `tong_dau_ky + tong_nap_thanh_cong + tong_hoan_thanh_cong + tong_dieu_chinh_cong - tong_dieu_chinh_tru - tong_mua_goi_thanh_cong == tong_cuoi_ky` (chỉ tính các giao dịch `thoi_diem_ghi_nhan <= moc_chot`).
- **Oracle 3 số doanh thu:** Tính trực tiếp trên bảng `se214.giao_dich_vi` + `se214.lan_mua_goi` (tách riêng giao dịch `hoan_tien` có `giao_dich_goc_id` trỏ tới `mua_goi` với `hoan_tien` trỏ tới `nap_tien`), **không gọi** service thống kê cần kiểm thử làm oracle.
