package com.realestates.backend.report.domain;

import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.domain.AnhTinTruyCap;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TomTatBaoCaoChoKdvResponse;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface KiemDuyetBaoCaoRepository {

    String LOAI_THAO_TAC_XU_LY_BAO_CAO = "xu_ly_bao_cao";

    record ThongTinKhoaSoBo(UUID baoCaoId, UUID tinId, UUID chuTinId, UUID nguoiGuiId) {
    }

    record AnhTinTrongBaoCao(UUID tinIdCuaBaoCao, UUID tinIdCuaAnh, AnhTinTruyCap anh) {
    }

    record KetQuaYeuCauXuLyBaoCao(String duLieuBam, long phienBanCapNhat, KetQuaQuyetDinhBaoCaoResponse ketQua) {
    }

    record DuLieuQuyetDinhBaoCao(
            PrincipalPhienHienTai nguoiXuLy,
            UUID baoCaoId,
            UUID phienBanDaDuyetDaXemId,
            long phienBanCapNhatDaXem,
            String ketLuan,
            String lyDo,
            String maYDinh,
            String duLieuBam,
            Map<UUID, TaiKhoan> taiKhoanDaKhoa
    ) {
        public DuLieuQuyetDinhBaoCao {
            taiKhoanDaKhoa = taiKhoanDaKhoa == null ? Map.of() : Map.copyOf(taiKhoanDaKhoa);
        }

        public DuLieuQuyetDinhBaoCao(
                PrincipalPhienHienTai nguoiXuLy,
                UUID baoCaoId,
                UUID phienBanDaDuyetDaXemId,
                long phienBanCapNhatDaXem,
                String ketLuan,
                String lyDo,
                String maYDinh,
                String duLieuBam
        ) {
            this(nguoiXuLy, baoCaoId, phienBanDaDuyetDaXemId, phienBanCapNhatDaXem, ketLuan, lyDo, maYDinh, duLieuBam, Map.of());
        }
    }

    static boolean chuTinDuDieuKienDeXuatKhoa(TaiKhoan chuTin) {
        return chuTin != null
                && chuTin.getTrangThai() == TrangThaiTaiKhoan.HOAT_DONG
                && chuTin.getVaiTro() != VaiTroTaiKhoan.QUAN_TRI_VIEN;
    }

    enum LoaiLoiXuLyBaoCao {
        BAO_CAO_KHONG_TON_TAI,
        BAO_CAO_DA_XU_LY,
        PHIEN_BAN_CU,
        XUNG_DOT_MA_Y_DINH
    }

    final class LoiNghiepVuXuLyBaoCaoException extends RuntimeException {

        private final LoaiLoiXuLyBaoCao loaiLoi;

        public LoiNghiepVuXuLyBaoCaoException(LoaiLoiXuLyBaoCao loaiLoi, String message) {
            super(message);
            this.loaiLoi = loaiLoi;
        }

        public LoaiLoiXuLyBaoCao getLoaiLoi() {
            return loaiLoi;
        }
    }

    long demBaoCaoTheoTrangThai(String trangThai);

    List<TomTatBaoCaoChoKdvResponse> docDanhSachBaoCao(String trangThai, int boQua, int gioiHan);

    Optional<BaoCaoChoKdvResponse> docChiTietBaoCao(UUID baoCaoId);

    Optional<AnhTinTrongBaoCao> docAnhTinTrongNguCanhBaoCao(UUID baoCaoId, UUID anhId);

    Optional<ThongTinKhoaSoBo> docThongTinKhoaSoBo(UUID baoCaoId);

    KetQuaQuyetDinhBaoCaoResponse quyetDinhTrongTransaction(
            DuLieuQuyetDinhBaoCao duLieu, Clock clock, ThongTinKhoaSoBo thongTin
    );
}

