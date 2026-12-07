package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface KiemTraTinChoGoiYPort {

    record ThongTinTinGoiY(
            UUID tinId,
            UUID chuId,
            String tieuDe,
            String moTa,
            String loaiGiaoDich,
            String loaiBds,
            BigDecimal giaGoc,
            String donViGia,
            BigDecimal giaTongChuan,
            BigDecimal giaM2Chuan,
            BigDecimal dienTichM2,
            String diaChi,
            String khuVuc,
            ViTriToaDo toaDo,
            Instant ngayDang,
            UUID anhDaiDienId,
            String trangThaiTin,
            String trangThaiChu,
            boolean coGoiTaiTroHieuLuc
    ) {
        public boolean hopLeCongKhaiBR01() {
            return "da_duyet".equalsIgnoreCase(trangThaiTin)
                    && "hoat_dong".equalsIgnoreCase(trangThaiChu);
        }
    }

    /**
     * Lấy danh sách các tin bất động sản hợp lệ công khai (tin.da_duyet AND chu.hoat_dong theo BR-01)
     * đồng thời thỏa mãn tiêu chí lọc nếu có.
     */
    List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(TieuChiGoiY tieuChi, Instant now);

    /**
     * Lấy danh sách các tin đang có gói đẩy tin còn hiệu lực thực tế (BR-06)
     * và thỏa mãn tiêu chí lọc phục vụ khu vực Được tài trợ.
     */
    List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(TieuChiGoiY tieuChi, Instant now);

    /**
     * Lấy toàn bộ ứng viên thỏa BR-01 và tiêu chí lọc kèm cờ {@code coGoiTaiTroHieuLuc}
     * trong cùng một truy vấn để tách hai khu vực Tự nhiên và Được tài trợ nhất quán.
     */
    default List<ThongTinTinGoiY> layDanhSachUngVienBR01KemCoTaiTro(TieuChiGoiY tieuChi, Instant now) {
        return layDanhSachTinCongKhaiHopLe(tieuChi, now);
    }

    /**
     * Kiểm tra một tin bất động sản cụ thể có đang công khai hợp lệ theo quy tắc BR-01 hay không
     * (tin.trang_thai = 'da_duyet' AND chu.trang_thai = 'hoat_dong').
     */
    boolean kiemTraTinHopLeCongKhai(UUID tinId, Instant now);
    /**
     * Tra cứu thông tin cơ bản (loaiBds, khuVuc, ...) cho tập tinId trong lịch sử xem,
     * độc lập với giới hạn tập ứng viên hiển thị.
     */
    default Map<UUID, ThongTinTinGoiY> layThongTinTinTheoIds(Collection<UUID> tinIds) {
        return Map.of();
    }
}
