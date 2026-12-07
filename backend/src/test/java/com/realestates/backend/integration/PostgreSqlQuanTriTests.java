package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.admin.application.QuanTriTaiKhoanService;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.infrastructure.PostgreSqlQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.database.TestDatabaseSettings;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL thật cho nhánh Quản trị (V3): cập nhật hồ sơ/vai trò ghi audit với tai_khoan_muc_tieu_id
 * và Replay trên yeu_cau_ghi. Truy vết TSP-S2: TS2-056, TS2-058.
 */
@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlQuanTriTests {

    private static final Instant T0 = Instant.parse("2026-11-28T03:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TaiKhoanRepository taiKhoanRepository;

    @Autowired
    private PhienXacThucRepository phienXacThucRepository;

    @Autowired
    private AuthBrowserSessionLifecyclePort sessionLifecyclePort;

    @Autowired
    private CurrentPermissionAndCsrfService permissionAndCsrfService;

    @Autowired
    private QuanTriTaiKhoanRepository quanTriRepository;

    private QuanTriTaiKhoanService taiKhoanService() {
        return new QuanTriTaiKhoanService(
                permissionAndCsrfService, quanTriRepository, taiKhoanRepository, Clock.fixed(T0, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("TS2-056/058: PATCH vai trò ghi audit + yeu_cau_ghi trên PostgreSQL")
    void capNhatTrenPostgres() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien u1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);

        TaiKhoanQuanTri sauPatch = taiKhoanService().capNhatTaiKhoan(
                admin.cookie(), u1.id(), "pg-patch-" + u1.id(), new LinkedHashMap<>(Map.of("vaiTro", "kiem_duyet_vien"))
        );
        assertThat(sauPatch.vaiTro()).isEqualTo("kiem_duyet_vien");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT vai_tro FROM se214.tai_khoan WHERE id = ?", String.class, u1.id())).isEqualTo("kiem_duyet_vien");

        List<Map<String, Object>> audit = jdbcTemplate.queryForList(
                "SELECT hanh_dong FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND tin_id IS NULL",
                u1.id()
        );
        assertThat(audit).extracting(r -> r.get("hanh_dong")).containsExactly("cap_nhat_tai_khoan");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id = ? AND loai_thao_tac = 'cap_nhat_tai_khoan_quan_tri'",
                Integer.class, admin.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("PATCH dưới role se214_runtime: lần đầu 200, gửi lại cùng key phát lại; chỉ một audit, không 42501")
    void capNhatVaGuiLaiDuoiRoleRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien u1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        KhoRuntime rt = khoRuntime();
        assertThat(rt.jdbc().queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        assertThat(rt.jdbc().queryForObject(
                "SELECT has_table_privilege('se214_runtime', 'se214.yeu_cau_ghi', 'UPDATE')", Boolean.class)).isFalse();
        QuanTriTaiKhoanService service = rt.taiKhoanService();
        Map<String, Object> body = Map.of("vaiTro", "kiem_duyet_vien");

        TaiKhoanQuanTri lanDau = service.capNhatTaiKhoan(admin.cookie(), u1.id(), "rt-patch-" + u1.id(), new LinkedHashMap<>(body));
        TaiKhoanQuanTri guiLai = service.capNhatTaiKhoan(admin.cookie(), u1.id(), "rt-patch-" + u1.id(), new LinkedHashMap<>(body));

        assertThat(lanDau.vaiTro()).isEqualTo("kiem_duyet_vien");
        assertThat(guiLai).isEqualTo(lanDau);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'cap_nhat_tai_khoan'",
                Integer.class, u1.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id = ? AND loai_thao_tac = 'cap_nhat_tai_khoan_quan_tri'",
                Integer.class, admin.id())).isEqualTo(1);
    }

    // ================================================================== Fixture

    /** Toàn bộ kho Quản trị + phiên chạy qua kết nối SET ROLE se214_runtime. */
    private KhoRuntime khoRuntime() {
        QuanTriRuntimeRole.apQuyen(jdbcTemplate);
        DataSource ds = QuanTriRuntimeRole.dataSource(jdbcTemplate.getDataSource());
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        PostgreSqlTaiKhoanRepository tkRepo = new PostgreSqlTaiKhoanRepository(jdbc);
        CurrentPermissionAndCsrfService quyen = new CurrentPermissionAndCsrfService(
                tkRepo, new PostgreSqlPhienXacThucRepository(jdbc), sessionLifecyclePort, List.of("https://localhost"),
                null, new TransactionTemplate(new DataSourceTransactionManager(ds))
        );
        return new KhoRuntime(jdbc, quyen, new PostgreSqlQuanTriTaiKhoanRepository(jdbc), tkRepo);
    }

    private record KhoRuntime(
            JdbcTemplate jdbc,
            CurrentPermissionAndCsrfService quyen,
            PostgreSqlQuanTriTaiKhoanRepository quanTri,
            PostgreSqlTaiKhoanRepository taiKhoan
    ) {
        QuanTriTaiKhoanService taiKhoanService() {
            return new QuanTriTaiKhoanService(quyen, quanTri, taiKhoan, Clock.fixed(T0, ZoneOffset.UTC));
        }
    }

    private Phien taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "pg-qt-" + id + "@example.test", "Người thử PG", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, T0, T0, T0
        ));
        return themPhien(tk);
    }

    private Phien themPhien(TaiKhoan tk) {
        String rawCookie = "pg-qt-sess-" + UUID.randomUUID();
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
