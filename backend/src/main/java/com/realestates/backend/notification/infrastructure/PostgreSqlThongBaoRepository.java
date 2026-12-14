package com.realestates.backend.notification.infrastructure;

import com.realestates.backend.notification.domain.ThongBaoRepository;
import com.realestates.backend.notification.dto.ThongBao;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlThongBaoRepository implements ThongBaoRepository {

    private final JdbcTemplate jdbc;

    public PostgreSqlThongBaoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<ThongBao> docCuaNguoiNhan(UUID nguoiNhanId, int offset, int limit) {
        return jdbc.query("""
                SELECT id, bao_cao_id, loai_thong_bao, tieu_de, noi_dung, da_doc, tao_luc
                FROM se214.thong_bao
                WHERE nguoi_nhan_id = ?
                ORDER BY tao_luc DESC, id ASC
                LIMIT ? OFFSET ?
                """, (rs, row) -> new ThongBao(
                rs.getObject("id", UUID.class), rs.getObject("bao_cao_id", UUID.class),
                rs.getString("loai_thong_bao"), rs.getString("tieu_de"), rs.getString("noi_dung"),
                rs.getBoolean("da_doc"), rs.getTimestamp("tao_luc").toInstant()), nguoiNhanId, limit, offset);
    }
}
