package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlLichSuXemRepository implements LichSuXemRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<LichSuXem> ROW_MAPPER = (rs, rowNum) -> {
        UUID id = (UUID) rs.getObject("id");
        UUID taiKhoanId = (UUID) rs.getObject("tai_khoan_id");
        UUID tinId = (UUID) rs.getObject("tin_id");
        Instant thoiDiemXem = rs.getTimestamp("thoi_diem_xem").toInstant();
        Date ngayXemDate = rs.getDate("ngay_xem");
        return new LichSuXem(
                id,
                taiKhoanId,
                tinId,
                thoiDiemXem,
                ngayXemDate != null ? ngayXemDate.toLocalDate() : null
        );
    };

    @Autowired
    public PostgreSqlLichSuXemRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public void save(LichSuXem lichSu) {
        if (lichSu == null) {
            return;
        }
        // TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam chỉ ghi một dòng
        String sql = """
                INSERT INTO se214.lich_su_xem (id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING
                """;
        jdbcTemplate.update(
                sql,
                lichSu.id(),
                lichSu.taiKhoanId(),
                lichSu.tinId(),
                Timestamp.from(lichSu.thoiDiemXem()),
                Date.valueOf(lichSu.ngayXem())
        );
    }

    @Override
    public List<LichSuXem> findByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        String sql = """
                SELECT id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem
                FROM se214.lich_su_xem
                WHERE tai_khoan_id = ?
                ORDER BY thoi_diem_xem DESC
                LIMIT 100
                """;
        return jdbcTemplate.query(sql, ROW_MAPPER, taiKhoanId);
    }

    @Override
    public List<UUID> findTaiKhoanCoTuongTacTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem) {
        if (tuThoiDiem == null || denThoiDiem == null) {
            return List.of();
        }
        String sql = """
                SELECT DISTINCT tai_khoan_id
                FROM se214.lich_su_xem
                WHERE thoi_diem_xem >= ? AND thoi_diem_xem <= ?
                """;
        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> (UUID) rs.getObject("tai_khoan_id"),
                Timestamp.from(tuThoiDiem),
                Timestamp.from(denThoiDiem)
        );
    }
}
