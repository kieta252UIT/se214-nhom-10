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
        return docNhatQuan.execute(status -> {
            Map<UUID, MucChuoi> mucChuoi = docMucChuoi(den, moc);
            return new SoCaiKy(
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
                               COALESCE(SUM(g.co_dau) FILTER (WHERE g.truoc), 0) AS truoc_ky,
                               COALESCE(SUM(g.so_tien) FILTER (WHERE g.trong AND g.loai = 'nap_tien' AND g.chieu = 'cong'), 0) AS nap,
                               COALESCE(SUM(g.so_tien) FILTER (
                                   WHERE g.trong AND g.loai IN ('hoan_tien', 'boi_hoan') AND g.chieu = 'cong'), 0) AS hoan,
                               COALESCE(SUM(g.so_tien) FILTER (WHERE g.trong AND g.loai = 'mua_goi' AND g.chieu = 'tru'), 0) AS mua,
                               COALESCE(SUM(g.co_dau) FILTER (WHERE g.trong), 0) AS bien_dong,
                               COALESCE(bool_or(g.sau), false) AS sau
                        FROM se214.vi_dien_tu v
                        LEFT JOIN g ON g.vi_id = v.id
                        GROUP BY v.id, v.tai_khoan_id, v.so_du_vnd
                        ORDER BY v.id
                        """, (rs, i) -> {
                            UUID viId = uuid(rs, "id");
                            long soDuVi = rs.getLong("so_du_vnd");
                            long[] moc2 = moSoVaChotKy(mucChuoi.get(viId), soDuVi);
                            // Mốc của sổ: số dư trước bút toán đầu tiên (ví cũ/seed có thể mở sổ với số dư khác 0).
                            long dau = (moc2 == null ? soDuVi : moc2[0]) + rs.getLong("truoc_ky");
                            long nap = rs.getLong("nap");
                            long hoan = rs.getLong("hoan");
                            long mua = rs.getLong("mua");
                            long bienDong = rs.getLong("bien_dong");
                            return new SoLieuVi(viId, uuid(rs, "tai_khoan_id"), dau, nap, hoan,
                                    bienDong - nap - hoan + mua, mua, dau + bienDong, soDuVi,
                                    rs.getBoolean("sau"), moc2 == null || moc2.length < 2 ? null : moc2[1]);
                        }, tu, den, moc),
                jdbcTemplate.query("""
                        SELECT g.id, v.tai_khoan_id, g.ma_thu_tien_cong, g.so_tien
                        FROM se214.giao_dich_vi g JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                        WHERE g.loai = 'nap_tien' AND g.chieu_bien_dong = 'cong' AND g.trang_thai = 'thanh_cong'
                          AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ? AND g.thoi_diem_ghi_nhan <= ?
                        ORDER BY g.thoi_diem_ghi_nhan, g.id
                        """, NAP, tu, den, moc),
                napTheoMaThu(maThuTienCong, moc),
                // Đi từ bút toán mua_goi: trừ tiền mà thiếu lan_mua_goi cũng là lệch (không cấp thời lượng).
                jdbcTemplate.query("""
                        SELECT g.id, v.tai_khoan_id, l.gia_da_mua, l.thoi_luong_da_cap_giay, g.so_tien
                        FROM se214.giao_dich_vi g
                        JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                        LEFT JOIN se214.lan_mua_goi l ON l.giao_dich_vi_id = g.id
                        WHERE g.loai = 'mua_goi' AND g.chieu_bien_dong = 'tru' AND g.trang_thai = 'thanh_cong'
                          AND g.thoi_diem_ghi_nhan >= ? AND g.thoi_diem_ghi_nhan < ? AND g.thoi_diem_ghi_nhan <= ?
                          AND (l.id IS NULL
                            OR (l.gia_da_mua = 49000 AND l.thoi_luong_da_cap_giay <> 604800)
                            OR (l.gia_da_mua = 179000 AND l.thoi_luong_da_cap_giay <> 2592000)
                            OR EXTRACT(EPOCH FROM l.thoi_luong_da_cap)::bigint <> l.thoi_luong_da_cap_giay
                            OR g.so_tien <> l.gia_da_mua)
                        ORDER BY g.thoi_diem_ghi_nhan, g.id
                        """, (rs, i) -> new LanMuaLech(uuid(rs, "id"), uuid(rs, "tai_khoan_id"),
                        soHoacNull(rs, "gia_da_mua"), soHoacNull(rs, "thoi_luong_da_cap_giay"), rs.getLong("so_tien")),
                        tu, den, moc));
        });
    }

    /**
     * Bút toán ở 4 mốc thời điểm của một ví: t1 đầu sổ, t3 cuối tới ranh giới kỳ, t2/t4 nhóm không khép kín đầu tiên
     * sau t1/t3. Các nhóm khép kín ở giữa (tổng so_du_sau − so_du_truoc = 0) mở và đóng ở cùng số dư nên bỏ qua được;
     * không có nhóm như vậy thì số dư ví hiện tại là số dư mở/đóng của chúng.
     */
    private record MucChuoi(Map<Instant, List<long[]>> theoLuc, Instant t1, Instant t2, Instant t3, Instant t4) {
    }

    private Map<UUID, MucChuoi> docMucChuoi(Timestamp den, Timestamp moc) {
        Map<UUID, MucChuoi> ketQua = new HashMap<>();
        jdbcTemplate.query("""
                WITH k AS (SELECT ?::timestamptz AS den, ?::timestamptz AS moc),
                m AS (
                    SELECT v.id AS vi_id,
                           (SELECT min(x.thoi_diem_ghi_nhan) FROM se214.giao_dich_vi x
                            WHERE x.vi_id = v.id AND x.trang_thai = 'thanh_cong') AS t1,
                           (SELECT max(x.thoi_diem_ghi_nhan) FROM se214.giao_dich_vi x, k
                            WHERE x.vi_id = v.id AND x.trang_thai = 'thanh_cong'
                              AND x.thoi_diem_ghi_nhan < k.den AND x.thoi_diem_ghi_nhan <= k.moc) AS t3
                    FROM se214.vi_dien_tu v
                ),
                m2 AS (
                    SELECT m.*,
                           (SELECT min(y.luc) FROM (SELECT x.thoi_diem_ghi_nhan AS luc FROM se214.giao_dich_vi x
                                WHERE x.vi_id = m.vi_id AND x.trang_thai = 'thanh_cong' AND x.thoi_diem_ghi_nhan > m.t1
                                GROUP BY x.thoi_diem_ghi_nhan HAVING sum(x.so_du_sau - x.so_du_truoc) <> 0) y) AS t2,
                           (SELECT min(y.luc) FROM (SELECT x.thoi_diem_ghi_nhan AS luc FROM se214.giao_dich_vi x
                                WHERE x.vi_id = m.vi_id AND x.trang_thai = 'thanh_cong' AND x.thoi_diem_ghi_nhan > m.t3
                                GROUP BY x.thoi_diem_ghi_nhan HAVING sum(x.so_du_sau - x.so_du_truoc) <> 0) y) AS t4
                    FROM m WHERE m.t1 IS NOT NULL
                )
                SELECT m2.vi_id, m2.t1, m2.t2, m2.t3, m2.t4, x.thoi_diem_ghi_nhan AS luc, x.so_du_truoc, x.so_du_sau
                FROM m2 JOIN se214.giao_dich_vi x ON x.vi_id = m2.vi_id AND x.trang_thai = 'thanh_cong'
                    AND x.thoi_diem_ghi_nhan IN (m2.t1, m2.t2, m2.t3, m2.t4)
                ORDER BY m2.vi_id, x.thoi_diem_ghi_nhan, x.id
                """, rs -> {
            MucChuoi mc = ketQua.computeIfAbsent(uuid(rs, "vi_id"), id -> {
                try {
                    return new MucChuoi(new HashMap<>(), instant(rs, "t1"), instant(rs, "t2"), instant(rs, "t3"),
                            instant(rs, "t4"));
                } catch (SQLException ex) {
                    throw new IllegalStateException(ex);
                }
            });
            mc.theoLuc().computeIfAbsent(instant(rs, "luc"), t -> new ArrayList<>())
                    .add(new long[] {rs.getLong("so_du_truoc"), rs.getLong("so_du_sau")});
        }, den, moc);
        return ketQua;
    }

    /**
     * [số dư mở sổ, số dư sau bút toán cuối tới ranh giới kỳ] (phần tử thứ hai vắng khi chưa có bút toán tới ranh giới);
     * null nếu ví chưa có bút toán.
     */
    private static long[] moSoVaChotKy(MucChuoi mc, long soDuVi) {
        if (mc == null) {
            return null;
        }
        Long sauDau = mc.t2() == null ? Long.valueOf(soDuVi) : dauCuoiChuoi(mc.theoLuc().get(mc.t2()), null)[0];
        long moSo = dauCuoiChuoi(mc.theoLuc().get(mc.t1()), sauDau)[0];
        if (mc.t3() == null) {
            return new long[] {moSo};
        }
        Long sauCuoi = mc.t4() == null ? Long.valueOf(soDuVi) : dauCuoiChuoi(mc.theoLuc().get(mc.t4()), null)[0];
        return new long[] {moSo, dauCuoiChuoi(mc.theoLuc().get(mc.t3()), sauCuoi)[1]};
    }

    /**
     * Đầu/cuối chuỗi các bút toán cùng thời điểm theo hiệu số lần xuất hiện mỗi mức số dư (so_du_truoc +1, so_du_sau −1),
     * không phụ thuộc UUID kể cả khi số dư lặp lại. Vòng khép kín (đầu = cuối): chọn mức trùng số dư mở của nhóm kế tiếp
     * ({@code dauNhomKe}). Chuỗi đứt (sổ sai): giữ thứ tự ghi, đối soát sẽ báo lệch.
     */
    static long[] dauCuoiChuoi(List<long[]> nhom, Long dauNhomKe) {
        Map<Long, Integer> hieu = new HashMap<>();
        for (long[] r : nhom) {
            hieu.merge(r[0], 1, Integer::sum);
            hieu.merge(r[1], -1, Integer::sum);
        }
        List<Long> dau = hieu.entrySet().stream().filter(e -> e.getValue() > 0).map(Map.Entry::getKey).toList();
        List<Long> cuoi = hieu.entrySet().stream().filter(e -> e.getValue() < 0).map(Map.Entry::getKey).toList();
        if (dau.size() == 1 && cuoi.size() == 1 && hieu.get(dau.get(0)) == 1) {
            return new long[] {dau.get(0), cuoi.get(0)};
        }
        if (dau.isEmpty()) {
            long v = dauNhomKe != null && hieu.containsKey(dauNhomKe) ? dauNhomKe : nhom.get(0)[0];
            return new long[] {v, v};
        }
        return new long[] {nhom.get(0)[0], nhom.get(nhom.size() - 1)[1]};
    }


    /** Bút toán nạp theo mã thu tiền, chỉ tới mốc chốt như truy vấn tổng (ghi sau mốc coi như ví chưa cộng). */
    private Map<String, ButToanNap> napTheoMaThu(Collection<String> maThu, Timestamp moc) {
        if (maThu == null || maThu.isEmpty()) {
            return Map.of();
        }
        List<Object> thamSo = new ArrayList<>();
        thamSo.add(moc);
        thamSo.addAll(maThu);
        String dauHoi = String.join(",", Collections.nCopies(maThu.size(), "?"));
        Map<String, ButToanNap> ketQua = new HashMap<>();
        jdbcTemplate.query("""
                SELECT g.id, v.tai_khoan_id, g.ma_thu_tien_cong, g.so_tien
                FROM se214.giao_dich_vi g JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                WHERE g.loai = 'nap_tien' AND g.trang_thai = 'thanh_cong' AND g.thoi_diem_ghi_nhan <= ?
                  AND g.ma_thu_tien_cong IN (""" + dauHoi + ")",
                NAP, thamSo.toArray()).forEach(n -> ketQua.put(n.maThuTienCong(), n));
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
            chenSaiLech(p.id(), saiLech);
        });
    }

    @Override
    public boolean hoanTat(PhienDoiSoat p, List<SaiLech> saiLech) {
        return Boolean.TRUE.equals(ghi.execute(status -> {
            List<String> tt = jdbcTemplate.queryForList(
                    "SELECT trang_thai_xu_ly FROM se214.phien_doi_soat WHERE id = ? AND tao_luc = ? FOR UPDATE",
                    String.class, p.id(), ts(p.taoLuc()));
            if (!List.of("dang_chay").equals(tt)) {
                return false;
            }
            jdbcTemplate.update("""
                    UPDATE se214.phien_doi_soat SET ma_nguon_cong = ?, la_mo_phong = ?, trang_thai_xu_ly = ?, moc_chot = ?,
                        trang_thai = ?, trang_thai_nguon_cong = ?, ly_do_thieu_nguon = ?, checksum_nguon_cong = ?,
                        tong_so_du_dau_ky_vnd = ?, tong_nap_trong_ky_vnd = ?, tong_hoan_trong_ky_vnd = ?,
                        tong_dieu_chinh_rong_vnd = ?, tong_mua_goi_trong_ky_vnd = ?, tong_so_du_cuoi_ky_vnd = ?,
                        tong_thu_cong_vnd = ?, hoan_tat_luc = ?, nguon_cong_json = ?, nguon_cong_csv = ?
                    WHERE id = ?
                    """,
                    p.maNguonCong(), p.laMoPhong(), p.trangThaiXuLy(), ts(p.mocChot()), p.trangThai(),
                    p.trangThaiNguonCong(), p.lyDoThieuNguon(), p.checksumNguonCong(), p.tongSoDuDauKyVnd(),
                    p.tongNapTrongKyVnd(), p.tongHoanTrongKyVnd(), p.tongDieuChinhRongVnd(), p.tongMuaGoiTrongKyVnd(),
                    p.tongSoDuCuoiKyVnd(), p.tongThuCongVnd(), ts(p.hoanTatLuc()), p.nguonCongJson(), p.nguonCongCsv(),
                    p.id());
            chenSaiLech(p.id(), saiLech);
            // UC-22: audit phiên thủ công của Admin; V16 cho chay_doi_soat không cần tin/tài khoản mục tiêu.
            jdbcTemplate.update("""
                    INSERT INTO se214.nhat_ky_kiem_toan (id, nguoi_thuc_hien_id, hanh_dong, du_lieu_truoc_sau, ly_do, thoi_diem)
                    VALUES (?, ?, 'chay_doi_soat', jsonb_build_object('phienDoiSoatId', ?::text, 'trangThai', ?::text), ?, ?)
                    """, UUID.randomUUID(), p.nguoiChayId(), p.id(), p.trangThai(), p.ghiChu(), ts(p.hoanTatLuc()));
            return true;
        }));
    }

    @Override
    public void danhDauThatBai(UUID phienId, Instant taoLuc, Instant luc) {
        jdbcTemplate.update("""
                UPDATE se214.phien_doi_soat SET trang_thai_xu_ly = 'that_bai', hoan_tat_luc = ?
                WHERE id = ? AND trang_thai_xu_ly = 'dang_chay' AND tao_luc = ?
                """, ts(luc), phienId, ts(taoLuc));
    }

    @Override
    public boolean nhanLaiDatCho(UUID phienId, Instant taoLucMoi, Instant boDoTruoc) {
        // Một câu UPDATE có điều kiện: yêu cầu đồng thời thứ hai chờ khóa dòng rồi đánh giá lại WHERE, không khớp nữa.
        return jdbcTemplate.update("""
                UPDATE se214.phien_doi_soat SET trang_thai_xu_ly = 'dang_chay', tao_luc = ?, hoan_tat_luc = NULL
                WHERE id = ? AND loai_chay = 'thu_cong'
                  AND (trang_thai_xu_ly = 'that_bai' OR (trang_thai_xu_ly = 'dang_chay' AND tao_luc < ?))
                """, ts(taoLucMoi), phienId, ts(boDoTruoc)) == 1;
    }

    private void chenSaiLech(UUID phienId, List<SaiLech> saiLech) {
        for (SaiLech s : saiLech) {
            jdbcTemplate.update("""
                    INSERT INTO se214.sai_lech_doi_soat (
                        id, phien_id, loai_sai_lech, giao_dich_vi_id, tai_khoan_id, yeu_cau_nap_id, ma_yeu_cau_nap,
                        ma_thu_tien_cong, so_tien_cong_vnd, so_tien_noi_bo_vnd, chenh_lech_vnd, mo_ta)
                    VALUES (?, ?, ?, ?, ?, (SELECT y.id FROM se214.yeu_cau_nap_vi y WHERE y.ma_yeu_cau_nap = ?),
                            ?, ?, ?, ?, ?, ?)
                    """,
                    s.id(), phienId, s.loaiSaiLech(), s.giaoDichViId(), s.taiKhoanId(), s.maYeuCauNap(),
                    s.maYeuCauNap(), s.maThuTienCong(), s.soTienCongVnd(), s.soTienNoiBoVnd(), s.chenhLechVnd(),
                    s.moTa());
        }
    }

    @Override
    public Optional<PhienDoiSoat> timTheoId(UUID id) {
        return jdbcTemplate.query("SELECT " + COT_PHIEN + " FROM se214.phien_doi_soat p WHERE p.id = ? AND p.trang_thai_xu_ly = 'da_xong'", PHIEN, id)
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
                        + " WHERE p.trang_thai_xu_ly = 'da_xong' AND (?::text IS NULL OR p.trang_thai = ?) ORDER BY p.tao_luc DESC, p.id LIMIT ? OFFSET ?",
                PHIEN, trangThai, trangThai, kichThuoc, (long) trang * kichThuoc);
    }

    @Override
    public long dem(String trangThai) {
        Long so = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.phien_doi_soat WHERE trang_thai_xu_ly = 'da_xong'"
                        + " AND (?::text IS NULL OR trang_thai = ?)",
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
