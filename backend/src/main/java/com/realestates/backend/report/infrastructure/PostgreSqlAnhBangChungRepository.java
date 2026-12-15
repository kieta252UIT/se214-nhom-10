package com.realestates.backend.report.infrastructure;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2.AnhBangChungBaoCaoTruyCap;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlAnhBangChungRepository implements AnhBangChungRepository {

    private static final Logger log = LoggerFactory.getLogger(PostgreSqlAnhBangChungRepository.class);

    private final JdbcTemplate jdbc;

    public PostgreSqlAnhBangChungRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void ghiAnhChoTai(AnhTam anh) {
        jdbc.update("""
                INSERT INTO se214.anh_bang_chung
                    (id, nguoi_tai_id, khoa_tep_goc, mime_type, kich_thuoc_byte, trang_thai)
                VALUES (?, ?, ?, ?, ?, 'cho_tai')
                """, anh.id(), anh.nguoiTaiId(), anh.khoaTep(), anh.mimeType(), anh.kichThuocByte());
    }

    @Override
    public boolean xacNhanDaTai(UUID id) {
        return jdbc.update(
                "UPDATE se214.anh_bang_chung SET trang_thai = 'tam' WHERE id = ? AND trang_thai = 'cho_tai'", id) == 1;
    }

    @Override
    public KetQuaBoAnh boAnhChoTai(AnhTam anh) {
        int daDoi = jdbc.update(
                "UPDATE se214.anh_bang_chung SET trang_thai = 'cho_don' WHERE id = ? AND trang_thai = 'cho_tai'",
                anh.id());
        if (daDoi == 1) {
            return new KetQuaBoAnh(true, Optional.of(anh.id()));
        }
        Integer dangDung = jdbc.queryForObject(
                "SELECT COUNT(*) FROM se214.anh_bang_chung WHERE id = ? AND trang_thai IN ('tam', 'da_gan')",
                Integer.class, anh.id());
        if (dangDung == null || dangDung != 0) {
            return new KetQuaBoAnh(false, Optional.empty());
        }
        // Tệp chắc chắn không còn được dùng. Ghi hàng chờ dọn thất bại thì vẫn trả "được xóa" để xóa bù thử một lần.
        UUID choDonId = UUID.randomUUID();
        try {
            jdbc.update("""
                    INSERT INTO se214.anh_bang_chung
                        (id, nguoi_tai_id, khoa_tep_goc, mime_type, kich_thuoc_byte, trang_thai)
                    VALUES (?, ?, ?, ?, ?, 'cho_don')
                    """, choDonId, anh.nguoiTaiId(), anh.khoaTep(), anh.mimeType(), anh.kichThuocByte());
            return new KetQuaBoAnh(true, Optional.of(choDonId));
        } catch (RuntimeException ex) {
            log.warn("Không ghi được hàng chờ dọn cho ảnh bằng chứng {}", anh.khoaTep(), ex);
            return new KetQuaBoAnh(true, Optional.empty());
        }
    }

    @Override
    public void danhDauAnhQuaHanChoDon(Instant mocHetHan) {
        // Ảnh đang được gắn bị khóa hàng; sau khi gắn xong nó không còn là 'tam' nên không bị đánh dấu.
        jdbc.update("""
                UPDATE se214.anh_bang_chung SET trang_thai = 'cho_don'
                WHERE trang_thai IN ('tam', 'cho_tai') AND bao_cao_id IS NULL AND tao_luc <= ?
                """, Timestamp.from(mocHetHan));
    }

    @Override
    public List<AnhChoDon> layAnhChoDon(int gioiHan, int boQua) {
        return jdbc.query("""
                SELECT id, khoa_tep_goc FROM se214.anh_bang_chung
                WHERE trang_thai = 'cho_don' ORDER BY tao_luc, id LIMIT ? OFFSET ?
                """, (rs, row) -> new AnhChoDon(rs.getObject("id", UUID.class), rs.getString("khoa_tep_goc")), gioiHan, boQua);
    }

    @Override
    public void xoaAnhChoDon(UUID id) {
        jdbc.update("DELETE FROM se214.anh_bang_chung WHERE id = ? AND trang_thai = 'cho_don'", id);
    }

    @Override
    public Optional<AnhDeDoc> timAnhDeDoc(UUID id) {
        return jdbc.query("""
                SELECT a.trang_thai, a.nguoi_tai_id, a.bao_cao_id, a.khoa_tep_goc, a.mime_type,
                       t.chu_id,
                       EXISTS (
                           SELECT 1 FROM se214.yeu_cau_khoa_tai_khoan p
                           WHERE b.trang_thai = 'da_xac_nhan'
                             AND p.tai_khoan_bi_de_xuat_id = t.chu_id
                             AND jsonb_typeof(p.snapshot_can_cu -> 'baoCaoIds') = 'array'
                             AND jsonb_exists(p.snapshot_can_cu -> 'baoCaoIds', b.id::text)
                       ) AS thuoc_can_cu
                FROM se214.anh_bang_chung a
                LEFT JOIN se214.bao_cao_vi_pham b ON b.id = a.bao_cao_id AND b.nguoi_gui_id = a.nguoi_tai_id
                LEFT JOIN se214.tin_bat_dong_san t ON t.id = b.tin_id
                WHERE a.id = ?
                """, (rs, row) -> new AnhDeDoc(
                new AnhBangChungBaoCaoTruyCap(rs.getString("trang_thai"),
                        rs.getObject("nguoi_tai_id", UUID.class), rs.getObject("bao_cao_id", UUID.class),
                        rs.getObject("chu_id", UUID.class), rs.getBoolean("thuoc_can_cu")),
                rs.getString("khoa_tep_goc"), rs.getString("mime_type")), id).stream().findFirst();
    }
}
