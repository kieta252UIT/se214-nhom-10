package com.realestates.backend.wallet.infrastructure.payment.payos;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** Sổ payOS trên PostgreSQL (bảng {@code se214.phien_payos}, V19). */
public class PostgreSqlKhoPhienPayos implements KhoPhienPayos {

    private static final String SELECT = """
            SELECT ma_yeu_cau_nap, order_code, payment_link_id, url_thanh_toan, so_tien_vnd, tao_luc, han_thanh_toan,
                   trang_thai, so_tien_da_thu_vnd, thu_tien_luc, da_nhan_webhook
            FROM se214.phien_payos
            """;

    private final JdbcTemplate jdbc;

    public PostgreSqlKhoPhienPayos(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<PhienPayos> timTheoMaYeuCau(String maYeuCauNap) {
        return jdbc.query(SELECT + " WHERE ma_yeu_cau_nap = ?", PostgreSqlKhoPhienPayos::dong, maYeuCauNap)
                .stream().findFirst();
    }

    @Override
    public Optional<PhienPayos> timTheoOrderCode(long orderCode) {
        return jdbc.query(SELECT + " WHERE order_code = ?", PostgreSqlKhoPhienPayos::dong, orderCode)
                .stream().findFirst();
    }

    @Override
    public Optional<PhienPayos> timTheoPaymentLinkId(String paymentLinkId) {
        return jdbc.query(SELECT + " WHERE payment_link_id = ?", PostgreSqlKhoPhienPayos::dong, paymentLinkId)
                .stream().findFirst();
    }

    @Override
    public boolean themNeuChuaCo(PhienPayos p) {
        return jdbc.update("""
                INSERT INTO se214.phien_payos
                    (ma_yeu_cau_nap, order_code, so_tien_vnd, tao_luc, han_thanh_toan, trang_thai)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, p.maYeuCauNap(), p.orderCode(), p.soTienVnd(), Timestamp.from(p.taoLuc()),
                Timestamp.from(p.hanThanhToan()), p.trangThai()) == 1;
    }

    @Override
    public void ganLienKet(String maYeuCauNap, String paymentLinkId, String urlThanhToan) {
        jdbc.update("""
                UPDATE se214.phien_payos SET payment_link_id = ?, url_thanh_toan = ?, cap_nhat_luc = now()
                WHERE ma_yeu_cau_nap = ?
                """, paymentLinkId, urlThanhToan, maYeuCauNap);
    }

    @Override
    public void ghiKetQua(String maYeuCauNap, String trangThai, Long soTienDaThuVnd, Instant thuTienLuc,
                          boolean tuWebhook) {
        jdbc.update("""
                UPDATE se214.phien_payos SET
                    trang_thai = CASE WHEN trang_thai = 'thanh_cong' THEN trang_thai ELSE ? END,
                    so_tien_da_thu_vnd = CASE WHEN trang_thai = 'thanh_cong' THEN so_tien_da_thu_vnd ELSE ? END,
                    thu_tien_luc = CASE WHEN trang_thai = 'thanh_cong' THEN thu_tien_luc ELSE ? END,
                    da_nhan_webhook = da_nhan_webhook OR ?,
                    cap_nhat_luc = now()
                WHERE ma_yeu_cau_nap = ?
                """, trangThai, soTienDaThuVnd, thuTienLuc == null ? null : Timestamp.from(thuTienLuc), tuWebhook,
                maYeuCauNap);
    }

    @Override
    public List<PhienPayos> chuaKetThucTaoTruoc(Instant denLuc) {
        return jdbc.query(SELECT + """
                 WHERE trang_thai = 'cho_thanh_toan' AND payment_link_id IS NOT NULL AND tao_luc < ?
                 ORDER BY tao_luc, order_code
                """, PostgreSqlKhoPhienPayos::dong, Timestamp.from(denLuc));
    }

    @Override
    public List<PhienPayos> thanhCongTrongKy(Instant tuLuc, Instant denLuc) {
        return jdbc.query(SELECT + """
                 WHERE trang_thai = 'thanh_cong' AND thu_tien_luc >= ? AND thu_tien_luc < ?
                 ORDER BY thu_tien_luc, order_code
                """, PostgreSqlKhoPhienPayos::dong, Timestamp.from(tuLuc), Timestamp.from(denLuc));
    }

    private static PhienPayos dong(ResultSet rs, int i) throws SQLException {
        long daThu = rs.getLong("so_tien_da_thu_vnd");
        Long soTienDaThu = rs.wasNull() ? null : daThu;
        Timestamp thuLuc = rs.getTimestamp("thu_tien_luc");
        return new PhienPayos(rs.getString("ma_yeu_cau_nap"), rs.getLong("order_code"),
                rs.getString("payment_link_id"), rs.getString("url_thanh_toan"), rs.getLong("so_tien_vnd"),
                rs.getTimestamp("tao_luc").toInstant(), rs.getTimestamp("han_thanh_toan").toInstant(),
                rs.getString("trang_thai"), soTienDaThu, thuLuc == null ? null : thuLuc.toInstant(),
                rs.getBoolean("da_nhan_webhook"));
    }
}
