package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;
import com.realestates.backend.admin.application.DieuChinhViService;
import com.realestates.backend.admin.application.DieuChinhViService.KetQuaDieuChinh;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.TrangDieuChinhViResponse;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlDieuChinhViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import com.realestates.backend.admin.infrastructure.PostgreSqlQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.annotation.DirtiesContext;

/**
 * S3-08 (UC-24, FR-14): Admin điều chỉnh ví trên PostgreSQL thật (V14).
 * Truy vết TSP-S3: TS3-023, TS3-024, TS3-025 (phần điều chỉnh đồng thời), TS3-026 (phần điều chỉnh bù).
 */
@SpringBootTest(properties = {
        "app.repository.type=postgres",
        "app.security.allowed-origins=https://localhost"
})
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PostgreSqlDieuChinhViTests {

    private static final Instant T0 = Instant.parse("2026-12-15T03:00:00Z");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AuthBrowserSessionLifecyclePort sessionLifecyclePort;
    @Autowired private CurrentPermissionAndCsrfService permissionAndCsrfService;
    @Autowired private QuanTriTaiKhoanRepository quanTriRepository;
    @Autowired private ViDienTuRepository viDienTuRepository;
    @Autowired private GiaoDichViRepository giaoDichViRepository;
    @Autowired private DieuChinhViRepository dieuChinhViRepository;


    @Test
    @DisplayName("TS3-023: HTTP và PostgreSQL giữ đúng biên dưới của số dư ví")
    void kiemTraBienSoDuQuaApi() throws Exception {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 500000);
        Cookie phien = new Cookie(cookieConfig.getSessionCookieName(), admin.cookie());
        var csrfResponse = mvc.perform(get("/api/csrf").cookie(phien))
                .andExpect(status().isOk()).andReturn();
        String csrf = json.readTree(csrfResponse.getResponse().getContentAsByteArray()).get("csrfToken").asString();

        Map<String, Object> invalidPayloads = new HashMap<>(Map.of(
                "thieu-ly-do", Map.of("chieuBienDong", "tru", "soTienVnd", 1000),
                "so-tien-0", body("tru", 0, "Thu hồi cộng nhầm", null, null),
                "so-tien-am", body("tru", -5, "Thu hồi cộng nhầm", null, null),
                "thap-phan", body("tru", 1.5, "Thu hồi cộng nhầm", null, null),
                "sai-chieu", body("tang", 1000, "Điều chỉnh thử", null, null)));
        invalidPayloads.put("chuoi-so", body("tru", "1000", "Thu hồi cộng nhầm", null, null));
        invalidPayloads.put("chuoi-chu", body("tru", "abc", "Thu hồi cộng nhầm", null, null));
        invalidPayloads.put("ly-do-ngan", body("tru", 1000, "abcd", null, null));
        invalidPayloads.put("ly-do-nul", body("tru", 1000, "Thu hồi\u0000nhầm", null, null));
        for (String space : List.of("\u2003", "\u00a0", "\u0085")) {
            invalidPayloads.put("trang-" + space.codePointAt(0), body("tru", 1000, space.repeat(5), null, null));
        }
        for (var invalid : invalidPayloads.entrySet()) {
            guiDieuChinh(chu.id(), phien, csrf, "ts3-023-" + invalid.getKey(),
                    json.writeValueAsString(invalid.getValue()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
        String cong = json.writeValueAsString(body("cong", 12345, "Bổ sung số dư", false, null));
        guiDieuChinh(chu.id(), phien, csrf, null, cong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));

        var nullFlag = body("cong", 1000, "Kiểm tra bù", null, null);
        nullFlag.put("laBuThietHai", null);
        var saiBu = List.of(body("tru", 1000, "Kiểm tra bù", true, UUID.randomUUID()),
                body("cong", 1000, "Kiểm tra bù", true, null), nullFlag);
        for (var payload : saiBu) {
            guiDieuChinh(chu.id(), phien, csrf, "ts3-024-" + UUID.randomUUID(), json.writeValueAsString(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
        guiDieuChinh(chu.id(), phien, csrf, "ts3-023-vuot-so-du", """
                {"chieuBienDong":"tru","soTienVnd":500001,"lyDo":"Thu hồi cộng nhầm"}
                """).andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("SO_DU_KHONG_DU"));
        assertThat(soDu(vi)).isEqualTo(500000);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ? AND loai = 'dieu_chinh_admin'",
                Long.class, vi)).isZero();

        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM se214.nhat_ky_kiem_toan
                WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                """, Long.class, chu.id())).isZero();

        guiDieuChinh(chu.id(), phien, csrf, "ts3-023-dung-so-du", """
                {"chieuBienDong":"tru","soTienVnd":500000,"lyDo":"Thu hồi cộng nhầm"}
                """).andExpect(status().isCreated())
                .andExpect(jsonPath("$.soDuSauVnd").value(0));
        assertThat(soDu(vi)).isZero();
        assertThat(jdbcTemplate.queryForList("""
                SELECT so_tien::bigint FROM se214.giao_dich_vi
                WHERE vi_id = ? AND loai = 'dieu_chinh_admin' AND chieu_bien_dong = 'tru'
                """, Long.class, vi)).containsExactly(500000L);
        assertThat(jdbcTemplate.queryForList("""
                SELECT du_lieu_truoc_sau -> 'sau' ->> 'soDuSauVnd'
                FROM se214.nhat_ky_kiem_toan
                WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                """, String.class, chu.id())).containsExactly("0");

        guiDieuChinh(chu.id(), phien, csrf, "ts3-023-cong", cong)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.soDuTruocVnd").value(0))
                .andExpect(jsonPath("$.soDuSauVnd").value(12345));
        guiDieuChinh(chu.id(), phien, csrf, "ts3-023-cong", cong)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuSauVnd").value(12345));
        assertThat(soDu(vi)).isEqualTo(12345);
        assertThat(jdbcTemplate.queryForList("""
                SELECT so_tien::bigint FROM se214.giao_dich_vi
                WHERE vi_id = ? AND loai = 'dieu_chinh_admin' AND chieu_bien_dong = 'cong'
                """, Long.class, vi)).containsExactly(12345L);
        assertThat(jdbcTemplate.queryForList("""
                SELECT du_lieu_truoc_sau -> 'sau' ->> 'soDuSauVnd'
                FROM se214.nhat_ky_kiem_toan
                WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                """, String.class, chu.id())).containsExactlyInAnyOrder("0", "12345");
    }

    private ResultActions guiDieuChinh(UUID accountId, Cookie phien, String csrf, String key, String payload)
            throws Exception {
        var request = post("/api/admin/wallets/{id}/adjustments", accountId)
                .header(HttpHeaders.ORIGIN, "https://localhost")
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .cookie(phien, new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private DieuChinhViService service() {
        return new DieuChinhViService(permissionAndCsrfService, quanTriRepository, viDienTuRepository,
                giaoDichViRepository, dieuChinhViRepository, Clock.fixed(T0, ZoneOffset.UTC));
    }

    private KetQuaDieuChinh dieuChinh(Phien admin, UUID accountId, String key, Map<String, Object> body) {
        return service().dieuChinhVi(admin.cookie(), accountId, key, () -> body);
    }

    @Test
    @DisplayName("TS3-023: chặn thiếu lý do, số tiền <= 0, chiều sai; trừ vượt số dư 409 SO_DU_KHONG_DU; trừ đúng số dư về 0")
    void chanDauVaoSaiVaTruVuotSoDu() {
        assertThat(dieuChinhViRepository).isInstanceOf(PostgreSqlDieuChinhViRepository.class);
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 500000);

        for (Map<String, Object> sai : List.of(
                body("cong", 1000, "abc", null, null),
                body("cong", 0, "Điều chỉnh thử", null, null),
                body("cong", -5, "Điều chỉnh thử", null, null),
                Map.<String, Object>of("chieuBienDong", "cong",
                        "soTienVnd", new java.math.BigInteger("9223372036854775808"), "lyDo", "Điều chỉnh thử"),
                body("cong", 1000, "\u2003".repeat(5), null, null),
                body("cong", 1000, "\u00A0".repeat(5), null, null),
                body("cong", 1000, "\u0085".repeat(5), null, null),
                body("cong", 1000, "\u0085\u0085abc\u0085\u0085", null, null),
                body("cong", 1000, "\u00A0\u2003abc\u2003\u00A0", null, null),
                body("cong", 1000, "Lý do\u0000thử", null, null),
                body("tang", 1000, "Điều chỉnh thử", null, null),
                Map.<String, Object>of("chieuBienDong", "cong", "soTienVnd", 1.5, "lyDo", "Điều chỉnh thử"),
                Map.<String, Object>of("chieuBienDong", "cong", "soTienVnd", 1000, "lyDo", "Điều chỉnh thử", "la", 1)
        )) {
            assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "sai-" + UUID.randomUUID(), sai))
                    .isInstanceOf(AuthValidationException.class)
                    .extracting("maLoi").isEqualTo("DU_LIEU_KHONG_HOP_LE");
        }
        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), null, body("cong", 1000, "Điều chỉnh thử", null, null)))
                .isInstanceOf(AuthValidationException.class);
        // openapi-sprint-3: Idempotency-Key 8..128 ký tự, kichThuoc 1..100.
        String goc = UUID.randomUUID().toString().replace("-", "");
        String k128 = (goc + goc + goc + goc).substring(0, 128);
        for (String sai : List.of(goc.substring(0, 7), k128 + "x")) {
            assertThatThrownBy(() -> dieuChinh(admin, chu.id(), sai, body("cong", 1000, "Điều chỉnh thử", null, null)))
                    .isInstanceOf(AuthValidationException.class);
        }
        assertThat(service().layLichSu(admin.cookie(), chu.id(), null, "100").kichThuoc()).isEqualTo(100);
        assertThatThrownBy(() -> service().layLichSu(admin.cookie(), chu.id(), null, "101"))
                .isInstanceOf(AuthValidationException.class);
        assertThat(soDu(vi)).isEqualTo(500000);

        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "tru-khoa-1", body("tru", 500001, "Thu hồi cộng nhầm", null, null)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("SO_DU_KHONG_DU");
        assertThat(soDu(vi)).isEqualTo(500000);

        KetQuaDieuChinh kq = dieuChinh(admin, chu.id(), "tru-khoa-2", body("tru", 500000, "Thu hồi cộng nhầm", null, null));
        assertThat(kq.phatLai()).isFalse();
        assertThat(kq.body().soDuTruocVnd()).isEqualTo(500000);
        assertThat(kq.body().soDuSauVnd()).isZero();
        assertThat(kq.body().nguoiThucHienId()).isEqualTo(admin.id());
        assertThat(soDu(vi)).isZero();

        Map<String, Object> butToan = jdbcTemplate.queryForMap(
                "SELECT loai, trang_thai, chieu_bien_dong, so_tien, ghi_chu FROM se214.giao_dich_vi WHERE id = ?",
                kq.body().giaoDichId());
        assertThat(butToan).containsEntry("loai", "dieu_chinh_admin").containsEntry("trang_thai", "thanh_cong")
                .containsEntry("chieu_bien_dong", "tru").containsEntry("ghi_chu", "Thu hồi cộng nhầm");
        Map<String, Object> audit = jdbcTemplate.queryForMap("""
                SELECT nguoi_thuc_hien_id, ly_do, du_lieu_truoc_sau -> 'truoc' ->> 'soDuVnd' AS truoc,
                       du_lieu_truoc_sau -> 'sau' ->> 'soDuSauVnd' AS sau
                FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'
                """, chu.id());
        assertThat(audit).containsEntry("nguoi_thuc_hien_id", admin.id()).containsEntry("ly_do", "Thu hồi cộng nhầm")
                .containsEntry("truoc", "500000").containsEntry("sau", "0");
    }

    @Test
    @DisplayName("TS3-023: lý do được bỏ khoảng trắng Unicode hai đầu; số tiền theo miền int64, số dư sau cộng tràn bị 409")
    void lyDoUnicodeVaBienInt64() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 0);

        KetQuaDieuChinh tren1000Ty = dieuChinh(admin, chu.id(), "int64-khoa-1",
                body("cong", 1_000_000_000_001L, "\u00A0\u2003Điều chỉnh thử\u2003\u00A0", null, null));
        assertThat(tren1000Ty.body().lyDo()).isEqualTo("Điều chỉnh thử");
        assertThat(tren1000Ty.body().soDuSauVnd()).isEqualTo(1_000_000_000_001L);

        dieuChinh(admin, chu.id(), "int64-khoa-2", body("tru", 1_000_000_000_001L, "Trả số dư về 0", null, null));
        KetQuaDieuChinh toiDa = dieuChinh(admin, chu.id(), "int64-khoa-3",
                body("cong", Long.MAX_VALUE, "Cộng tại ngưỡng", null, null));
        assertThat(toiDa.body().soDuSauVnd()).isEqualTo(Long.MAX_VALUE);

        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "int64-khoa-4", body("cong", 1, "Cộng vượt ngưỡng", null, null)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("TRANG_THAI_KHONG_HOP_LE");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id = ?", java.math.BigDecimal.class, vi))
                .isEqualByComparingTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("TS3-024: bù thiệt hại với tru, thiếu giaoDichGocId hoặc laBuThietHai=null bị 400; ví và sổ không đổi")
    void chanBuThietHaiSaiHinhDang() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 0);
        UUID goc = taoGiaoDichMuaGoi(vi, 179000);

        for (Map<String, Object> sai : List.of(
                body("tru", 1000, "Bù thiệt hại gói", true, goc),
                body("cong", 1000, "Bù thiệt hại gói", true, null),
                body("cong", 1000, "Bù thiệt hại gói", null, null),
                body("cong", 1000, "Điều chỉnh thường", false, goc)
        )) {
            assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "bu-sai-" + UUID.randomUUID(), sai))
                    .isInstanceOf(AuthValidationException.class)
                    .extracting("maLoi").isEqualTo("DU_LIEU_KHONG_HOP_LE");
        }
        assertThat(soDu(vi)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ? AND loai = 'dieu_chinh_admin'", Integer.class, vi))
                .isZero();
    }

    @Test
    @DisplayName("TS3-026: điều chỉnh bù 100k gắn giao dịch gốc 179k tính vào phần đã bù; bù thêm 80k bị 409, 79k được")
    void dieuChinhBuTinhVaoPhanDaBu() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien nguoiKhac = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 0);
        taoVi(nguoiKhac.id(), 0);
        UUID goc = taoGiaoDichMuaGoi(vi, 179000);

        KetQuaDieuChinh bu = dieuChinh(admin, chu.id(), "bu-khoa-1", body("cong", 100000, "Bù lỗi hiển thị gói", true, goc));
        assertThat(bu.body().laBuThietHai()).isTrue();
        assertThat(bu.body().giaoDichGocId()).isEqualTo(goc);
        assertThat(dieuChinhViRepository.tongDaBuThietHai(goc)).isEqualByComparingTo("100000");

        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "bu-khoa-2", body("cong", 80000, "Bù thêm lần hai", true, goc)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("VUOT_THIET_HAI_CHUA_BU");
        dieuChinh(admin, chu.id(), "bu-khoa-3", body("cong", 79000, "Bù nốt phần còn lại", true, goc));
        assertThat(soDu(vi)).isEqualTo(179000);

        // Giao dịch gốc thuộc ví khác không được dùng để bù.
        assertThatThrownBy(() -> dieuChinh(admin, nguoiKhac.id(), "bu-khoa-4", body("cong", 1000, "Bù sai chủ ví", true, goc)))
                .isInstanceOf(AdminNotFoundException.class);

        TrangDieuChinhViResponse lichSu = service().layLichSu(admin.cookie(), chu.id(), null, null);
        assertThat(lichSu.tongSo()).isEqualTo(2);
        assertThat(lichSu.noiDung()).allSatisfy(d -> {
            assertThat(d.taiKhoanId()).isEqualTo(chu.id());
            assertThat(d.giaoDichGocId()).isEqualTo(goc);
            assertThat(d.nguoiThucHienId()).isEqualTo(admin.id());
        });
    }

    @Test
    @DisplayName("Replay cùng Idempotency-Key trả lại kết quả cũ (200), không cộng lần hai; khác nội dung 409 XUNG_DOT_MA_Y_DINH")
    void replayKhongCongHaiLan() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 0);

        KetQuaDieuChinh dau = dieuChinh(admin, chu.id(), "rp-khoa-1", body("cong", 200000, "Hoàn tiền thủ công", null, null));
        KetQuaDieuChinh lai = dieuChinh(admin, chu.id(), "rp-khoa-1", body("cong", 200000, "Hoàn tiền thủ công", null, null));
        assertThat(lai.phatLai()).isTrue();
        assertThat(lai.body()).isEqualTo(dau.body());
        assertThat(soDu(vi)).isEqualTo(200000);
        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "rp-khoa-1", body("cong", 300000, "Hoàn tiền thủ công", null, null)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("XUNG_DOT_MA_Y_DINH");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'dieu_chinh_vi'",
                Integer.class, chu.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("Review #57: cùng Idempotency-Key cho tài khoản khác 409; bù trên giao dịch cộng 409; cộng tràn số dư 409")
    void chanReplayKhacTaiKhoanGocKhongPhaiTruVaTranSoDu() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chuKhac = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 100000);
        UUID viKhac = taoVi(chuKhac.id(), 0);

        dieuChinh(admin, chu.id(), "rv-khoa-1", body("cong", 1000, "Hoàn tiền thủ công", null, null));
        assertThatThrownBy(() -> dieuChinh(admin, chuKhac.id(), "rv-khoa-1", body("cong", 1000, "Hoàn tiền thủ công", null, null)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("XUNG_DOT_MA_Y_DINH");
        assertThat(soDu(viKhac)).isZero();

        UUID napTien = jdbcTemplate.queryForObject(
                "SELECT id FROM se214.giao_dich_vi WHERE vi_id = ? AND loai = 'khoi_tao_thu_nghiem'", UUID.class, vi);
        assertThatThrownBy(() -> dieuChinh(admin, chu.id(), "rv-khoa-2", body("cong", 1000, "Bù trên giao dịch cộng", true, napTien)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("TRANG_THAI_KHONG_HOP_LE");

        Phien chuGiau = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID viGiau = taoVi(chuGiau.id(), Long.MAX_VALUE - 5);
        assertThatThrownBy(() -> dieuChinh(admin, chuGiau.id(), "rv-khoa-3", body("cong", 10, "Cộng vượt giới hạn", null, null)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("TRANG_THAI_KHONG_HOP_LE");
        assertThat(soDu(viGiau)).isEqualTo(Long.MAX_VALUE - 5);
    }

    @Test
    @DisplayName("Chỉ Admin được điều chỉnh/xem lịch sử; tài khoản không phải Người dùng không có ví -> 404")
    void phanQuyenVaMucTieu() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        taoVi(chu.id(), 0);
        Map<String, Object> hopLe = body("cong", 1000, "Điều chỉnh thử", null, null);

        for (Phien khongPhaiAdmin : List.of(kdv, chu)) {
            assertThatThrownBy(() -> dieuChinh(khongPhaiAdmin, chu.id(), "q-" + UUID.randomUUID(), hopLe))
                    .isInstanceOf(InsufficientPermissionException.class);
            assertThatThrownBy(() -> service().layLichSu(khongPhaiAdmin.cookie(), chu.id(), null, null))
                    .isInstanceOf(InsufficientPermissionException.class);
        }
        assertThatThrownBy(() -> dieuChinh(admin, kdv.id(), "q-khoa-kdv", hopLe)).isInstanceOf(AdminNotFoundException.class);
        assertThatThrownBy(() -> dieuChinh(admin, UUID.randomUUID(), "q-khoa-none", hopLe))
                .isInstanceOf(AdminNotFoundException.class);
    }

    @Test
    @DisplayName("TS3-025 (phần điều chỉnh): hai Admin điều chỉnh +200k và -179k đồng thời không mất cập nhật (521k)")
    void dieuChinhDongThoiKhongMatCapNhat() throws Exception {
        Phien admin1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien admin2 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 500000);

        CountDownLatch batDau = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<KetQuaDieuChinh> cong = pool.submit(() -> {
                batDau.await();
                return dieuChinh(admin1, chu.id(), "dt-khoa-1", body("cong", 200000, "Cộng bù đồng thời", null, null));
            });
            Future<KetQuaDieuChinh> tru = pool.submit(() -> {
                batDau.await();
                return dieuChinh(admin2, chu.id(), "dt-khoa-2", body("tru", 179000, "Trừ đồng thời", null, null));
            });
            batDau.countDown();
            cong.get(30, TimeUnit.SECONDS);
            tru.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(soDu(vi)).isEqualTo(521000);
        Long tongSo = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END), 0)
                FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong'
                """, Long.class, vi);
        assertThat(tongSo).isEqualTo(521000L);
    }

    @Test
    @DisplayName("AC-14.3: bù thiệt hại chạy được dưới se214_runtime (giao_dich_vi chỉ có SELECT, INSERT nên không được FOR UPDATE)")
    void buThietHaiDuoiQuyenRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id(), 0);
        UUID goc = taoGiaoDichMuaGoi(vi, 179000);

        QuanTriRuntimeRole.apQuyen(jdbcTemplate);
        DataSource ds = QuanTriRuntimeRole.dataSource(jdbcTemplate.getDataSource());
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        CurrentPermissionAndCsrfService quyen = new CurrentPermissionAndCsrfService(
                new PostgreSqlTaiKhoanRepository(jdbc), new PostgreSqlPhienXacThucRepository(jdbc),
                sessionLifecyclePort, List.of("https://localhost"), null,
                new TransactionTemplate(new DataSourceTransactionManager(ds)));
        DieuChinhViService runtime = new DieuChinhViService(quyen, new PostgreSqlQuanTriTaiKhoanRepository(jdbc),
                new PostgreSqlViDienTuRepository(jdbc), new PostgreSqlGiaoDichViRepository(jdbc),
                new PostgreSqlDieuChinhViRepository(jdbc), Clock.fixed(T0, ZoneOffset.UTC));

        KetQuaDieuChinh bu = runtime.dieuChinhVi(admin.cookie(), chu.id(), "rt-khoa-1",
                () -> body("cong", 100000, "Bù lỗi hiển thị gói", true, goc));
        assertThat(bu.body().giaoDichGocId()).isEqualTo(goc);
        assertThat(soDu(vi)).isEqualTo(100000);
        assertThatThrownBy(() -> runtime.dieuChinhVi(admin.cookie(), chu.id(), "rt-khoa-2",
                () -> body("cong", 80000, "Bù thêm lần hai", true, goc)))
                .isInstanceOf(AdminConflictException.class)
                .extracting("maLoi").isEqualTo("VUOT_THIET_HAI_CHUA_BU");
        assertThat(soDu(vi)).isEqualTo(100000);
    }

    @Test
    @DisplayName("TS3-026: hai Admin cùng bù 100k cho giao dịch gốc 179k đồng thời, chỉ một lần thành công")
    void buThietHaiDongThoiKhongVuotTran() throws Exception {
        List<Phien> admins = List.of(taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN),
                taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN));
        for (int lan = 0; lan < 10; lan++) {
            Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
            UUID vi = taoVi(chu.id(), 0);
            UUID goc = taoGiaoDichMuaGoi(vi, 179000);
            CountDownLatch batDau = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            int thanhCong = 0;
            int vuotTran = 0;
            try {
                List<Future<KetQuaDieuChinh>> ketQua = admins.stream()
                        .map(a -> pool.submit(() -> {
                            batDau.await();
                            return dieuChinh(a, chu.id(), "bu-dt-" + UUID.randomUUID(),
                                    body("cong", 100000, "Bù đồng thời", true, goc));
                        }))
                        .toList();
                batDau.countDown();
                for (Future<KetQuaDieuChinh> f : ketQua) {
                    try {
                        f.get(30, TimeUnit.SECONDS);
                        thanhCong++;
                    } catch (java.util.concurrent.ExecutionException ex) {
                        assertThat(ex.getCause()).isInstanceOf(AdminConflictException.class)
                                .extracting("maLoi").isEqualTo("VUOT_THIET_HAI_CHUA_BU");
                        vuotTran++;
                    }
                }
            } finally {
                pool.shutdownNow();
            }
            assertThat(thanhCong).isEqualTo(1);
            assertThat(vuotTran).isEqualTo(1);
            assertThat(dieuChinhViRepository.tongDaBuThietHai(goc)).isEqualByComparingTo("100000");
            assertThat(soDu(vi)).isEqualTo(100000);
        }
    }

    // ================================================================== Tiện ích

    private static Map<String, Object> body(String chieu, Object soTien, String lyDo, Object laBu, UUID goc) {
        Map<String, Object> m = new HashMap<>();
        m.put("chieuBienDong", chieu);
        m.put("soTienVnd", soTien);
        m.put("lyDo", lyDo);
        if (laBu != null || goc != null || lyDo.startsWith("Bù")) {
            m.put("laBuThietHai", laBu);
        }
        if (goc != null) {
            m.put("giaoDichGocId", goc.toString());
        }
        return m;
    }

    /** Ví có số dư ban đầu khớp sổ: một bút toán khởi tạo thử nghiệm. */
    private UUID taoVi(UUID taiKhoanId, long soDu) {
        UUID vi = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, ?)",
                vi, taiKhoanId, soDu);
        if (soDu > 0) {
            jdbcTemplate.update("""
                    INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau)
                    VALUES (?, ?, 'khoi_tao_thu_nghiem', 'cong', ?, 0, ?)
                    """, UUID.randomUUID(), vi, soDu, soDu);
        }
        return vi;
    }

    /** Giao dịch mua gói làm giao dịch gốc (không đổi số dư ví, chỉ dùng làm mức thiệt hại xác minh). */
    private UUID taoGiaoDichMuaGoi(UUID vi, long soTien) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, 'mua_goi', 'tru', ?, ?, 0, ?, 'bam', '{}'::jsonb)
                """, id, vi, soTien, soTien, "mg-" + id);
        return id;
    }

    private long soDu(UUID vi) {
        return jdbcTemplate.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id = ?", Long.class, vi);
    }

    private Phien taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "pg-dcv-" + id + "@example.test", "Người thử PG", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, T0, T0, T0
        ));
        String rawCookie = "pg-dcv-sess-" + UUID.randomUUID();
        Instant taoLuc = Instant.now();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), tk.getId(), sessionLifecyclePort.hashSessionCookie(rawCookie), tk.getMocThuHoi(),
                taoLuc, null, null, UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                taoLuc.plusSeconds(3600), "v1", 0L, null, null, false
        ));
        return new Phien(tk, rawCookie);
    }

    private record Phien(TaiKhoan taiKhoan, String cookie) {
        UUID id() {
            return taiKhoan.getId();
        }
    }
}
