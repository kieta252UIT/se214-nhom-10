# Đặc tả API Sprint 2 theo bản tích hợp SE214

**Mốc đối chiếu 17/12/2026** · Backend `main` tại `afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8`. [OpenAPI tích hợp 2.0.1-p8](../../03_Hop-dong-va-SQL/openapi-sprint-2.yaml) mô tả các điểm vào đã đối chiếu trong P8. Bản OpenAPI thiết kế dùng để truy vết yêu cầu.

| Luồng | Hành vi triển khai |
|---|---|
| Phiên và quản trị | Cookie phiên backend. Lệnh ghi dùng Origin và `X-CSRF-Token` lấy từ `GET /api/csrf`. Admin đọc và sửa hồ sơ qua `GET /api/admin/accounts`, `PATCH /api/admin/accounts/{accountId}`. Khi sửa vai trò, gửi riêng `vaiTro`. |
| Gửi báo cáo và ảnh | `POST /api/listings/{listingId}/reports` nhận `Idempotency-Key`. Tải ảnh qua `POST /api/report-images` (multipart tep). Nội dung ảnh đọc qua `GET /api/report-images/{imageId}/content` theo quyền. |
| Kiểm duyệt báo cáo | `GET /api/moderation/reports` phân trang theo `trang`, `kichThuoc`, `trangThai` và trả `noiDung`. Chi tiết `GET /api/moderation/reports/{reportId}` trả `ETag`, `phienBanDaDuyetId`, `phienBanDaDuyetGanNhat`, `anhBangChung` và `chuTinId`. Ảnh của tin trong ngữ cảnh báo cáo có route `/{reportId}/images/{imageId}/content` dưới cùng tiền tố. |
| Quyết định báo cáo | `POST /api/moderation/reports/{reportId}/decision` nhận `If-Match`, `Idempotency-Key`, và JSON gồm `phienBanDaDuyetDaXemId`, `ketLuan` (`xac_nhan_vi_pham` hoặc `bac_bo`), `lyDo`. Kết quả trả `trangThaiBaoCao`, `phienBanKetLuanId`, `coTheDeXuatKhoa` và ETag. Thiếu If-Match trả 428, phiên bản cũ trả 412, đã xử lý bởi lệnh khác trả 409. |
| Đề xuất và quyết định khóa | KDV gửi `POST /api/moderation/lock-requests` với key, `taiKhoanBiDeXuatId`, `lyDo` và tùy chọn `suKienViPhamIds`. Admin xem và quyết định dưới `/api/admin/lock-requests`, mở khóa qua `POST /api/admin/accounts/{accountId}/unlock`. |
| Tin chính chủ | `GET /api/me/listings` và `GET /api/me/listings/{listingId}` trả tin của chính chủ, có `lyDoNgungHienThi` khi có dữ liệu. |
| Ví | `GET /api/me/wallet` và alias `GET /api/wallet/me` trả hồ sơ ví và giao dịch gần đây. API seed số dư được điều khiển bởi cấu hình kiểm thử. |
| Báo giá và mua gói | `GET /api/listings/{listingId}/boost-quote` có alias `/packages/current`. `POST /api/listings/{listingId}/boost-purchases` bắt buộc `Idempotency-Key`. Alias `/packages/purchase` hỗ trợ `maYDinh` trong body. Gói mua `GOI_7_NGAY` giá 49.000 VNĐ, `GOI_30_NGAY` giá 179.000 VNĐ. Cùng ý định và nội dung phát lại kết quả, khác nội dung trả 409. Thiếu số dư trả 409 `SO_DU_KHONG_DU`. |
| Gợi ý | `GET /api/recommendations` và `POST /api/recommendations/interactions`. Fixture G đã có bằng chứng điểm 8 về 5 sau bỏ lưu và kết quả qua job/API. |

Hồ sơ chạy và phần còn mở nằm ở [S2-18](../06_Kiem-thu/s2-18-ho-so-se113.md). Mốc nguồn: [ma trận quyền Sprint 2](https://github.com/kieta252UIT/se214-nhom-10/blob/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8/docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md) · [mã nguồn afcd072](https://github.com/kieta252UIT/se214-nhom-10/tree/afcd07265a0a494ff8c3f5cc8df95a2dbb181dd8).
