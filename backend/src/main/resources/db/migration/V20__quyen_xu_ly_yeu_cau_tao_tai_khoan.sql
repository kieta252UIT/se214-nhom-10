-- UC-18. Chỉ các yêu cầu tạo tài khoản chưa hoàn tất được phép thay đổi.
-- Dòng ra khỏi view khi hoàn tất. Không dùng WITH CHECK OPTION để cho phép bước này.
CREATE VIEW se214.yeu_cau_tao_tai_khoan_mo WITH (security_barrier = true) AS
SELECT id, tai_khoan_id, ma_y_dinh, du_lieu_bam, trang_thai_xu_ly,
       lease_id, lease_den_luc, provider_user_id, ket_qua_json
FROM se214.yeu_cau_ghi
WHERE loai_thao_tac = 'tao_tai_khoan_quan_tri'
  AND trang_thai_xu_ly IN ('dang_xu_ly', 'can_thu_hoi_provider');

REVOKE ALL ON se214.yeu_cau_tao_tai_khoan_mo FROM PUBLIC;
