-- Thanh toán đúng mốc han_thanh_toan vẫn là trong hạn (D11, TS3-007). V14 đã dùng >= nên tính sai tại đúng mốc.
-- Cột sinh STORED không đổi được biểu thức tại chỗ: xóa rồi thêm lại, PostgreSQL tính lại cho các dòng đã có.
ALTER TABLE se214.yeu_cau_nap_vi DROP COLUMN thanh_toan_qua_han;
ALTER TABLE se214.yeu_cau_nap_vi ADD COLUMN thanh_toan_qua_han boolean GENERATED ALWAYS AS (
    COALESCE(thoi_diem_thanh_toan_tai_cong > han_thanh_toan, false)
) STORED;
