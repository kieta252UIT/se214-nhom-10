package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.domain.model.PriceConverter;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlKiemTraTinChoGoiYAdapter implements KiemTraTinChoGoiYPort, DocGoiYRutGon {

    private final JdbcTemplate jdbcTemplate;

    private static PriceConverter.DonViGia mapDonViGia(String donViGia) {
        if (donViGia == null) {
            return PriceConverter.DonViGia.TONG_VND;
        }
        return switch (donViGia.toLowerCase()) {
            case "vnd_tong" -> PriceConverter.DonViGia.TONG_VND;
            case "vnd_m2" -> PriceConverter.DonViGia.VND_M2;
            case "vnd_thang" -> PriceConverter.DonViGia.VND_THANG;
            case "vnd_ngay" -> PriceConverter.DonViGia.VND_NGAY;
            case "vnd_nam" -> PriceConverter.DonViGia.VND_NAM;
            case "vnd_m2_ngay" -> PriceConverter.DonViGia.VND_M2_NGAY;
            case "vnd_m2_thang" -> PriceConverter.DonViGia.VND_M2_THANG;
            default -> PriceConverter.DonViGia.TONG_VND;
        };
    }

    private static final RowMapper<ThongTinTinGoiY> ROW_MAPPER = (rs, rowNum) -> {
        BigDecimal viDo = rs.getBigDecimal("vi_do");
        BigDecimal kinhDo = rs.getBigDecimal("kinh_do");
        ViTriToaDo toaDo = (viDo != null && kinhDo != null) ? new ViTriToaDo(viDo, kinhDo) : null;
        UUID anhId = (UUID) rs.getObject("anh_dai_dien_id");

        BigDecimal giaGoc = rs.getBigDecimal("gia_goc");
        String donViGia = rs.getString("don_vi_gia");
        BigDecimal dienTichM2 = rs.getBigDecimal("dien_tich_m2");

        BigDecimal giaTongChuan = giaGoc;
        BigDecimal giaM2Chuan = giaGoc;
        if (giaGoc != null && dienTichM2 != null && dienTichM2.compareTo(BigDecimal.ZERO) > 0) {
            try {
                var quyDoi = PriceConverter.quyDoi(giaGoc, mapDonViGia(donViGia), dienTichM2);
                giaTongChuan = quyDoi.giaTongChuanVnd();
                giaM2Chuan = quyDoi.giaM2ChuanVnd();
            } catch (Exception ignored) {
            }
        }

        return new ThongTinTinGoiY(
                (UUID) rs.getObject("tin_id"),
                (UUID) rs.getObject("chu_id"),
                rs.getString("tieu_de"),
                rs.getString("mo_ta"),
                rs.getString("loai_giao_dich"),
                rs.getString("loai_bds"),
                giaGoc,
                donViGia,
                giaTongChuan,
                giaM2Chuan,
                dienTichM2,
                rs.getString("dia_chi"),
                rs.getString("khu_vuc"),
                toaDo,
                rs.getTimestamp("ngay_dang").toInstant(),
                anhId,
                rs.getString("trang_thai_tin"),
                rs.getString("trang_thai_chu"),
                rs.getBoolean("co_goi_tai_tro")
        );
    };

    @Autowired
    public PostgreSqlKiemTraTinChoGoiYAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(TieuChiGoiY tieuChi, Instant now) {
        return truyVanDanhSachTinCongKhai(tieuChi, now, tieuChi != null, null);
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachUngVienBR01KemCoTaiTro(TieuChiGoiY tieuChi, Instant now) {
        return truyVanDanhSachTinCongKhai(tieuChi, now, false, null);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<TinDaChon> docTinDaChon(TieuChiGoiY tieuChi, Instant now, UUID taiKhoanTinhDiem,
                                       Function<List<UngVien>, List<ThuHang>> chon) {
        // uq_goi_chua_ket_thuc đảm bảo tối đa một gói hoạt động mỗi tin.
        List<Object> params = new ArrayList<>();
        params.add(Timestamp.from(now));
        String cotDiem = "NULL::numeric AS diem, NULL::integer AS phien_ban_cong_thuc";
        String joinDiem = "";
        if (taiKhoanTinhDiem != null) {
            cotDiem = "d.diem, d.phien_ban_cong_thuc";
            joinDiem = "LEFT JOIN se214.diem_goi_y d ON d.tai_khoan_id = ? AND d.tin_id = t.id AND g.tin_id IS NULL";
            params.add(taiKhoanTinhDiem);
        }
        StringBuilder sql = new StringBuilder("""
                SELECT t.id, t.ngay_dang, pb.vi_do, pb.kinh_do, g.tin_id IS NOT NULL, %s
                FROM se214.tin_bat_dong_san t
                JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
                JOIN se214.tai_khoan tk ON tk.id = t.chu_id
                LEFT JOIN se214.goi_day_tin g ON g.tin_id = t.id
                    AND g.trang_thai = 'dang_hoat_dong' AND g.het_han_luc > ?
                %s
                WHERE t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
                """.formatted(cotDiem, joinDiem));
        buildFilterSql(sql, params, tieuChi);
        List<UngVien> ungVien = jdbcTemplate.query(sql.toString(), (rs, i) -> new UngVien(
                rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                new ViTriToaDo(rs.getBigDecimal(3), rs.getBigDecimal(4)),
                rs.getBoolean(5), rs.getBigDecimal(6), rs.getInt(7)), params.toArray());

        List<ThuHang> hang = chon.apply(ungVien);
        if (hang.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = hang.stream().map(ThuHang::tinId).toList();
        Map<UUID, ThongTinTinGoiY> chiTiet = truyVanDanhSachTinCongKhai(tieuChi, now, false, ids)
                .stream().collect(Collectors.toMap(ThongTinTinGoiY::tinId, Function.identity()));
        return hang.stream().map(h -> new TinDaChon(chiTiet.get(h.tinId()), h)).toList();
    }

    private List<ThongTinTinGoiY> truyVanDanhSachTinCongKhai(
            TieuChiGoiY tieuChi,
            Instant now,
            boolean loaiBoTinTaiTro,
            List<UUID> ids
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT t.id AS tin_id,
                       t.chu_id,
                       pb.tieu_de,
                       pb.mo_ta,
                       pb.loai_giao_dich,
                       pb.loai_bds,
                       pb.gia_goc,
                       pb.don_vi_gia,
                       pb.dien_tich_m2,
                       pb.dia_chi,
                       pb.khu_vuc,
                       pb.vi_do,
                       pb.kinh_do,
                       t.ngay_dang,
                       (SELECT a.id FROM se214.anh_tin a WHERE a.phien_ban_tin_id = pb.id ORDER BY a.thu_tu ASC LIMIT 1) AS anh_dai_dien_id,
                       t.trang_thai AS trang_thai_tin,
                       tk.trang_thai AS trang_thai_chu,
                       EXISTS (
                           SELECT 1 FROM se214.goi_day_tin g
                           WHERE g.tin_id = t.id
                             AND g.trang_thai = 'dang_hoat_dong'
                             AND g.het_han_luc > ?
                       ) AS co_goi_tai_tro
                FROM se214.tin_bat_dong_san t
                JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
                JOIN se214.tai_khoan tk ON tk.id = t.chu_id
                WHERE t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
                """);

        List<Object> params = new ArrayList<>();
        params.add(Timestamp.from(now));

        if (loaiBoTinTaiTro) {
            sql.append("""
                     AND NOT EXISTS (
                         SELECT 1 FROM se214.goi_day_tin g
                         WHERE g.tin_id = t.id
                           AND g.trang_thai = 'dang_hoat_dong'
                           AND g.het_han_luc > ?
                     )""");
            params.add(Timestamp.from(now));
        }

        buildFilterSql(sql, params, tieuChi);

        if (ids == null) {
            sql.append(" ORDER BY t.ngay_dang DESC");
        } else {
            sql.append(" AND t.id IN (").append(String.join(",", java.util.Collections.nCopies(ids.size(), "?"))).append(")");
            params.addAll(ids);
        }
        List<ThongTinTinGoiY> danhSach = jdbcTemplate.query(sql.toString(), ROW_MAPPER, params.toArray());
        return locTheoGiaNeuCo(danhSach, tieuChi);
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(TieuChiGoiY tieuChi, Instant now) {
        StringBuilder sql = new StringBuilder("""
                SELECT t.id AS tin_id,
                       t.chu_id,
                       pb.tieu_de,
                       pb.mo_ta,
                       pb.loai_giao_dich,
                       pb.loai_bds,
                       pb.gia_goc,
                       pb.don_vi_gia,
                       pb.dien_tich_m2,
                       pb.dia_chi,
                       pb.khu_vuc,
                       pb.vi_do,
                       pb.kinh_do,
                       t.ngay_dang,
                       (SELECT a.id FROM se214.anh_tin a WHERE a.phien_ban_tin_id = pb.id ORDER BY a.thu_tu ASC LIMIT 1) AS anh_dai_dien_id,
                       t.trang_thai AS trang_thai_tin,
                       tk.trang_thai AS trang_thai_chu,
                       true AS co_goi_tai_tro
                FROM se214.tin_bat_dong_san t
                JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
                JOIN se214.tai_khoan tk ON tk.id = t.chu_id
                JOIN se214.goi_day_tin g ON g.tin_id = t.id
                WHERE t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
                  AND g.trang_thai = 'dang_hoat_dong' AND g.het_han_luc > ?
                """);

        List<Object> params = new ArrayList<>();
        params.add(Timestamp.from(now));

        buildFilterSql(sql, params, tieuChi);

        List<ThongTinTinGoiY> danhSach = jdbcTemplate.query(sql.toString(), ROW_MAPPER, params.toArray());
        return locTheoGiaNeuCo(danhSach, tieuChi);
    }

    @Override
    public Map<UUID, ThongTinTinGoiY> layThongTinTinTheoIds(Collection<UUID> tinIds) {
        if (tinIds == null || tinIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> distinctIds = tinIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(distinctIds.size(), "?"));
        String sql = """
                SELECT t.id AS tin_id,
                       t.chu_id,
                       pb.tieu_de,
                       pb.mo_ta,
                       pb.loai_giao_dich,
                       pb.loai_bds,
                       pb.gia_goc,
                       pb.don_vi_gia,
                       pb.dien_tich_m2,
                       pb.dia_chi,
                       pb.khu_vuc,
                       pb.vi_do,
                       pb.kinh_do,
                       t.ngay_dang,
                       NULL::uuid AS anh_dai_dien_id,
                       t.trang_thai AS trang_thai_tin,
                       tk.trang_thai AS trang_thai_chu,
                       false AS co_goi_tai_tro
                FROM se214.tin_bat_dong_san t
                JOIN se214.phien_ban_tin pb ON pb.id = COALESCE(t.phien_ban_da_duyet_id, t.phien_ban_hien_tai_id)
                JOIN se214.tai_khoan tk ON tk.id = t.chu_id
                WHERE t.id IN (%s)
                """.formatted(placeholders);
        List<ThongTinTinGoiY> rows = jdbcTemplate.query(sql, ROW_MAPPER, distinctIds.toArray());
        Map<UUID, ThongTinTinGoiY> result = new LinkedHashMap<>();
        for (ThongTinTinGoiY row : rows) {
            result.put(row.tinId(), row);
        }
        return result;
    }

    @Override
    public boolean kiemTraTinHopLeCongKhai(UUID tinId, Instant now) {
        if (tinId == null) {
            return false;
        }
        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM se214.tin_bat_dong_san t
                    JOIN se214.tai_khoan tk ON tk.id = t.chu_id
                    WHERE t.id = ? AND t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
                )
                """;
        Boolean exists = jdbcTemplate.queryForObject(sql, Boolean.class, tinId);
        return Boolean.TRUE.equals(exists);
    }

    private void buildFilterSql(StringBuilder sql, List<Object> params, TieuChiGoiY tieuChi) {
        if (tieuChi == null) {
            return;
        }

        if (tieuChi.coLocLoaiBds()) {
            sql.append(" AND pb.loai_bds = ?");
            params.add(tieuChi.loaiBds());
        }

        if (tieuChi.coLocLoaiGiaoDich()) {
            sql.append(" AND pb.loai_giao_dich = ?");
            params.add(tieuChi.loaiGiaoDich());
        }

        if (tieuChi.coLocKhuVuc()) {
            sql.append(" AND pb.khu_vuc = ?");
            params.add(tieuChi.khuVuc());
        }

        String giaTongSql = """
                ROUND(CASE pb.don_vi_gia
                    WHEN 'vnd_m2' THEN ROUND(pb.gia_goc * pb.dien_tich_m2, 2)
                    WHEN 'vnd_ngay' THEN ROUND(pb.gia_goc * 30, 2)
                    WHEN 'vnd_nam' THEN ROUND(pb.gia_goc / 12, 2)
                    WHEN 'vnd_m2_ngay' THEN ROUND(ROUND(pb.gia_goc * 30, 2) * pb.dien_tich_m2, 2)
                    WHEN 'vnd_m2_thang' THEN ROUND(pb.gia_goc * pb.dien_tich_m2, 2)
                    ELSE pb.gia_goc
                END, 2)""";
        if (tieuChi.giaMinVnd() != null) {
            sql.append(" AND ").append(giaTongSql).append(" >= ?");
            params.add(tieuChi.giaMinVnd());
        }
        if (tieuChi.giaMaxVnd() != null) {
            sql.append(" AND ").append(giaTongSql).append(" <= ?");
            params.add(tieuChi.giaMaxVnd());
        }
    }

    private List<ThongTinTinGoiY> locTheoGiaNeuCo(List<ThongTinTinGoiY> danhSach, TieuChiGoiY tieuChi) {
        if (tieuChi == null || (tieuChi.giaMinVnd() == null && tieuChi.giaMaxVnd() == null)) {
            return danhSach;
        }
        return danhSach.stream()
                .filter(tin -> {
                    if (tieuChi.giaMinVnd() != null && tin.giaTongChuan() != null
                            && tin.giaTongChuan().compareTo(tieuChi.giaMinVnd()) < 0) {
                        return false;
                    }
                    if (tieuChi.giaMaxVnd() != null && tin.giaTongChuan() != null
                            && tin.giaTongChuan().compareTo(tieuChi.giaMaxVnd()) > 0) {
                        return false;
                    }
                    return true;
                })
                .toList();
    }
}
