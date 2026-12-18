package com.realestates.backend.complaint.domain;

public class LoiKhieuNai extends RuntimeException {
    private final String maLoi;
    private final int trangThai;

    private LoiKhieuNai(int trangThai, String maLoi, String thongDiep) {
        super(thongDiep);
        this.maLoi = maLoi;
        this.trangThai = trangThai;
    }

    public String maLoi() { return maLoi; }
    public int trangThai() { return trangThai; }

    public static LoiKhieuNai khongTimThay() {
        return new LoiKhieuNai(404, "KHONG_TIM_THAY", "Không tìm thấy tài nguyên.");
    }

    public static LoiKhieuNai xungDot() {
        return new LoiKhieuNai(409, "XUNG_DOT_MA_Y_DINH", "Mã ý định đã dùng với nội dung khác.");
    }

    public static LoiKhieuNai dangCho() {
        return new LoiKhieuNai(409, "DA_CO_PHIEU_CHO_GIAI_QUYET", "Giao dịch đang có phiếu chờ giải quyết.");
    }

    public static LoiKhieuNai daXuLy() {
        return new LoiKhieuNai(409, "PHIEU_DA_XU_LY", "Phiếu đã được giải quyết.");
    }

    public static LoiKhieuNai vuotThietHai() {
        return new LoiKhieuNai(409, "VUOT_THIET_HAI_CHUA_BU", "Số tiền bù vượt phần thiệt hại chưa bù.");
    }

    public static LoiKhieuNai trangThaiSai(String lyDo) {
        return new LoiKhieuNai(409, "TRANG_THAI_KHONG_HOP_LE", lyDo);
    }

    public static LoiKhieuNai khongHopLe(String thongDiep) {
        return new LoiKhieuNai(400, "DU_LIEU_KHONG_HOP_LE", thongDiep);
    }

    public static LoiKhieuNai anhKhongHopLe() {
        return khongHopLe("Ảnh không hợp lệ, đã hết hạn hoặc đã được sử dụng.");
    }

    public static LoiKhieuNai quaLon() {
        return new LoiKhieuNai(413, "NOI_DUNG_QUA_LON", "Ảnh vượt quá 10.000.000 byte.");
    }
}
