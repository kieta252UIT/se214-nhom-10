package com.realestates.backend.report.domain;

import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Cổng lưu trữ nghiệp vụ cho UC-09 — Gửi báo cáo vi phạm.
 * Domain thuần Java: tách biệt khỏi chi tiết JDBC/SQL hay bộ nhớ tạm.
 */
public interface BaoCaoViPhamRepository {

    record KetQuaYeuCauGuiBaoCao(String duLieuBam, BaoCaoGhiKetQua ketQua) {
    }

    record DuLieuGhiBaoCao(
            PrincipalPhienHienTai nguoiGui,
            Map<UUID, TaiKhoan> taiKhoanDaKhoa,
            UUID tinId,
            String lyDo,
            String moTa,
            List<UUID> anhIds,
            String maYDinh,
            String duLieuBam
    ) {
        public DuLieuGhiBaoCao {
            anhIds = anhIds == null ? List.of() : List.copyOf(anhIds);
        }
    }

    record KetQuaGhiBaoCao(BaoCaoGhiKetQua ketQua, boolean phatLai) {
    }

    final class ChuTinChuaDuocKhoaException extends RuntimeException {
        private final UUID chuTinId;

        public ChuTinChuaDuocKhoaException(UUID chuTinId) {
            this.chuTinId = chuTinId;
        }

        public UUID getChuTinId() {
            return chuTinId;
        }
    }

    enum LoaiLoiBaoCao {
        XUNG_DOT_MA_Y_DINH,
        TIN_KHONG_TON_TAI_HOAC_RIENG_TU,
        CHU_TIN_TU_BAO_CAO,
        TIN_DANG_CHO_KIEM_DUYET,
        VUOT_HAN_MUC_24_GIO,
        ANH_BANG_CHUNG_KHONG_HOP_LE
    }

    final class LoiNghiepVuBaoCaoException extends RuntimeException {
        private final LoaiLoiBaoCao loaiLoi;

        public LoiNghiepVuBaoCaoException(LoaiLoiBaoCao loaiLoi, String message) {
            super(message);
            this.loaiLoi = loaiLoi;
        }

        public LoaiLoiBaoCao getLoaiLoi() {
            return loaiLoi;
        }
    }

    /** Đọc sơ bộ không khóa chu_id của tin để truyền vào bộ điều phối khóa đa tài khoản Bậc [1]. */
    Optional<UUID> docChuTinKhongKhoa(UUID tinId);

    /** Tra cứu bản ghi Replay đã commit theo khóa (nguoi_gui_id, 'gui_bao_cao', ma_y_dinh). */
    Optional<KetQuaYeuCauGuiBaoCao> timYeuCauGuiBaoCao(UUID nguoiGuiId, String maYDinh);

    /**
     * Thực thi nguyên tử bên trong giao dịch đã khóa Bậc [1] tai_khoan và Bậc [2] phien_xac_thuc:
     * khóa Bậc [6] tin_bat_dong_san -> kiểm Replay -> kiểm công khai & quyền -> đếm biên 24h ->
     * khóa & gắn Bậc [7] anh_bang_chung -> ghi Bậc [9] bao_cao_vi_pham + yeu_cau_ghi + nhat_ky_kiem_toan.
     */
    KetQuaGhiBaoCao ghiBaoCaoTrongTransaction(DuLieuGhiBaoCao duLieu, Clock clock);

    /**
     * Đánh dấu các ảnh bằng chứng đang ở trạng thái 'tam' thuộc đúng nguoiTaiId sang 'cho_don'
     * khi một yêu cầu báo cáo mới bị từ chối (KV-BC-01b/04/05d/07).
     */
    void danhDauAnhBangChungTamChoDon(UUID nguoiTaiId, List<UUID> anhIds);
}
