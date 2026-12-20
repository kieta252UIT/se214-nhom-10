package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.YDinhTaoTaiKhoanRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlYDinhTaoTaiKhoanRepository implements YDinhTaoTaiKhoanRepository {
    private static final String SELECT = """
            SELECT id, tai_khoan_id, ma_y_dinh, du_lieu_bam, lease_id, lease_den_luc, provider_user_id, ket_qua_json
            FROM se214.yeu_cau_ghi WHERE loai_thao_tac = 'tao_tai_khoan_quan_tri'
            """;
    private static final RowMapper<YDinh> MAP = (rs, i) -> {
        Timestamp hetHan = rs.getTimestamp("lease_den_luc");
        return new YDinh(rs.getObject("id", UUID.class), rs.getObject("tai_khoan_id", UUID.class),
                rs.getString("ma_y_dinh"), rs.getString("du_lieu_bam"), rs.getObject("lease_id", UUID.class),
                hetHan == null ? null : hetHan.toInstant(), rs.getObject("provider_user_id", UUID.class),
                rs.getString("ket_qua_json"));
    };

    private final JdbcTemplate jdbc;

    public PostgreSqlYDinhTaoTaiKhoanRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<YDinh> khoa(UUID adminId, String key) {
        // Bản ghi hoàn tất chỉ đọc. Quyền khóa/cập nhật được giới hạn trên view ở V20.
        return jdbc.query("""
                SELECT * FROM se214.yeu_cau_tao_tai_khoan_mo
                WHERE tai_khoan_id = ? AND ma_y_dinh = ? FOR UPDATE
                """, MAP, adminId, key).stream().findFirst().or(() ->
                jdbc.query(SELECT + " AND tai_khoan_id = ? AND ma_y_dinh = ? AND trang_thai_xu_ly = 'hoan_tat'",
                        MAP, adminId, key).stream().findFirst());
    }

    @Override
    public void them(YDinh y, Instant now) {
        jdbc.update("""
                INSERT INTO se214.yeu_cau_ghi (id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam,
                        trang_thai_xu_ly, lease_id, lease_den_luc, tao_luc)
                VALUES (?, ?, 'tao_tai_khoan_quan_tri', ?, ?, 'dang_xu_ly', ?, ?, ?)
                """, y.id(), y.adminId(), y.key(), y.hash(), y.lease(), Timestamp.from(y.hetHan()), Timestamp.from(now));
    }

    @Override
    public boolean tiepQuan(UUID id, UUID leaseCu, UUID leaseMoi, Instant hetHan) {
        return jdbc.update("""
                UPDATE se214.yeu_cau_tao_tai_khoan_mo SET lease_id = ?, lease_den_luc = ?
                WHERE id = ? AND lease_id = ? AND trang_thai_xu_ly = 'dang_xu_ly'
                """, leaseMoi, Timestamp.from(hetHan), id, leaseCu) == 1;
    }

    @Override
    public boolean ketThuc(YDinh y, UUID providerId, String snapshot) {
        return jdbc.update("""
                UPDATE se214.yeu_cau_tao_tai_khoan_mo SET trang_thai_xu_ly = ?, provider_user_id = ?,
                       ket_qua_json = CAST(? AS jsonb), lease_id = NULL, lease_den_luc = NULL
                WHERE id = ? AND lease_id = ? AND trang_thai_xu_ly = 'dang_xu_ly'
                """, snapshot == null ? "can_thu_hoi_provider" : "hoan_tat",
                providerId, snapshot, y.id(), y.lease()) == 1;
    }

    @Override
    public void huy(UUID id, UUID lease) {
        jdbc.update("""
                DELETE FROM se214.yeu_cau_tao_tai_khoan_mo WHERE id = ? AND lease_id = ? AND trang_thai_xu_ly = 'dang_xu_ly'
                """, id, lease);
    }

    @Override
    public List<YDinh> choThuHoi() {
        return jdbc.query(SELECT + " AND trang_thai_xu_ly = 'can_thu_hoi_provider' ORDER BY tao_luc LIMIT 25", MAP);
    }

    @Override
    public void daThuHoi(UUID id, UUID providerId) {
        jdbc.update("""
                DELETE FROM se214.yeu_cau_tao_tai_khoan_mo WHERE id = ? AND provider_user_id = ?
                  AND trang_thai_xu_ly = 'can_thu_hoi_provider'
                """, id, providerId);
    }
}
