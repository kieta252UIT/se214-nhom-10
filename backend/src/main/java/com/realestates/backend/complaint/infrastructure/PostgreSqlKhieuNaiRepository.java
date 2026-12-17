package com.realestates.backend.complaint.infrastructure;

import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlKhieuNaiRepository implements KhieuNaiRepository {
    private final JdbcTemplate jdbc;

    public PostgreSqlKhieuNaiRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String COT_PHIEU = """
            p.*, g.loai, g.so_tien,
                   (SELECT count(*) FROM se214.anh_khieu_nai a WHERE a.khieu_nai_id = p.id) AS so_anh,
                   COALESCE((SELECT h.so_tien FROM se214.boi_hoan_dieu_chinh_vi b
                             JOIN se214.giao_dich_vi h ON h.id = b.giao_dich_vi_id
                             WHERE b.khieu_nai_id = p.id AND b.la_bu_thiet_hai
                               AND h.trang_thai = 'thanh_cong'), 0) AS da_bu
            """;
    private static final String NGUON = """
            FROM se214.khieu_nai_giao_dich p
            JOIN se214.giao_dich_vi g ON g.id = p.giao_dich_goc_id
            """;
    private static final String PHIEU = "SELECT " + COT_PHIEU + NGUON + " WHERE p.nguoi_gui_id = ? ";
    private static final String LOC = """
             AND (?::uuid IS NULL OR p.giao_dich_goc_id = ?) AND (?::text IS NULL OR p.trang_thai = ?)
            """;

    private static Phieu phieu(ResultSet rs, int row) throws SQLException {
        Timestamp quyetDinh = rs.getTimestamp("quyet_dinh_luc");
        return new Phieu(rs.getObject("id", UUID.class), rs.getObject("nguoi_gui_id", UUID.class),
                new GiaoDich(rs.getObject("giao_dich_goc_id", UUID.class), rs.getObject("vi_id", UUID.class),
                        rs.getString("loai"), rs.getLong("so_tien")),
                rs.getObject("phieu_truoc_id", UUID.class), rs.getString("ly_do"), rs.getString("can_cu_bo_sung"),
                rs.getString("ma_y_dinh"), rs.getString("du_lieu_bam"), rs.getTimestamp("tao_luc").toInstant(),
                rs.getString("trang_thai"), rs.getObject("nguoi_quyet_dinh_id", UUID.class),
                rs.getString("ly_do_quyet_dinh"), quyetDinh == null ? null : quyetDinh.toInstant(),
                rs.getLong("da_bu"), rs.getInt("so_anh"));
    }

    @Override
    public Optional<GiaoDich> giaoDichCua(UUID chu, UUID id) {
        return jdbc.query("""
                SELECT g.vi_id, g.loai, g.so_tien FROM se214.giao_dich_vi g
                JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                WHERE v.tai_khoan_id = ? AND g.id = ?
                """, (rs, n) -> new GiaoDich(id, rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)),
                chu, id).stream().findFirst();
    }

    @Override
    public Optional<Phieu> timPhieu(UUID chu, UUID id) {
        return jdbc.query(PHIEU + " AND p.id = ?", PostgreSqlKhieuNaiRepository::phieu, chu, id).stream().findFirst();
    }

    @Override
    public Optional<UUID> chuPhieu(UUID id) {
        return jdbc.query("SELECT nguoi_gui_id FROM se214.khieu_nai_giao_dich WHERE id=?",
                (rs, n) -> rs.getObject(1, UUID.class), id).stream().findFirst();
    }

    @Override
    public TrangQuanTri trangQuanTri(String trangThai, String tuKhoa, long boQua, int gioiHan) {
        String loc = NGUON + """
                JOIN se214.tai_khoan t ON t.id = p.nguoi_gui_id
                WHERE (?::text IS NULL OR p.trang_thai = ?)
                  AND (strpos(p.id::text, lower(?)) > 0 OR strpos(lower(t.email), lower(?)) > 0
                       OR strpos(lower(p.ly_do), lower(?)) > 0)
                """;
        var dong = jdbc.query("SELECT t.email, " + COT_PHIEU + loc + " ORDER BY p.tao_luc DESC, p.id LIMIT ? OFFSET ?",
                (rs, n) -> new DongQuanTri(phieu(rs, n), rs.getString("email")),
                trangThai, trangThai, tuKhoa, tuKhoa, tuKhoa, gioiHan, boQua);
        long tong = jdbc.queryForObject("SELECT count(*) " + loc, Long.class,
                trangThai, trangThai, tuKhoa, tuKhoa, tuKhoa);
        return new TrangQuanTri(dong, tong);
    }

    @Override
    public Optional<PhatLai> phatLaiQuyetDinh(UUID admin, String maYDinh) {
        // V16 giữ khóa và băm trên phiếu. Audit lưu kết quả bất biến kể cả từ chối không có bút toán.
        return jdbc.query("""
                SELECT p.du_lieu_bam_quyet_dinh, n.du_lieu_truoc_sau -> 'sau' AS ket_qua
                FROM se214.khieu_nai_giao_dich p
                LEFT JOIN se214.nhat_ky_kiem_toan n ON n.nguoi_thuc_hien_id = p.nguoi_quyet_dinh_id
                    AND n.tai_khoan_muc_tieu_id = p.nguoi_gui_id
                    AND n.hanh_dong IN ('chap_thuan_khieu_nai','tu_choi_khieu_nai')
                    AND n.du_lieu_truoc_sau -> 'sau' ->> 'phieuId' = p.id::text
                WHERE p.nguoi_quyet_dinh_id=? AND p.ma_y_dinh_quyet_dinh=?
                """, (rs, n) -> new PhatLai(rs.getString(1), rs.getString(2)), admin, maYDinh).stream().findFirst();
    }

    @Override
    public Optional<Phieu> khoaPhieu(UUID chu, UUID id) {
        return jdbc.query(PHIEU + " AND p.id = ? FOR UPDATE OF p", PostgreSqlKhieuNaiRepository::phieu,
                chu, id).stream().findFirst();
    }

    @Override
    public void ghiQuyetDinh(Phieu p, QuyetDinh q) {
        int soDong = jdbc.update("""
                UPDATE se214.khieu_nai_giao_dich SET trang_thai=?, nguoi_quyet_dinh_id=?, ly_do_quyet_dinh=?,
                    ma_y_dinh_quyet_dinh=?, du_lieu_bam_quyet_dinh=?, quyet_dinh_luc=?
                WHERE id=? AND trang_thai='cho_giai_quyet'
                """, q.trangThai(), q.admin(), q.lyDo(), q.maYDinh(), q.bam(), Timestamp.from(q.luc()), p.id());
        if (soDong != 1) {
            throw new IllegalStateException("Không cập nhật được phiếu đã khóa.");
        }
    }

    @Override
    public Optional<Phieu> phatLaiPhieu(UUID chu, String maYDinh) {
        return jdbc.query(PHIEU + " AND p.ma_y_dinh = ?", PostgreSqlKhieuNaiRepository::phieu,
                chu, maYDinh).stream().findFirst();
    }

    @Override
    public List<Phieu> danhSach(BoLoc loc, long boQua, int gioiHan) {
        return jdbc.query(PHIEU + LOC + " ORDER BY p.tao_luc DESC, p.id LIMIT ? OFFSET ?",
                PostgreSqlKhieuNaiRepository::phieu, loc.chu(), loc.goc(), loc.goc(), loc.trangThai(),
                loc.trangThai(), gioiHan, boQua);
    }

    @Override
    public long dem(BoLoc loc) {
        return jdbc.queryForObject("SELECT count(*) FROM se214.khieu_nai_giao_dich p WHERE p.nguoi_gui_id = ?" + LOC,
                Long.class, loc.chu(), loc.goc(), loc.goc(), loc.trangThai(), loc.trangThai());
    }

    @Override
    public List<Phieu> khoaPhieuCungGoc(UUID chu, UUID goc) {
        // Chỉ khóa phiếu [8a]. Giao dịch ví là sổ chỉ ghi thêm.
        return jdbc.query(PHIEU + " AND p.giao_dich_goc_id = ? ORDER BY p.id FOR UPDATE OF p",
                PostgreSqlKhieuNaiRepository::phieu, chu, goc);
    }

    @Override
    public void taoVaGanAnh(Phieu p, List<UUID> ids, Clock clock) {
        jdbc.update("""
                INSERT INTO se214.khieu_nai_giao_dich
                    (id, nguoi_gui_id, vi_id, giao_dich_goc_id, phieu_truoc_id, ly_do, can_cu_bo_sung,
                     ma_y_dinh, du_lieu_bam, tao_luc)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, p.id(), p.chu(), p.goc().vi(), p.goc().id(), p.truoc(), p.lyDo(), p.canCu(),
                p.maYDinh(), p.bam(), Timestamp.from(p.taoLuc()));
        String thamSo = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Anh> anh = jdbc.query("SELECT * FROM se214.anh_khieu_nai WHERE id IN (" + thamSo
                + ") ORDER BY id FOR UPDATE", PostgreSqlKhieuNaiRepository::anh, ids.toArray());
        Instant moc = clock.instant();
        if (anh.size() != ids.size() || anh.stream().anyMatch(a -> !a.chu().equals(p.chu()) || !a.conTam(moc))) {
            throw LoiKhieuNai.anhKhongHopLe();
        }
        // Khóa theo UUID, hiển thị theo đúng thứ tự người dùng gửi.
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("""
                    UPDATE se214.anh_khieu_nai SET trang_thai = 'da_gan', khieu_nai_id = ?, thu_tu = ?
                    WHERE id = ?
                    """, p.id(), i + 1, ids.get(i));
        }
    }

    private static Anh anh(ResultSet rs, int row) throws SQLException {
        return new Anh(rs.getObject("id", UUID.class), rs.getObject("nguoi_tai_id", UUID.class),
                rs.getString("khoa_tep"), rs.getString("ten_tep_goc"), rs.getString("mime_type"),
                rs.getLong("kich_thuoc_byte"), rs.getString("sha256"), rs.getString("ma_y_dinh"),
                rs.getTimestamp("tao_luc").toInstant(), rs.getString("trang_thai"));
    }

    @Override
    public List<Anh> anhCuaPhieu(UUID id) {
        return jdbc.query("SELECT * FROM se214.anh_khieu_nai WHERE khieu_nai_id = ? ORDER BY thu_tu",
                PostgreSqlKhieuNaiRepository::anh, id);
    }

    @Override
    public Optional<Anh> timAnh(UUID id) {
        return jdbc.query("SELECT * FROM se214.anh_khieu_nai WHERE id = ?",
                PostgreSqlKhieuNaiRepository::anh, id).stream().findFirst();
    }

    @Override
    public Optional<Anh> phatLaiAnh(UUID chu, String maYDinh) {
        return jdbc.query("SELECT * FROM se214.anh_khieu_nai WHERE nguoi_tai_id = ? AND ma_y_dinh = ?",
                PostgreSqlKhieuNaiRepository::anh, chu, maYDinh).stream().findFirst();
    }

    private static final String THEM_ANH = """
            INSERT INTO se214.anh_khieu_nai
                (id, nguoi_tai_id, khoa_tep, ten_tep_goc, mime_type, kich_thuoc_byte, sha256, ma_y_dinh, tao_luc, trang_thai)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    @Override
    public void themAnh(Anh a) {
        jdbc.update(THEM_ANH, a.id(), a.chu(), a.khoaTep(), a.ten(), a.mime(), a.kichThuoc(),
                a.sha256(), a.maYDinh(), Timestamp.from(a.taoLuc()), "cho_tai");
    }

    @Override
    public boolean xacNhan(UUID id, Instant hanDuoi) {
        return jdbc.update("""
                UPDATE se214.anh_khieu_nai SET trang_thai = 'tam'
                WHERE id = ? AND trang_thai = 'cho_tai' AND tao_luc > ?
                """, id, Timestamp.from(hanDuoi)) == 1;
    }

    @Override
    public Optional<TepChoDon> choDonSauLoi(Anh a, Instant taoLucDon, boolean daLuu) {
        // Nếu worker vừa dọn trước khi PUT kết thúc, tạo lại hàng giữ khóa tệp.
        // Đổi id để DELETE cũ của worker không xóa nhầm hàng chờ mới. Không đụng ảnh TX2 đã commit.
        Anh don = a.choDon(UUID.randomUUID(), taoLucDon, daLuu);
        return jdbc.query(THEM_ANH + """
                ON CONFLICT (khoa_tep) DO UPDATE
                SET id = EXCLUDED.id, trang_thai = 'cho_don',
                    ma_y_dinh = CASE WHEN anh_khieu_nai.trang_thai = 'cho_don'
                                         AND length(anh_khieu_nai.ma_y_dinh) > 128
                                         AND starts_with(anh_khieu_nai.ma_y_dinh, ?)
                                    THEN anh_khieu_nai.ma_y_dinh ELSE EXCLUDED.ma_y_dinh END,
                    tao_luc = EXCLUDED.tao_luc
                WHERE anh_khieu_nai.trang_thai IN ('cho_tai','cho_don')
                RETURNING id, khoa_tep, tao_luc, ma_y_dinh
                """, PostgreSqlKhieuNaiRepository::tepChoDon,
                don.id(), a.chu(), a.khoaTep(), a.ten(), a.mime(), a.kichThuoc(), a.sha256(),
                don.maYDinh(), Timestamp.from(taoLucDon), "cho_don", TIEN_TO_DA_LUU).stream().findFirst();
    }

    private static TepChoDon tepChoDon(ResultSet rs, int row) throws SQLException {
        return new TepChoDon(rs.getObject("id", UUID.class), rs.getString("khoa_tep"),
                rs.getTimestamp("tao_luc").toInstant(), KhieuNaiRepository.maDonDaLuu(rs.getString("ma_y_dinh")));
    }

    @Override
    public void danhDauQuaHan(Instant hanDuoi) {
        jdbc.update("""
                UPDATE se214.anh_khieu_nai SET trang_thai = 'cho_don',
                    ma_y_dinh = concat(CASE WHEN trang_thai = 'tam' THEN ? ELSE 'don:' END,
                                       nguoi_tai_id, ':', sha256, ':', id)
                WHERE trang_thai IN ('tam','cho_tai') AND khieu_nai_id IS NULL AND tao_luc <= ?
                """, TIEN_TO_DA_LUU, Timestamp.from(hanDuoi));
    }

    @Override
    public List<TepChoDon> choDon(int gioiHan, int boQua) {
        return jdbc.query("""
                SELECT id, khoa_tep, tao_luc, ma_y_dinh FROM se214.anh_khieu_nai WHERE trang_thai = 'cho_don'
                ORDER BY tao_luc, id LIMIT ? OFFSET ?
                """, PostgreSqlKhieuNaiRepository::tepChoDon, gioiHan, boQua);
    }

    @Override
    public void xoaHangChoDon(UUID id) {
        jdbc.update("DELETE FROM se214.anh_khieu_nai WHERE id = ? AND trang_thai = 'cho_don'", id);
    }
}
