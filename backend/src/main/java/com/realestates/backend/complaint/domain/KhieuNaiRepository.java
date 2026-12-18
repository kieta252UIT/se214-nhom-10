package com.realestates.backend.complaint.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KhieuNaiRepository {
    Duration HAN_ANH = Duration.ofHours(1);
    String TIEN_TO_DA_LUU = "don:da-luu:";

    record Anh(UUID id, UUID chu, String khoaTep, String ten, String mime, long kichThuoc,
               String sha256, String maYDinh, Instant taoLuc, String trangThai) {
        public boolean conTam(Instant moc) {
            return "tam".equals(trangThai) && taoLuc.plus(HAN_ANH).isAfter(moc);
        }

        public Anh doiTrangThai(String moi) {
            return new Anh(id, chu, khoaTep, ten, mime, kichThuoc, sha256, maYDinh, taoLuc, moi);
        }

        public boolean daLuu() {
            return "tam".equals(trangThai) || ("cho_don".equals(trangThai) && maDonDaLuu(maYDinh));
        }

        public Anh choDon(UUID idHangDon, Instant taoLucDon, boolean daLuu) {
            // V14 yêu cầu mã duy nhất và khác rỗng. Mã nội bộ dài hơn giới hạn 128 ký tự của client.
            String maDon = (daLuu ? TIEN_TO_DA_LUU : "don:") + chu + ":" + sha256 + ":" + idHangDon;
            return new Anh(idHangDon, chu, khoaTep, ten, mime, kichThuoc, sha256, maDon, taoLucDon, "cho_don");
        }
    }

    record GiaoDich(UUID id, UUID vi, String loai, long soTien) {}
    record Phieu(UUID id, UUID chu, GiaoDich goc, UUID truoc, String lyDo, String canCu,
                 String maYDinh, String bam, Instant taoLuc, String trangThai,
                 UUID nguoiQuyetDinh, String lyDoQuyetDinh, Instant quyetDinhLuc, long daBu, int soAnh) {}
    record BoLoc(UUID chu, UUID goc, String trangThai) {}
    record DongQuanTri(Phieu phieu, String email) {}
    record TrangQuanTri(List<DongQuanTri> dong, long tong) {}
    record PhatLai(String bam, String ketQuaJson) {}
    record QuyetDinh(UUID admin, String maYDinh, String bam, String trangThai, String lyDo,
                     Instant luc, long tienBu, String ketQuaJson) {}
    record TepChoDon(UUID id, String khoaTep, Instant taoLuc, boolean daLuu) {}

    // Mã cũ không phân biệt nguồn cho_tai và tam, nên vẫn phải chờ xóa được tệp.
    static boolean maDonDaLuu(String ma) {
        return ma.startsWith(TIEN_TO_DA_LUU) && ma.codePointCount(0, ma.length()) > 128;
    }

    Optional<GiaoDich> giaoDichCua(UUID chu, UUID id);
    Optional<Phieu> timPhieu(UUID chu, UUID id);
    Optional<UUID> chuPhieu(UUID id);
    TrangQuanTri trangQuanTri(String trangThai, String tuKhoa, long boQua, int gioiHan);
    Optional<PhatLai> phatLaiQuyetDinh(UUID admin, String maYDinh);
    Optional<Phieu> khoaPhieu(UUID chu, UUID id);
    void ghiQuyetDinh(Phieu phieu, QuyetDinh quyetDinh);
    Optional<Phieu> phatLaiPhieu(UUID chu, String maYDinh);
    List<Phieu> danhSach(BoLoc loc, long boQua, int gioiHan);
    long dem(BoLoc loc);
    List<Phieu> khoaPhieuCungGoc(UUID chu, UUID goc);
    List<Anh> anhCuaPhieu(UUID id);
    // Trong giao dịch đã khóa tài khoản và phiên. Hủy cả phiếu nếu bất kỳ ảnh nào không còn hợp lệ.
    void taoVaGanAnh(Phieu phieu, List<UUID> ids, Clock clock);

    Optional<Anh> timAnh(UUID id);
    Optional<Anh> phatLaiAnh(UUID chu, String maYDinh);
    void themAnh(Anh anh);
    boolean xacNhan(UUID id, Instant hanDuoi);
    default Optional<TepChoDon> choDonSauLoi(Anh anh, Instant taoLucDon) {
        return choDonSauLoi(anh, taoLucDon, anh.daLuu());
    }
    Optional<TepChoDon> choDonSauLoi(Anh anh, Instant taoLucDon, boolean daLuu);
    void danhDauQuaHan(Instant hanDuoi);
    List<TepChoDon> choDon(int gioiHan, int boQua);
    void xoaHangChoDon(UUID id);
}
