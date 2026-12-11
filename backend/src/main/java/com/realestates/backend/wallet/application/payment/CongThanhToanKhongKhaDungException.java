package com.realestates.backend.wallet.application.payment;

/**
 * Ngoại lệ tầng Application khi cổng thanh toán chưa được cấu hình (OPEN-01) hoặc tạm gián đoạn
 * khi tạo/tra cứu phiên thanh toán (seq-nap-tien.mmd: nhánh "Cong loi tam thoi").
 */
public class CongThanhToanKhongKhaDungException extends RuntimeException {

    public static final String MA_LOI_CHUA_CAU_HINH = "CONG_THANH_TOAN_CHUA_CAU_HINH";
    public static final String MA_LOI_TAM_GIAN_DOAN = "CONG_THANH_TOAN_TAM_GIAN_DOAN";

    private final String maLoi;

    public CongThanhToanKhongKhaDungException(String maLoi, String message) {
        super(message);
        this.maLoi = maLoi;
    }

    public String getMaLoi() {
        return maLoi;
    }

    public static CongThanhToanKhongKhaDungException chuaCauHinh(String chiTiet) {
        return new CongThanhToanKhongKhaDungException(
                MA_LOI_CHUA_CAU_HINH,
                chiTiet != null && !chiTiet.isBlank()
                        ? chiTiet
                        : "Cổng thanh toán thực tế chưa được cấu hình (OPEN-01 chưa chốt nhà cung cấp)."
        );
    }

    public static CongThanhToanKhongKhaDungException tamGianDoan(String chiTiet) {
        return new CongThanhToanKhongKhaDungException(
                MA_LOI_TAM_GIAN_DOAN,
                chiTiet != null && !chiTiet.isBlank()
                        ? chiTiet
                        : "Cổng thanh toán đang tạm gián đoạn. Yêu cầu nạp đã được lưu để tra cứu/thử lại cùng mã ý định."
        );
    }
}
