# N03 — Kết quả HTTP từ MockMvc

Run P5-20261215-A · 195 phản hồi · 14 cặp phương thức và đường dẫn. Mỗi dòng thống kê các lần gọi, gồm cả replay.

| Phương thức và đường dẫn | HTTP và mã lỗi | Số lần | Khớp đường dẫn OpenAPI S3 |
|---|---|---:|---|
| `GET /api/admin/accounts` | `200 -` | 2 | Ngoài phạm vi |
| `GET /api/admin/accounts` | `400 DU_LIEU_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `GET /api/admin/accounts` | `401 CHUA_DANG_NHAP` | 1 | Ngoài phạm vi |
| `GET /api/admin/accounts` | `403 KHONG_DU_QUYEN` | 1 | Ngoài phạm vi |
| `GET /api/admin/lock-requests` | `200 -` | 2 | Ngoài phạm vi |
| `GET /api/me/listings/{id}` | `200 -` | 1 | Ngoài phạm vi |
| `GET /api/me/notifications` | `200 -` | 4 | Ngoài phạm vi |
| `GET /api/me/notifications` | `400 DU_LIEU_KHONG_HOP_LE` | 1 | Ngoài phạm vi |
| `GET /api/me/notifications` | `401 CHUA_DANG_NHAP` | 1 | Ngoài phạm vi |
| `GET /api/me/notifications` | `403 EMAIL_CHUA_XAC_MINH` | 1 | Ngoài phạm vi |
| `GET /api/me/notifications` | `403 KHONG_DU_QUYEN` | 2 | Ngoài phạm vi |
| `GET /api/me/notifications` | `403 TAI_KHOAN_BI_KHOA` | 1 | Ngoài phạm vi |
| `GET /api/moderation/reports` | `200 -` | 4 | Ngoài phạm vi |
| `GET /api/moderation/reports/{id}` | `200 -` | 3 | Ngoài phạm vi |
| `GET /api/report-images/{id}/content` | `200 -` | 4 | Ngoài phạm vi |
| `GET /api/report-images/{id}/content` | `404 KHONG_TIM_THAY` | 12 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `200 -` | 4 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `400 DU_LIEU_KHONG_HOP_LE` | 7 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `403 KHONG_DU_QUYEN` | 2 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `404 KHONG_TIM_THAY` | 1 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `409 KHONG_THE_TU_HA_QUYEN` | 1 | Ngoài phạm vi |
| `PATCH /api/admin/accounts/{id}` | `409 XUNG_DOT_MA_Y_DINH` | 1 | Ngoài phạm vi |
| `POST /api/admin/accounts/{id}/unlock` | `200 -` | 2 | Ngoài phạm vi |
| `POST /api/admin/accounts/{id}/unlock` | `400 DU_LIEU_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `POST /api/admin/accounts/{id}/unlock` | `403 KHONG_DU_QUYEN` | 1 | Ngoài phạm vi |
| `POST /api/admin/accounts/{id}/unlock` | `409 TRANG_THAI_KHONG_HOP_LE` | 1 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `200 -` | 3 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `400 DU_LIEU_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `403 KHONG_DU_QUYEN` | 2 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `404 KHONG_TIM_THAY` | 1 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `409 KHONG_THE_KHOA_TAI_KHOAN` | 1 | Ngoài phạm vi |
| `POST /api/admin/lock-requests/{id}/decision` | `409 YEU_CAU_KHOA_DA_XU_LY` | 1 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `201 -` | 44 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `400 DU_LIEU_KHONG_HOP_LE` | 5 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `401 CHUA_DANG_NHAP` | 3 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `403 EMAIL_CHUA_XAC_MINH` | 1 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `403 KHONG_DU_QUYEN` | 5 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `403 TAI_KHOAN_BI_KHOA` | 1 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `404 KHONG_TIM_THAY` | 6 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `409 TRANG_THAI_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `409 XUNG_DOT_MA_Y_DINH` | 1 | Ngoài phạm vi |
| `POST /api/listings/{id}/reports` | `429 VUOT_HAN_MUC_BAO_CAO` | 1 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `201 -` | 8 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `400 DU_LIEU_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `403 KHONG_DU_QUYEN` | 3 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `404 KHONG_TIM_THAY` | 1 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `409 CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA` | 2 | Ngoài phạm vi |
| `POST /api/moderation/lock-requests` | `409 YEU_CAU_KHOA_DANG_CHO` | 1 | Ngoài phạm vi |
| `POST /api/moderation/reports/{id}/decision` | `200 -` | 22 | Ngoài phạm vi |
| `POST /api/moderation/reports/{id}/decision` | `409 BAO_CAO_DA_XU_LY` | 1 | Ngoài phạm vi |
| `POST /api/moderation/reports/{id}/decision` | `412 PHIEN_BAN_CU` | 1 | Ngoài phạm vi |
| `POST /api/report-images` | `201 -` | 3 | Ngoài phạm vi |
| `POST /api/report-images` | `400 DU_LIEU_KHONG_HOP_LE` | 2 | Ngoài phạm vi |
| `POST /api/report-images` | `401 CHUA_DANG_NHAP` | 1 | Ngoài phạm vi |
| `POST /api/report-images` | `403 CSRF_KHONG_HOP_LE` | 1 | Ngoài phạm vi |
| `POST /api/report-images` | `403 EMAIL_CHUA_XAC_MINH` | 1 | Ngoài phạm vi |
| `POST /api/report-images` | `403 KHONG_DU_QUYEN` | 2 | Ngoài phạm vi |
| `POST /api/report-images` | `403 TAI_KHOAN_BI_KHOA` | 1 | Ngoài phạm vi |
