package com.realestates.backend.wallet.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phiên và dòng sai lệch đối soát (se214.phien_doi_soat, se214.sai_lech_doi_soat; V15–V16; S3-10, UC-22, AC-13.1..13.2).
 * Đối soát chỉ đọc sổ ví và ghi kết quả, không bao giờ sửa tiền ví.
 */
public interface DoiSoatRepository {

    String TU_DONG = "tu_dong_02h";
    String THU_CONG = "thu_cong";

    record PhienDoiSoat(
            UUID id,
            String loaiChay,
            UUID nguoiChayId,
            String maYDinh,
            String duLieuBam,
            Instant tuLuc,
            Instant denLuc,
            String ghiChu,
            String maNguonCong,
            boolean laMoPhong,
            String trangThaiXuLy,
            Instant mocChot,
            String trangThai,
            String trangThaiNguonCong,
            String lyDoThieuNguon,
            String checksumNguonCong,
            Long tongSoDuDauKyVnd,
            Long tongNapTrongKyVnd,
            Long tongHoanTrongKyVnd,
            Long tongDieuChinhRongVnd,
            Long tongMuaGoiTrongKyVnd,
            Long tongSoDuCuoiKyVnd,
            Long tongThuCongVnd,
            Instant taoLuc,
            Instant hoanTatLuc,
            String nguonCongJson,
            String nguonCongCsv,
            int soDongSaiLech
    ) {
    }

    record SaiLech(
            UUID id,
            String loaiSaiLech,
            UUID giaoDichViId,
            UUID taiKhoanId,
            String maYeuCauNap,
            String maThuTienCong,
            Long soTienCongVnd,
            Long soTienNoiBoVnd,
            long chenhLechVnd,
            String moTa
    ) {
    }

    /**
     * Số liệu một ví: đầu kỳ = tổng có dấu trước tuLuc; cuối kỳ = đầu kỳ + biến động trong kỳ (tới mốc chốt).
     * {@code soDuSauButToanCuoi}: so_du_sau ghi trên bút toán cuối tới ranh giới kỳ, null nếu chưa có bút toán.
     */
    record SoLieuVi(
            UUID viId,
            UUID taiKhoanId,
            long soDuDauKy,
            long napTrongKy,
            long hoanTrongKy,
            long dieuChinhRongTrongKy,
            long muaGoiTrongKy,
            long soDuCuoiKy,
            long soDuViHienTai,
            boolean coButToanSauKy,
            Long soDuSauButToanCuoi
    ) {
    }

    record ButToanNap(UUID giaoDichId, UUID taiKhoanId, String maThuTienCong, long soTienVnd) {
    }

    /** {@code giaDaMuaVnd}/{@code thoiLuongDaCapGiay} null khi bút toán mua_goi không có lan_mua_goi tương ứng. */
    record LanMuaLech(UUID giaoDichId, UUID taiKhoanId, Long giaDaMuaVnd, Long thoiLuongDaCapGiay, long soTienButToanVnd) {
    }

    /** Ảnh chụp sổ ví nhất quán cho kỳ; {@code napTheoMaThu} tra theo mã thu tiền cổng ở mọi thời điểm. */
    record SoCaiKy(
            List<SoLieuVi> soLieuVi,
            List<ButToanNap> napTrongKy,
            Map<String, ButToanNap> napTheoMaThu,
            List<LanMuaLech> lanMuaLech
    ) {
    }

    SoCaiKy docSoCai(Instant tuLuc, Instant denLuc, Instant mocChot, Collection<String> maThuTienCong);

    /** Ghi phiên kèm các dòng sai lệch trong một transaction; trùng ý định/kỳ tự động ném DuplicateKeyException. */
    void luu(PhienDoiSoat phien, List<SaiLech> saiLech);

    /**
     * Khóa phiên đặt chỗ (FOR UPDATE), cập nhật kết quả, ghi sai lệch và audit chay_doi_soat của Admin trong một
     * transaction. False nếu phiên không còn dang_chay của đúng lượt chạy ({@code tao_luc} = {@code phien.taoLuc()}).
     */
    boolean hoanTat(PhienDoiSoat phien, List<SaiLech> saiLech);

    /** Lượt chạy {@code taoLuc} không công bố được: chuyển phiên dang_chay của nó sang that_bai (không xóa). */
    void danhDauThatBai(UUID phienId, Instant taoLuc, Instant luc);

    /**
     * Nhận lại phiên thủ công that_bai, hoặc dang_chay bỏ dở có tao_luc trước {@code boDoTruoc}, cho lượt chạy mới
     * {@code taoLucMoi}. Chỉ một yêu cầu nhận được; false nếu không đủ điều kiện.
     */
    boolean nhanLaiDatCho(UUID phienId, Instant taoLucMoi, Instant boDoTruoc);

    Optional<PhienDoiSoat> timTheoId(UUID id);

    Optional<PhienDoiSoat> timTheoYDinh(UUID nguoiChayId, String maYDinh);

    /** Kỳ tự động đã có phiên còn hiệu lực (khác that_bai) thì job không chạy lại. */
    boolean coPhienTuDongHieuLuc(Instant tuLuc, Instant denLuc);

    List<SaiLech> saiLechCuaPhien(UUID phienId);

    List<PhienDoiSoat> timTrang(String trangThai, int trang, int kichThuoc);

    long dem(String trangThai);
}
