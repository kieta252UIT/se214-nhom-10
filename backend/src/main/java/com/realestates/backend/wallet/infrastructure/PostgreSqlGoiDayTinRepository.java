package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.GoiDayTin;
import com.realestates.backend.wallet.domain.GoiDayTinRepository;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlGoiDayTinRepository implements GoiDayTinRepository {

    private final JdbcTemplate jdbcTemplate;

    public PostgreSqlGoiDayTinRepository(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(Objects.requireNonNull(dataSource, "dataSource không được null"));
    }

    @Autowired
    public PostgreSqlGoiDayTinRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    private static final RowMapper<GoiDayTin> ROW_MAPPER = (rs, rowNum) -> {
        Timestamp hetHanTs = rs.getTimestamp("het_han_luc");
        long thoiLuongGiay = rs.getLong("thoi_luong_giay");
        return new GoiDayTin(
                UUID.fromString(rs.getString("id")),
                UUID.fromString(rs.getString("tin_id")),
                rs.getString("trang_thai"),
                Duration.ofSeconds(Math.max(0L, thoiLuongGiay)),
                hetHanTs != null ? hetHanTs.toInstant() : null
        );
    };

    @Override
    public Optional<GoiDayTin> findGoiChuaKetThuc(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        String sql = """
            SELECT id, tin_id, trang_thai,
                   COALESCE(EXTRACT(EPOCH FROM thoi_luong_con_lai)::bigint, 0) AS thoi_luong_giay,
                   het_han_luc
            FROM se214.goi_day_tin
            WHERE tin_id = ? AND trang_thai IN ('dang_hoat_dong', 'tam_dung_cho_duyet')
            LIMIT 1
        """;
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(sql, ROW_MAPPER, tinId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<GoiDayTin> findGoiChuaKetThucForUpdate(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        String sql = """
            SELECT id, tin_id, trang_thai,
                   COALESCE(EXTRACT(EPOCH FROM thoi_luong_con_lai)::bigint, 0) AS thoi_luong_giay,
                   het_han_luc
            FROM se214.goi_day_tin
            WHERE tin_id = ? AND trang_thai IN ('dang_hoat_dong', 'tam_dung_cho_duyet')
            LIMIT 1
            FOR UPDATE
        """;
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(sql, ROW_MAPPER, tinId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<GoiDayTin> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        String sql = """
            SELECT id, tin_id, trang_thai,
                   COALESCE(EXTRACT(EPOCH FROM thoi_luong_con_lai)::bigint, 0) AS thoi_luong_giay,
                   het_han_luc
            FROM se214.goi_day_tin
            WHERE id = ?
        """;
        try {
            return Optional.ofNullable(jdbcTemplate.queryForObject(sql, ROW_MAPPER, id));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public GoiDayTin save(GoiDayTin goi) {
        Objects.requireNonNull(goi, "goi không được null");
        String sql = """
            INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
            VALUES (?, ?, ?, (? || ' seconds')::interval, ?)
            ON CONFLICT (id) DO UPDATE SET
                trang_thai = EXCLUDED.trang_thai,
                thoi_luong_con_lai = EXCLUDED.thoi_luong_con_lai,
                het_han_luc = EXCLUDED.het_han_luc
        """;
        Timestamp hetHanTs = goi.hetHanLuc() != null ? Timestamp.from(goi.hetHanLuc()) : null;
        long sec = Math.max(0L, goi.thoiLuongConLai().getSeconds());
        jdbcTemplate.update(
                sql,
                goi.id(),
                goi.tinId(),
                goi.trangThai(),
                String.valueOf(sec),
                hetHanTs
        );
        return goi;
    }

    @Override
    public void ghiSuKienGoi(
            UUID goiId,
            UUID nguoiThucHienId,
            String loai,
            Duration thoiLuongTruoc,
            Duration thoiLuongSau,
            Instant thoiDiem
    ) {
        String sql = """
            INSERT INTO se214.su_kien_goi (
                id, goi_id, nguoi_thuc_hien_id, loai,
                thoi_luong_truoc, thoi_luong_sau, thoi_diem
            )
            VALUES (?, ?, ?, ?, (? || ' seconds')::interval, (? || ' seconds')::interval, ?)
        """;
        long truocGiay = thoiLuongTruoc != null ? Math.max(0L, thoiLuongTruoc.getSeconds()) : 0L;
        long sauGiay = thoiLuongSau != null ? Math.max(0L, thoiLuongSau.getSeconds()) : 0L;
        jdbcTemplate.update(
                sql,
                UUID.randomUUID(),
                goiId,
                nguoiThucHienId,
                loai,
                String.valueOf(truocGiay),
                String.valueOf(sauGiay),
                Timestamp.from(thoiDiem != null ? thoiDiem : Instant.now())
        );
    }

    @Override
    public void ghiNhatKyKiemToanGoi(
            UUID nguoiThucHienId,
            UUID tinId,
            String hanhDong,
            String duLieuTruocSauJson,
            Instant thoiDiem
    ) {
        String sql = """
            INSERT INTO se214.nhat_ky_kiem_toan (
                id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id,
                hanh_dong, du_lieu_truoc_sau, ly_do, thoi_diem
            )
            VALUES (?, ?, ?, NULL, ?, CAST(? AS jsonb), NULL, ?)
        """;
        jdbcTemplate.update(
                sql,
                UUID.randomUUID(),
                nguoiThucHienId,
                tinId,
                hanhDong,
                duLieuTruocSauJson != null ? duLieuTruocSauJson : "{}",
                Timestamp.from(thoiDiem != null ? thoiDiem : Instant.now())
        );
    }

    @Override
    public Optional<ThongTinKiemToanGoi> findNhatKyKiemToanTheoGiaoDichId(UUID giaoDichId) {
        if (giaoDichId == null) {
            return Optional.empty();
        }
        String sql = """
            SELECT du_lieu_truoc_sau::text AS json_data, thoi_diem
            FROM se214.nhat_ky_kiem_toan
            WHERE hanh_dong IN ('mua_goi', 'cong_don_goi')
              AND du_lieu_truoc_sau->>'giaoDichId' = ?
            ORDER BY thoi_diem DESC
            LIMIT 1
        """;
        List<ThongTinKiemToanGoi> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            String json = rs.getString("json_data");
            Timestamp ts = rs.getTimestamp("thoi_diem");
            Instant thoiDiem = ts != null ? ts.toInstant() : null;
            UUID lanMuaId = null;
            UUID goiId = null;
            Instant hetHanLuc = null;
            if (json != null && !json.isBlank()) {
                try {
                    var root = new tools.jackson.databind.ObjectMapper().readTree(json);
                    if (root.hasNonNull("lanMuaId")) {
                        lanMuaId = UUID.fromString(root.get("lanMuaId").asText());
                    }
                    if (root.hasNonNull("goiId")) {
                        goiId = UUID.fromString(root.get("goiId").asText());
                    }
                    if (root.hasNonNull("hetHanLuc")) {
                        hetHanLuc = Instant.parse(root.get("hetHanLuc").asText());
                    }
                } catch (Exception ignored) {
                }
            }
            return new ThongTinKiemToanGoi(lanMuaId, goiId, hetHanLuc, thoiDiem);
        }, giaoDichId.toString());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }
}
