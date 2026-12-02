package com.realestates.backend.report.domain;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Quy tắc miền thuần Java cho UC-09 — Gửi báo cáo vi phạm (BR-01, BR-04, AC-06.1/06.3/06.4, QD-S2-01).
 */
public final class QuyTacGuiBaoCaoViPham {

    public static final int GIOI_HAN_BAO_CAO_24_GIO = 5;
    public static final Duration CUA_SO_HAN_MUC = Duration.ofHours(24);

    public static final String TRANG_THAI_CHO_XU_LY = "cho_xu_ly";
    public static final String TRANG_THAI_TIN_DA_DUYET = "da_duyet";
    public static final String TRANG_THAI_TIN_CHO_KIEM_DUYET = "cho_kiem_duyet";

    public static final String LOAI_THAO_TAC_GUI_BAO_CAO = "gui_bao_cao";
    public static final String HANH_DONG_AUDIT_GUI_BAO_CAO = "gui_bao_cao";

    public enum KetQuaKiemTraMucTieu {
        HOP_LE,
        KHONG_TIM_THAY_HOAC_RIENG_TU,
        CHU_TIN_TU_BAO_CAO,
        TIN_DANG_CHO_KIEM_DUYET
    }

    private QuyTacGuiBaoCaoViPham() {
    }

    /**
     * Mốc bắt đầu của cửa sổ 24 giờ trượt đóng [mocHienTai - 24h, mocHienTai] (S2-02 Bảng 4.3).
     */
    public static Instant mocBatDauCuaSo24Gio(Instant mocHienTai) {
        Objects.requireNonNull(mocHienTai, "mocHienTai không được null");
        return mocHienTai.minus(CUA_SO_HAN_MUC);
    }

    /**
     * Kiểm tra một báo cáo có nằm trong cửa sổ 24 giờ trượt đóng [mocHienTai - 24h, mocHienTai] hay không.
     * - gui_luc == mocHienTai - 24h00m00s -> tính trong cửa sổ (true)
     * - gui_luc == mocHienTai - 24h00m01s -> ngoài cửa sổ (false)
     */
    public static boolean namTrongCuaSo24Gio(Instant guiLuc, Instant mocHienTai) {
        if (guiLuc == null || mocHienTai == null) {
            return false;
        }
        Instant mocBatDau = mocBatDauCuaSo24Gio(mocHienTai);
        return !guiLuc.isBefore(mocBatDau) && !guiLuc.isAfter(mocHienTai);
    }

    /**
     * BR-04 / AC-06.1: Chỉ cho lưu khi số báo cáo đã ghi nhận trong 24 giờ trượt < 5.
     */
    public static boolean daDatGioiHan24Gio(long soBaoCaoTrongCuaSo) {
        return soBaoCaoTrongCuaSo >= GIOI_HAN_BAO_CAO_24_GIO;
    }

    /**
     * Đánh giá điều kiện mục tiêu dưới khóa dòng cho ý định báo cáo mới (AC-06.3, QD-S2-01, S2-02 Bảng 1.1 & Bảng 4.3):
     * 1. Nếu tin không tồn tại, chưa từng có bản duyệt, đã xóa/gỡ/từ chối, hoặc chủ tin đang bị khóa -> 404 (chống lộ nội dung riêng tư).
     * 2. Nếu người gửi là chính chủ tin -> 403 KHONG_DU_QUYEN (QD-S2-01).
     * 3. Nếu tin từng công khai (phienBanDaDuyetId != null, chủ hoạt động) nhưng vừa chuyển cho_kiem_duyet -> 409 TRANG_THAI_KHONG_HOP_LE.
     * 4. Chỉ tin da_duyet + chủ hoat_dong + có phienBanDaDuyetId mới hợp lệ.
     */
    public static KetQuaKiemTraMucTieu danhGiaTinMucTieu(
            PrincipalPhienHienTai nguoiGui,
            UUID chuTinId,
            TrangThaiTaiKhoan trangThaiChuTin,
            String trangThaiTin,
            UUID phienBanDaDuyetId
    ) {
        if (chuTinId == null
                || phienBanDaDuyetId == null
                || trangThaiChuTin != TrangThaiTaiKhoan.HOAT_DONG
                || (!TRANG_THAI_TIN_DA_DUYET.equals(trangThaiTin)
                    && !TRANG_THAI_TIN_CHO_KIEM_DUYET.equals(trangThaiTin))) {
            return KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU;
        }
        if (!MaTranQuyenSprint2.duocPhepGuiBaoCaoTin(nguoiGui, chuTinId)) {
            return KetQuaKiemTraMucTieu.CHU_TIN_TU_BAO_CAO;
        }
        if (TRANG_THAI_TIN_CHO_KIEM_DUYET.equals(trangThaiTin)) {
            return KetQuaKiemTraMucTieu.TIN_DANG_CHO_KIEM_DUYET;
        }
        return KetQuaKiemTraMucTieu.HOP_LE;
    }
}
