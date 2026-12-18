package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlDieuChinhViRepository implements DieuChinhViRepository {

    private static final String COT_GIAO_DICH = """
            g.id, g.vi_id, g.loai, g.trang_thai, g.chieu_bien_dong, g.so_tien, g.so_du_truoc, g.so_du_sau,
            g.ma_y_dinh, g.du_lieu_bam, g.ket_qua_json, g.giao_dich_goc_id, g.ma_thu_tien_cong,
            g.thoi_diem_ghi_nhan, g.ghi_chu""";

    private final JdbcTemplate jdbcTemplate;

    public PostgreSqlDieuChinhViRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public Optional<GiaoDichVi> timTheoMaYDinh(String maYDinh) {
        String sql = "SELECT " + COT_GIAO_DICH + " FROM se214.giao_dich_vi g"
                + " WHERE g.loai = 'dieu_chinh_admin' AND g.ma_y_dinh = ? AND g.trang_thai = 'thanh_cong' LIMIT 1";
        return jdbcTemplate.query(sql, PostgreSqlGiaoDichViRepository.ROW_MAPPER, maYDinh).stream().findFirst();
    }

    @Override
    public Optional<GiaoDichGoc> docGiaoDichGoc(UUID viId, UUID giaoDichGocId) {
        return jdbcTemplate.query("""
                SELECT id, chieu_bien_dong, so_tien FROM se214.giao_dich_vi
                WHERE id = ? AND vi_id = ? AND trang_thai = 'thanh_cong'
                """, (rs, i) -> new GiaoDichGoc(UUID.fromString(rs.getString("id")), rs.getString("chieu_bien_dong"),
                rs.getBigDecimal("so_tien")), giaoDichGocId, viId).stream().findFirst();
    }

    @Override
    public BigDecimal tongDaBuThietHai(UUID giaoDichGocId) {
        return jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(g.so_tien), 0)
                FROM se214.boi_hoan_dieu_chinh_vi b
                JOIN se214.giao_dich_vi g ON g.id = b.giao_dich_vi_id
                WHERE b.giao_dich_goc_id = ? AND b.la_bu_thiet_hai AND g.trang_thai = 'thanh_cong'
                """, BigDecimal.class, giaoDichGocId);
    }

    @Override
    public Map<UUID, Long> tongDaBuTheoTrang(List<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        String bien = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<UUID, Long> tong = new HashMap<>();
        jdbcTemplate.query("""
                SELECT b.giao_dich_goc_id, SUM(g.so_tien)
                FROM se214.boi_hoan_dieu_chinh_vi b JOIN se214.giao_dich_vi g ON g.id = b.giao_dich_vi_id
                WHERE b.la_bu_thiet_hai AND g.trang_thai = 'thanh_cong' AND b.giao_dich_goc_id IN (%s)
                GROUP BY b.giao_dich_goc_id
                """.formatted(bien), rs -> {
                    tong.put(rs.getObject(1, UUID.class), rs.getBigDecimal(2).longValueExact());
                }, ids.toArray());
        return tong;
    }

    @Override
    public void luuBoiHoan(UUID phieuId, UUID adminId, GiaoDichVi hoan) {
        jdbcTemplate.update("""
                INSERT INTO se214.boi_hoan_dieu_chinh_vi
                    (giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai, la_bu_thiet_hai,
                     giao_dich_goc_id, khieu_nai_id, ly_do, tao_luc)
                VALUES (?, ?, ?, 'boi_hoan', true, ?, ?, ?, ?)
                """, hoan.id(), hoan.viId(), adminId, hoan.giaoDichGocId(), phieuId,
                hoan.ghiChu(), Timestamp.from(hoan.thoiDiemGhiNhan()));
    }

    @Override
    public void luuLienKet(LienKetDieuChinh lk) {
        jdbcTemplate.update("""
                INSERT INTO se214.boi_hoan_dieu_chinh_vi
                    (giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai, la_bu_thiet_hai, giao_dich_goc_id, ly_do, tao_luc)
                VALUES (?, ?, ?, 'dieu_chinh', ?, ?, ?, ?)
                """,
                lk.giaoDichViId(), lk.viId(), lk.nguoiThucHienId(), lk.laBuThietHai(), lk.giaoDichGocId(),
                lk.lyDo(), Timestamp.from(lk.taoLuc()));
    }

    @Override
    public List<DongDieuChinh> timTheoVi(UUID viId, int trang, int kichThuoc) {
        String sql = "SELECT " + COT_GIAO_DICH + ", b.nguoi_thuc_hien_id, b.la_bu_thiet_hai, b.ly_do"
                + " FROM se214.boi_hoan_dieu_chinh_vi b JOIN se214.giao_dich_vi g ON g.id = b.giao_dich_vi_id"
                + " WHERE b.vi_id = ? AND b.loai = 'dieu_chinh'"
                + " ORDER BY b.tao_luc DESC, b.giao_dich_vi_id LIMIT ? OFFSET ?";
        return jdbcTemplate.query(sql, (rs, i) -> new DongDieuChinh(
                PostgreSqlGiaoDichViRepository.ROW_MAPPER.mapRow(rs, i),
                UUID.fromString(rs.getString("nguoi_thuc_hien_id")),
                rs.getBoolean("la_bu_thiet_hai"),
                rs.getString("ly_do")
        ), viId, kichThuoc, (long) trang * kichThuoc);
    }

    @Override
    public long demTheoVi(UUID viId) {
        Long so = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.boi_hoan_dieu_chinh_vi WHERE vi_id = ? AND loai = 'dieu_chinh'",
                Long.class, viId);
        return so == null ? 0 : so;
    }
}
