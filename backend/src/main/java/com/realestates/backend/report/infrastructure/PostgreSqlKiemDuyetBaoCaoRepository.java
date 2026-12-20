package com.realestates.backend.report.infrastructure;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.domain.AnhTinTruyCap;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.moderation.dto.AnhHienThi;
import com.realestates.backend.moderation.dto.GiaQuyDoiHienThi;
import com.realestates.backend.moderation.dto.PhienBanNoiDung;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository;
import com.realestates.backend.report.domain.KiemTraQuyetDinhBaoCao;
import com.realestates.backend.report.dto.AnhBangChungHienThi;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TomTatBaoCaoChoKdvResponse;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlKiemDuyetBaoCaoRepository implements KiemDuyetBaoCaoRepository {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TRANG_THAI_CHO_XU_LY = "cho_xu_ly";
    private static final String TRANG_THAI_DA_DONG = "da_dong";
    private static final String LY_DO_DONG_TIN_DA_XOA = "tin_da_xoa";
    private static final String TRANG_THAI_TIN_DA_XOA = "da_xoa";
    private static final String TRANG_THAI_TIN_BI_GO = "bi_go_vi_pham";

    private record BaoCaoTinBanRow(
            UUID id,
            UUID tinId,
            UUID nguoiGuiId,
            UUID phienBanThamChieuId,
            String lyDo,
            String moTa,
            String trangThai,
            Timestamp guiLuc,
            String lyDoDong,
            Timestamp dongLuc,
            UUID phienBanKetLuanId,
            UUID nguoiXuLyId,
            Timestamp xuLyLuc,
            String lyDoQuyetDinh,
            String trangThaiTin,
            long phienBanCapNhatTin,
            UUID phienBanDaDuyetId,
            Integer soPhienBan,
            String tieuDe,
            String moTaTin,
            String loaiGiaoDich,
            String loaiBds,
            BigDecimal giaGoc,
            String donViGia,
            BigDecimal dienTichM2,
            String diaChi,
            String khuVuc,
            BigDecimal viDo,
            BigDecimal kinhDo,
            Timestamp taoLucBan,
            UUID chuTinId
    ) {
    }

    private record AnhTinRow(UUID id, UUID phienBanId, int thuTu) {
    }

    private record AnhBangChungRow(UUID id, UUID baoCaoId, int thuTu) {
    }

    private record TinKhoaDayDuRow(
            UUID id,
            UUID chuId,
            String trangThai,
            UUID phienBanDaDuyetId,
            long phienBanCapNhat,
            String lyDoNgungHienThi
    ) {
    }

    private record BaoCaoKhoaRow(
            UUID id,
            UUID tinId,
            UUID nguoiGuiId,
            String trangThai,
            String lyDoDong,
            Instant dongLuc
    ) {
    }

    private record ThongKeViPhamRow(int soTinViPham, Instant mocViPhamMoiNhat) {
    }

    private static final String COT_BAO_CAO_VA_BAN_DA_DUYET = """
            SELECT b.id, b.tin_id, b.nguoi_gui_id, b.phien_ban_tham_chieu_id, b.ly_do, b.mo_ta,
                   b.trang_thai, b.gui_luc, b.ly_do_dong, b.dong_luc, b.phien_ban_ket_luan_id,
                   b.nguoi_xu_ly_id, b.xu_ly_luc, b.ly_do_quyet_dinh,
                   t.trang_thai AS trang_thai_tin, t.phien_ban_cap_nhat AS phien_ban_cap_nhat_tin,
                   t.phien_ban_da_duyet_id, t.chu_id AS chu_tin_id,
                   p.so_phien_ban, p.tieu_de, p.mo_ta AS mo_ta_tin, p.loai_giao_dich, p.loai_bds,
                   p.gia_goc, p.don_vi_gia, p.dien_tich_m2, p.dia_chi, p.khu_vuc, p.vi_do, p.kinh_do,
                   p.tao_luc AS tao_luc_ban
            FROM se214.bao_cao_vi_pham b
            JOIN se214.tin_bat_dong_san t ON t.id = b.tin_id
            LEFT JOIN se214.phien_ban_tin p ON p.id = t.phien_ban_da_duyet_id AND p.tin_id = t.id
            """;

    private static final String SQL_DEM_BAO_CAO_THEO_TRANG_THAI = """
            SELECT COUNT(*)
            FROM se214.bao_cao_vi_pham
            WHERE trang_thai = ?
            """;

    private static final String SQL_DANH_SACH_BAO_CAO = """
            SELECT b.id, b.tin_id, b.nguoi_gui_id, b.ly_do, b.trang_thai, b.gui_luc, b.ly_do_dong,
                   t.trang_thai AS trang_thai_tin, t.phien_ban_da_duyet_id, p.tieu_de
            FROM se214.bao_cao_vi_pham b
            JOIN se214.tin_bat_dong_san t ON t.id = b.tin_id
            LEFT JOIN se214.phien_ban_tin p ON p.id = t.phien_ban_da_duyet_id AND t.trang_thai <> 'da_xoa'
            WHERE b.trang_thai = ?
            ORDER BY b.gui_luc DESC, b.id ASC
            LIMIT ? OFFSET ?
            """;

    private static final String SQL_CHI_TIET_BAO_CAO = COT_BAO_CAO_VA_BAN_DA_DUYET + """
            WHERE b.id = ?
            """;

    private static final String SQL_DOC_ANH_TIN_THEO_PHIEN_BAN = """
            SELECT id, phien_ban_tin_id, thu_tu
            FROM se214.anh_tin
            WHERE phien_ban_tin_id = ANY(?)
              AND trang_thai = 'da_gan'
            ORDER BY phien_ban_tin_id, thu_tu ASC
            """;

    private static final String SQL_DOC_ANH_BANG_CHUNG = """
            SELECT id, bao_cao_id, thu_tu
            FROM se214.anh_bang_chung
            WHERE bao_cao_id = ANY(?)
              AND trang_thai = 'da_gan'
            ORDER BY bao_cao_id, thu_tu ASC
            """;

    private static final String SQL_DOC_ANH_TIN_NGU_CANH_BAO_CAO = """
            SELECT b.tin_id AS tin_id_bao_cao,
                   a.id,
                   a.chu_id,
                   p.tin_id AS tin_id_anh,
                   a.phien_ban_tin_id,
                   a.khoa_tep_goc,
                   a.khoa_anh_hien_thi,
                   a.mime_type,
                   a.trang_thai AS trang_thai_anh,
                   t.trang_thai AS trang_thai_tin,
                   t.phien_ban_hien_tai_id,
                   t.phien_ban_da_duyet_id,
                   (chu.trang_thai = 'hoat_dong') AS chu_tin_hoat_dong
            FROM se214.bao_cao_vi_pham b
            JOIN se214.anh_tin a ON a.id = ?
            LEFT JOIN se214.phien_ban_tin p ON p.id = a.phien_ban_tin_id
            LEFT JOIN se214.tin_bat_dong_san t ON t.id = p.tin_id
            LEFT JOIN se214.tai_khoan chu ON chu.id = t.chu_id
            WHERE b.id = ?
            """;

    private static final String SQL_DOC_THONG_TIN_KHOA_SO_BO = """
            SELECT b.id AS bao_cao_id, b.tin_id, t.chu_id, b.nguoi_gui_id
            FROM se214.bao_cao_vi_pham b
            JOIN se214.tin_bat_dong_san t ON t.id = b.tin_id
            WHERE b.id = ?
            """;

    private static final String SQL_TIM_YEU_CAU_GHI = """
            SELECT du_lieu_bam, ket_qua_json::text AS ket_qua_json
            FROM se214.yeu_cau_ghi
            WHERE tai_khoan_id = ?
              AND loai_thao_tac = ?
              AND ma_y_dinh = ?
            """;

    private static final String SQL_DOC_TRANG_THAI_PHIEU_KHOA_CUA_CHU = """
            SELECT COALESCE(BOOL_OR(trang_thai = 'cho_admin'), false) AS co_phieu_cho_admin,
                   MAX(quyet_dinh_luc) FILTER (WHERE trang_thai = 'bi_tu_choi') AS moc_tu_choi_gan_nhat
            FROM se214.yeu_cau_khoa_tai_khoan
            WHERE tai_khoan_bi_de_xuat_id = ?
            """;

    private static final String SQL_DOC_TRANG_THAI_VA_VAI_TRO_TAI_KHOAN = """
            SELECT trang_thai, vai_tro
            FROM se214.tai_khoan
            WHERE id = ?
            """;

    private static final String SQL_KHOA_TIN = """
            SELECT id, chu_id, trang_thai, phien_ban_da_duyet_id, phien_ban_cap_nhat, ly_do_ngung_hien_thi
            FROM se214.tin_bat_dong_san
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String SQL_KHOA_GOI_CHUA_KET_THUC = """
            SELECT id
            FROM se214.goi_day_tin
            WHERE tin_id = ?
              AND trang_thai IN ('dang_hoat_dong', 'tam_dung_cho_duyet')
            ORDER BY id ASC
            FOR UPDATE
            """;

    private static final String SQL_KHOA_BAO_CAO = """
            SELECT id, tin_id, nguoi_gui_id, trang_thai, ly_do_dong, dong_luc
            FROM se214.bao_cao_vi_pham
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String SQL_DONG_BAO_CAO_TIN_DA_XOA = """
            UPDATE se214.bao_cao_vi_pham
            SET trang_thai = 'da_dong',
                ly_do_dong = 'tin_da_xoa',
                dong_luc = ?,
                nguoi_xu_ly_id = ?,
                xu_ly_luc = ?
            WHERE id = ?
            """;

    private static final String SQL_CAP_NHAT_KET_LUAN_BAO_CAO = """
            UPDATE se214.bao_cao_vi_pham
            SET trang_thai = ?,
                phien_ban_ket_luan_id = ?,
                nguoi_xu_ly_id = ?,
                xu_ly_luc = ?,
                ly_do_quyet_dinh = ?
            WHERE id = ?
            """;

    private static final String SQL_GO_TIN_VI_PHAM = """
            UPDATE se214.tin_bat_dong_san
            SET trang_thai = 'bi_go_vi_pham',
                ly_do_ngung_hien_thi = ?,
                phien_ban_cap_nhat = ?
            WHERE id = ?
            """;

    private static final String SQL_INSERT_SU_KIEN_GOI_TRUOC_KHI_KET_THUC = """
            INSERT INTO se214.su_kien_goi (
                id, goi_id, nguoi_thuc_hien_id, loai, thoi_luong_truoc, thoi_luong_sau, thoi_diem
            )
            SELECT ?, id, ?, 'ket_thuc_do_go_vi_pham',
                   CASE WHEN trang_thai = 'dang_hoat_dong'
                        THEN GREATEST(het_han_luc - CAST(? AS timestamptz), interval '0 seconds')
                        ELSE thoi_luong_con_lai END,
                   interval '0 seconds', ?
            FROM se214.goi_day_tin
            WHERE id = ?
            """;

    private static final String SQL_KET_THUC_GOI_DO_GO_TIN = """
            UPDATE se214.goi_day_tin
            SET trang_thai = 'ket_thuc_do_go_tin',
                thoi_luong_con_lai = interval '0 seconds',
                het_han_luc = NULL
            WHERE id = ?
            """;

    private static final String SQL_INSERT_SU_KIEN_VI_PHAM = """
            INSERT INTO se214.su_kien_vi_pham (
                id, tin_id, chu_tin_id, phien_ban_ket_luan_id, thoi_diem
            ) VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (tin_id) DO NOTHING
            """;

    private static final String SQL_THONG_KE_VI_PHAM_CHU = """
            SELECT COUNT(*) AS so_tin_vi_pham, MAX(thoi_diem) AS moc_vi_pham_moi_nhat
            FROM se214.su_kien_vi_pham
            WHERE chu_tin_id = ?
            """;

    private static final String SQL_INSERT_THONG_BAO = """
            INSERT INTO se214.thong_bao (
                id, nguoi_nhan_id, bao_cao_id, loai_thong_bao, tieu_de, noi_dung, da_doc, tao_luc
            ) VALUES (?, ?, ?, ?, ?, ?, false, ?)
            ON CONFLICT (bao_cao_id, loai_thong_bao) DO NOTHING
            """;

    private static final String SQL_INSERT_YEU_CAU_GHI_S2 = """
            INSERT INTO se214.yeu_cau_ghi (
                id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam,
                ket_qua_json, trang_thai_xu_ly, tao_luc
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), 'hoan_tat', ?)
            """;

    private static final String SQL_INSERT_AUDIT = """
            INSERT INTO se214.nhat_ky_kiem_toan (
                id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong, du_lieu_truoc_sau, ly_do, thoi_diem
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public PostgreSqlKiemDuyetBaoCaoRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public long demBaoCaoTheoTrangThai(String trangThai) {
        Long total = jdbcTemplate.queryForObject(SQL_DEM_BAO_CAO_THEO_TRANG_THAI, Long.class, trangThai);
        return total == null ? 0L : total;
    }

    @Override
    public List<TomTatBaoCaoChoKdvResponse> docDanhSachBaoCao(String trangThai, int boQua, int gioiHan) {
        return jdbcTemplate.query(
                SQL_DANH_SACH_BAO_CAO,
                (rs, rowNum) -> new TomTatBaoCaoChoKdvResponse(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tin_id", UUID.class),
                        rs.getObject("nguoi_gui_id", UUID.class),
                        rs.getString("ly_do"),
                        rs.getString("trang_thai"),
                        toInstant(rs.getTimestamp("gui_luc")),
                        rs.getString("ly_do_dong"),
                        rs.getString("trang_thai_tin"),
                        rs.getObject("phien_ban_da_duyet_id", UUID.class),
                        rs.getString("tieu_de")
                ),
                trangThai,
                gioiHan,
                boQua
        );
    }

    @Override
    public Optional<BaoCaoChoKdvResponse> docChiTietBaoCao(UUID baoCaoId) {
        if (baoCaoId == null) {
            return Optional.empty();
        }
        List<BaoCaoTinBanRow> rows = jdbcTemplate.query(
                SQL_CHI_TIET_BAO_CAO,
                (rs, rowNum) -> mapRow(rs),
                baoCaoId
        );
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(ganAnhVaChuyenDto(rows).get(0));
    }

    @Override
    public Optional<AnhTinTrongBaoCao> docAnhTinTrongNguCanhBaoCao(UUID baoCaoId, UUID anhId) {
        if (baoCaoId == null || anhId == null) {
            return Optional.empty();
        }
        List<AnhTinTrongBaoCao> rows = jdbcTemplate.query(
                SQL_DOC_ANH_TIN_NGU_CANH_BAO_CAO,
                (rs, rowNum) -> new AnhTinTrongBaoCao(
                        rs.getObject("tin_id_bao_cao", UUID.class),
                        rs.getObject("tin_id_anh", UUID.class),
                        new AnhTinTruyCap(
                                rs.getObject("id", UUID.class),
                                rs.getObject("chu_id", UUID.class),
                                rs.getString("trang_thai_anh"),
                                rs.getString("khoa_tep_goc"),
                                rs.getString("khoa_anh_hien_thi"),
                                rs.getString("mime_type"),
                                rs.getObject("phien_ban_tin_id", UUID.class),
                                rs.getString("trang_thai_tin"),
                                rs.getObject("phien_ban_hien_tai_id", UUID.class),
                                rs.getObject("phien_ban_da_duyet_id", UUID.class),
                                rs.getBoolean("chu_tin_hoat_dong")
                        )
                ),
                anhId,
                baoCaoId
        );
        return rows.stream().findFirst();
    }

    @Override
    public Optional<ThongTinKhoaSoBo> docThongTinKhoaSoBo(UUID baoCaoId) {
        if (baoCaoId == null) {
            return Optional.empty();
        }
        try {
            ThongTinKhoaSoBo info = jdbcTemplate.queryForObject(
                    SQL_DOC_THONG_TIN_KHOA_SO_BO,
                    (rs, rowNum) -> new ThongTinKhoaSoBo(
                            rs.getObject("bao_cao_id", UUID.class),
                            rs.getObject("tin_id", UUID.class),
                            rs.getObject("chu_id", UUID.class),
                            rs.getObject("nguoi_gui_id", UUID.class)
                    ),
                    baoCaoId
            );
            return Optional.ofNullable(info);
        } catch (EmptyResultDataAccessException ex) {
            return Optional.empty();
        }
    }

    private Optional<KetQuaYeuCauXuLyBaoCao> timYeuCauXuLyBaoCao(UUID kdvId, String maYDinh) {
        return jdbcTemplate.query(
                SQL_TIM_YEU_CAU_GHI,
                (rs, rowNum) -> parseSnapshot(rs.getString("du_lieu_bam"), rs.getString("ket_qua_json")),
                kdvId,
                LOAI_THAO_TAC_XU_LY_BAO_CAO,
                maYDinh
        ).stream().findFirst();
    }

    @Override
    public KetQuaQuyetDinhBaoCaoResponse quyetDinhTrongTransaction(
            DuLieuQuyetDinhBaoCao duLieu, Clock clock, ThongTinKhoaSoBo thongTin
    ) {
        UUID kdvId = duLieu.nguoiXuLy().getTaiKhoanId();

        Optional<KetQuaYeuCauXuLyBaoCao> replayOpt = timYeuCauXuLyBaoCao(kdvId, duLieu.maYDinh());
        if (replayOpt.isPresent()) {
            KetQuaYeuCauXuLyBaoCao replay = replayOpt.get();
            if (!replay.duLieuBam().equals(duLieu.duLieuBam())) {
                throw new LoiNghiepVuXuLyBaoCaoException(
                        LoaiLoiXuLyBaoCao.XUNG_DOT_MA_Y_DINH,
                        "Mã Idempotency-Key đã được sử dụng cho một nội dung quyết định khác."
                );
            }
            return replay.ketQua();
        }

        if (thongTin == null) {
            throw new LoiNghiepVuXuLyBaoCaoException(
                    LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                    "Không tìm thấy báo cáo."
            );
        }

        TinKhoaDayDuRow tin = jdbcTemplate.query(
                SQL_KHOA_TIN,
                (rs, rowNum) -> new TinKhoaDayDuRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("chu_id", UUID.class),
                        rs.getString("trang_thai"),
                        rs.getObject("phien_ban_da_duyet_id", UUID.class),
                        rs.getLong("phien_ban_cap_nhat"),
                        rs.getString("ly_do_ngung_hien_thi")
                ),
                thongTin.tinId()
        ).stream().findFirst().orElseThrow(() -> new LoiNghiepVuXuLyBaoCaoException(
                LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                "Không tìm thấy tin liên quan tới báo cáo."
        ));

        List<UUID> goiChuaKetThuc = KiemTraQuyetDinhBaoCao.KET_LUAN_XAC_NHAN.equals(duLieu.ketLuan())
                && !TRANG_THAI_TIN_DA_XOA.equals(tin.trangThai())
                && !TRANG_THAI_TIN_BI_GO.equals(tin.trangThai())
                ? jdbcTemplate.query(SQL_KHOA_GOI_CHUA_KET_THUC,
                        (rs, rowNum) -> rs.getObject("id", UUID.class), tin.id())
                : List.of();

        BaoCaoKhoaRow baoCao = jdbcTemplate.query(
                SQL_KHOA_BAO_CAO,
                (rs, rowNum) -> new BaoCaoKhoaRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tin_id", UUID.class),
                        rs.getObject("nguoi_gui_id", UUID.class),
                        rs.getString("trang_thai"),
                        rs.getString("ly_do_dong"),
                        toInstant(rs.getTimestamp("dong_luc"))
                ),
                duLieu.baoCaoId()
        ).stream().findFirst().orElseThrow(() -> new LoiNghiepVuXuLyBaoCaoException(
                LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                "Không tìm thấy báo cáo."
        ));

        Instant mocHienTai = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Timestamp thoiDiemTs = Timestamp.from(mocHienTai);
        if (TRANG_THAI_DA_DONG.equals(baoCao.trangThai()) && LY_DO_DONG_TIN_DA_XOA.equals(baoCao.lyDoDong())) {
            ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_dong_tin_xoa",
                    "Báo cáo đã được đóng",
                    "Tin đăng bạn báo cáo đã được chủ tin xóa trước khi kiểm duyệt viên xử lý.",
                    thoiDiemTs
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    TRANG_THAI_DA_DONG,
                    LY_DO_DONG_TIN_DA_XOA,
                    null,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    baoCao.dongLuc()
            );
            luuYeuCauGhi(kdvId, duLieu, ketQua, thoiDiemTs);
            return ketQua;
        }

        if (TRANG_THAI_TIN_DA_XOA.equals(tin.trangThai()) && TRANG_THAI_CHO_XU_LY.equals(baoCao.trangThai())) {
            jdbcTemplate.update(SQL_DONG_BAO_CAO_TIN_DA_XOA, thoiDiemTs, kdvId, thoiDiemTs, baoCao.id());
            ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_dong_tin_xoa",
                    "Báo cáo đã được đóng",
                    "Tin đăng bạn báo cáo đã được chủ tin xóa trước khi kiểm duyệt viên xử lý.",
                    thoiDiemTs
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    TRANG_THAI_DA_DONG,
                    LY_DO_DONG_TIN_DA_XOA,
                    null,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    mocHienTai
            );
            luuYeuCauGhiVaAudit(tin, baoCao, "dong_bao_cao_tin_xoa", null, duLieu, ketQua, thoiDiemTs);
            return ketQua;
        }

        if (!TRANG_THAI_CHO_XU_LY.equals(baoCao.trangThai())) {
            throw new LoiNghiepVuXuLyBaoCaoException(
                    LoaiLoiXuLyBaoCao.BAO_CAO_DA_XU_LY,
                    "Báo cáo đã được xử lý trước đó."
            );
        }

        if (duLieu.phienBanCapNhatDaXem() != tin.phienBanCapNhat()
                || tin.phienBanDaDuyetId() == null
                || !duLieu.phienBanDaDuyetDaXemId().equals(tin.phienBanDaDuyetId())) {
            throw new LoiNghiepVuXuLyBaoCaoException(
                    LoaiLoiXuLyBaoCao.PHIEN_BAN_CU,
                    "Phiên bản đã duyệt hoặc trạng thái tin đã thay đổi. Vui lòng tải lại trước khi quyết định."
            );
        }

        UUID phienBanKetLuanId = tin.phienBanDaDuyetId();
        if (KiemTraQuyetDinhBaoCao.KET_LUAN_BAC_BO.equals(duLieu.ketLuan())) {
            jdbcTemplate.update(
                    SQL_CAP_NHAT_KET_LUAN_BAO_CAO,
                    "da_bac_bo",
                    phienBanKetLuanId,
                    kdvId,
                    thoiDiemTs,
                    duLieu.lyDo(),
                    baoCao.id()
            );
            ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_bac_bo",
                    "Báo cáo vi phạm đã bị bác bỏ",
                    "Kiểm duyệt viên đã xem xét và bác bỏ báo cáo của bạn. Lý do: " + duLieu.lyDo(),
                    thoiDiemTs
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    "da_bac_bo",
                    null,
                    phienBanKetLuanId,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    mocHienTai
            );
            luuYeuCauGhiVaAudit(tin, baoCao, "bac_bo_bao_cao", duLieu.lyDo(), duLieu, ketQua, thoiDiemTs);
            return ketQua;
        }

        jdbcTemplate.update(
                SQL_CAP_NHAT_KET_LUAN_BAO_CAO,
                "da_xac_nhan",
                phienBanKetLuanId,
                kdvId,
                thoiDiemTs,
                duLieu.lyDo(),
                baoCao.id()
        );

        String trangThaiTinSau = tin.trangThai();
        long phienBanCapNhatSau = tin.phienBanCapNhat();
        if (!TRANG_THAI_TIN_BI_GO.equals(tin.trangThai())) {
            phienBanCapNhatSau = tin.phienBanCapNhat() + 1;
            trangThaiTinSau = TRANG_THAI_TIN_BI_GO;
            jdbcTemplate.update(
                    SQL_GO_TIN_VI_PHAM,
                    duLieu.lyDo(),
                    phienBanCapNhatSau,
                    tin.id()
            );
            for (UUID goiId : goiChuaKetThuc) {
                jdbcTemplate.update(
                        SQL_INSERT_SU_KIEN_GOI_TRUOC_KHI_KET_THUC,
                        UUID.randomUUID(),
                        kdvId,
                        thoiDiemTs,
                        thoiDiemTs,
                        goiId
                );
                jdbcTemplate.update(SQL_KET_THUC_GOI_DO_GO_TIN, goiId);
            }
        }

        jdbcTemplate.update(
                SQL_INSERT_SU_KIEN_VI_PHAM,
                UUID.randomUUID(),
                tin.id(),
                tin.chuId(),
                phienBanKetLuanId,
                thoiDiemTs
        );

        ThongKeViPhamRow thongKe = jdbcTemplate.queryForObject(
                SQL_THONG_KE_VI_PHAM_CHU,
                (rs, rowNum) -> new ThongKeViPhamRow(
                        rs.getInt("so_tin_vi_pham"),
                        toInstant(rs.getTimestamp("moc_vi_pham_moi_nhat"))
                ),
                tin.chuId()
        );
        // Phiếu khóa được tạo và quyết định dưới cùng khóa tài khoản chủ tin.
        boolean coTheDeXuatKhoa = chuTinDuDieuKienDeXuatKhoa(tin.chuId(), duLieu.taiKhoanDaKhoa())
                && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                        SQL_DOC_TRANG_THAI_PHIEU_KHOA_CUA_CHU,
                        (rs, rowNum) -> MaTranQuyenSprint2.duDieuKienDeXuatKhoa(
                                thongKe.soTinViPham(),
                                rs.getBoolean("co_phieu_cho_admin"),
                                toInstant(rs.getTimestamp("moc_tu_choi_gan_nhat")),
                                thongKe.mocViPhamMoiNhat()
                        ),
                        tin.chuId()
                ));

        ghiThongBaoAnToan(
                baoCao.nguoiGuiId(),
                baoCao.id(),
                "bao_cao_xac_nhan",
                "Báo cáo vi phạm đã được xác nhận",
                "Tin đăng vi phạm đã được gỡ khỏi hệ thống. Lý do: " + duLieu.lyDo(),
                thoiDiemTs
        );

        KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                baoCao.id(),
                tin.id(),
                "da_xac_nhan",
                null,
                phienBanKetLuanId,
                trangThaiTinSau,
                phienBanCapNhatSau,
                coTheDeXuatKhoa,
                mocHienTai
        );
        luuYeuCauGhiVaAudit(tin, baoCao, "xac_nhan_vi_pham", duLieu.lyDo(), duLieu, ketQua, thoiDiemTs);
        return ketQua;
    }

    private boolean chuTinDuDieuKienDeXuatKhoa(UUID chuTinId, Map<UUID, TaiKhoan> taiKhoanDaKhoa) {
        TaiKhoan chuTin = taiKhoanDaKhoa == null ? null : taiKhoanDaKhoa.get(chuTinId);
        if (chuTin != null) {
            return KiemDuyetBaoCaoRepository.chuTinDuDieuKienDeXuatKhoa(chuTin);
        }
        List<Boolean> ketQua = jdbcTemplate.query(
                SQL_DOC_TRANG_THAI_VA_VAI_TRO_TAI_KHOAN,
                (rs, rowNum) -> TrangThaiTaiKhoan.HOAT_DONG.getGiaTri().equals(rs.getString("trang_thai"))
                        && !VaiTroTaiKhoan.QUAN_TRI_VIEN.getGiaTri().equals(rs.getString("vai_tro")),
                chuTinId
        );
        return !ketQua.isEmpty() && Boolean.TRUE.equals(ketQua.get(0));
    }

    private void ghiThongBaoAnToan(
            UUID nguoiNhanId,
            UUID baoCaoId,
            String loaiThongBao,
            String tieuDe,
            String noiDung,
            Timestamp taoLuc
    ) {
        jdbcTemplate.update(
                SQL_INSERT_THONG_BAO,
                UUID.randomUUID(),
                nguoiNhanId,
                baoCaoId,
                loaiThongBao,
                tieuDe,
                noiDung,
                taoLuc
        );
    }

    private void luuYeuCauGhi(
            UUID kdvId,
            DuLieuQuyetDinhBaoCao duLieu,
            KetQuaQuyetDinhBaoCaoResponse ketQua,
            Timestamp thoiDiemTs
    ) {
        jdbcTemplate.update(
                SQL_INSERT_YEU_CAU_GHI_S2,
                UUID.randomUUID(),
                kdvId,
                LOAI_THAO_TAC_XU_LY_BAO_CAO,
                duLieu.maYDinh(),
                duLieu.duLieuBam(),
                taoSnapshotJson(ketQua),
                thoiDiemTs
        );
    }

    private void luuYeuCauGhiVaAudit(
            TinKhoaDayDuRow tin,
            BaoCaoKhoaRow baoCao,
            String hanhDongAudit,
            String lyDoAudit,
            DuLieuQuyetDinhBaoCao duLieu,
            KetQuaQuyetDinhBaoCaoResponse ketQua,
            Timestamp thoiDiemTs
    ) {
        UUID kdvId = duLieu.nguoiXuLy().getTaiKhoanId();
        luuYeuCauGhi(kdvId, duLieu, ketQua, thoiDiemTs);
        Map<String, Object> audit = Map.of(
                "truoc", trangThaiAudit(baoCao.id(), baoCao.trangThai(), tin.trangThai(), tin.phienBanCapNhat()),
                "sau", trangThaiAudit(baoCao.id(), ketQua.trangThaiBaoCao(), ketQua.trangThaiTin(), ketQua.phienBanCapNhat())
        );
        jdbcTemplate.update(
                SQL_INSERT_AUDIT,
                UUID.randomUUID(),
                kdvId,
                tin.id(),
                ketQua.phienBanKetLuanId(),
                hanhDongAudit,
                ChuanHoaJson.toJsonString(audit),
                lyDoAudit,
                thoiDiemTs
        );
    }

    private static Map<String, Object> trangThaiAudit(
            UUID baoCaoId, String trangThaiBaoCao, String trangThaiTin, long phienBanCapNhat
    ) {
        return Map.of(
                "baoCaoId", baoCaoId.toString(),
                "trangThaiBaoCao", trangThaiBaoCao,
                "trangThaiTin", trangThaiTin,
                "phienBanCapNhat", phienBanCapNhat
        );
    }

    private static String taoSnapshotJson(KetQuaQuyetDinhBaoCaoResponse ketQua) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("baoCaoId", ketQua.baoCaoId().toString());
        body.put("tinId", ketQua.tinId().toString());
        body.put("trangThaiBaoCao", ketQua.trangThaiBaoCao());
        body.put("ketLuan", ketQua.ketLuan());
        body.put("lyDoDong", ketQua.lyDoDong());
        body.put("phienBanKetLuanId", ketQua.phienBanKetLuanId() == null ? null : ketQua.phienBanKetLuanId().toString());
        body.put("trangThaiTin", ketQua.trangThaiTin());
        body.put("phienBanCapNhat", ketQua.phienBanCapNhat());
        body.put("coTheDeXuatKhoa", ketQua.coTheDeXuatKhoa());
        body.put("xuLyLuc", ketQua.xuLyLuc().toString());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("httpStatus", 200);
        snapshot.put("etag", "\"" + ketQua.phienBanCapNhat() + "\"");
        snapshot.put("location", null);
        snapshot.put("body", body);
        return ChuanHoaJson.toJsonString(snapshot);
    }

    private static KetQuaYeuCauXuLyBaoCao parseSnapshot(String duLieuBam, String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalStateException("Bản ghi Replay yeu_cau_ghi thiếu ket_qua_json.");
        }
        JsonNode root = OBJECT_MAPPER.readTree(rawJson);
        JsonNode body = root.has("body") && root.get("body").isObject() ? root.get("body") : root;
        UUID baoCaoId = UUID.fromString(body.get("baoCaoId").asString());
        UUID tinId = UUID.fromString(body.get("tinId").asString());
        String trangThaiBaoCao = body.get("trangThaiBaoCao").asString();
        JsonNode lyDoDongNode = body.get("lyDoDong");
        String lyDoDong = (lyDoDongNode == null || lyDoDongNode.isNull()) ? null : lyDoDongNode.asString();
        JsonNode pbNode = body.get("phienBanKetLuanId");
        UUID phienBanKetLuanId = (pbNode == null || pbNode.isNull()) ? null : UUID.fromString(pbNode.asString());
        String trangThaiTin = body.get("trangThaiTin").asString();
        long phienBanCapNhat = body.get("phienBanCapNhat").asLong();
        boolean coTheDeXuatKhoa = body.get("coTheDeXuatKhoa").asBoolean();
        Instant xuLyLuc = Instant.parse(body.get("xuLyLuc").asString());

        KetQuaQuyetDinhBaoCaoResponse res = new KetQuaQuyetDinhBaoCaoResponse(
                baoCaoId,
                tinId,
                trangThaiBaoCao,
                lyDoDong,
                phienBanKetLuanId,
                trangThaiTin,
                phienBanCapNhat,
                coTheDeXuatKhoa,
                xuLyLuc
        );
        return new KetQuaYeuCauXuLyBaoCao(duLieuBam, phienBanCapNhat, res);
    }

    private List<BaoCaoChoKdvResponse> ganAnhVaChuyenDto(List<BaoCaoTinBanRow> rows) {
        List<UUID> baoCaoIds = rows.stream().map(BaoCaoTinBanRow::id).toList();
        List<UUID> phienBanIds = rows.stream()
                .map(BaoCaoTinBanRow::phienBanDaDuyetId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<UUID, List<AnhBangChungRow>> anhBangChungTheoBaoCao = docAnhBangChung(baoCaoIds);
        Map<UUID, List<AnhTinRow>> anhTinTheoBan = docAnhTin(phienBanIds);

        List<BaoCaoChoKdvResponse> ketQua = new ArrayList<>(rows.size());
        for (BaoCaoTinBanRow row : rows) {
            List<AnhBangChungHienThi> dsAnhBangChung = anhBangChungTheoBaoCao
                    .getOrDefault(row.id(), List.of())
                    .stream()
                    .map(a -> AnhBangChungHienThi.tu(a.id(), a.thuTu()))
                    .toList();

            PhienBanNoiDung banDaDuyet = null;
            if (row.phienBanDaDuyetId() != null && row.soPhienBan() != null && !TRANG_THAI_TIN_DA_XOA.equals(row.trangThaiTin())) {
                List<AnhHienThi> dsAnhTin = anhTinTheoBan
                        .getOrDefault(row.phienBanDaDuyetId(), List.of())
                        .stream()
                        .map(a -> new AnhHienThi(
                                a.id(),
                                a.thuTu(),
                                "/api/moderation/reports/" + row.id() + "/images/" + a.id() + "/content"
                        ))
                        .toList();
                banDaDuyet = new PhienBanNoiDung(
                        row.phienBanDaDuyetId(),
                        row.soPhienBan(),
                        row.tieuDe(),
                        row.moTaTin(),
                        row.loaiGiaoDich(),
                        row.loaiBds(),
                        toDecimalString(row.giaGoc()),
                        row.donViGia(),
                        toDecimalString(row.dienTichM2()),
                        row.diaChi(),
                        row.khuVuc(),
                        toDecimalString(row.viDo()),
                        toDecimalString(row.kinhDo()),
                        dsAnhTin,
                        toInstant(row.taoLucBan()),
                        GiaQuyDoiHienThi.tinhCheDoTong(row.loaiGiaoDich(), row.giaGoc(), row.donViGia(), row.dienTichM2())
                );
            }

            ketQua.add(new BaoCaoChoKdvResponse(
                    row.id(),
                    row.tinId(),
                    row.nguoiGuiId(),
                    row.phienBanThamChieuId(),
                    row.lyDo(),
                    row.moTa(),
                    row.trangThai(),
                    toInstant(row.guiLuc()),
                    row.lyDoDong(),
                    toInstant(row.dongLuc()),
                    row.phienBanKetLuanId(),
                    row.nguoiXuLyId(),
                    toInstant(row.xuLyLuc()),
                    row.lyDoQuyetDinh(),
                    row.trangThaiTin(),
                    row.phienBanCapNhatTin(),
                    row.phienBanDaDuyetId(),
                    banDaDuyet,
                    dsAnhBangChung,
                    row.chuTinId()
            ));
        }
        return ketQua;
    }

    private Map<UUID, List<AnhTinRow>> docAnhTin(List<UUID> phienBanIds) {
        if (phienBanIds.isEmpty()) {
            return Map.of();
        }
        List<AnhTinRow> rows = jdbcTemplate.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(SQL_DOC_ANH_TIN_THEO_PHIEN_BAN);
                    Array arr = con.createArrayOf("uuid", phienBanIds.toArray());
                    ps.setArray(1, arr);
                    return ps;
                },
                (rs, rowNum) -> new AnhTinRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("phien_ban_tin_id", UUID.class),
                        rs.getInt("thu_tu")
                )
        );
        Map<UUID, List<AnhTinRow>> map = new HashMap<>();
        for (AnhTinRow r : rows) {
            map.computeIfAbsent(r.phienBanId(), ignored -> new ArrayList<>()).add(r);
        }
        return map;
    }

    private Map<UUID, List<AnhBangChungRow>> docAnhBangChung(List<UUID> baoCaoIds) {
        if (baoCaoIds.isEmpty()) {
            return Map.of();
        }
        List<AnhBangChungRow> rows = jdbcTemplate.query(
                con -> {
                    PreparedStatement ps = con.prepareStatement(SQL_DOC_ANH_BANG_CHUNG);
                    Array arr = con.createArrayOf("uuid", baoCaoIds.toArray());
                    ps.setArray(1, arr);
                    return ps;
                },
                (rs, rowNum) -> new AnhBangChungRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("bao_cao_id", UUID.class),
                        rs.getInt("thu_tu")
                )
        );
        Map<UUID, List<AnhBangChungRow>> map = new HashMap<>();
        for (AnhBangChungRow r : rows) {
            map.computeIfAbsent(r.baoCaoId(), ignored -> new ArrayList<>()).add(r);
        }
        return map;
    }

    private static BaoCaoTinBanRow mapRow(ResultSet rs) throws SQLException {
        return new BaoCaoTinBanRow(
                rs.getObject("id", UUID.class),
                rs.getObject("tin_id", UUID.class),
                rs.getObject("nguoi_gui_id", UUID.class),
                rs.getObject("phien_ban_tham_chieu_id", UUID.class),
                rs.getString("ly_do"),
                rs.getString("mo_ta"),
                rs.getString("trang_thai"),
                rs.getTimestamp("gui_luc"),
                rs.getString("ly_do_dong"),
                rs.getTimestamp("dong_luc"),
                rs.getObject("phien_ban_ket_luan_id", UUID.class),
                rs.getObject("nguoi_xu_ly_id", UUID.class),
                rs.getTimestamp("xu_ly_luc"),
                rs.getString("ly_do_quyet_dinh"),
                rs.getString("trang_thai_tin"),
                rs.getLong("phien_ban_cap_nhat_tin"),
                rs.getObject("phien_ban_da_duyet_id", UUID.class),
                (Integer) rs.getObject("so_phien_ban"),
                rs.getString("tieu_de"),
                rs.getString("mo_ta_tin"),
                rs.getString("loai_giao_dich"),
                rs.getString("loai_bds"),
                rs.getBigDecimal("gia_goc"),
                rs.getString("don_vi_gia"),
                rs.getBigDecimal("dien_tich_m2"),
                rs.getString("dia_chi"),
                rs.getString("khu_vuc"),
                rs.getBigDecimal("vi_do"),
                rs.getBigDecimal("kinh_do"),
                rs.getTimestamp("tao_luc_ban"),
                rs.getObject("chu_tin_id", UUID.class)
        );
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String toDecimalString(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }
}

