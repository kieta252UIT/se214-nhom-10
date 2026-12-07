package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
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
import org.springframework.transaction.annotation.Transactional;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlLichSuXemRepository implements LichSuXemRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<LichSuXem> ROW_MAPPER = (rs, rowNum) -> {
        Date ngayXemSql = rs.getDate("ngay_xem");
        return new LichSuXem(
                (UUID) rs.getObject("id"),
                (UUID) rs.getObject("tai_khoan_id"),
                (UUID) rs.getObject("tin_id"),
                rs.getTimestamp("thoi_diem_xem").toInstant(),
                ngayXemSql != null ? ngayXemSql.toLocalDate() : null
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
        // TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong 1 ngày theo giờ VN chỉ ghi 1 dòng
        String sql = """
                INSERT INTO se214.lich_su_xem (id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING
                """;
        int insertedRows = jdbcTemplate.update(
                sql,
                lichSu.id(),
                lichSu.taiKhoanId(),
                lichSu.tinId(),
                Timestamp.from(lichSu.thoiDiemXem()),
                Date.valueOf(lichSu.ngayXem())
        );
        if (insertedRows > 0) {
            jdbcTemplate.update(
                    """
                    INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
                    VALUES (?, 1, ?)
                    ON CONFLICT (tai_khoan_id)
                    DO UPDATE SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
                                  cap_nhat_luc = EXCLUDED.cap_nhat_luc
                    """,
                    lichSu.taiKhoanId(),
                    Timestamp.from(lichSu.thoiDiemXem())
            );
        }
    }

    @Override
    public Optional<UUID> findChuTinId(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        List<UUID> owners = jdbcTemplate.query(
                "SELECT chu_id FROM se214.tin_bat_dong_san WHERE id = ?",
                (rs, rowNum) -> rs.getObject(1, UUID.class),
                tinId
        );
        return owners.isEmpty() ? Optional.empty() : Optional.ofNullable(owners.getFirst());
    }

    @Override
    @Transactional
    public boolean saveIfTinCongKhai(LichSuXem lichSu) {
        if (lichSu == null || lichSu.tinId() == null) {
            return false;
        }
        Optional<UUID> chuTinIdOpt = findChuTinId(lichSu.tinId());
        if (chuTinIdOpt.isEmpty()) {
            return false;
        }
        UUID chuTinId = chuTinIdOpt.get();
        List<UUID> orderedAccountIds = MaTranQuyenSprint2.sapXepThuTuKhoaUuid(
                List.of(lichSu.taiKhoanId(), chuTinId)
        );
        String chuTrangThai = null;
        for (UUID accountId : orderedAccountIds) {
            List<String> states = jdbcTemplate.query(
                    "SELECT trang_thai FROM se214.tai_khoan WHERE id = ? FOR UPDATE",
                    (rs, rowNum) -> rs.getString(1),
                    accountId
            );
            if (accountId.equals(chuTinId) && !states.isEmpty()) {
                chuTrangThai = states.getFirst();
            }
        }
        if (!"hoat_dong".equals(chuTrangThai)) {
            return false;
        }
        List<UUID> tinHopLe = jdbcTemplate.query("""
                SELECT id FROM se214.tin_bat_dong_san
                WHERE id = ? AND chu_id = ? AND trang_thai = 'da_duyet'
                FOR UPDATE
                """, (rs, rowNum) -> rs.getObject(1, UUID.class), lichSu.tinId(), chuTinId);
        if (tinHopLe.isEmpty()) {
            return false;
        }
        save(lichSu);
        return true;
    }

    @Override
    public boolean saveIfTinCongKhai(LichSuXem lichSu, Map<UUID, TaiKhoan> lockedAccounts) {
        if (lichSu == null || lichSu.tinId() == null) {
            return false;
        }
        if (lockedAccounts == null) {
            return saveIfTinCongKhai(lichSu);
        }
        List<TinTrangThai> rows = jdbcTemplate.query("""
                SELECT chu_id, trang_thai
                FROM se214.tin_bat_dong_san
                WHERE id = ?
                FOR UPDATE
                """, (rs, rowNum) -> new TinTrangThai(
                rs.getObject("chu_id", UUID.class),
                rs.getString("trang_thai")
        ), lichSu.tinId());
        if (rows.isEmpty()) {
            return false;
        }
        TinTrangThai tin = rows.getFirst();
        if (!"da_duyet".equals(tin.trangThai())) {
            return false;
        }
        TaiKhoan chuTin = lockedAccounts.get(tin.chuId());
        if (chuTin == null) {
            throw new ChuTinChuaDuocKhoaException(tin.chuId());
        }
        if (chuTin.getTrangThai() != TrangThaiTaiKhoan.HOAT_DONG) {
            return false;
        }
        save(lichSu);
        return true;
    }

    private record TinTrangThai(UUID chuId, String trangThai) {}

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
    public List<LichSuXem> findByTaiKhoanIdTrongKhoang(UUID taiKhoanId, Instant tuThoiDiem, Instant denThoiDiem) {
        if (taiKhoanId == null || tuThoiDiem == null || denThoiDiem == null) {
            return List.of();
        }
        String sql = """
                SELECT id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem
                FROM se214.lich_su_xem
                WHERE tai_khoan_id = ?
                  AND thoi_diem_xem >= ?
                  AND thoi_diem_xem <= ?
                ORDER BY thoi_diem_xem DESC
                """;
        return jdbcTemplate.query(
                sql,
                ROW_MAPPER,
                taiKhoanId,
                Timestamp.from(tuThoiDiem),
                Timestamp.from(denThoiDiem)
        );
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

    @Override
    public List<UUID> findTaiKhoanCoTuongTacHetHan30Ngay(Instant tuThoiDiemHetHan, Instant denThoiDiemHetHan) {
        if (tuThoiDiemHetHan == null || denThoiDiemHetHan == null) {
            return List.of();
        }
        String sql = """
                SELECT DISTINCT tai_khoan_id
                FROM se214.lich_su_xem
                WHERE thoi_diem_xem >= ? AND thoi_diem_xem < ?
                """;
        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> (UUID) rs.getObject("tai_khoan_id"),
                Timestamp.from(tuThoiDiemHetHan),
                Timestamp.from(denThoiDiemHetHan)
        );
    }

    @Override
    public Map<UUID, Instant> findMaxThoiDiemXemTruoc(Instant mocHetHan) {
        if (mocHetHan == null) {
            return Map.of();
        }
        Map<UUID, Instant> result = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT tai_khoan_id, MAX(thoi_diem_xem) AS max_thoi_diem
                FROM se214.lich_su_xem
                WHERE thoi_diem_xem < ?
                GROUP BY tai_khoan_id
                """, rs -> {
            UUID taiKhoanId = rs.getObject("tai_khoan_id", UUID.class);
            Timestamp maxTs = rs.getTimestamp("max_thoi_diem");
            if (taiKhoanId != null && maxTs != null) {
                result.put(taiKhoanId, maxTs.toInstant());
            }
        }, Timestamp.from(mocHetHan));
        return result;
    }

    @Override
    public Map<UUID, Long> findTaiKhoanCanTinhDiem() {
        Map<UUID, Long> result = new LinkedHashMap<>();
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
    public void xacNhanDaTinhDiem(Map<UUID, Long> daXuLyTheoPhienBan) {
        if (daXuLyTheoPhienBan == null || daXuLyTheoPhienBan.isEmpty()) {
            return;
        }
        String sql = "DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = ? AND phien_ban = ?";
        for (Map.Entry<UUID, Long> entry : daXuLyTheoPhienBan.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                jdbcTemplate.update(sql, entry.getKey(), entry.getValue());
            }
        }
    }
}
