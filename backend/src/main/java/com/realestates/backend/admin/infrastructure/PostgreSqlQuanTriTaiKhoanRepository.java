package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/**
 * Hiện thực PostgreSQL cho nhánh Quản trị Sprint 2 trên schema se214 (V1 + V3).
 * Mọi câu khóa dùng ORDER BY id ASC FOR UPDATE theo Bảng 4 của S2-02.
 */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlQuanTriTaiKhoanRepository implements QuanTriTaiKhoanRepository {

    private static final String COT_TAI_KHOAN =
            "id, email, ho_ten, so_dien_thoai, vai_tro, trang_thai, email_da_xac_minh";

    private static final String COT_YEU_CAU = """
            id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, trang_thai, ly_do_de_xuat,
            snapshot_can_cu::text AS snapshot_can_cu, tao_luc, nguoi_quyet_dinh_id, quyet_dinh_luc, ly_do_quyet_dinh
            """;

    private static final String SQL_TIM_REPLAY = """
            SELECT du_lieu_bam, ket_qua_json::text AS ket_qua_json
            FROM se214.yeu_cau_ghi
            WHERE tai_khoan_id = ? AND loai_thao_tac = ? AND ma_y_dinh = ?
            """;

    private static final String SQL_INSERT_REPLAY = """
            INSERT INTO se214.yeu_cau_ghi (
                id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam,
                ket_qua_json, trang_thai_xu_ly, tao_luc
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), 'hoan_tat', ?)
            """;

    private static final String SQL_INSERT_AUDIT = """
            INSERT INTO se214.nhat_ky_kiem_toan (
                id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, tai_khoan_muc_tieu_id,
                hanh_dong, du_lieu_truoc_sau, ly_do, thoi_diem
            ) VALUES (?, ?, NULL, NULL, ?, ?, CAST(? AS jsonb), ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public PostgreSqlQuanTriTaiKhoanRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    // ------------------------------------------------------------------ Đọc

    @Override
    public TrangTaiKhoan timTaiKhoan(BoLocTaiKhoan boLoc, int trang, int kichThuoc) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (boLoc != null && boLoc.tuKhoa() != null) {
            where.append(" AND (email ILIKE ? ESCAPE '\\' OR ho_ten ILIKE ? ESCAPE '\\' OR so_dien_thoai ILIKE ? ESCAPE '\\')");
            String mau = "%" + thoatLike(boLoc.tuKhoa()) + "%";
            args.add(mau);
            args.add(mau);
            args.add(mau);
        }
        if (boLoc != null && boLoc.vaiTro() != null) {
            where.append(" AND vai_tro = ?");
            args.add(boLoc.vaiTro());
        }
        if (boLoc != null && boLoc.trangThai() != null) {
            where.append(" AND trang_thai = ?");
            args.add(boLoc.trangThai());
        }
        Long tong = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.tai_khoan" + where, Long.class, args.toArray()
        );
        List<Object> argsTrang = new ArrayList<>(args);
        argsTrang.add(kichThuoc);
        argsTrang.add((long) trang * kichThuoc);
        List<TaiKhoanRow> rows = jdbcTemplate.query(
                "SELECT " + COT_TAI_KHOAN + " FROM se214.tai_khoan" + where
                        + " ORDER BY lower(email) ASC, id ASC LIMIT ? OFFSET ?",
                (rs, i) -> mapTaiKhoan(rs, ""),
                argsTrang.toArray()
        );
        return new TrangTaiKhoan(rows, tong == null ? 0L : tong);
    }

    @Override
    public Optional<TaiKhoanRow> docTaiKhoanKhongKhoa(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return Optional.empty();
        }
        List<TaiKhoanRow> rows = jdbcTemplate.query(
                "SELECT " + COT_TAI_KHOAN + " FROM se214.tai_khoan WHERE id = ?",
                (rs, i) -> mapTaiKhoan(rs, ""),
                taiKhoanId
        );
        return rows.stream().findFirst();
    }

    @Override
    public Optional<UUID> docTaiKhoanBiDeXuatKhongKhoa(UUID yeuCauId) {
        if (yeuCauId == null) {
            return Optional.empty();
        }
        List<UUID> rows = jdbcTemplate.query(
                "SELECT tai_khoan_bi_de_xuat_id FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?",
                (rs, i) -> rs.getObject(1, UUID.class),
                yeuCauId
        );
        return rows.stream().findFirst();
    }

    @Override
    public TrangYeuCauKhoa timYeuCauKhoa(String trangThai, int trang, int kichThuoc) {
        String where = trangThai != null ? " WHERE y.trang_thai = ?" : "";
        Object[] argsDem = trangThai != null ? new Object[]{trangThai} : new Object[]{};
        Long tong = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_khoa_tai_khoan y" + where, Long.class, argsDem
        );
        List<Object> args = new ArrayList<>();
        if (trangThai != null) {
            args.add(trangThai);
        }
        args.add(kichThuoc);
        args.add((long) trang * kichThuoc);
        String sql = """
                SELECT y.id, y.tai_khoan_bi_de_xuat_id, y.nguoi_de_xuat_id, y.trang_thai, y.ly_do_de_xuat,
                       y.snapshot_can_cu::text AS snapshot_can_cu, y.tao_luc, y.nguoi_quyet_dinh_id,
                       y.quyet_dinh_luc, y.ly_do_quyet_dinh,
                       m.id AS m_id, m.email AS m_email, m.ho_ten AS m_ho_ten, m.so_dien_thoai AS m_so_dien_thoai,
                       m.vai_tro AS m_vai_tro, m.trang_thai AS m_trang_thai, m.email_da_xac_minh AS m_email_da_xac_minh,
                       d.id AS d_id, d.email AS d_email, d.ho_ten AS d_ho_ten, d.so_dien_thoai AS d_so_dien_thoai,
                       d.vai_tro AS d_vai_tro, d.trang_thai AS d_trang_thai, d.email_da_xac_minh AS d_email_da_xac_minh
                FROM se214.yeu_cau_khoa_tai_khoan y
                JOIN se214.tai_khoan m ON m.id = y.tai_khoan_bi_de_xuat_id
                JOIN se214.tai_khoan d ON d.id = y.nguoi_de_xuat_id
                """ + where + """
                 ORDER BY y.tao_luc DESC, y.id ASC
                 LIMIT ? OFFSET ?
                """;
        List<YeuCauKhoaChiTiet> rows = jdbcTemplate.query(
                sql,
                (rs, i) -> new YeuCauKhoaChiTiet(mapYeuCau(rs), mapTaiKhoan(rs, "m_"), mapTaiKhoan(rs, "d_")),
                args.toArray()
        );
        return new TrangYeuCauKhoa(rows, tong == null ? 0L : tong);
    }

    @Override
    public Optional<BanGhiReplay> timReplay(UUID taiKhoanId, String loaiThaoTac, String maYDinh) {
        return docReplay(SQL_TIM_REPLAY, taiKhoanId, loaiThaoTac, maYDinh);
    }

    // ------------------------------------------------------------------ Trong giao dịch

    @Override
    public void khoaPhienChuaThuHoiTrongGiaoDich(UUID taiKhoanId) {
        jdbcTemplate.query(
                """
                SELECT id FROM se214.phien_xac_thuc
                WHERE tai_khoan_id = ? AND thu_hoi_luc IS NULL
                ORDER BY id ASC
                FOR UPDATE
                """,
                (rs, i) -> rs.getObject(1, UUID.class),
                taiKhoanId
        );
    }

    @Override
    public Optional<YeuCauKhoaRow> khoaYeuCauKhoaTrongGiaoDich(UUID yeuCauId) {
        List<YeuCauKhoaRow> rows = jdbcTemplate.query(
                "SELECT " + COT_YEU_CAU + " FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ? FOR UPDATE",
                (rs, i) -> mapYeuCau(rs),
                yeuCauId
        );
        return rows.stream().findFirst();
    }

    @Override
    public List<YeuCauKhoaRow> khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(UUID taiKhoanId) {
        return jdbcTemplate.query(
                "SELECT " + COT_YEU_CAU + " FROM se214.yeu_cau_khoa_tai_khoan"
                        + " WHERE tai_khoan_bi_de_xuat_id = ? ORDER BY id ASC FOR UPDATE",
                (rs, i) -> mapYeuCau(rs),
                taiKhoanId
        );
    }

    @Override
    public Optional<BanGhiReplay> timReplayTrongGiaoDich(UUID taiKhoanId, String loaiThaoTac, String maYDinh) {
        return docReplay(SQL_TIM_REPLAY + " FOR UPDATE", taiKhoanId, loaiThaoTac, maYDinh);
    }

    @Override
    public List<SuKienViPhamRow> docSuKienViPhamCuaChuTinTrongGiaoDich(UUID chuTinId) {
        record SuKienTam(UUID id, UUID tinId, UUID phienBanKetLuanId, Instant thoiDiem) {
        }
        List<SuKienTam> suKien = jdbcTemplate.query(
                """
                SELECT id, tin_id, phien_ban_ket_luan_id, thoi_diem
                FROM se214.su_kien_vi_pham
                WHERE chu_tin_id = ?
                ORDER BY thoi_diem ASC, id ASC
                """,
                (rs, i) -> new SuKienTam(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tin_id", UUID.class),
                        rs.getObject("phien_ban_ket_luan_id", UUID.class),
                        rs.getTimestamp("thoi_diem").toInstant()
                ),
                chuTinId
        );
        if (suKien.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<UUID>> baoCaoTheoTin = new LinkedHashMap<>();
        jdbcTemplate.query(
                """
                SELECT b.tin_id, b.id
                FROM se214.bao_cao_vi_pham b
                JOIN se214.su_kien_vi_pham s ON s.tin_id = b.tin_id
                WHERE s.chu_tin_id = ? AND b.trang_thai = 'da_xac_nhan'
                ORDER BY b.tin_id ASC, b.id ASC
                """,
                (RowCallbackHandler) rs -> {
                    baoCaoTheoTin.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                            .add(rs.getObject(2, UUID.class));
                },
                chuTinId
        );
        List<SuKienViPhamRow> ketQua = new ArrayList<>(suKien.size());
        for (SuKienTam s : suKien) {
            ketQua.add(new SuKienViPhamRow(
                    s.id(), s.tinId(), s.phienBanKetLuanId(), s.thoiDiem(),
                    baoCaoTheoTin.getOrDefault(s.tinId(), List.of())
            ));
        }
        return List.copyOf(ketQua);
    }

    @Override
    public void taoYeuCauKhoaTrongGiaoDich(YeuCauKhoaRow yc) {
        jdbcTemplate.update(
                """
                INSERT INTO se214.yeu_cau_khoa_tai_khoan (
                    id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, trang_thai, ly_do_de_xuat, snapshot_can_cu, tao_luc
                ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                """,
                yc.id(),
                yc.taiKhoanBiDeXuatId(),
                yc.nguoiDeXuatId(),
                yc.trangThai(),
                yc.lyDoDeXuat(),
                yc.snapshotCanCuJson(),
                Timestamp.from(yc.taoLuc())
        );
    }

    @Override
    public void capNhatQuyetDinhYeuCauKhoaTrongGiaoDich(
            UUID yeuCauId,
            String trangThaiMoi,
            UUID nguoiQuyetDinhId,
            Instant quyetDinhLuc,
            String lyDoQuyetDinh
    ) {
        int n = jdbcTemplate.update(
                """
                UPDATE se214.yeu_cau_khoa_tai_khoan
                SET trang_thai = ?, nguoi_quyet_dinh_id = ?, quyet_dinh_luc = ?, ly_do_quyet_dinh = ?
                WHERE id = ? AND trang_thai = 'cho_admin'
                """,
                trangThaiMoi,
                nguoiQuyetDinhId,
                Timestamp.from(quyetDinhLuc),
                lyDoQuyetDinh,
                yeuCauId
        );
        if (n != 1) {
            throw new IllegalStateException("Phiếu khóa " + yeuCauId + " không còn ở trạng thái cho_admin dưới khóa.");
        }
    }

    @Override
    public void luuReplayTrongGiaoDich(
            UUID taiKhoanId,
            String loaiThaoTac,
            String maYDinh,
            String duLieuBam,
            String ketQuaJson,
            Instant taoLuc
    ) {
        jdbcTemplate.update(
                SQL_INSERT_REPLAY,
                UUID.randomUUID(),
                taiKhoanId,
                loaiThaoTac,
                maYDinh,
                duLieuBam,
                ketQuaJson,
                Timestamp.from(taoLuc)
        );
    }

    @Override
    public void ghiNhatKyTaiKhoanTrongGiaoDich(
            UUID nguoiThucHienId,
            UUID taiKhoanMucTieuId,
            String hanhDong,
            String duLieuTruocSauJson,
            String lyDo,
            Instant thoiDiem
    ) {
        jdbcTemplate.update(
                SQL_INSERT_AUDIT,
                UUID.randomUUID(),
                nguoiThucHienId,
                taiKhoanMucTieuId,
                hanhDong,
                duLieuTruocSauJson,
                lyDo,
                Timestamp.from(thoiDiem)
        );
    }

    // ------------------------------------------------------------------ Ánh xạ

    private Optional<BanGhiReplay> docReplay(String sql, UUID taiKhoanId, String loaiThaoTac, String maYDinh) {
        List<BanGhiReplay> rows = jdbcTemplate.query(
                sql,
                (rs, i) -> new BanGhiReplay(rs.getString("du_lieu_bam"), rs.getString("ket_qua_json")),
                taiKhoanId,
                loaiThaoTac,
                maYDinh
        );
        return rows.stream().findFirst();
    }

    private static TaiKhoanRow mapTaiKhoan(ResultSet rs, String prefix) throws SQLException {
        return new TaiKhoanRow(
                rs.getObject(prefix + "id", UUID.class),
                rs.getString(prefix + "email"),
                rs.getString(prefix + "ho_ten"),
                rs.getString(prefix + "so_dien_thoai"),
                rs.getString(prefix + "vai_tro"),
                rs.getString(prefix + "trang_thai"),
                rs.getBoolean(prefix + "email_da_xac_minh")
        );
    }

    private static YeuCauKhoaRow mapYeuCau(ResultSet rs) throws SQLException {
        Timestamp quyetDinhLuc = rs.getTimestamp("quyet_dinh_luc");
        return new YeuCauKhoaRow(
                rs.getObject("id", UUID.class),
                rs.getObject("tai_khoan_bi_de_xuat_id", UUID.class),
                rs.getObject("nguoi_de_xuat_id", UUID.class),
                rs.getString("trang_thai"),
                rs.getString("ly_do_de_xuat"),
                rs.getString("snapshot_can_cu"),
                rs.getTimestamp("tao_luc").toInstant(),
                rs.getObject("nguoi_quyet_dinh_id", UUID.class),
                quyetDinhLuc != null ? quyetDinhLuc.toInstant() : null,
                rs.getString("ly_do_quyet_dinh")
        );
    }

    private static String thoatLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
