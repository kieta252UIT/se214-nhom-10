package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlLichSuXemRepository implements LichSuXemRepository {

    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;

    private static final RowMapper<LichSuXem> ROW_MAPPER = (rs, rowNum) -> new LichSuXem(
            (UUID) rs.getObject("id"),
            (UUID) rs.getObject("tai_khoan_id"),
            (UUID) rs.getObject("tin_id"),
            rs.getTimestamp("thoi_diem_xem").toInstant()
    );

    public PostgreSqlLichSuXemRepository(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, null);
    }

    @Autowired
    public PostgreSqlLichSuXemRepository(
            JdbcTemplate jdbcTemplate,
            @Autowired(required = false) PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
        this.transactionManager = transactionManager;
    }

    @Override
    public void save(LichSuXem lichSu) {
        if (lichSu == null) {
            return;
        }
        String sql = """
                INSERT INTO se214.lich_su_xem (id, tai_khoan_id, tin_id, thoi_diem_xem)
                VALUES (?, ?, ?, ?)
                """;
        jdbcTemplate.update(
                sql,
                lichSu.id(),
                lichSu.taiKhoanId(),
                lichSu.tinId(),
                Timestamp.from(lichSu.thoiDiemXem())
        );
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
    public <T> T thucThiTrongGiaoDichKhoaTaiKhoanTheoThuTuUuid(
            List<UUID> accountIds,
            Function<Map<UUID, String>, T> action
    ) {
        if (transactionManager == null) {
            return action.apply(null);
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        return template.execute(status -> {
            Map<UUID, String> lockedStates = lockAccountsInUuidOrder(accountIds);
            return action.apply(lockedStates);
        });
    }

    private Map<UUID, String> lockAccountsInUuidOrder(List<UUID> accountIds) {
        Map<UUID, String> lockedStates = new HashMap<>();
        if (accountIds == null || accountIds.isEmpty()) {
            return lockedStates;
        }
        List<UUID> ordered = accountIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
        for (UUID accountId : ordered) {
            List<String> states = jdbcTemplate.query(
                    "SELECT trang_thai FROM se214.tai_khoan WHERE id = ? FOR UPDATE",
                    (rs, rowNum) -> rs.getString(1),
                    accountId
            );
            if (!states.isEmpty()) {
                lockedStates.put(accountId, states.getFirst());
            }
        }
        return lockedStates;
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
        // Khóa tài khoản người xem và chủ tin theo thứ tự UUID trước khi khóa tin
        Map<UUID, String> lockedStates = lockAccountsInUuidOrder(List.of(lichSu.taiKhoanId(), chuTinId));
        if (!"hoat_dong".equals(lockedStates.get(chuTinId))) {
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
    @Transactional
    public boolean saveIfTinCongKhai(LichSuXem lichSu, Map<UUID, String> lockedAccountStates) {
        if (lichSu == null || lichSu.tinId() == null) {
            return false;
        }
        if (lockedAccountStates == null) {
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
        String chuTrangThai = lockedAccountStates.get(tin.chuId());
        if (chuTrangThai == null) {
            throw new ChuTinChuaDuocKhoaException(tin.chuId());
        }
        if (!"hoat_dong".equals(chuTrangThai)) {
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
                SELECT id, tai_khoan_id, tin_id, thoi_diem_xem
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
