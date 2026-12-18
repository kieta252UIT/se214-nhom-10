package com.realestates.backend.wallet.domain;

import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_CHO_THANH_TOAN;
import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_THANH_CONG;

import java.time.Instant;
import java.util.UUID;

public record YeuCauNapVi(
        UUID id,
        UUID viId,
        UUID taiKhoanId,
        String maYeuCauNap,
        String maYDinh,
        String duLieuBam,
        String urlQuayLaiHienThi,
        long soTienVnd,
        String donViTienTe,
        Instant taoLuc,
        Instant hanThanhToan,
        Phien phien,
        KetQua ketQua,
        GiuChoTaoPhien giuCho,
        Instant thuLaiSau
) {
    public record Phien(
            String maNhaCungCap, String maPhienCong, String urlThanhToan, boolean laMoPhong, String nhanHienThi
    ) {
    }

    public record KetQua(
            String trangThai,
            String maThuTienCong,
            Instant thoiDiemThanhToanTaiCong,
            Instant thoiDiemGhiNhan,
            boolean thanhToanQuaHan,
            String lyDoDongPhien,
            UUID giaoDichViId
    ) {
        public static KetQua trangThai(String trangThai, String lyDo) {
            return new KetQua(trangThai, null, null, null, false, lyDo, null);
        }

        public static KetQua thanhCong(
                String maThu, Instant thanhToanLuc, Instant ghiNhanLuc, boolean quaHan, String lyDoDongPhien, UUID giaoDichViId
        ) {
            return new KetQua(TRANG_THAI_THANH_CONG, maThu, thanhToanLuc, ghiNhanLuc, quaHan, lyDoDongPhien, giaoDichViId);
        }
    }

    public record GiuChoTaoPhien(UUID id, Instant denLuc) {
    }

    public boolean dangCho() {
        return TRANG_THAI_CHO_THANH_TOAN.equals(ketQua.trangThai());
    }

    public YeuCauNapVi voiKetQua(KetQua moi) {
        Instant lichThuLai = TRANG_THAI_CHO_THANH_TOAN.equals(moi.trangThai()) ? thuLaiSau : null;
        return new YeuCauNapVi(id, viId, taiKhoanId, maYeuCauNap, maYDinh, duLieuBam, urlQuayLaiHienThi,
                soTienVnd, donViTienTe, taoLuc, hanThanhToan, phien, moi, null, lichThuLai);
    }

    public YeuCauNapVi voiPhien(Phien moi, GiuChoTaoPhien giuChoMoi) {
        return new YeuCauNapVi(id, viId, taiKhoanId, maYeuCauNap, maYDinh, duLieuBam, urlQuayLaiHienThi,
                soTienVnd, donViTienTe, taoLuc, hanThanhToan, moi, ketQua, giuChoMoi, thuLaiSau);
    }

    public YeuCauNapVi voiThuLaiSau(Instant moc) {
        return new YeuCauNapVi(id, viId, taiKhoanId, maYeuCauNap, maYDinh, duLieuBam, urlQuayLaiHienThi,
                soTienVnd, donViTienTe, taoLuc, hanThanhToan, phien, ketQua, giuCho, moc);
    }
}
