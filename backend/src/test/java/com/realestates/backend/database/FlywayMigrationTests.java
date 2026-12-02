package com.realestates.backend.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlDiemGoiYRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlJobLeaseRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlLichSuXemRepository;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Kiểm migration và bất biến SQL trên PostgreSQL thật, không thay test API/provider. */
class FlywayMigrationTests {
    private TestDatabaseSettings db;
    private boolean schemaPrepared;

    @TempDir
    Path temporaryMigrations;

    @BeforeEach
    void migrateEmptyDatabase() throws Exception {
        db = TestDatabaseSettings.fromEnvironment();
        db.resetSchema();
        db.flyway().migrate();
        schemaPrepared = true;
    }

    @AfterEach
    void restoreBaselineForOtherTestClasses() throws Exception {
        if (schemaPrepared) {
            db.resetSchema();
            db.flyway().migrate();
        }
    }

    @Test
    void emptyDatabaseHasRecommendationTablesAndSuccessfulV2() throws Exception {
        var names = new ArrayList<String>();
        try (var connection = db.connect(); var statement = connection.createStatement();
             var result = statement.executeQuery("""
                     SELECT tablename FROM pg_tables WHERE schemaname='se214'
                     AND tablename <> 'flyway_schema_history'
                     """)) {
            while (result.next()) names.add(result.getString(1));
        }
        assertThat(names).contains("tai_khoan", "phien_xac_thuc", "tin_bat_dong_san",
                "phien_ban_tin", "anh_tin", "han_muc_thang", "yeu_thich_tin", "goi_day_tin",
                "su_kien_goi", "bao_cao_vi_pham", "yeu_cau_ghi", "nhat_ky_kiem_toan",
                "diem_goi_y", "lich_su_xem", "job_lease");
        assertThat(names).hasSizeGreaterThanOrEqualTo(15);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='1' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='2' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='3' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='4' AND success"))
                .isEqualTo(1);
        applyRuntimeGrants();
        assertThat(count("""
                SELECT count(*) FROM (VALUES
                    (has_table_privilege('se214_runtime','se214.lich_su_xem','INSERT')),
                    (has_table_privilege('se214_runtime','se214.diem_goi_y','SELECT')),
                    (has_table_privilege('se214_runtime','se214.diem_goi_y','INSERT')),
                    (has_table_privilege('se214_runtime','se214.job_lease','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.goi_day_tin','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.bao_cao_vi_pham','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.yeu_cau_ghi','INSERT'))
                ) AS runtime_grants(ok) WHERE ok
                """)).isEqualTo(7);
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    void runtimeRoleCanWriteViewAcquireLeaseAndUpdateRecommendationScore() throws Exception {
        applyRuntimeGrants();
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', phien_ban_da_duyet_id='"
                + listing.version() + "' WHERE id='" + listing.id() + "'");
        UUID goiId = UUID.randomUUID();
        execute("INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc) VALUES ('"
                + goiId + "', '" + listing.id() + "', 'tam_dung_cho_duyet', interval '7 days', NULL)");
        UUID baoCaoId = UUID.randomUUID();
        execute("INSERT INTO se214.bao_cao_vi_pham (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do) VALUES ('"
                + baoCaoId + "', '" + listing.id() + "', '" + owner + "', '" + listing.version() + "', 'lua_dao')");

        String jobName = "runtime-smoke-" + UUID.randomUUID();
        Instant now = Instant.now();

        try (var connection = db.connect()) {
            JdbcTemplate runtimeJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            PostgreSqlLichSuXemRepository lichSuRepo = new PostgreSqlLichSuXemRepository(runtimeJdbc);
            PostgreSqlJobLeaseRepository leaseRepo = new PostgreSqlJobLeaseRepository(runtimeJdbc);
            PostgreSqlDiemGoiYRepository diemRepo = new PostgreSqlDiemGoiYRepository(runtimeJdbc);

            runtimeJdbc.execute("SET ROLE se214_runtime");
            try {
                assertThat(lichSuRepo.saveIfTinCongKhai(new LichSuXem(UUID.randomUUID(), owner, listing.id(), now)))
                        .isTrue();
                String token = leaseRepo.acquireLeaseToken(jobName, "runtime-smoke", Duration.ofMinutes(2), now)
                        .orElseThrow();
                assertThat(leaseRepo.updateLastProcessedAtWithToken(jobName, token, now)).isTrue();
                diemRepo.saveAll(List.of(new DiemGoiY(owner, listing.id(), new BigDecimal("75"), now)));

                // Kiểm tra không mất quyền của các module cũ trên main
                runtimeJdbc.update(
                        "UPDATE se214.goi_day_tin SET trang_thai = 'ket_thuc_do_go_tin' WHERE id = ?",
                        goiId);
                runtimeJdbc.update(
                        "UPDATE se214.bao_cao_vi_pham SET trang_thai = 'da_dong', ly_do_dong = 'tin_da_xoa', dong_luc = CURRENT_TIMESTAMP WHERE id = ?",
                        baoCaoId);
                runtimeJdbc.update(
                        "INSERT INTO se214.yeu_cau_ghi (id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam, tin_ket_qua_id, phien_ban_ket_qua_id, trang_thai_ket_qua, phien_ban_cap_nhat_ket_qua) VALUES (?, ?, 'dang_tin', ?, 'hash', ?, ?, 'da_duyet', 1)",
                        UUID.randomUUID(), owner, "smoke-" + UUID.randomUUID(), listing.id(), listing.version());
            } finally {
                runtimeJdbc.execute("RESET ROLE");
            }
        }

        assertThat(count("SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.job_lease WHERE job_name='" + jobName
                + "' AND last_processed_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + owner
                + "' AND tin_id='" + listing.id() + "' AND diem=75")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_day_tin WHERE id='" + goiId
                + "' AND trang_thai='ket_thuc_do_go_tin'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.bao_cao_vi_pham WHERE id='" + baoCaoId
                + "' AND trang_thai='da_dong'")).isEqualTo(1);
    }

    @Test
    void secondMigrationIsNoOpAndPreservesApplicationData() throws Exception {
        UUID account = createAccount();
        assertThat(db.flyway().migrate().migrationsExecuted).isZero();
        assertThat(count("SELECT count(*) FROM se214.tai_khoan WHERE id='" + account + "'"))
                .isEqualTo(1);
    }

    @Test
    void nextVersionUpgradesExistingDatabaseWithoutLosingData() throws Exception {
        createAccount();
        String location = copyBaseline();
        Files.writeString(temporaryMigrations.resolve("V99__test_upgrade.sql"),
                "ALTER TABLE se214.tai_khoan ADD COLUMN test_upgrade_marker integer NOT NULL DEFAULT 7;");
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.tai_khoan WHERE test_upgrade_marker=7")).isEqualTo(1);
    }

    @Test
    void failedMigrationRollsBackDdlAndData() throws Exception {
        createAccount();
        String location = copyBaseline();
        Files.writeString(temporaryMigrations.resolve("V99__test_rollback.sql"), """
                CREATE TABLE se214.test_partial_migration (id integer PRIMARY KEY);
                INSERT INTO se214.test_partial_migration VALUES (1);
                UPDATE se214.tai_khoan SET ho_ten='Không được commit';
                SELECT 1 / 0;
                """);
        assertThatThrownBy(() -> db.flyway(location).migrate()).isInstanceOf(FlywayException.class);
        assertThat(count("SELECT count(*) FROM pg_tables WHERE schemaname='se214' AND tablename='test_partial_migration'"))
                .isZero();
        assertThat(count("SELECT count(*) FROM se214.tai_khoan WHERE ho_ten='Người thử'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='99'" )).isZero();
    }

    @Test
    void changingAppliedMigrationFailsValidation() throws Exception {
        String location = copyBaseline();
        Path baseline = temporaryMigrations.resolve("V1__khoi_tao_schema_sprint_1.sql");
        Files.writeString(baseline, Files.readString(baseline) + "\n-- checksum thay đổi trong bản sao thử\n");
        assertThat(db.flyway(location).validateWithResult().validationSuccessful).isFalse();
        assertThatThrownBy(() -> db.flyway(location).migrate()).isInstanceOf(FlywayException.class);
    }

    @Test
    void accountIdentityIsUniqueAndInvalidAuthStateIsRejected() throws Exception {
        UUID account = createAccount();
        reject("23505", "INSERT INTO se214.tai_khoan(id,supabase_auth_user_id,email) SELECT '" + UUID.randomUUID()
                + "',supabase_auth_user_id,'different@example.test' FROM se214.tai_khoan WHERE id='" + account + "'");
        reject("23505", "INSERT INTO se214.tai_khoan(id,supabase_auth_user_id,email) SELECT '" + UUID.randomUUID()
                + "','" + UUID.randomUUID() + "',email FROM se214.tai_khoan WHERE id='" + account + "'");
        reject("23514", "UPDATE se214.tai_khoan SET vai_tro='admin_tu_khai' WHERE id='" + account + "'");
        reject("23514", "UPDATE se214.tai_khoan SET trang_thai_dong_bo_auth='dang_dat_lai' WHERE id='" + account + "'");
    }

    @Test
    void sessionRequiresExistingOwnerAndConsistentRefreshState() throws Exception {
        UUID account = createAccount();
        UUID session = UUID.randomUUID();
        execute("INSERT INTO se214.phien_xac_thuc(id,tai_khoan_id,ma_cookie_bam,moc_thu_hoi_luc_cap,supabase_session_id,thu_hoi_luc) VALUES ('"
                + session + "','" + account + "','test-hash',0,'" + UUID.randomUUID() + "',CURRENT_TIMESTAMP)");
        reject("23503", "UPDATE se214.phien_xac_thuc SET tai_khoan_id='" + UUID.randomUUID() + "'");
        reject("23514", "UPDATE se214.phien_xac_thuc SET refresh_lease_id='" + UUID.randomUUID() + "'");
        reject("23514", "UPDATE se214.phien_xac_thuc SET thu_hoi_luc=NULL");
        reject("23514", "UPDATE se214.phien_xac_thuc SET access_token_ma_hoa=decode('01','hex')");
    }

    @Test
    void currentAndApprovedVersionMustBelongToTheSameListing() throws Exception {
        UUID owner = createAccount();
        Listing first = createListing(owner);
        Listing second = createListing(owner);
        for (String pointer : new String[]{"phien_ban_hien_tai_id", "phien_ban_da_duyet_id"}) {
            try (var connection = db.connect(); var statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                statement.execute("UPDATE se214.tin_bat_dong_san SET " + pointer + "='" + second.version()
                        + "' WHERE id='" + first.id() + "'");
                assertThatThrownBy(connection::commit).isInstanceOf(SQLException.class)
                        .satisfies(ex -> assertThat(((SQLException) ex).getSQLState()).isEqualTo("23503"));
                connection.rollback();
            }
        }
        reject("23503", "DELETE FROM se214.tin_bat_dong_san WHERE id='" + first.id() + "'");
    }

    @Test
    void listingPriceAndAreaArePositiveFiniteAndUnitMatchesTransactionType() throws Exception {
        Listing listing = createListing(createAccount());
        for (String column : new String[]{"gia_goc", "dien_tich_m2"}) {
            for (String invalid : new String[]{"0", "-1", "'NaN'", "'Infinity'"}) {
                reject("23514", "UPDATE se214.phien_ban_tin SET " + column + "=" + invalid
                        + " WHERE id='" + listing.version() + "'");
            }
        }
        reject("23514", "UPDATE se214.phien_ban_tin SET don_vi_gia='vnd_thang' WHERE id='" + listing.version() + "'");
        execute("UPDATE se214.phien_ban_tin SET gia_goc=123456789.123456789123456789 WHERE id='" + listing.version() + "'");
        assertThat(count("SELECT count(*) FROM se214.phien_ban_tin WHERE gia_goc=123456789.123456789123456789"))
                .isEqualTo(1);
    }

    @Test
    void imagesEnforceSizeAndUniquePositionWithinVersion() throws Exception {
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        UUID image = UUID.randomUUID();
        execute("INSERT INTO se214.anh_tin(id,chu_id,phien_ban_tin_id,khoa_tep_goc,khoa_anh_hien_thi,mime_type,kich_thuoc_byte,thu_tu,trang_thai) VALUES ('"
                + image + "','" + owner + "','" + listing.version() + "','original','display','image/jpeg',10000000,1,'da_gan')");
        reject("23514", "UPDATE se214.anh_tin SET kich_thuoc_byte=10000001");
        reject("23514", "UPDATE se214.anh_tin SET kich_thuoc_byte=0");
        reject("23514", "UPDATE se214.anh_tin SET thu_tu=13");
        reject("23505", "INSERT INTO se214.anh_tin SELECT '" + UUID.randomUUID()
                + "',chu_id,phien_ban_tin_id,khoa_tep_goc,khoa_anh_hien_thi,mime_type,kich_thuoc_byte,thu_tu,trang_thai,tao_luc FROM se214.anh_tin WHERE id='" + image + "'");
    }

    @Test
    void quotaAndFavoritesRejectOverLimitDuplicatesAndDanglingReferences() throws Exception {
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("INSERT INTO se214.han_muc_thang VALUES ('" + owner + "','2026-11-01',3)");
        reject("23514", "UPDATE se214.han_muc_thang SET so_tin_moi=4");
        reject("23514", "UPDATE se214.han_muc_thang SET so_tin_moi=-1");
        reject("23514", "UPDATE se214.han_muc_thang SET thang='2026-11-02'");
        String favorite = "INSERT INTO se214.yeu_thich_tin(tai_khoan_id,tin_id) VALUES ('" + owner + "','" + listing.id() + "')";
        execute(favorite);
        reject("23505", favorite);
        reject("23503", "UPDATE se214.yeu_thich_tin SET tin_id='" + UUID.randomUUID() + "'");
        execute("DELETE FROM se214.yeu_thich_tin");
        assertThat(count("SELECT count(*) FROM se214.tin_bat_dong_san")).isEqualTo(1);
        assertThat(count("SELECT so_tin_moi FROM se214.han_muc_thang")).isEqualTo(3);
    }

    private String copyBaseline() throws Exception {
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V2__thiet_ke_goi_y_va_job_lease.sql");
        copyMigrationIfExists("V3__them_fencing_token_cho_job_lease.sql");
        copyMigrationIfExists("V4__them_last_processed_at_cho_job_lease.sql");
        copyMigrationIfExists("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigrationIfExists("V4__thiet_ke_vi_va_so_giao_dich.sql");
        return "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');
    }

    private void applyRuntimeGrants() throws Exception {
        Path script = Path.of("scripts/database/cap-quyen-runtime.sql");
        if (!Files.exists(script)) {
            script = Path.of("backend/scripts/database/cap-quyen-runtime.sql");
        }
        assertThat(script).exists();
        String sql = Files.readString(script).lines()
                .filter(line -> !line.trim().startsWith("\\"))
                .collect(java.util.stream.Collectors.joining("\n"));
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'se214_runtime') THEN
                            CREATE ROLE se214_runtime NOLOGIN;
                        END IF;
                    END
                    $$;
                    """);
            statement.execute(sql);
        }
    }

    private void copyMigration(String fileName) throws Exception {
        try (var stream = getClass().getResourceAsStream("/db/migration/" + fileName)) {
            if (stream == null) throw new IllegalStateException("Không tìm thấy migration " + fileName);
            Files.copy(stream, temporaryMigrations.resolve(fileName));
        }
    }

    private void copyMigrationIfExists(String fileName) throws Exception {
        try (var stream = getClass().getResourceAsStream("/db/migration/" + fileName)) {
            if (stream != null) {
                Files.copy(stream, temporaryMigrations.resolve(fileName));
            }
        }
    }

    private UUID createAccount() throws Exception {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO se214.tai_khoan(id,supabase_auth_user_id,email,ho_ten) VALUES ('" + id
                + "','" + UUID.randomUUID() + "','" + id + "@example.test','Người thử')");
        return id;
    }

    private Listing createListing(UUID owner) throws Exception {
        Listing listing = new Listing(UUID.randomUUID(), UUID.randomUUID());
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("INSERT INTO se214.tin_bat_dong_san(id,chu_id,phien_ban_hien_tai_id) VALUES ('"
                    + listing.id() + "','" + owner + "','" + listing.version() + "')");
            statement.execute("""
                    INSERT INTO se214.phien_ban_tin(id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,
                    gia_goc,don_vi_gia,dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo)
                    VALUES ('%s','%s',1,'Tin thử','Mô tả thử','ban','can_ho',100,'vnd_tong',25,'Địa chỉ thử','thu_duc',10,106,'dat')
                    """.formatted(listing.version(), listing.id()));
            connection.commit();
        }
        return listing;
    }

    private void execute(String sql) throws SQLException {
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(String sql) throws SQLException {
        try (var connection = db.connect(); var statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private void reject(String sqlState, String sql) {
        assertThatThrownBy(() -> execute(sql)).isInstanceOf(SQLException.class)
                .satisfies(ex -> assertThat(((SQLException) ex).getSQLState()).isEqualTo(sqlState));
    }

    private record Listing(UUID id, UUID version) {}
}
