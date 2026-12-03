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
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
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
        schemaPrepared = true;
        db.flyway().migrate();
    }

    @AfterEach
    void restoreBaselineForOtherTestClasses() throws Exception {
        if (schemaPrepared) {
            db.resetSchema();
            db.flyway().migrate();
        }
    }

    @Test
    void emptyDatabaseHasV1ThroughV6BusinessTables() throws Exception {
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
                "diem_goi_y", "lich_su_xem", "job_lease",
                "anh_bang_chung", "thong_bao", "su_kien_vi_pham", "yeu_cau_khoa_tai_khoan",
                "vi_dien_tu", "giao_dich_vi", "lan_mua_goi");
        assertThat(names).hasSizeGreaterThanOrEqualTo(22);
        for (String version : List.of("1", "2", "3", "4", "5", "6")) {
            assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='" + version + "' AND success"))
                    .isEqualTo(1);
        }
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
    void v3UpgradesExistingV1ReportReplayAndAudit() throws Exception {
        db.resetSchema();
        Flyway.configure().configuration(db.flyway().getConfiguration()).target("1").load().migrate();

        UUID owner = createAccount();
        UUID reporter = createAccount();
        Listing listing = createListing(owner);
        UUID closedReport = UUID.randomUUID();
        UUID pendingReport = UUID.randomUUID();
        UUID replay = UUID.randomUUID();
        UUID audit = UUID.randomUUID();
        execute("""
                INSERT INTO se214.bao_cao_vi_pham
                    (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, trang_thai, ly_do_dong, dong_luc)
                VALUES ('%s', '%s', '%s', '%s', 'Lý do cũ', 'da_dong', 'tin_da_xoa', CURRENT_TIMESTAMP),
                       ('%s', '%s', '%s', '%s', 'Lý do đang chờ', 'cho_xu_ly', NULL, NULL)
                """.formatted(closedReport, listing.id(), reporter, listing.version(),
                        pendingReport, listing.id(), reporter, listing.version()));
        execute("""
                INSERT INTO se214.yeu_cau_ghi
                    (id, tai_khoan_id, loai_thao_tac, ma_y_dinh, du_lieu_bam, tin_ket_qua_id,
                     phien_ban_ket_qua_id, trang_thai_ket_qua, phien_ban_cap_nhat_ket_qua)
                VALUES ('%s', '%s', 'dang_tin', 'v1-key', 'v1-hash', '%s', '%s', 'cho_kiem_duyet', 0)
                """.formatted(replay, owner, listing.id(), listing.version()));
        execute("""
                INSERT INTO se214.nhat_ky_kiem_toan
                    (id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong, du_lieu_truoc_sau)
                VALUES ('%s', '%s', '%s', '%s', 'dang_tin', '{}')
                """.formatted(audit, owner, listing.id(), listing.version()));

        db.flyway().migrate();

        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='3' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='4' AND success"))
                .isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM se214.bao_cao_vi_pham
                WHERE id = '%s' AND trang_thai = 'da_dong' AND ly_do_dong = 'tin_da_xoa' AND dong_luc IS NOT NULL
                  AND phien_ban_tham_chieu_id = '%s'
                """.formatted(closedReport, listing.version()))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM se214.bao_cao_vi_pham WHERE id = '%s' AND trang_thai = 'cho_xu_ly'
                  AND ly_do_dong IS NULL AND dong_luc IS NULL AND phien_ban_tham_chieu_id = '%s'
                """.formatted(pendingReport, listing.version()))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM se214.yeu_cau_ghi
                WHERE id = '%s' AND loai_thao_tac = 'dang_tin' AND ma_y_dinh = 'v1-key' AND du_lieu_bam = 'v1-hash'
                  AND tin_ket_qua_id = '%s' AND phien_ban_ket_qua_id = '%s'
                  AND trang_thai_ket_qua = 'cho_kiem_duyet' AND phien_ban_cap_nhat_ket_qua = 0
                  AND trang_thai_xu_ly = 'hoan_tat' AND ket_qua_json IS NULL
                """.formatted(replay, listing.id(), listing.version()))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM se214.nhat_ky_kiem_toan
                WHERE id = '%s' AND hanh_dong = 'dang_tin' AND tin_id = '%s' AND phien_ban_tin_id = '%s'
                """.formatted(audit, listing.id(), listing.version()))).isEqualTo(1);
    }

    @Test
    void v3OutOfOrderUpgradeAfterV4PreservesExistingWalletAndBoostPurchaseData() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");

        // Bước 1: Áp V1 -> V4 như trạng thái nhánh main sau khi merge PR #26
        Flyway.configure()
                .configuration(db.flyway(temporaryLocation()).getConfiguration())
                .load()
                .migrate();
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='1' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='4' AND success"))
                .isEqualTo(1);

        // Bước 2: Chèn dữ liệu mua gói và cộng dồn gói có sẵn trên V4 (mua_moi, cong_don, mua_goi, cong_don_goi)
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        UUID goiId = UUID.randomUUID();
        execute("""
                INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
                VALUES ('%s', '%s', 'dang_hoat_dong', interval '37 days', CURRENT_TIMESTAMP + interval '37 days')
                """.formatted(goiId, listing.id()));
        execute("""
                INSERT INTO se214.su_kien_goi (id, goi_id, nguoi_thuc_hien_id, loai, thoi_luong_truoc, thoi_luong_sau)
                VALUES ('%s', '%s', '%s', 'mua_moi', interval '0 seconds', interval '7 days'),
                       ('%s', '%s', '%s', 'cong_don', interval '7 days', interval '37 days')
                """.formatted(UUID.randomUUID(), goiId, owner, UUID.randomUUID(), goiId, owner));
        execute("""
                INSERT INTO se214.nhat_ky_kiem_toan (id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong, du_lieu_truoc_sau)
                VALUES ('%s', '%s', '%s', '%s', 'mua_goi', '{}'::jsonb),
                       ('%s', '%s', '%s', '%s', 'cong_don_goi', '{}'::jsonb)
                """.formatted(UUID.randomUUID(), owner, listing.id(), listing.version(),
                        UUID.randomUUID(), owner, listing.id(), listing.version()));

        // Bước 3: Bổ sung V3 và chạy Flyway với outOfOrder=true (như cấu hình application.yaml)
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        var outOfOrderResult = Flyway.configure()
                .configuration(db.flyway(temporaryLocation()).getConfiguration())
                .outOfOrder(true)
                .load()
                .migrate();
        assertThat(outOfOrderResult.migrationsExecuted).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='3' AND success"))
                .isEqualTo(1);

        // Bước 4: Xác nhận các bản ghi cũ còn nguyên và sau khi áp V3 vẫn chèn mới được mua_moi/cong_don/mua_goi/cong_don_goi
        assertThat(count("SELECT count(*) FROM se214.su_kien_goi WHERE loai IN ('mua_moi', 'cong_don')"))
                .isEqualTo(2);
        assertThat(count("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong IN ('mua_goi', 'cong_don_goi')"))
                .isEqualTo(2);

        execute("""
                INSERT INTO se214.su_kien_goi (id, goi_id, nguoi_thuc_hien_id, loai, thoi_luong_truoc, thoi_luong_sau)
                VALUES ('%s', '%s', '%s', 'cong_don', interval '37 days', interval '44 days')
                """.formatted(UUID.randomUUID(), goiId, owner));
        execute("""
                INSERT INTO se214.nhat_ky_kiem_toan (id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong, du_lieu_truoc_sau)
                VALUES ('%s', '%s', '%s', NULL, 'cong_don_goi', '{}'::jsonb)
                """.formatted(UUID.randomUUID(), owner, listing.id()));
        assertThat(count("SELECT count(*) FROM se214.su_kien_goi WHERE loai IN ('mua_moi', 'cong_don')"))
                .isEqualTo(3);
        assertThat(count("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong IN ('mua_goi', 'cong_don_goi')"))
                .isEqualTo(3);
    }

    @Test
    void failedMigrationRollsBackDdlAndData() throws Exception {
        createAccount();
        String version = db.flyway().info().current().getVersion() + ".1";
        Files.writeString(temporaryMigrations.resolve("V" + version + "__test_rollback.sql"), """
                CREATE TABLE se214.test_partial_migration (id integer PRIMARY KEY);
                INSERT INTO se214.test_partial_migration VALUES (1);
                UPDATE se214.tai_khoan SET ho_ten='Không được commit';
                SELECT 1 / 0;
                """);
        assertThatThrownBy(() -> db.flyway("classpath:db/migration", temporaryLocation()).migrate())
                .isInstanceOf(FlywayException.class);
        assertThat(count("SELECT count(*) FROM pg_tables WHERE schemaname='se214' AND tablename='test_partial_migration'"))
                .isZero();
        assertThat(count("SELECT count(*) FROM se214.tai_khoan WHERE ho_ten='Người thử'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='" + version + "'")).isZero();
    }

    @Test
    void changingAppliedMigrationFailsValidation() throws Exception {
        Path baseline = temporaryMigrations.resolve("V1__khoi_tao_schema_sprint_1.sql");
        for (var migration : db.flyway().info().applied()) {
            if (migration.getVersion() != null) {
                copyMigration(migration.getScript());
            }
        }
        Files.writeString(baseline, Files.readString(baseline) + "\n-- checksum thay đổi trong bản sao thử\n");
        assertThat(db.flyway(temporaryLocation()).validateWithResult().validationSuccessful).isFalse();
        assertThatThrownBy(() -> db.flyway(temporaryLocation()).migrate()).isInstanceOf(FlywayException.class);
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
        copyMigrationIfExists("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigrationIfExists("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        copyMigrationIfExists("V5__them_fencing_token_cho_job_lease.sql");
        copyMigrationIfExists("V6__them_last_processed_at_cho_job_lease.sql");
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

    @Test
    void v3ReportAndReplayConstraintsAcceptValidSprint2RowsAndRejectInvalidOnes() throws Exception {
        UUID owner = createAccount();
        UUID reporter = createAccount();
        Listing listing = createListing(owner);

        // Chèn bản ghi yeu_cau_ghi loại gui_bao_cao (hoan_tat) và tao_tai_khoan_quan_tri (dang_xu_ly / can_thu_hoi_provider / hoan_tat)
        execute("INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,ket_qua_json,trang_thai_xu_ly) "
                + "VALUES ('" + UUID.randomUUID() + "','" + reporter + "','gui_bao_cao','key-bc-1','hash-1','{\"httpStatus\":201}'::jsonb,'hoan_tat')");
        execute("INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly,lease_id,lease_den_luc) "
                + "VALUES ('" + UUID.randomUUID() + "','" + owner + "','tao_tai_khoan_quan_tri','key-ad-1','hash-2','dang_xu_ly','" + UUID.randomUUID() + "',CURRENT_TIMESTAMP + interval '30 seconds')");
        execute("INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly,provider_user_id) "
                + "VALUES ('" + UUID.randomUUID() + "','" + owner + "','tao_tai_khoan_quan_tri','key-ad-2','hash-3','can_thu_hoi_provider','" + UUID.randomUUID() + "')");
        execute("INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,ket_qua_json,trang_thai_xu_ly) "
                + "VALUES ('" + UUID.randomUUID() + "','" + owner + "','tao_tai_khoan_quan_tri','key-ad-3','hash-4','{\"httpStatus\":201}'::jsonb,'hoan_tat')");
        // Loại gui_bao_cao thiếu ket_qua_json bị CHECK từ chối
        reject("23514", "INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly) "
                + "VALUES ('" + UUID.randomUUID() + "','" + reporter + "','gui_bao_cao','key-bc-bad','hash-bad','hoan_tat')");

        // Chèn báo cáo và ảnh bằng chứng hợp lệ (JPEG 10MB, PNG, WebP)
        UUID reportId = UUID.randomUUID();
        execute("INSERT INTO se214.bao_cao_vi_pham(id,tin_id,nguoi_gui_id,phien_ban_tham_chieu_id,ly_do,mo_ta,trang_thai) "
                + "VALUES ('" + reportId + "','" + listing.id() + "','" + reporter + "','" + listing.version() + "','Tin giả','Mô tả chi tiết','cho_xu_ly')");
        UUID evidenceId = UUID.randomUUID();
        execute("INSERT INTO se214.anh_bang_chung(id,nguoi_tai_id,bao_cao_id,khoa_tep_goc,mime_type,kich_thuoc_byte,thu_tu,trang_thai) "
                + "VALUES ('" + evidenceId + "','" + reporter + "','" + reportId + "','ev-1.jpg','image/jpeg',10000000,1,'da_gan')");
        execute("INSERT INTO se214.anh_bang_chung(id,nguoi_tai_id,bao_cao_id,khoa_tep_goc,mime_type,kich_thuoc_byte,thu_tu,trang_thai) "
                + "VALUES ('" + UUID.randomUUID() + "','" + reporter + "','" + reportId + "','ev-2.png','image/png',4096,2,'da_gan')");
        execute("INSERT INTO se214.anh_bang_chung(id,nguoi_tai_id,bao_cao_id,khoa_tep_goc,mime_type,kich_thuoc_byte,thu_tu,trang_thai) "
                + "VALUES ('" + UUID.randomUUID() + "','" + reporter + "','" + reportId + "','ev-3.webp','image/webp',4096,3,'da_gan')");
        // Ảnh bằng chứng vượt 10MB (10.000.001 byte), thu_tu = 6, hoặc mime_type = application/pdf bị từ chối (KV-BC-05, KV-BC-06)
        reject("23514", "UPDATE se214.anh_bang_chung SET kich_thuoc_byte=10000001 WHERE id='" + evidenceId + "'");
        reject("23514", "UPDATE se214.anh_bang_chung SET thu_tu=6 WHERE id='" + evidenceId + "'");
        reject("23514", "UPDATE se214.anh_bang_chung SET mime_type='application/pdf' WHERE id='" + evidenceId + "'");

        // Ràng buộc V4 (Ví điện tử & Sổ giao dịch): chặn âm số dư ví và chặn 2 gói chưa kết thúc trên cùng 1 tin
        UUID walletId = UUID.randomUUID();
        execute("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES ('" + walletId + "','" + owner + "',500000)");
        reject("23514", "UPDATE se214.vi_dien_tu SET so_du_vnd=-1 WHERE id='" + walletId + "'");
    }

    private String temporaryLocation() {
        return "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');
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
