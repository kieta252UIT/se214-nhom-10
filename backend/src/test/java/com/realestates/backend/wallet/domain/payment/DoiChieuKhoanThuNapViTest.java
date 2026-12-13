package com.realestates.backend.wallet.domain.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.BangChungKhoanThuDaXacMinh;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.HanhDongXuLyKhoanThu;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.KetQuaDoiChieuKhoanThu;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.ThongTinYeuCauNapCanDoiChieu;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DoiChieuKhoanThuNapViTest {

    private static final Instant TAO_LUC = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant HAN_5_PHUT = TAO_LUC.plusSeconds(300);

    @Test
    @DisplayName("AC-11.1 / Q30: Kiểm tra biên số tiền nạp [10.000..10.000.000] bội 10.000")
    void kiemTraBienSoTienNap() {
        assertTrue(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("10000")));
        assertTrue(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("500000")));
        assertTrue(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("10000000")));
        assertTrue(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("20000.00")));

        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(null));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(BigDecimal.ZERO));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("-10000")));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("9999")));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("10001")));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("10000001")));
        assertFalse(DoiChieuKhoanThuNapVi.laSoTienNapHopLe(new BigDecimal("10000.5")));
    }

    @Test
    @DisplayName("S3-02 / AC-11.2: Tuyệt đối từ chối redirect URL và dữ liệu client tự khai làm nguồn cộng tiền")
    void tuChoiTuyetDoiRedirectUrlVaClientTuKhai() {
        ThongTinYeuCauNapCanDoiChieu yeuCau = new ThongTinYeuCauNapCanDoiChieu(
                "TOPUP-01", new BigDecimal("100000"), HAN_5_PHUT, "cho_thanh_toan", null
        );

        for (NguonXacNhanThanhToan untrusted : new NguonXacNhanThanhToan[]{
                NguonXacNhanThanhToan.REDIRECT_URL_CLIENT,
                NguonXacNhanThanhToan.DU_LIEU_CLIENT_TU_KHAI
        }) {
            BangChungKhoanThuDaXacMinh bangChung = new BangChungKhoanThuDaXacMinh(
                    untrusted, "TOPUP-01", "COL-01", new BigDecimal("100000"), "VND",
                    TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
            );
            KetQuaDoiChieuKhoanThu res = DoiChieuKhoanThuNapVi.doiChieu(yeuCau, bangChung);
            assertTrue(res.biTuChoi());
            assertFalse(res.canCongVi());
            assertEquals(LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY, res.lyDoTuChoi());
        }
    }

    @Test
    @DisplayName("AC-11.2: Từ chối sai mã yêu cầu, sai số tiền, sai VND, thiếu mã thu tiền")
    void tuChoiSaiMaSaiTienSaiVnd() {
        ThongTinYeuCauNapCanDoiChieu yeuCau = new ThongTinYeuCauNapCanDoiChieu(
                "TOPUP-01", new BigDecimal("200000"), HAN_5_PHUT, "cho_thanh_toan", null
        );

        KetQuaDoiChieuKhoanThu saiMa = DoiChieuKhoanThuNapVi.doiChieu(yeuCau, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-KHAC", "COL-01",
                new BigDecimal("200000"), "VND", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP, saiMa.lyDoTuChoi());

        KetQuaDoiChieuKhoanThu saiTien = DoiChieuKhoanThuNapVi.doiChieu(yeuCau, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-01", "COL-01",
                new BigDecimal("210000"), "VND", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN, saiTien.lyDoTuChoi());

        KetQuaDoiChieuKhoanThu saiVnd = DoiChieuKhoanThuNapVi.doiChieu(yeuCau, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-01", "COL-01",
                new BigDecimal("200000"), "USD", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_DON_VI_TIEN_TE, saiVnd.lyDoTuChoi());

        KetQuaDoiChieuKhoanThu thieuMaThu = DoiChieuKhoanThuNapVi.doiChieu(yeuCau, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-01", "  ",
                new BigDecimal("200000"), "VND", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertEquals(LyDoTuChoiXacMinhCallback.THIEU_MA_THU_TIEN_CONG, thieuMaThu.lyDoTuChoi());
    }

    @Test
    @DisplayName("AC-11.3 / Q09 / Q10: Thanh toán đúng mốc hạn không quá hạn; thanh toán sau hạn có dấu quá hạn và vẫn cộng kể cả sau da_huy/that_bai")
    void xetQuaHanTheoThoiDiemCongVaChuyenTuDaHuyThatBai() {
        // Thanh toán đúng ranh giới 5 phút (hanThanhToan) dù yêu cầu trước đó bị worker đánh dấu da_huy -> cộng 1 lần, KHÔNG quá hạn
        ThongTinYeuCauNapCanDoiChieu yeuCauDaHuy = new ThongTinYeuCauNapCanDoiChieu(
                "TOPUP-02", new BigDecimal("100000"), HAN_5_PHUT, "da_huy", null
        );
        KetQuaDoiChieuKhoanThu trongHan = DoiChieuKhoanThuNapVi.doiChieu(yeuCauDaHuy, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-02", "COL-02",
                new BigDecimal("100000"), "VND", TrangThaiKetQuaCong.THANH_CONG, HAN_5_PHUT, null, true
        ));
        assertEquals(HanhDongXuLyKhoanThu.CONG_VI_MOT_LAN, trongHan.hanhDong());
        assertFalse(trongHan.thanhToanQuaHan());

        // Thanh toán thực sự sau hạn 1 giây trên yêu cầu từng that_bai -> vẫn cộng 1 lần, CÓ dấu thanh toán quá hạn
        ThongTinYeuCauNapCanDoiChieu yeuCauThatBai = new ThongTinYeuCauNapCanDoiChieu(
                "TOPUP-03", new BigDecimal("100000"), HAN_5_PHUT, "that_bai", null
        );
        KetQuaDoiChieuKhoanThu quaHan = DoiChieuKhoanThuNapVi.doiChieu(yeuCauThatBai, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.TRA_CUU_TRUC_TIEP_CONG, "TOPUP-03", "COL-03",
                new BigDecimal("100000"), "VND", TrangThaiKetQuaCong.THANH_CONG, HAN_5_PHUT.plusSeconds(1), null, true
        ));
        assertEquals(HanhDongXuLyKhoanThu.CONG_VI_MOT_LAN, quaHan.hanhDong());
        assertTrue(quaHan.thanhToanQuaHan());
    }

    @Test
    @DisplayName("AC-11.2 & UC-10: Callback lặp không cộng lại; xung đột mã thu tiền bị chặn; hủy/thất bại đến sau thanh_cong không ghi đè")
    void xuLyLapXungDotVaHuySauThanhCong() {
        ThongTinYeuCauNapCanDoiChieu yeuCauDaThanhCong = new ThongTinYeuCauNapCanDoiChieu(
                "TOPUP-04", new BigDecimal("300000"), HAN_5_PHUT, "thanh_cong", "COL-04"
        );

        // Callback lặp cùng mã thu tiền -> bỏ qua cộng lặp
        KetQuaDoiChieuKhoanThu lap = DoiChieuKhoanThuNapVi.doiChieu(yeuCauDaThanhCong, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-04", "COL-04",
                new BigDecimal("300000"), "VND", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertEquals(HanhDongXuLyKhoanThu.DA_GHI_NHAN_BO_QUA_LAP, lap.hanhDong());
        assertFalse(lap.canCongVi());

        // Khác mã thu tiền trên yêu cầu đã thanh_cong -> xung đột
        KetQuaDoiChieuKhoanThu xungDot = DoiChieuKhoanThuNapVi.doiChieu(yeuCauDaThanhCong, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-04", "COL-KHAC",
                new BigDecimal("300000"), "VND", TrangThaiKetQuaCong.THANH_CONG, TAO_LUC.plusSeconds(60), null, true
        ));
        assertTrue(xungDot.biTuChoi());
        assertEquals(LyDoTuChoiXacMinhCallback.XUNG_DOT_MA_THU_TIEN, xungDot.lyDoTuChoi());

        // Callback hủy đến sau khi đã thanh_cong -> giữ nguyên thanh_cong
        KetQuaDoiChieuKhoanThu huySauThanhCong = DoiChieuKhoanThuNapVi.doiChieu(yeuCauDaThanhCong, new BangChungKhoanThuDaXacMinh(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN, "TOPUP-04", null,
                new BigDecimal("300000"), "VND", TrangThaiKetQuaCong.DA_HUY, TAO_LUC.plusSeconds(90), "CANCEL", true
        ));
        assertEquals(HanhDongXuLyKhoanThu.GIU_NGUYEN_THANH_CONG, huySauThanhCong.hanhDong());
    }
}
