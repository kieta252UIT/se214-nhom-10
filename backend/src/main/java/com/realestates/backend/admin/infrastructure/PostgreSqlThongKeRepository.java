package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.ThongKeRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Thống kê trên PostgreSQL (V1, V3, V4, V14, V15). Chỉ SELECT trên các bảng se214_runtime đã có quyền đọc
 * (backend/scripts/database/cap-quyen-runtime.sql), không khóa dòng nên không chặn luồng ghi ví.
 * Các truy vấn của một báo cáo chạy trong một transaction chỉ đọc REPEATABLE READ (cùng một snapshot), như
 * PostgreSqlDoiSoatRepository.docNhatQuan.
 */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlThongKeRepository implements ThongKeRepository {

    private static final String MUI_GIO = "Asia/Ho_Chi_Minh";

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate docNhatQuan;
    private final Runnable sauLanDocDau;

    @Autowired
    public PostgreSqlThongKeRepository(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, () -> { });
    }

    /** {@code sauLanDocDau} chạy giữa truy vấn đầu và các truy vấn sau của cùng snapshot; chỉ dùng để kiểm thử tranh chấp. */
    public PostgreSqlThongKeRepository(JdbcTemplate jdbcTemplate, Runnable sauLanDocDau) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.sauLanDocDau = Objects.requireNonNull(sauLanDocDau);
        this.docNhatQuan = new TransactionTemplate(
                new DataSourceTransactionManager(Objects.requireNonNull(jdbcTemplate.getDataSource())));
        docNhatQuan.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        docNhatQuan.setReadOnly(true);
    }

    @Override
    public DuLieuDoanhThu docDoanhThu(Instant tuLuc, Instant denLuc) {
        return docNhatQuan.execute(status -> {
            List<TongNgay> tong = tongTienTheoNgay(tuLuc, denLuc);
            sauLanDocDau.run();
            return new DuLieuDoanhThu(tong, boiHoanLienQuanGoi(tuLuc, denLuc));
        });
    }

    private List<TongNgay> tongTienTheoNgay(Instant tuLuc, Instant denLuc) {
        // Mua gói chỉ tính bút toán có lan_mua_goi (lần mua đã cấp thời lượng); nạp ví là bút toán nap_tien thành công.
        return jdbcTemplate.query("""
                SELECT ngay, SUM(mua) AS mua, SUM(nap) AS nap
                FROM (
                    SELECT (g.thoi_diem_ghi_nhan AT TIME ZONE '%1$s')::date AS ngay, g.so_tien AS mua, 0 AS nap
                    FROM se214.giao_dich_vi g
                    JOIN se214.lan_mua_goi l ON l.giao_dich_vi_id = g.id
                    WHERE g.loai = 'mua_goi' AND g.trang_thai = 'thanh_cong'
                      AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ?
                    UNION ALL
                    SELECT (g.thoi_diem_ghi_nhan AT TIME ZONE '%1$s')::date, 0, g.so_tien
                    FROM se214.giao_dich_vi g
                    WHERE g.loai = 'nap_tien' AND g.trang_thai = 'thanh_cong'
                      AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ?
                ) t
                GROUP BY ngay
                ORDER BY ngay
                """.formatted(MUI_GIO),
                (rs, i) -> new TongNgay(rs.getObject("ngay", LocalDate.class),
                        vnd(rs.getBigDecimal("mua")), vnd(rs.getBigDecimal("nap"))),
                ts(tuLuc), ts(denLuc), ts(tuLuc), ts(denLuc));
    }

    private List<BoiHoanGoi> boiHoanLienQuanGoi(Instant tuLuc, Instant denLuc) {
        return jdbcTemplate.query("""
                SELECT g.id AS bu_id, l.id AS lan_mua_id, goc.id AS goc_id,
                       goc.thoi_diem_ghi_nhan AS mua_luc, g.thoi_diem_ghi_nhan AS bu_luc, g.so_tien
                FROM se214.boi_hoan_dieu_chinh_vi b
                JOIN se214.giao_dich_vi g ON g.id = b.giao_dich_vi_id
                JOIN se214.giao_dich_vi goc ON goc.id = b.giao_dich_goc_id
                JOIN se214.lan_mua_goi l ON l.giao_dich_vi_id = goc.id
                WHERE b.la_bu_thiet_hai
                  AND g.trang_thai = 'thanh_cong' AND g.chieu_bien_dong = 'cong'
                  AND goc.loai = 'mua_goi'
                  AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ?
                ORDER BY g.thoi_diem_ghi_nhan, g.id
                """,
                (rs, i) -> new BoiHoanGoi(
                        rs.getObject("bu_id", UUID.class),
                        rs.getObject("lan_mua_id", UUID.class),
                        rs.getObject("goc_id", UUID.class),
                        rs.getTimestamp("mua_luc").toInstant(),
                        rs.getTimestamp("bu_luc").toInstant(),
                        vnd(rs.getBigDecimal("so_tien"))),
                ts(tuLuc), ts(denLuc));
    }

    @Override
    public TongTin tongTinVaViPham(Instant tuLuc, Instant denLuc) {
        return docNhatQuan.execute(status -> docTongTin(tuLuc, denLuc));
    }

    private TongTin docTongTin(Instant tuLuc, Instant denLuc) {
        Timestamp tu = ts(tuLuc), den = ts(denLuc);
        long[] so = jdbcTemplate.queryForObject("""
                SELECT
                    (SELECT count(*) FROM se214.tin_bat_dong_san WHERE ngay_dang >= ? AND ngay_dang < ?),
                    (SELECT count(*) FROM se214.nhat_ky_kiem_toan
                        WHERE hanh_dong = 'phe_duyet' AND thoi_diem >= ? AND thoi_diem < ?),
                    (SELECT count(*) FROM se214.nhat_ky_kiem_toan
                        WHERE hanh_dong = 'tu_choi' AND thoi_diem >= ? AND thoi_diem < ?),
                    (SELECT count(DISTINCT tin_id) FROM se214.su_kien_vi_pham WHERE thoi_diem >= ? AND thoi_diem < ?)
                """, (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)},
                tu, den, tu, den, tu, den, tu, den);
        sauLanDocDau.run();
        Map<String, Long> baoCao = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT trang_thai, count(*) FROM se214.bao_cao_vi_pham
                WHERE gui_luc >= ? AND gui_luc < ?
                GROUP BY trang_thai ORDER BY trang_thai
                """, rs -> {
                    baoCao.put(rs.getString(1), rs.getLong(2));
                }, tu, den);
        return new TongTin(so[0], so[1], so[2], so[3], baoCao);
    }

    @Override
    public long demJobDoiSoatThatBai(Instant tuLuc) {
        Long so = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM se214.phien_doi_soat
                WHERE loai_chay = 'tu_dong_02h' AND trang_thai_xu_ly = 'that_bai'
                  AND COALESCE(hoan_tat_luc, tao_luc) >= ?
                """, Long.class, ts(tuLuc));
        return so == null ? 0 : so;
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    private static long vnd(BigDecimal so) {
        return so == null ? 0L : so.longValueExact();
    }
}
