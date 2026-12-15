package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.DoiSoatRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlDoiSoatRepository implements DoiSoatRepository {

    private static final String COT_PHIEN = """
            p.id, p.loai_chay, p.nguoi_chay_id, p.ma_y_dinh, p.du_lieu_bam, p.tu_luc, p.den_luc, p.ghi_chu,
            p.ma_nguon_cong, p.la_mo_phong, p.trang_thai_xu_ly, p.moc_chot, p.trang_thai, p.trang_thai_nguon_cong,
            p.ly_do_thieu_nguon, p.checksum_nguon_cong, p.tong_so_du_dau_ky_vnd, p.tong_nap_trong_ky_vnd,
            p.tong_hoan_trong_ky_vnd, p.tong_dieu_chinh_rong_vnd, p.tong_mua_goi_trong_ky_vnd,
            p.tong_so_du_cuoi_ky_vnd, p.tong_thu_cong_vnd, p.tao_luc, p.hoan_tat_luc, p.nguon_cong_json,
            p.nguon_cong_csv,
            (SELECT count(*) FROM se214.sai_lech_doi_soat s WHERE s.phien_id = p.id) AS so_dong_sai_lech""";

    private static final RowMapper<PhienDoiSoat> PHIEN = (rs, i) -> new PhienDoiSoat(
            uuid(rs, "id"), rs.getString("loai_chay"), uuid(rs, "nguoi_chay_id"), rs.getString("ma_y_dinh"),
            rs.getString("du_lieu_bam"), instant(rs, "tu_luc"), instant(rs, "den_luc"), rs.getString("ghi_chu"),
            rs.getString("ma_nguon_cong"), rs.getBoolean("la_mo_phong"), rs.getString("trang_thai_xu_ly"),
            instant(rs, "moc_chot"), rs.getString("trang_thai"), rs.getString("trang_thai_nguon_cong"),
            rs.getString("ly_do_thieu_nguon"), rs.getString("checksum_nguon_cong"),
            soHoacNull(rs, "tong_so_du_dau_ky_vnd"), soHoacNull(rs, "tong_nap_trong_ky_vnd"),
            soHoacNull(rs, "tong_hoan_trong_ky_vnd"), soHoacNull(rs, "tong_dieu_chinh_rong_vnd"),
            soHoacNull(rs, "tong_mua_goi_trong_ky_vnd"), soHoacNull(rs, "tong_so_du_cuoi_ky_vnd"),
            soHoacNull(rs, "tong_thu_cong_vnd"), instant(rs, "tao_luc"), instant(rs, "hoan_tat_luc"),
            rs.getString("nguon_cong_json"), rs.getString("nguon_cong_csv"), rs.getInt("so_dong_sai_lech"));

    private static final RowMapper<ButToanNap> NAP = (rs, i) -> new ButToanNap(
            uuid(rs, "id"), uuid(rs, "tai_khoan_id"), rs.getString("ma_thu_tien_cong"), rs.getLong("so_tien"));

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate ghi;
    private final TransactionTemplate docNhatQuan;

    public PostgreSqlDoiSoatRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
        DataSourceTransactionManager tm = new DataSourceTransactionManager(
                Objects.requireNonNull(jdbcTemplate.getDataSource(), "dataSource không được null"));
        this.ghi = new TransactionTemplate(tm);
        this.docNhatQuan = new TransactionTemplate(tm);
        docNhatQuan.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        docNhatQuan.setReadOnly(true);
    }

    @Override
    public SoCaiKy docSoCai(Instant tuLuc, Instant denLuc, Instant mocChot, Collection<String> maThuTienCong) {
        Timestamp tu = Timestamp.from(tuLuc);
        Timestamp den = Timestamp.from(denLuc);
        Timestamp moc = Timestamp.from(mocChot);
        // Mọi truy vấn trong một snapshot REPEATABLE READ để tổng đầu/cuối kỳ và danh sách bút toán nhất quán.
        return docNhatQuan.execute(status -> new SoCaiKy(
                jdbcTemplate.query("""
                        WITH k AS (SELECT ?::timestamptz AS tu, ?::timestamptz AS den, ?::timestamptz AS moc),
                        g AS (
                            SELECT g.vi_id, g.loai, g.chieu_bien_dong AS chieu, g.so_tien,
                                   CASE g.chieu_bien_dong WHEN 'cong' THEN g.so_tien ELSE -g.so_tien END AS co_dau,
                                   g.thoi_diem_ghi_nhan < k.tu AS truoc,
                                   g.thoi_diem_ghi_nhan >= k.tu AND g.thoi_diem_ghi_nhan < k.den
                                       AND g.thoi_diem_ghi_nhan <= k.moc AS trong,
                                   g.thoi_diem_ghi_nhan >= k.den OR g.thoi_diem_ghi_nhan > k.moc AS sau
                            FROM se214.giao_dich_vi g CROSS JOIN k
                            WHERE g.trang_thai = 'thanh_cong'
                        )
                        SELECT v.id, v.tai_khoan_id, v.so_du_vnd,
                               COALESCE(a.so_du_truoc, v.so_du_vnd) + COALESCE(SUM(g.co_dau) FILTER (WHERE g.truoc), 0) AS dau,
                               COALESCE(SUM(g.so_tien) FILTER (WHERE g.trong AND g.loai = 'nap_tien' AND g.chieu = 'cong'), 0) AS nap,
                               COALESCE(SUM(g.so_tien) FILTER (
                                   WHERE g.trong AND g.loai IN ('hoan_tien', 'boi_hoan') AND g.chieu = 'cong'), 0) AS hoan,
                               COALESCE(SUM(g.so_tien) FILTER (WHERE g.trong AND g.loai = 'mua_goi' AND g.chieu = 'tru'), 0) AS mua,
                               COALESCE(SUM(g.co_dau) FILTER (WHERE g.trong), 0) AS bien_dong,
                               COALESCE(bool_or(g.sau), false) AS sau
                        FROM se214.vi_dien_tu v
                        -- Mốc của sổ: số dư trước bút toán đầu tiên (ví cũ/seed có thể mở sổ với số dư khác 0).
                        LEFT JOIN LATERAL (
                            SELECT x.so_du_truoc FROM se214.giao_dich_vi x
                            WHERE x.vi_id = v.id AND x.trang_thai = 'thanh_cong'
                            ORDER BY x.thoi_diem_ghi_nhan, x.id LIMIT 1
                        ) a ON true
                        LEFT JOIN g ON g.vi_id = v.id
                        GROUP BY v.id, v.tai_khoan_id, v.so_du_vnd, a.so_du_truoc
                        ORDER BY v.id
                        """, (rs, i) -> {
                            long dau = rs.getLong("dau");
                            long nap = rs.getLong("nap");
                            long hoan = rs.getLong("hoan");
                            long mua = rs.getLong("mua");
                            long bienDong = rs.getLong("bien_dong");
                            return new SoLieuVi(uuid(rs, "id"), uuid(rs, "tai_khoan_id"), dau, nap, hoan,
                                    bienDong - nap - hoan + mua, mua, dau + bienDong, rs.getLong("so_du_vnd"),
                                    rs.getBoolean("sau"));
                        }, tu, den, moc),
                jdbcTemplate.query("""
                        SELECT g.id, v.tai_khoan_id, g.ma_thu_tien_cong, g.so_tien
                        FROM se214.giao_dich_vi g JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                        WHERE g.loai = 'nap_tien' AND g.chieu_bien_dong = 'cong' AND g.trang_thai = 'thanh_cong'
                          AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ? AND g.thoi_diem_ghi_nhan <= ?
                        ORDER BY g.thoi_diem_ghi_nhan, g.id
                        """, NAP, tu, den, moc),
                napTheoMaThu(maThuTienCong),
                jdbcTemplate.query("""
                        SELECT g.id, v.tai_khoan_id, l.gia_da_mua, l.thoi_luong_da_cap_giay, g.so_tien
                        FROM se214.lan_mua_goi l
                        JOIN se214.giao_dich_vi g ON g.id = l.giao_dich_vi_id
                        JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                        WHERE g.trang_thai = 'thanh_cong'
                          AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ? AND g.thoi_diem_ghi_nhan <= ?
                          AND ((l.gia_da_mua = 49000 AND l.thoi_luong_da_cap_giay <> 604800)
                            OR (l.gia_da_mua = 179000 AND l.thoi_luong_da_cap_giay <> 2592000)
                            OR EXTRACT(EPOCH FROM l.thoi_luong_da_cap)::bigint <> l.thoi_luong_da_cap_giay
                            OR g.so_tien <> l.gia_da_mua)
                        ORDER BY g.thoi_diem_ghi_nhan, g.id
                        """, (rs, i) -> new LanMuaLech(uuid(rs, "id"), uuid(rs, "tai_khoan_id"), rs.getLong("gia_da_mua"),
                        rs.getLong("thoi_luong_da_cap_giay"), rs.getLong("so_tien")), tu, den, moc)
        ));
    }

    private Map<String, ButToanNap> napTheoMaThu(Collection<String> maThu) {
        if (maThu == null || maThu.isEmpty()) {
            return Map.of();
        }
        List<String> ds = new ArrayList<>(maThu);
        String dauHoi = String.join(",", Collections.nCopies(ds.size(), "?"));
        Map<String, ButToanNap> ketQua = new HashMap<>();
        jdbcTemplate.query("""
                SELECT g.id, v.tai_khoan_id, g.ma_thu_tien_cong, g.so_tien
                FROM se214.giao_dich_vi g JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                WHERE g.loai = 'nap_tien' AND g.trang_thai = 'thanh_cong' AND g.ma_thu_tien_cong IN (""" + dauHoi + ")",
                NAP, ds.toArray()).forEach(n -> ketQua.put(n.maThuTienCong(), n));
        return ketQua;
    }

    @Override
    public void luu(PhienDoiSoat p, List<SaiLech> saiLech) {
        ghi.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    INSERT INTO se214.phien_doi_soat (
                        id, loai_chay, nguoi_chay_id, ma_y_dinh, du_lieu_bam, tu_luc, den_luc, ghi_chu, ma_nguon_cong,
                        la_mo_phong, trang_thai_xu_ly, moc_chot, trang_thai, trang_thai_nguon_cong, ly_do_thieu_nguon,
                        checksum_nguon_cong, tong_so_du_dau_ky_vnd, tong_nap_trong_ky_vnd, tong_hoan_trong_ky_vnd,
                        tong_dieu_chinh_rong_vnd, tong_mua_goi_trong_ky_vnd, tong_so_du_cuoi_ky_vnd, tong_thu_cong_vnd,
                        tao_luc, hoan_tat_luc, nguon_cong_json, nguon_cong_csv)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    p.id(), p.loaiChay(), p.nguoiChayId(), p.maYDinh(), p.duLieuBam(), ts(p.tuLuc()), ts(p.denLuc()),
                    p.ghiChu(), p.maNguonCong(), p.laMoPhong(), p.trangThaiXuLy(), ts(p.mocChot()), p.trangThai(),
                    p.trangThaiNguonCong(), p.lyDoThieuNguon(), p.checksumNguonCong(), p.tongSoDuDauKyVnd(),
                    p.tongNapTrongKyVnd(), p.tongHoanTrongKyVnd(), p.tongDieuChinhRongVnd(), p.tongMuaGoiTrongKyVnd(),
                    p.tongSoDuCuoiKyVnd(), p.tongThuCongVnd(), ts(p.taoLuc()), ts(p.hoanTatLuc()), p.nguonCongJson(),
                    p.nguonCongCsv());
            for (SaiLech s : saiLech) {
                jdbcTemplate.update("""
                        INSERT INTO se214.sai_lech_doi_soat (
                            id, phien_id, loai_sai_lech, giao_dich_vi_id, tai_khoan_id, yeu_cau_nap_id, ma_yeu_cau_nap,
                            ma_thu_tien_cong, so_tien_cong_vnd, so_tien_noi_bo_vnd, chenh_lech_vnd, mo_ta)
                        VALUES (?, ?, ?, ?, ?, (SELECT y.id FROM se214.yeu_cau_nap_vi y WHERE y.ma_yeu_cau_nap = ?),
                                ?, ?, ?, ?, ?, ?)
                        """,
                        s.id(), p.id(), s.loaiSaiLech(), s.giaoDichViId(), s.taiKhoanId(), s.maYeuCauNap(),
                        s.maYeuCauNap(), s.maThuTienCong(), s.soTienCongVnd(), s.soTienNoiBoVnd(), s.chenhLechVnd(),
                        s.moTa());
            }
        });
    }

    @Override
    public Optional<PhienDoiSoat> timTheoId(UUID id) {
        return jdbcTemplate.query("SELECT " + COT_PHIEN + " FROM se214.phien_doi_soat p WHERE p.id = ?", PHIEN, id)
                .stream().findFirst();
    }

    @Override
    public Optional<PhienDoiSoat> timTheoYDinh(UUID nguoiChayId, String maYDinh) {
        return jdbcTemplate.query("SELECT " + COT_PHIEN
                        + " FROM se214.phien_doi_soat p WHERE p.nguoi_chay_id = ? AND p.ma_y_dinh = ?",
                PHIEN, nguoiChayId, maYDinh).stream().findFirst();
    }

    @Override
    public boolean coPhienTuDongHieuLuc(Instant tuLuc, Instant denLuc) {
        Boolean co = jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM se214.phien_doi_soat WHERE loai_chay = 'tu_dong_02h'
                    AND tu_luc = ? AND den_luc = ? AND trang_thai_xu_ly <> 'that_bai')
                """, Boolean.class, ts(tuLuc), ts(denLuc));
        return Boolean.TRUE.equals(co);
    }

    @Override
    public List<SaiLech> saiLechCuaPhien(UUID phienId) {
        return jdbcTemplate.query("""
                SELECT id, loai_sai_lech, giao_dich_vi_id, tai_khoan_id, ma_yeu_cau_nap, ma_thu_tien_cong,
                       so_tien_cong_vnd, so_tien_noi_bo_vnd, chenh_lech_vnd, mo_ta
                FROM se214.sai_lech_doi_soat WHERE phien_id = ? ORDER BY loai_sai_lech, id
                """, (rs, i) -> new SaiLech(uuid(rs, "id"), rs.getString("loai_sai_lech"), uuid(rs, "giao_dich_vi_id"),
                uuid(rs, "tai_khoan_id"), rs.getString("ma_yeu_cau_nap"), rs.getString("ma_thu_tien_cong"),
                soHoacNull(rs, "so_tien_cong_vnd"), soHoacNull(rs, "so_tien_noi_bo_vnd"), rs.getLong("chenh_lech_vnd"),
                rs.getString("mo_ta")), phienId);
    }

    @Override
    public List<PhienDoiSoat> timTrang(String trangThai, int trang, int kichThuoc) {
        return jdbcTemplate.query("SELECT " + COT_PHIEN + " FROM se214.phien_doi_soat p"
                        + " WHERE (?::text IS NULL OR p.trang_thai = ?) ORDER BY p.tao_luc DESC, p.id LIMIT ? OFFSET ?",
                PHIEN, trangThai, trangThai, kichThuoc, (long) trang * kichThuoc);
    }

    @Override
    public long dem(String trangThai) {
        Long so = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.phien_doi_soat WHERE (?::text IS NULL OR trang_thai = ?)",
                Long.class, trangThai, trangThai);
        return so == null ? 0 : so;
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static UUID uuid(ResultSet rs, String cot) throws SQLException {
        String s = rs.getString(cot);
        return s == null ? null : UUID.fromString(s);
    }

    private static Instant instant(ResultSet rs, String cot) throws SQLException {
        Timestamp t = rs.getTimestamp(cot);
        return t == null ? null : t.toInstant();
    }

    private static Long soHoacNull(ResultSet rs, String cot) throws SQLException {
        long v = rs.getLong(cot);
        return rs.wasNull() ? null : v;
    }
}
