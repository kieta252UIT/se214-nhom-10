package com.realestates.backend.wallet.domain.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Luật nghiệp vụ thuần miền đối chiếu khoản thu nạp ví và xét quá hạn theo thời điểm thanh toán tại cổng
 * (SRS 3.1 FR-11 / UC-10, Q08, Q09, Q10, Q30, Q40, AC-11.1..AC-11.4, class.mmd: LuatNghiepVu).
 *
 * Bảo đảm các bất biến cốt lõi:
 * - Tuyệt đối không chấp nhận redirect URL hay dữ liệu client tự khai làm nguồn cộng tiền.
 * - Bắt buộc khớp mã yêu cầu nạp, số tiền nguyên VND, đơn vị tiền tệ VND và mã thu tiền cổng duy nhất.
 * - Quá hạn 5 phút xét theo thời điểm thanh toán tại cổng ({@code thoiDiemThanhToanTaiCong > hanThanhToan}),
 *   không xét theo thời điểm webhook đến máy chủ.
 * - Giao dịch đã {@code da_huy}/{@code that_bai} vẫn được chuyển {@code thanh_cong} và cộng đúng 1 lần khi có
 *   bằng chứng thu tiền hợp lệ chưa từng ghi nhận.
 * - Callback hủy/thất bại đến sau {@code thanh_cong} không bao giờ ghi đè trạng thái {@code thanh_cong}.
 */
public final class DoiChieuKhoanThuNapVi {

    public static final String DON_VI_TIEN_TE_CHUAN = "VND";
    public static final BigDecimal SO_TIEN_NAP_TOI_THIEU_VND = new BigDecimal("10000");
    public static final BigDecimal SO_TIEN_NAP_TOI_DA_VND = new BigDecimal("10000000");
    public static final BigDecimal BOI_SO_NAP_VND = new BigDecimal("10000");

    public static final String TRANG_THAI_CHO_THANH_TOAN = "cho_thanh_toan";
    public static final String TRANG_THAI_THANH_CONG = "thanh_cong";
    public static final String TRANG_THAI_THAT_BAI = "that_bai";
    public static final String TRANG_THAI_DA_HUY = "da_huy";

    private DoiChieuKhoanThuNapVi() {
    }

    public enum HanhDongXuLyKhoanThu {
        CONG_VI_MOT_LAN,
        DA_GHI_NHAN_BO_QUA_LAP,
        GIU_NGUYEN_THANH_CONG,
        CAP_NHAT_THAT_BAI_HOAC_HUY,
        TU_CHOI_KHONG_HOP_LE
    }

    public record ThongTinYeuCauNapCanDoiChieu(
            String maYeuCauNap,
            BigDecimal soTienYeuCauVnd,
            Instant hanThanhToan,
            String trangThaiHienTai,
            String maThuTienCongDaGhiNhan
    ) {
        public ThongTinYeuCauNapCanDoiChieu {
            if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
                throw new IllegalArgumentException("maYeuCauNap không được để trống.");
            }
            Objects.requireNonNull(soTienYeuCauVnd, "soTienYeuCauVnd không được null");
            Objects.requireNonNull(hanThanhToan, "hanThanhToan không được null");
            if (trangThaiHienTai == null || trangThaiHienTai.isBlank()) {
                throw new IllegalArgumentException("trangThaiHienTai không được để trống.");
            }
        }
    }

    public record BangChungKhoanThuDaXacMinh(
            NguonXacNhanThanhToan nguonXacNhan,
            String maYeuCauNap,
            String maThuTienCong,
            BigDecimal soTienVnd,
            String donViTienTe,
            TrangThaiKetQuaCong trangThaiTaiCong,
            Instant thoiDiemThanhToanTaiCong,
            String maLoiCong,
            boolean laMoPhong
    ) {
    }

    public record KetQuaDoiChieuKhoanThu(
            HanhDongXuLyKhoanThu hanhDong,
            boolean thanhToanQuaHan,
            LyDoTuChoiXacMinhCallback lyDoTuChoi,
            String thongDiep
    ) {
        public boolean canCongVi() {
            return hanhDong == HanhDongXuLyKhoanThu.CONG_VI_MOT_LAN;
        }

        public boolean biTuChoi() {
            return hanhDong == HanhDongXuLyKhoanThu.TU_CHOI_KHONG_HOP_LE;
        }
    }

    /**
     * Kiểm tra quy tắc số tiền nạp hợp lệ theo Q30 và AC-11.1:
     * số nguyên VND thuộc [10.000, 10.000.000] và chia hết cho 10.000.
     * Lưu ý: Không áp dụng quy tắc bội 10.000 này cho giá gói (49.000/179.000), bồi hoàn hay điều chỉnh.
     */
    public static boolean laSoTienNapHopLe(BigDecimal soTien) {
        if (soTien == null) {
            return false;
        }
        if (soTien.stripTrailingZeros().scale() > 0) {
            return false;
        }
        if (soTien.compareTo(SO_TIEN_NAP_TOI_THIEU_VND) < 0 || soTien.compareTo(SO_TIEN_NAP_TOI_DA_VND) > 0) {
            return false;
        }
        return soTien.remainder(BOI_SO_NAP_VND).compareTo(BigDecimal.ZERO) == 0;
    }

    /**
     * Xét dấu thanh toán quá hạn theo thời điểm thanh toán thành công do cổng xác nhận (Q09, Q10, AC-11.3).
     * Thanh toán tại đúng mốc {@code hanThanhToan} hoặc trước đó -> KHÔNG quá hạn (kể cả khi webhook đến muộn).
     * Thanh toán thực sự sau {@code hanThanhToan} -> đánh dấu quá hạn nhưng vẫn cộng ví sau khi xác minh.
     */
    public static boolean xetQuaHanTheoThoiDiemCong(Instant thoiDiemThanhToanTaiCong, Instant hanThanhToan) {
        Objects.requireNonNull(thoiDiemThanhToanTaiCong, "thoiDiemThanhToanTaiCong không được null");
        Objects.requireNonNull(hanThanhToan, "hanThanhToan không được null");
        return thoiDiemThanhToanTaiCong.isAfter(hanThanhToan);
    }

    /**
     * Đối chiếu bằng chứng khoản thu từ cổng với bản ghi yêu cầu nạp đã được khóa trong CSDL
     * (seq-nap-tien.mmd: {@code doiChieuMaTienVNDVaKhoanThu}).
     */
    public static KetQuaDoiChieuKhoanThu doiChieu(
            ThongTinYeuCauNapCanDoiChieu yeuCau,
            BangChungKhoanThuDaXacMinh bangChung
    ) {
        Objects.requireNonNull(yeuCau, "yeuCau không được null");
        if (bangChung == null) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Thiếu bằng chứng khoản thu đã xác minh từ cổng thanh toán."
            );
        }

        if (bangChung.nguonXacNhan() == null || !bangChung.nguonXacNhan().laNguonDangTinCay()) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY,
                    "Từ chối nguồn không đáng tin cậy: tuyệt đối không dùng redirect URL hay dữ liệu client làm nguồn cộng tiền."
            );
        }

        if (bangChung.maYeuCauNap() == null || !yeuCau.maYeuCauNap().equals(bangChung.maYeuCauNap().trim())) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP,
                    "Mã yêu cầu nạp trên thông báo không khớp với yêu cầu nạp đã khóa."
            );
        }

        if (bangChung.donViTienTe() == null || !DON_VI_TIEN_TE_CHUAN.equals(bangChung.donViTienTe().trim())) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.SAI_DON_VI_TIEN_TE,
                    "Đơn vị tiền tệ không hợp lệ: chỉ chấp nhận VND."
            );
        }

        if (bangChung.soTienVnd() == null
                || bangChung.soTienVnd().compareTo(BigDecimal.ZERO) <= 0
                || bangChung.soTienVnd().stripTrailingZeros().scale() > 0
                || bangChung.soTienVnd().compareTo(yeuCau.soTienYeuCauVnd()) != 0) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN,
                    "Số tiền thanh toán không khớp với số tiền nguyên VND của yêu cầu nạp."
            );
        }

        if (bangChung.trangThaiTaiCong() == null) {
            return tuChoi(
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Thiếu trạng thái kết quả thanh toán từ cổng."
            );
        }

        if (bangChung.trangThaiTaiCong() == TrangThaiKetQuaCong.THANH_CONG) {
            if (bangChung.maThuTienCong() == null || bangChung.maThuTienCong().isBlank()) {
                return tuChoi(
                        LyDoTuChoiXacMinhCallback.THIEU_MA_THU_TIEN_CONG,
                        "Khoản thu thành công bắt buộc có mã thu tiền cổng duy nhất."
                );
            }
            if (bangChung.thoiDiemThanhToanTaiCong() == null) {
                return tuChoi(
                        LyDoTuChoiXacMinhCallback.THIEU_THOI_DIEM_THANH_TOAN,
                        "Khoản thu thành công bắt buộc có thời điểm thanh toán do cổng xác nhận."
                );
            }

            String maThuTienMoi = bangChung.maThuTienCong().trim();
            if (yeuCau.maThuTienCongDaGhiNhan() != null && !yeuCau.maThuTienCongDaGhiNhan().isBlank()) {
                if (yeuCau.maThuTienCongDaGhiNhan().trim().equals(maThuTienMoi)) {
                    boolean quaHan = xetQuaHanTheoThoiDiemCong(
                            bangChung.thoiDiemThanhToanTaiCong(),
                            yeuCau.hanThanhToan()
                    );
                    return new KetQuaDoiChieuKhoanThu(
                            HanhDongXuLyKhoanThu.DA_GHI_NHAN_BO_QUA_LAP,
                            quaHan,
                            null,
                            "Khoản thu đã được ghi nhận trước đó; trả trạng thái thực và không cộng lặp."
                    );
                }
                return tuChoi(
                        LyDoTuChoiXacMinhCallback.XUNG_DOT_MA_THU_TIEN,
                        "Yêu cầu nạp đã gắn với một mã thu tiền cổng khác."
                );
            }

            if (TRANG_THAI_THANH_CONG.equals(yeuCau.trangThaiHienTai())) {
                return tuChoi(
                        LyDoTuChoiXacMinhCallback.XUNG_DOT_MA_THU_TIEN,
                        "Yêu cầu nạp đã ở trạng thái thanh_cong, từ chối cộng lần hai."
                );
            }

            boolean quaHan = xetQuaHanTheoThoiDiemCong(
                    bangChung.thoiDiemThanhToanTaiCong(),
                    yeuCau.hanThanhToan()
            );
            return new KetQuaDoiChieuKhoanThu(
                    HanhDongXuLyKhoanThu.CONG_VI_MOT_LAN,
                    quaHan,
                    null,
                    quaHan
                            ? "Xác minh khoản thu hợp lệ (thanh toán quá hạn 5 phút tại cổng); cộng ví đúng một lần kèm dấu quá hạn."
                            : "Xác minh khoản thu hợp lệ trong hạn; cộng ví đúng một lần."
            );
        }

        if (bangChung.trangThaiTaiCong() == TrangThaiKetQuaCong.THAT_BAI
                || bangChung.trangThaiTaiCong() == TrangThaiKetQuaCong.DA_HUY) {
            if (TRANG_THAI_THANH_CONG.equals(yeuCau.trangThaiHienTai())) {
                return new KetQuaDoiChieuKhoanThu(
                        HanhDongXuLyKhoanThu.GIU_NGUYEN_THANH_CONG,
                        false,
                        null,
                        "Thông báo hủy/thất bại đến sau khi giao dịch đã thanh_cong; giữ nguyên thanh_cong."
                );
            }
            return new KetQuaDoiChieuKhoanThu(
                    HanhDongXuLyKhoanThu.CAP_NHAT_THAT_BAI_HOAC_HUY,
                    false,
                    null,
                    "Ghi nhận trạng thái " + bangChung.trangThaiTaiCong().getMa() + " từ cổng thanh toán."
            );
        }

        return tuChoi(
                LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                "Trạng thái callback không phải kết quả thanh toán cuối: " + bangChung.trangThaiTaiCong().getMa()
        );
    }

    private static KetQuaDoiChieuKhoanThu tuChoi(LyDoTuChoiXacMinhCallback lyDo, String thongDiep) {
        return new KetQuaDoiChieuKhoanThu(
                HanhDongXuLyKhoanThu.TU_CHOI_KHONG_HOP_LE,
                false,
                lyDo,
                thongDiep
        );
    }
}
