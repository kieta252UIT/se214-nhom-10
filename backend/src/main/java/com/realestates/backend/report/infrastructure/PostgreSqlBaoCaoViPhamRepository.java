package com.realestates.backend.report.infrastructure;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham.KetQuaKiemTraMucTieu;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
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
public class PostgreSqlBaoCaoViPhamRepository implements BaoCaoViPhamRepository {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private record TinKhoaRow(UUID chuId, String trangThai, UUID phienBanDaDuyetId) {
    }

    private record AnhBangChungKhoaRow(UUID id, UUID nguoiTaiId, UUID baoCaoId, String trangThai) {
    }

    private static final String SQL_DOC_CHU_TIN_KHONG_KHOA = """
            SELECT chu_id
            FROM se214.tin_bat_dong_san
            WHERE id = ?
            """;

    private static final String SQL_TIM_YEU_CAU_GHI = """
            SELECT du_lieu_bam, ket_qua_json::text AS ket_qua_json
            FROM se214.yeu_cau_ghi
            WHERE tai_khoan_id = ?
              AND loai_thao_tac = ?
              AND ma_y_dinh = ?
            """;

    private static final String SQL_TIM_YEU_CAU_GHI_FOR_UPDATE = """
            SELECT du_lieu_bam, ket_qua_json::text AS ket_qua_json
            FROM se214.yeu_cau_ghi
            WHERE tai_khoan_id = ?
              AND loai_thao_tac = ?
              AND ma_y_dinh = ?
            FOR UPDATE
            """;

    private static final String SQL_KHOA_TIN = """
            SELECT chu_id, trang_thai, phien_ban_da_duyet_id
            FROM se214.tin_bat_dong_san
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String SQL_DEM_BAO_CAO_TRONG_24_GIO = """
            SELECT COUNT(*)
            FROM se214.bao_cao_vi_pham
            WHERE nguoi_gui_id = ?
              AND tin_id = ?
              AND gui_luc >= ?
              AND gui_luc <= ?
            """;

    private static final String SQL_INSERT_BAO_CAO = """
            INSERT INTO se214.bao_cao_vi_pham (
                id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, mo_ta, trang_thai, gui_luc
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SQL_GAN_ANH_BANG_CHUNG = """
            UPDATE se214.anh_bang_chung
            SET bao_cao_id = ?,
                thu_tu = ?,
                trang_thai = 'da_gan'
            WHERE id = ?
              AND nguoi_tai_id = ?
              AND trang_thai = 'tam'
              AND bao_cao_id IS NULL
              AND thu_tu IS NULL
            """;

    private static final String SQL_INSERT_YEU_CAU_GHI_S2 = """
            INSERT INTO se214.yeu_cau_ghi (
                id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam,
                ket_qua_json, trang_thai_xu_ly, tao_luc
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), 'hoan_tat', ?)
            """;

    private static final String SQL_INSERT_AUDIT_BAO_CAO = """
            INSERT INTO se214.nhat_ky_kiem_toan (
                id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong, du_lieu_truoc_sau, ly_do, thoi_diem
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public PostgreSqlBaoCaoViPhamRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public Optional<UUID> docChuTinKhongKhoa(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        try {
            UUID chuId = jdbcTemplate.queryForObject(SQL_DOC_CHU_TIN_KHONG_KHOA, UUID.class, tinId);
            return Optional.ofNullable(chuId);
        } catch (EmptyResultDataAccessException ex) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<KetQuaYeuCauGuiBaoCao> timYeuCauGuiBaoCao(UUID nguoiGuiId, String maYDinh) {
        if (nguoiGuiId == null || maYDinh == null) {
            return Optional.empty();
        }
        List<KetQuaYeuCauGuiBaoCao> rows = jdbcTemplate.query(
                SQL_TIM_YEU_CAU_GHI,
                (rs, rowNum) -> new KetQuaYeuCauGuiBaoCao(
                        rs.getString("du_lieu_bam"),
                        parseSnapshot(rs.getString("ket_qua_json"))
                ),
                nguoiGuiId,
                QuyTacGuiBaoCaoViPham.LOAI_THAO_TAC_GUI_BAO_CAO,
                maYDinh
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public KetQuaGhiBaoCao ghiBaoCaoTrongTransaction(DuLieuGhiBaoCao duLieu, Clock clock) {
        UUID nguoiGuiId = duLieu.nguoiGui().getTaiKhoanId();

        // [Bậc 6] Khóa dòng tin_bat_dong_san nếu tồn tại (đã giữ khóa Bậc [1] tai_khoan và Bậc [2] phien_xac_thuc)
        TinKhoaRow tin = docVaKhoaTin(duLieu.tinId()).orElse(null);

        // Bước 4: Kiểm tra Replay dưới khóa TRƯỚC kiểm điều kiện công khai và biên 24 giờ (AC-06.4)
        Optional<KetQuaYeuCauGuiBaoCao> daLuu = timYeuCauGuiBaoCaoForUpdate(nguoiGuiId, duLieu.maYDinh());
        if (daLuu.isPresent()) {
            if (!daLuu.get().duLieuBam().equals(duLieu.duLieuBam())) {
                throw new LoiNghiepVuBaoCaoException(
                        LoaiLoiBaoCao.XUNG_DOT_MA_Y_DINH,
                        "Mã Idempotency-Key đã được sử dụng cho một nội dung báo cáo khác."
                );
            }
            return new KetQuaGhiBaoCao(daLuu.get().ketQua(), true);
        }

        // Bước 5a: Kiểm tra công khai & quyền trên dòng tin và chủ tin đã khóa
        UUID chuTinId = tin != null ? tin.chuId() : null;
        TrangThaiTaiKhoan trangThaiChuTin = null;
        if (chuTinId != null) {
            TaiKhoan chuTin = duLieu.taiKhoanDaKhoa().get(chuTinId);
            if (chuTin == null) {
                throw new ChuTinChuaDuocKhoaException(chuTinId);
            }
            trangThaiChuTin = chuTin.getTrangThai();
        }

        KetQuaKiemTraMucTieu danhGia = QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                duLieu.nguoiGui(),
                chuTinId,
                trangThaiChuTin,
                tin != null ? tin.trangThai() : null,
                tin != null ? tin.phienBanDaDuyetId() : null
        );
        switch (danhGia) {
            case KHONG_TIM_THAY_HOAC_RIENG_TU -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.TIN_KHONG_TON_TAI_HOAC_RIENG_TU,
                    "Không tìm thấy tài nguyên yêu cầu."
            );
            case CHU_TIN_TU_BAO_CAO -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.CHU_TIN_TU_BAO_CAO,
                    "Chủ tin không được phép tự báo cáo vi phạm tin đăng của chính mình."
            );
            case TIN_DANG_CHO_KIEM_DUYET -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.TIN_DANG_CHO_KIEM_DUYET,
                    "Tin đăng đang chờ kiểm duyệt lại. Bạn có thể gửi báo cáo khi tin được duyệt và đủ điều kiện công khai."
            );
            case HOP_LE -> {
                // Tiếp tục kiểm biên 24 giờ
            }
        }

        // Bước 5b: Đếm số báo cáo của (nguoi_gui_id, tin_id) trong cửa sổ 24 giờ trượt đóng [mocHienTai - 24h, mocHienTai]
        Instant mocHienTai = clock.instant();
        Instant mocBatDau24Gio = QuyTacGuiBaoCaoViPham.mocBatDauCuaSo24Gio(mocHienTai);
        Long soBaoCao = jdbcTemplate.queryForObject(
                SQL_DEM_BAO_CAO_TRONG_24_GIO,
                Long.class,
                nguoiGuiId,
                duLieu.tinId(),
                Timestamp.from(mocBatDau24Gio),
                Timestamp.from(mocHienTai)
        );
        if (QuyTacGuiBaoCaoViPham.daDatGioiHan24Gio(soBaoCao != null ? soBaoCao : 0L)) {
            throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.VUOT_HAN_MUC_24_GIO,
                    "Bạn đã đạt giới hạn tối đa 5 báo cáo cho tin đăng này trong vòng 24 giờ."
            );
        }

        // Bước 5c: [Bậc 7] Khóa và xác thực ảnh bằng chứng theo ORDER BY id ASC FOR UPDATE
        List<UUID> anhIds = duLieu.anhIds();
        if (!anhIds.isEmpty()) {
            List<UUID> orderedAnhIds = MaTranQuyenSprint2.sapXepThuTuKhoaUuid(anhIds);
            Map<UUID, AnhBangChungKhoaRow> lockedImages = khoaVaDocAnhBangChung(orderedAnhIds);
            if (lockedImages.size() != orderedAnhIds.size()) {
                throw new LoiNghiepVuBaoCaoException(
                        LoaiLoiBaoCao.ANH_BANG_CHUNG_KHONG_HOP_LE,
                        "Danh sách ảnh bằng chứng chứa ảnh không tồn tại, không ở trạng thái tạm hoặc không thuộc người gửi."
                );
            }
            for (UUID anhId : orderedAnhIds) {
                AnhBangChungKhoaRow row = lockedImages.get(anhId);
                if (row == null
                        || !nguoiGuiId.equals(row.nguoiTaiId())
                        || !MaTranQuyenSprint2.ANH_TAM.equals(row.trangThai())
                        || row.baoCaoId() != null) {
                    throw new LoiNghiepVuBaoCaoException(
                            LoaiLoiBaoCao.ANH_BANG_CHUNG_KHONG_HOP_LE,
                            "Danh sách ảnh bằng chứng chứa ảnh không tồn tại, không ở trạng thái tạm hoặc không thuộc người gửi."
                    );
                }
            }
        }

        // Bước 6: [Bậc 9] Chèn báo cáo vi phạm, gắn ảnh bằng chứng, ghi snapshot Replay và audit trong cùng giao dịch
        UUID baoCaoId = UUID.randomUUID();
        UUID phienBanThamChieuId = tin.phienBanDaDuyetId();
        Timestamp thoiDiemTs = Timestamp.from(mocHienTai);

        jdbcTemplate.update(
                SQL_INSERT_BAO_CAO,
                baoCaoId,
                duLieu.tinId(),
                nguoiGuiId,
                phienBanThamChieuId,
                duLieu.lyDo(),
                duLieu.moTa(),
                QuyTacGuiBaoCaoViPham.TRANG_THAI_CHO_XU_LY,
                thoiDiemTs
        );

        for (int i = 0; i < anhIds.size(); i++) {
            int updated = jdbcTemplate.update(
                    SQL_GAN_ANH_BANG_CHUNG,
                    baoCaoId,
                    i + 1,
                    anhIds.get(i),
                    nguoiGuiId
            );
            if (updated != 1) {
                throw new LoiNghiepVuBaoCaoException(
                        LoaiLoiBaoCao.ANH_BANG_CHUNG_KHONG_HOP_LE,
                        "Không thể gắn ảnh bằng chứng vào báo cáo do trạng thái ảnh đã thay đổi."
                );
            }
        }

        BaoCaoGhiKetQua ketQua = new BaoCaoGhiKetQua(
                baoCaoId,
                duLieu.tinId(),
                phienBanThamChieuId,
                QuyTacGuiBaoCaoViPham.TRANG_THAI_CHO_XU_LY,
                duLieu.lyDo(),
                duLieu.moTa(),
                anhIds,
                mocHienTai
        );

        String snapshotJson = taoSnapshotJson(ketQua);
        jdbcTemplate.update(
                SQL_INSERT_YEU_CAU_GHI_S2,
                UUID.randomUUID(),
                nguoiGuiId,
                QuyTacGuiBaoCaoViPham.LOAI_THAO_TAC_GUI_BAO_CAO,
                duLieu.maYDinh(),
                duLieu.duLieuBam(),
                snapshotJson,
                thoiDiemTs
        );

        jdbcTemplate.update(
                SQL_INSERT_AUDIT_BAO_CAO,
                UUID.randomUUID(),
                nguoiGuiId,
                duLieu.tinId(),
                phienBanThamChieuId,
                QuyTacGuiBaoCaoViPham.HANH_DONG_AUDIT_GUI_BAO_CAO,
                taoAuditJson(ketQua),
                duLieu.lyDo(),
                thoiDiemTs
        );

        return new KetQuaGhiBaoCao(ketQua, false);
    }

    @Override
    public void danhDauAnhBangChungTamChoDon(UUID nguoiTaiId, List<UUID> anhIds) {
        if (nguoiTaiId == null || anhIds == null || anhIds.isEmpty()) {
            return;
        }
        String placeholders = String.join(", ", Collections.nCopies(anhIds.size(), "?"));
        String sql = """
                WITH anh_can_don AS (
                    SELECT id
                    FROM se214.anh_bang_chung
                    WHERE nguoi_tai_id = ?
                      AND trang_thai = 'tam'
                      AND bao_cao_id IS NULL
                      AND id IN (%s)
                    ORDER BY id ASC
                    FOR UPDATE
                )
                UPDATE se214.anh_bang_chung AS anh
                SET trang_thai = 'cho_don'
                FROM anh_can_don
                WHERE anh.id = anh_can_don.id
                """.formatted(placeholders);
        Object[] args = new Object[anhIds.size() + 1];
        args[0] = nguoiTaiId;
        for (int i = 0; i < anhIds.size(); i++) {
            args[i + 1] = anhIds.get(i);
        }
        jdbcTemplate.update(sql, args);
    }

    private Optional<TinKhoaRow> docVaKhoaTin(UUID tinId) {
        List<TinKhoaRow> rows = jdbcTemplate.query(
                SQL_KHOA_TIN,
                (rs, rowNum) -> new TinKhoaRow(
                        rs.getObject("chu_id", UUID.class),
                        rs.getString("trang_thai"),
                        rs.getObject("phien_ban_da_duyet_id", UUID.class)
                ),
                tinId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private Optional<KetQuaYeuCauGuiBaoCao> timYeuCauGuiBaoCaoForUpdate(UUID nguoiGuiId, String maYDinh) {
        List<KetQuaYeuCauGuiBaoCao> rows = jdbcTemplate.query(
                SQL_TIM_YEU_CAU_GHI_FOR_UPDATE,
                (rs, rowNum) -> new KetQuaYeuCauGuiBaoCao(
                        rs.getString("du_lieu_bam"),
                        parseSnapshot(rs.getString("ket_qua_json"))
                ),
                nguoiGuiId,
                QuyTacGuiBaoCaoViPham.LOAI_THAO_TAC_GUI_BAO_CAO,
                maYDinh
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private Map<UUID, AnhBangChungKhoaRow> khoaVaDocAnhBangChung(List<UUID> orderedIds) {
        String placeholders = String.join(", ", Collections.nCopies(orderedIds.size(), "?"));
        String sql = "SELECT id, nguoi_tai_id, bao_cao_id, trang_thai "
                + "FROM se214.anh_bang_chung "
                + "WHERE id IN (" + placeholders + ") "
                + "ORDER BY id ASC "
                + "FOR UPDATE";
        List<AnhBangChungKhoaRow> rows = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new AnhBangChungKhoaRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("nguoi_tai_id", UUID.class),
                        rs.getObject("bao_cao_id", UUID.class),
                        rs.getString("trang_thai")
                ),
                orderedIds.toArray()
        );
        Map<UUID, AnhBangChungKhoaRow> result = new HashMap<>(rows.size());
        for (AnhBangChungKhoaRow row : rows) {
            result.put(row.id(), row);
        }
        return result;
    }

    private static String taoSnapshotJson(BaoCaoGhiKetQua ketQua) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("baoCaoId", ketQua.baoCaoId().toString());
        body.put("tinId", ketQua.tinId().toString());
        body.put("phienBanThamChieuId", ketQua.phienBanThamChieuId().toString());
        body.put("trangThai", ketQua.trangThai());
        body.put("lyDo", ketQua.lyDo());
        body.put("moTa", ketQua.moTa());
        body.put("anhIds", ketQua.anhIds().stream().map(UUID::toString).toList());
        body.put("guiLuc", ketQua.guiLuc().toString());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("httpStatus", 201);
        snapshot.put("etag", null);
        snapshot.put("location", null);
        snapshot.put("body", body);
        return ChuanHoaJson.toJsonString(snapshot);
    }

    private static BaoCaoGhiKetQua parseSnapshot(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalStateException("Bản ghi Replay yeu_cau_ghi thiếu ket_qua_json.");
        }
        JsonNode root = OBJECT_MAPPER.readTree(rawJson);
        JsonNode body = root.has("body") && root.get("body").isObject() ? root.get("body") : root;
        UUID baoCaoId = UUID.fromString(body.get("baoCaoId").asString());
        UUID tinId = UUID.fromString(body.get("tinId").asString());
        UUID phienBanThamChieuId = UUID.fromString(body.get("phienBanThamChieuId").asString());
        String trangThai = body.get("trangThai").asString();
        String lyDo = body.get("lyDo").asString();
        JsonNode moTaNode = body.get("moTa");
        String moTa = (moTaNode == null || moTaNode.isNull()) ? null : moTaNode.asString();
        List<UUID> anhIds = new ArrayList<>();
        JsonNode anhIdsNode = body.get("anhIds");
        if (anhIdsNode != null && anhIdsNode.isArray()) {
            for (JsonNode item : anhIdsNode) {
                anhIds.add(UUID.fromString(item.asString()));
            }
        }
        Instant guiLuc = Instant.parse(body.get("guiLuc").asString());
        return new BaoCaoGhiKetQua(baoCaoId, tinId, phienBanThamChieuId, trangThai, lyDo, moTa, anhIds, guiLuc);
    }

    private static String taoAuditJson(BaoCaoGhiKetQua ketQua) {
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("baoCaoId", ketQua.baoCaoId().toString());
        sau.put("trangThai", ketQua.trangThai());
        sau.put("phienBanThamChieuId", ketQua.phienBanThamChieuId().toString());
        sau.put("anhIds", ketQua.anhIds().stream().map(UUID::toString).toList());
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("truoc", null);
        audit.put("sau", sau);
        return ChuanHoaJson.toJsonString(audit);
    }
}
