package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.YeuCauNapVi;
import com.realestates.backend.wallet.domain.YeuCauNapViRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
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
public class PostgreSqlYeuCauNapViRepository implements YeuCauNapViRepository {
    private static final String FROM = """
             FROM se214.yeu_cau_nap_vi y JOIN se214.vi_dien_tu v ON v.id = y.vi_id
            """;
    private static final String SELECT = "SELECT y.*, v.tai_khoan_id" + FROM;
    private static final RowMapper<YeuCauNapVi> MAPPER = (rs, rowNum) -> {
        UUID leaseId = rs.getObject("lease_id", UUID.class);
        boolean laMoPhong = rs.getBoolean("la_mo_phong");
        String nhaCungCap = rs.getString("ma_nha_cung_cap");
        String nhan = rs.getString("nhan_hien_thi");
        if (nhan == null) {
            nhan = laMoPhong ? "[MÔ PHỎNG]" : nhaCungCap;
        }
        return new YeuCauNapVi(
                rs.getObject("id", UUID.class), rs.getObject("vi_id", UUID.class),
                rs.getObject("tai_khoan_id", UUID.class), rs.getString("ma_yeu_cau_nap"),
                rs.getString("ma_y_dinh"), rs.getString("du_lieu_bam"), rs.getString("url_quay_lai_hien_thi"),
                rs.getLong("so_tien_vnd"), rs.getString("don_vi_tien_te"),
                docMoc(rs, "tao_luc"), docMoc(rs, "han_thanh_toan"),
                new YeuCauNapVi.Phien(nhaCungCap, rs.getString("ma_phien_cong"),
                        rs.getString("url_thanh_toan"), laMoPhong, nhan),
                new YeuCauNapVi.KetQua(rs.getString("trang_thai"), rs.getString("ma_thu_tien_cong"),
                        docMoc(rs, "thoi_diem_thanh_toan_tai_cong"), docMoc(rs, "thoi_diem_ghi_nhan"),
                        rs.getBoolean("thanh_toan_qua_han"), rs.getString("ly_do_dong_phien"),
                        rs.getObject("giao_dich_vi_id", UUID.class)),
                leaseId == null ? null : new YeuCauNapVi.GiuChoTaoPhien(leaseId, docMoc(rs, "lease_den_luc")),
                docMoc(rs, "thu_lai_sau")
        );
    };

    private final JdbcTemplate jdbc;

    public PostgreSqlYeuCauNapViRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<YeuCauNapVi> findByViIdAndMaYDinh(UUID viId, String maYDinh) {
        return jdbc.query(SELECT + " WHERE y.vi_id = ? AND y.ma_y_dinh = ?", MAPPER, viId, maYDinh)
                .stream().findFirst();
    }

    @Override
    public Optional<YeuCauNapVi> findByIdAndTaiKhoanId(UUID id, UUID taiKhoanId) {
        return jdbc.query(SELECT + " WHERE y.id = ? AND v.tai_khoan_id = ?", MAPPER, id, taiKhoanId)
                .stream().findFirst();
    }

    @Override
    public Optional<UUID> findTaiKhoanIdByMaYeuCauNap(String maYeuCauNap) {
        return jdbc.query("SELECT v.tai_khoan_id" + FROM + " WHERE y.ma_yeu_cau_nap = ?",
                (rs, rowNum) -> rs.getObject("tai_khoan_id", UUID.class), maYeuCauNap).stream().findFirst();
    }

    @Override
    public Optional<YeuCauNapVi> findByIdForUpdate(UUID id) {
        return jdbc.query(SELECT + " WHERE y.id = ? FOR UPDATE OF y", MAPPER, id).stream().findFirst();
    }

    @Override
    public Optional<YeuCauNapVi> findByMaYeuCauNapForUpdate(String maYeuCauNap) {
        return jdbc.query(SELECT + " WHERE y.ma_yeu_cau_nap = ? FOR UPDATE OF y", MAPPER, maYeuCauNap)
                .stream().findFirst();
    }

    @Override
    public Trang danhSach(UUID taiKhoanId, String trangThai, long offset, int limit) {
        String where = " WHERE v.tai_khoan_id = ? AND (CAST(? AS text) IS NULL OR y.trang_thai = ?)";
        long tongSo = jdbc.queryForObject("SELECT count(*)" + FROM + where,
                Long.class, taiKhoanId, trangThai, trangThai);
        List<YeuCauNapVi> rows = jdbc.query(SELECT + where + " ORDER BY y.tao_luc DESC, y.id DESC LIMIT ? OFFSET ?",
                MAPPER, taiKhoanId, trangThai, trangThai, limit, offset);
        return new Trang(rows, tongSo);
    }

    @Override
    public void them(YeuCauNapVi y) {
        jdbc.update("""
                INSERT INTO se214.yeu_cau_nap_vi
                    (id, vi_id, ma_yeu_cau_nap, ma_y_dinh, du_lieu_bam, url_quay_lai_hien_thi,
                     ma_nha_cung_cap, so_tien_vnd, don_vi_tien_te, trang_thai, tao_luc, han_thanh_toan,
                     la_mo_phong, nhan_hien_thi, thu_lai_sau)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, y.id(), y.viId(), y.maYeuCauNap(), y.maYDinh(), y.duLieuBam(), y.urlQuayLaiHienThi(),
                y.phien().maNhaCungCap(), y.soTienVnd(), y.donViTienTe(), y.ketQua().trangThai(),
                timestamp(y.taoLuc()), timestamp(y.hanThanhToan()), y.phien().laMoPhong(), y.phien().nhanHienThi(),
                timestamp(y.thuLaiSau()));
    }

    @Override
    public void capNhat(YeuCauNapVi y) {
        YeuCauNapVi.Phien phien = y.phien();
        YeuCauNapVi.KetQua kq = y.ketQua();
        jdbc.update("""
                UPDATE se214.yeu_cau_nap_vi
                SET ma_phien_cong = ?, url_thanh_toan = ?, la_mo_phong = ?, nhan_hien_thi = ?,
                    trang_thai = ?, ma_thu_tien_cong = ?, thoi_diem_thanh_toan_tai_cong = ?, thoi_diem_ghi_nhan = ?,
                    giao_dich_vi_id = ?, ly_do_dong_phien = ?, lease_id = ?, lease_den_luc = ?, thu_lai_sau = ?,
                    cap_nhat_luc = CURRENT_TIMESTAMP
                WHERE id = ?
                """, phien.maPhienCong(), phien.urlThanhToan(), phien.laMoPhong(), phien.nhanHienThi(),
                kq.trangThai(), kq.maThuTienCong(), timestamp(kq.thoiDiemThanhToanTaiCong()),
                timestamp(kq.thoiDiemGhiNhan()), kq.giaoDichViId(), kq.lyDoDongPhien(),
                y.giuCho() == null ? null : y.giuCho().id(),
                y.giuCho() == null ? null : timestamp(y.giuCho().denLuc()), timestamp(y.thuLaiSau()), y.id());
    }

    @Override
    public void capNhatThuLaiSau(UUID id, Instant moc) {
        jdbc.update("""
                UPDATE se214.yeu_cau_nap_vi
                SET thu_lai_sau = ?
                WHERE id = ? AND trang_thai = 'cho_thanh_toan'
                """, timestamp(moc), id);
    }

    @Override
    public void ghiSuKien(SuKienThanhToan s) {
        jdbc.update("""
                INSERT INTO se214.su_kien_thanh_toan
                    (id, yeu_cau_nap_vi_id, ma_nha_cung_cap, ma_su_kien_webhook, ma_thu_tien_cong,
                     trang_thai_tai_cong, hanh_dong, tiep_nhan_luc)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), s.yeuCauId(), s.maNhaCungCap(), s.maSuKienWebhook(), s.maThuTienCong(),
                s.trangThaiTaiCong(), s.hanhDong(), timestamp(s.tiepNhanLuc()));
    }

    @Override
    public List<YeuCauNapVi> findDangChoDaHetHan(Instant moc, int limit) {
        return jdbc.query(SELECT + """
                 WHERE y.trang_thai = 'cho_thanh_toan' AND y.han_thanh_toan <= ?
                   AND (y.thu_lai_sau IS NULL OR y.thu_lai_sau <= ?)
                 ORDER BY y.han_thanh_toan, y.id LIMIT ?
                """, MAPPER, timestamp(moc), timestamp(moc), limit);
    }

    private static Instant docMoc(ResultSet rs, String cot) throws SQLException {
        Timestamp value = rs.getTimestamp(cot);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }
}
