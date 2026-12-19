package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlDiemGoiYRepository implements DiemGoiYRepository {

    private static final int KICH_THUOC_LO = 1000;
    private static final String UPSERT = """
            INSERT INTO se214.diem_goi_y (tai_khoan_id, tin_id, diem, cap_nhat_luc, phien_ban_cong_thuc)
            VALUES %s
            ON CONFLICT (tai_khoan_id, tin_id)
            DO UPDATE SET diem = EXCLUDED.diem,
                          cap_nhat_luc = EXCLUDED.cap_nhat_luc,
                          phien_ban_cong_thuc = EXCLUDED.phien_ban_cong_thuc
            """;
    private record KhoaDiem(UUID taiKhoanId, UUID tinId) {}

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<DiemGoiY> ROW_MAPPER = (rs, rowNum) -> new DiemGoiY(
            (UUID) rs.getObject("tai_khoan_id"),
            (UUID) rs.getObject("tin_id"),
            rs.getBigDecimal("diem"),
            rs.getTimestamp("cap_nhat_luc").toInstant(),
            rs.getInt("phien_ban_cong_thuc")
    );

    @Autowired
    public PostgreSqlDiemGoiYRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public List<DiemGoiY> findByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        String sql = """
                SELECT tai_khoan_id, tin_id, diem, cap_nhat_luc, phien_ban_cong_thuc
                FROM se214.diem_goi_y
                WHERE tai_khoan_id = ?
                ORDER BY diem DESC
                """;
        return jdbcTemplate.query(sql, ROW_MAPPER, taiKhoanId);
    }

    @Override
    public Optional<DiemGoiY> findByTaiKhoanIdAndTinId(UUID taiKhoanId, UUID tinId) {
        if (taiKhoanId == null || tinId == null) {
            return Optional.empty();
        }
        String sql = """
                SELECT tai_khoan_id, tin_id, diem, cap_nhat_luc, phien_ban_cong_thuc
                FROM se214.diem_goi_y
                WHERE tai_khoan_id = ? AND tin_id = ?
                """;
        List<DiemGoiY> list = jdbcTemplate.query(sql, ROW_MAPPER, taiKhoanId, tinId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }

    @Override
    public void save(DiemGoiY diemGoiY) {
        if (diemGoiY == null) {
            return;
        }
        saveAll(List.of(diemGoiY));
    }

    @Override
    public void saveAll(List<DiemGoiY> danhSachDiem) {
        if (danhSachDiem == null || danhSachDiem.isEmpty()) {
            return;
        }
        // PostgreSQL không cho ON CONFLICT cập nhật cùng khóa hai lần trong một câu.
        // Giữ giá trị cuối như khi gọi save tuần tự, kể cả khi khóa lặp qua biên lô.
        Map<KhoaDiem, DiemGoiY> lo = new LinkedHashMap<>();
        for (DiemGoiY d : danhSachDiem) {
            if (d == null) {
                continue;
            }
            lo.put(new KhoaDiem(d.taiKhoanId(), d.tinId()), d);
            if (lo.size() == KICH_THUOC_LO) {
                ghiLo(lo);
                lo.clear();
            }
        }
        if (!lo.isEmpty()) {
            ghiLo(lo);
        }
    }

    private void ghiLo(Map<KhoaDiem, DiemGoiY> lo) {
        String values = String.join(",", Collections.nCopies(lo.size(), "(?, ?, ?, ?, ?)"));
        List<Object> params = new ArrayList<>(5 * lo.size());
        for (DiemGoiY d : lo.values()) {
            params.add(d.taiKhoanId());
            params.add(d.tinId());
            params.add(d.diem());
            params.add(Timestamp.from(d.capNhatLuc()));
            params.add(d.phienBanCongThuc());
        }
        jdbcTemplate.update(UPSERT.formatted(values), params.toArray());
    }

    @Override
    public void deleteByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return;
        }
        String sql = "DELETE FROM se214.diem_goi_y WHERE tai_khoan_id = ?";
        jdbcTemplate.update(sql, taiKhoanId);
    }

    @Override
    public void danhDauCanTinhLai(UUID taiKhoanId, Instant thoiDiem) {
        if (taiKhoanId == null || thoiDiem == null) {
            return;
        }
        jdbcTemplate.update("""
                INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
                VALUES (?, 1, ?)
                ON CONFLICT (tai_khoan_id)
                DO UPDATE SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
                              cap_nhat_luc = EXCLUDED.cap_nhat_luc
                """, taiKhoanId, Timestamp.from(thoiDiem));
    }

    @Override
    public List<UUID> findTaiKhoanCanTinhLaiTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem) {
        if (tuThoiDiem == null || denThoiDiem == null) {
            return List.of();
        }
        return jdbcTemplate.query("""
                SELECT tai_khoan_id
                FROM se214.goi_y_tai_khoan_can_tinh
                WHERE cap_nhat_luc >= ? AND cap_nhat_luc <= ?
                """,
                (rs, rowNum) -> (UUID) rs.getObject("tai_khoan_id"),
                Timestamp.from(tuThoiDiem),
                Timestamp.from(denThoiDiem));
    }

    @Override
    public java.util.Map<UUID, Long> findTaiKhoanCanTinhLai() {
        java.util.Map<UUID, Long> result = new java.util.LinkedHashMap<>();
        jdbcTemplate.query("SELECT tai_khoan_id, phien_ban FROM se214.goi_y_tai_khoan_can_tinh", rs -> {
            UUID taiKhoanId = rs.getObject("tai_khoan_id", UUID.class);
            long phienBan = rs.getLong("phien_ban");
            if (taiKhoanId != null) {
                result.put(taiKhoanId, phienBan);
            }
        });
        return result;
    }

    @Override
    public void xacNhanDaTinhLai(java.util.Map<UUID, Long> daXuLyTheoPhienBan) {
        if (daXuLyTheoPhienBan == null || daXuLyTheoPhienBan.isEmpty()) {
            return;
        }
        String sql = "DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = ? AND phien_ban = ?";
        for (java.util.Map.Entry<UUID, Long> entry : daXuLyTheoPhienBan.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                jdbcTemplate.update(sql, entry.getKey(), entry.getValue());
            }
        }
    }

    @Override
    public List<UUID> findTinYeuThichByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        return jdbcTemplate.query(
                "SELECT tin_id FROM se214.yeu_thich_tin WHERE tai_khoan_id = ?",
                (rs, rowNum) -> (UUID) rs.getObject("tin_id"),
                taiKhoanId
        );
    }
}
