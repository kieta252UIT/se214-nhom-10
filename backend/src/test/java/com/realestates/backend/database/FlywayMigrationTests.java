package com.realestates.backend.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.recommendation.application.GoiYApplicationService;
import db.callback.LegacyTask14ChecksumAlignmentCallback;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.recommendation.application.ThuatToanTinhDiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlDiemGoiYRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlJobLeaseRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlLichSuXemRepository;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.dto.KetQuaMuaGoiResponse;
import com.realestates.backend.wallet.dto.YeuCauMuaGoiRequest;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGoiDayTinRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlKiemTraTinAdapter;
import com.realestates.backend.wallet.infrastructure.PostgreSqlLanMuaGoiRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlYeuCauNapViRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Kiểm migration và bất biến SQL trên PostgreSQL thật, không thay test API/provider. */
class FlywayMigrationTests {
    private static final List<String> VERSIONS = List.of(
            "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "16.1",
            "17", "18", "19", "20");
    private TestDatabaseSettings db;
    private boolean schemaPrepared;

    @TempDir
    Path temporaryMigrations;

    @BeforeEach
    void migrateEmptyDatabase() throws Exception {
        db = TestDatabaseSettings.fromEnvironment();
        ensureRuntimeRole();
        db.resetSchema();
        db.flyway().migrate();
        applyRuntimeGrants();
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
                "diem_goi_y", "lich_su_xem", "goi_y_tai_khoan_can_tinh", "job_lease",
                "anh_bang_chung", "thong_bao", "su_kien_vi_pham", "yeu_cau_khoa_tai_khoan",
                "vi_dien_tu", "giao_dich_vi", "lan_mua_goi", "yeu_cau_nap_vi", "su_kien_thanh_toan",
                "diem_goi_y", "lich_su_xem", "goi_y_tai_khoan_can_tinh", "job_lease");
        assertThat(names).hasSizeGreaterThanOrEqualTo(23);
        try (var connection = db.connect()) {
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            assertThat(jdbc.queryForList("""
                    SELECT version FROM se214.flyway_schema_history
                    WHERE success AND version IS NOT NULL ORDER BY installed_rank
                    """, String.class)).containsExactlyElementsOf(VERSIONS);
        }
        ensureRuntimeRole();
        applyRuntimeGrants();
        assertThat(count("""
                SELECT count(*) FROM (VALUES
                    (has_column_privilege('se214_runtime','se214.yeu_cau_tao_tai_khoan_mo','lease_id','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.yeu_cau_tao_tai_khoan_mo','DELETE')),
                    (NOT has_column_privilege('se214_runtime','se214.yeu_cau_tao_tai_khoan_mo','du_lieu_bam','UPDATE')),
                    (NOT has_table_privilege('se214_runtime','se214.yeu_cau_ghi','DELETE')),
                    (NOT has_any_column_privilege('se214_runtime','se214.yeu_cau_ghi','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.lich_su_xem','INSERT')),
                    (has_table_privilege('se214_runtime','se214.goi_y_tai_khoan_can_tinh','INSERT')),
                    (has_table_privilege('se214_runtime','se214.diem_goi_y','SELECT')),
                    (has_table_privilege('se214_runtime','se214.diem_goi_y','INSERT')),
                    (has_table_privilege('se214_runtime','se214.job_lease','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.vi_dien_tu','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.bao_cao_vi_pham','INSERT')),
                    (has_table_privilege('se214_runtime','se214.goi_day_tin','INSERT')),
                    (has_table_privilege('se214_runtime','se214.anh_bang_chung','INSERT')),
                    (has_table_privilege('se214_runtime','se214.yeu_cau_nap_vi','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.su_kien_thanh_toan','INSERT')),
                    (NOT has_table_privilege('se214_runtime','se214.su_kien_thanh_toan','UPDATE'))
                ) AS runtime_grants(ok) WHERE ok
                """)).isEqualTo(17);
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    void nangTuV13DenV18GiuSoDuVaButToanViDaCo() throws Exception {
        db.resetSchema();
        Flyway.configure().dataSource(db.url(), db.username(), db.password())
                .schemas("se214").defaultSchema("se214").locations("classpath:db/migration")
                .target("13").load().migrate();
        UUID owner = createAccount();
        try (var conn = db.connect()) {
            JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
            var wallets = new PostgreSqlViDienTuRepository(jdbc);
            var wallet = wallets.createIfAbsent(owner);
            var credited = wallet.congTien(new BigDecimal("179000"), Instant.now());
            wallets.save(credited);
            jdbc.update("""
                    INSERT INTO se214.giao_dich_vi
                        (id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau, ma_y_dinh)
                    VALUES (?, ?, 'khoi_tao_thu_nghiem', 'thanh_cong', 'cong', 179000, 0, 179000, 'seed-v13')
                    """, UUID.randomUUID(), wallet.id());
            assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 13);
            assertThat(wallets.findByTaiKhoanId(owner).orElseThrow().soDuVnd()).isEqualByComparingTo("179000");
            assertThat(new PostgreSqlGiaoDichViRepository(jdbc).findByViId(wallet.id())).singleElement()
                    .satisfies(gd -> assertThat(gd.maYDinh()).isEqualTo("seed-v13"));
        }
        assertThat(count("SELECT count(*) FROM se214.yeu_cau_nap_vi")).isZero();
        assertThat(count("SELECT count(*) FROM se214.su_kien_thanh_toan")).isZero();
    }

    @Test
    void upgradeFromOldV2WithLegacyScoresEnqueuesRecomputeAndValidates() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V2__thiet_ke_goi_y_va_job_lease.sql");
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        // Xác nhận bộ V1, V3, V4 đầu vào khớp đúng checksum cố định của commit 6df2646
        try (var v1 = Files.newInputStream(temporaryMigrations.resolve("V1__khoi_tao_schema_sprint_1.sql"));
             var v3 = Files.newInputStream(temporaryMigrations.resolve("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql"));
             var v4 = Files.newInputStream(temporaryMigrations.resolve("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql"))) {
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v1)).isEqualTo(-243877849);
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v3)).isEqualTo(1984782283);
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v4)).isEqualTo(-1673645433);
        }
        String location = temporaryLocation();
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(4);

        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem) VALUES ('" + owner + "','" + listing.id() + "', 65)");
        execute("INSERT INTO se214.lich_su_xem(id, tai_khoan_id, tin_id) VALUES ('" + UUID.randomUUID() + "','" + owner + "','" + listing.id() + "')");
        execute("INSERT INTO se214.job_lease(job_name, instance_id, lease_until) VALUES ('JOB_TINH_DIEM_GOI_Y', 'worker-cu', CURRENT_TIMESTAMP)");

        assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 4);
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + owner + "' AND phien_ban_cong_thuc=1")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id='" + owner + "' AND ngay_xem IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.job_lease WHERE job_name='JOB_TINH_DIEM_GOI_Y' AND instance_id='worker-cu'")).isEqualTo(1);
    }

    @Test
    void upgradeFromLegacyTask14Commit6df2646MigratesAndValidatesWithCurrentMigrations() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        Files.writeString(temporaryMigrations.resolve("V2__thiet_ke_goi_y_va_job_lease.sql"), """
                -- V2__thiet_ke_goi_y_va_job_lease.sql
                -- Migration bổ sung các bảng cho Module Gợi ý (M02 / Task S2-04, S2-10):
                -- Bảng điểm gợi ý nền (diem_goi_y), bảng lịch sử tương tác xem tin (lich_su_xem)
                -- và bảng distributed job lease (job_lease) theo kiến trúc SDD-23.
                -- Toàn bộ bảng nằm trong schema se214.

                -- 1. BẢNG ĐIỂM GỢI Ý NỀN CHO CẶP (TÀI KHOẢN, TIN ĐĂNG)
                CREATE TABLE IF NOT EXISTS se214.diem_goi_y (
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    diem numeric NOT NULL CHECK (
                        diem >= 0 AND diem <= 100\s
                        AND diem::text NOT IN ('NaN', 'Infinity', '-Infinity')
                    ),
                    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (tai_khoan_id, tin_id)
                );

                CREATE INDEX IF NOT EXISTS ix_diem_goi_y_diem\s
                    ON se214.diem_goi_y(tai_khoan_id, diem DESC);

                -- 2. BẢNG LỊCH SỬ TƯƠNG TÁC XEM TIN
                -- Theo TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam chỉ ghi 1 dòng
                CREATE TABLE IF NOT EXISTS se214.lich_su_xem (
                    id uuid PRIMARY KEY,
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    thoi_diem_xem timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    ngay_xem date NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date,
                    CONSTRAINT uq_lich_su_xem_ngay UNIQUE (tai_khoan_id, tin_id, ngay_xem)
                );

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_tai_khoan\s
                    ON se214.lich_su_xem(tai_khoan_id, thoi_diem_xem DESC);

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_thoi_diem\s
                    ON se214.lich_su_xem(thoi_diem_xem);

                -- 3. BẢNG DISTRIBUTED JOB LEASE (SDD-23: CAS update chống đụng độ nhiều tiến trình)
                CREATE TABLE IF NOT EXISTS se214.job_lease (
                    job_name text PRIMARY KEY,
                    instance_id text NOT NULL,
                    lease_until timestamptz NOT NULL,
                    last_heartbeat timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                """);
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        // Xác nhận bộ V1, V3, V4 đầu vào khớp đúng checksum cố định của commit 6df2646
        try (var v1 = Files.newInputStream(temporaryMigrations.resolve("V1__khoi_tao_schema_sprint_1.sql"));
             var v3 = Files.newInputStream(temporaryMigrations.resolve("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql"));
             var v4 = Files.newInputStream(temporaryMigrations.resolve("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql"))) {
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v1)).isEqualTo(-243877849);
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v3)).isEqualTo(1984782283);
            assertThat(LegacyTask14ChecksumAlignmentCallback.flywayChecksum(v4)).isEqualTo(-1673645433);
        }
        String location = temporaryLocation();
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(4);

        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem) VALUES ('" + owner + "','" + listing.id() + "', 65)");
        execute("INSERT INTO se214.lich_su_xem(id, tai_khoan_id, tin_id) VALUES ('" + UUID.randomUUID() + "','" + owner + "','" + listing.id() + "')");
        execute("INSERT INTO se214.job_lease(job_name, instance_id, lease_until) VALUES ('JOB_TINH_DIEM_GOI_Y', 'worker-6df', CURRENT_TIMESTAMP)");

        assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 4);
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + owner + "' AND phien_ban_cong_thuc=1")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id='" + owner + "' AND ngay_xem IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.job_lease WHERE job_name='JOB_TINH_DIEM_GOI_Y' AND instance_id='worker-6df'")).isEqualTo(1);
    }

    @Test
    void upgradeFromLegacyTask14Commit7e4468eMigratesAndValidatesWithCurrentMigrations() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        Files.writeString(temporaryMigrations.resolve("V2__thiet_ke_goi_y_va_job_lease.sql"), """
                -- V2__thiet_ke_goi_y_va_job_lease.sql
                -- Migration bổ sung các bảng cho Module Gợi ý (M02 / Task S2-04, S2-10):
                -- Bảng điểm gợi ý nền (diem_goi_y), bảng lịch sử tương tác xem tin (lich_su_xem)
                -- và bảng distributed job lease (job_lease) theo kiến trúc SDD-23.
                -- Toàn bộ bảng nằm trong schema se214.

                -- 1. BẢNG ĐIỂM GỢI Ý NỀN CHO CẶP (TÀI KHOẢN, TIN ĐĂNG)
                CREATE TABLE IF NOT EXISTS se214.diem_goi_y (
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    diem numeric NOT NULL CHECK (
                        diem >= 0 AND diem <= 100\s
                        AND diem::text NOT IN ('NaN', 'Infinity', '-Infinity')
                    ),
                    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (tai_khoan_id, tin_id)
                );

                CREATE INDEX IF NOT EXISTS ix_diem_goi_y_diem\s
                    ON se214.diem_goi_y(tai_khoan_id, diem DESC);

                -- 2. BẢNG LỊCH SỬ TƯƠNG TÁC XEM TIN
                -- Theo TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam chỉ ghi 1 dòng
                CREATE TABLE IF NOT EXISTS se214.lich_su_xem (
                    id uuid PRIMARY KEY,
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    thoi_diem_xem timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    ngay_xem date NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date,
                    CONSTRAINT uq_lich_su_xem_ngay UNIQUE (tai_khoan_id, tin_id, ngay_xem)
                );

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_tai_khoan\s
                    ON se214.lich_su_xem(tai_khoan_id, thoi_diem_xem DESC);

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_thoi_diem\s
                    ON se214.lich_su_xem(thoi_diem_xem);

                -- 3. BẢNG DISTRIBUTED JOB LEASE (SDD-23: CAS update chống đụng độ nhiều tiến trình)
                CREATE TABLE IF NOT EXISTS se214.job_lease (
                    job_name text PRIMARY KEY,
                    instance_id text NOT NULL,
                    lease_until timestamptz NOT NULL,
                    last_heartbeat timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                """);
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        Files.writeString(temporaryMigrations.resolve("V5__them_fencing_token_cho_job_lease.sql"), """
                -- Mỗi lần giành lease phát hành một fencing token mới để chặn worker cũ ghi trễ.
                ALTER TABLE se214.job_lease
                    ADD COLUMN IF NOT EXISTS lease_token text NOT NULL DEFAULT gen_random_uuid()::text;

                ALTER TABLE se214.job_lease
                    ADD COLUMN IF NOT EXISTS last_failed_at timestamptz;
                """);
        copyMigration("V6__them_last_processed_at_cho_job_lease.sql");
        Files.writeString(temporaryMigrations.resolve("V7__them_trang_thai_can_tinh_goi_y.sql"), """
                -- Bảng đánh dấu tài khoản cần tính lại điểm gợi ý trong cùng transaction ghi tương tác (xem tin / yêu thích),
                -- tránh bỏ sót tương tác commit muộn sau khi job đã tiến checkpoint.
                CREATE TABLE IF NOT EXISTS se214.goi_y_tai_khoan_can_tinh (
                    tai_khoan_id uuid PRIMARY KEY REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    phien_ban bigint NOT NULL DEFAULT 1 CHECK (phien_ban >= 1),
                    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                """);
        Files.writeString(temporaryMigrations.resolve("V8__them_phien_ban_cong_thuc_diem_goi_y.sql"), """
                -- Đánh dấu phiên bản công thức cho điểm gợi ý nền (1 = công thức cũ gắn sẵn khoảng cách TP.HCM, 2 = điểm nền độc lập GPS).
                -- Khi nâng cấp, các tài khoản đang có điểm công thức cũ được đưa vào hàng đợi tính lại.
                ALTER TABLE se214.diem_goi_y
                    ADD COLUMN IF NOT EXISTS phien_ban_cong_thuc integer NOT NULL DEFAULT 1;

                INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
                SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
                FROM se214.diem_goi_y
                WHERE phien_ban_cong_thuc < 2
                ON CONFLICT (tai_khoan_id) DO UPDATE
                    SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
                        cap_nhat_luc = EXCLUDED.cap_nhat_luc;
                """);
        String location = temporaryLocation();
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(8);

        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem, phien_ban_cong_thuc) VALUES ('"
                + owner + "','" + listing.id() + "', 65, 1)");
        UUID zeroVersionUser = createAccount();
        Listing zeroVersionListing = createListing(zeroVersionUser);
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem, phien_ban_cong_thuc) VALUES ('"
                + zeroVersionUser + "','" + zeroVersionListing.id() + "', 70, 0)");
        execute("INSERT INTO se214.lich_su_xem(id, tai_khoan_id, tin_id) VALUES ('"
                + UUID.randomUUID() + "','" + owner + "','" + listing.id() + "')");
        execute("INSERT INTO se214.job_lease(job_name, instance_id, lease_until, lease_token) "
                + "VALUES ('JOB_TINH_DIEM_GOI_Y', 'worker-7e4', CURRENT_TIMESTAMP, 'token-7e4')");

        assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 8);
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='9' AND success")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='10' AND success")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='11' AND success")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + owner + "' AND phien_ban_cong_thuc=1")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + zeroVersionUser + "' AND phien_ban_cong_thuc=1")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='" + zeroVersionUser + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id='" + owner + "' AND ngay_xem IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.job_lease WHERE job_name='JOB_TINH_DIEM_GOI_Y' AND lease_token='token-7e4'")).isEqualTo(1);
        // Ràng buộc V10 phải chặn phien_ban_cong_thuc = 0 sau khi nâng cấp từ V8 cũ của 7e4468e
        reject("23514", "UPDATE se214.diem_goi_y SET phien_ban_cong_thuc = 0 WHERE tai_khoan_id='" + owner + "'");
    }

    @Test
    void callbackStopsWhenTargetV8WasUnexpectedlyModifiedDuringUpgradeFrom7e4468e() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        Files.writeString(temporaryMigrations.resolve("V2__thiet_ke_goi_y_va_job_lease.sql"), """
                -- V2__thiet_ke_goi_y_va_job_lease.sql
                -- Migration bổ sung các bảng cho Module Gợi ý (M02 / Task S2-04, S2-10):
                -- Bảng điểm gợi ý nền (diem_goi_y), bảng lịch sử tương tác xem tin (lich_su_xem)
                -- và bảng distributed job lease (job_lease) theo kiến trúc SDD-23.
                -- Toàn bộ bảng nằm trong schema se214.

                -- 1. BẢNG ĐIỂM GỢI Ý NỀN CHO CẶP (TÀI KHOẢN, TIN ĐĂNG)
                CREATE TABLE IF NOT EXISTS se214.diem_goi_y (
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    diem numeric NOT NULL CHECK (
                        diem >= 0 AND diem <= 100\s
                        AND diem::text NOT IN ('NaN', 'Infinity', '-Infinity')
                    ),
                    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (tai_khoan_id, tin_id)
                );

                CREATE INDEX IF NOT EXISTS ix_diem_goi_y_diem\s
                    ON se214.diem_goi_y(tai_khoan_id, diem DESC);

                -- 2. BẢNG LỊCH SỬ TƯƠNG TÁC XEM TIN
                -- Theo TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam chỉ ghi 1 dòng
                CREATE TABLE IF NOT EXISTS se214.lich_su_xem (
                    id uuid PRIMARY KEY,
                    tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                    thoi_diem_xem timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    ngay_xem date NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date,
                    CONSTRAINT uq_lich_su_xem_ngay UNIQUE (tai_khoan_id, tin_id, ngay_xem)
                );

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_tai_khoan\s
                    ON se214.lich_su_xem(tai_khoan_id, thoi_diem_xem DESC);

                CREATE INDEX IF NOT EXISTS ix_lich_su_xem_thoi_diem\s
                    ON se214.lich_su_xem(thoi_diem_xem);

                -- 3. BẢNG DISTRIBUTED JOB LEASE (SDD-23: CAS update chống đụng độ nhiều tiến trình)
                CREATE TABLE IF NOT EXISTS se214.job_lease (
                    job_name text PRIMARY KEY,
                    instance_id text NOT NULL,
                    lease_until timestamptz NOT NULL,
                    last_heartbeat timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                """);
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        Files.writeString(temporaryMigrations.resolve("V5__them_fencing_token_cho_job_lease.sql"), """
                -- Mỗi lần giành lease phát hành một fencing token mới để chặn worker cũ ghi trễ.
                ALTER TABLE se214.job_lease
                    ADD COLUMN IF NOT EXISTS lease_token text NOT NULL DEFAULT gen_random_uuid()::text;

                ALTER TABLE se214.job_lease
                    ADD COLUMN IF NOT EXISTS last_failed_at timestamptz;
                """);
        copyMigration("V6__them_last_processed_at_cho_job_lease.sql");
        Files.writeString(temporaryMigrations.resolve("V7__them_trang_thai_can_tinh_goi_y.sql"), """
                -- Bảng đánh dấu tài khoản cần tính lại điểm gợi ý trong cùng transaction ghi tương tác (xem tin / yêu thích),
                -- tránh bỏ sót tương tác commit muộn sau khi job đã tiến checkpoint.
                CREATE TABLE IF NOT EXISTS se214.goi_y_tai_khoan_can_tinh (
                    tai_khoan_id uuid PRIMARY KEY REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                    phien_ban bigint NOT NULL DEFAULT 1 CHECK (phien_ban >= 1),
                    cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
                );
                """);
        String v8Legacy = """
                -- Đánh dấu phiên bản công thức cho điểm gợi ý nền (1 = công thức cũ gắn sẵn khoảng cách TP.HCM, 2 = điểm nền độc lập GPS).
                -- Khi nâng cấp, các tài khoản đang có điểm công thức cũ được đưa vào hàng đợi tính lại.
                ALTER TABLE se214.diem_goi_y
                    ADD COLUMN IF NOT EXISTS phien_ban_cong_thuc integer NOT NULL DEFAULT 1;

                INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
                SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
                FROM se214.diem_goi_y
                WHERE phien_ban_cong_thuc < 2
                ON CONFLICT (tai_khoan_id) DO UPDATE
                    SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
                        cap_nhat_luc = EXCLUDED.cap_nhat_luc;
                """;
        Files.writeString(temporaryMigrations.resolve("V8__them_phien_ban_cong_thuc_diem_goi_y.sql"), v8Legacy);
        assertThat(db.flyway(temporaryLocation()).migrate().migrationsExecuted).isEqualTo(8);
        var checksumsBefore = new java.util.LinkedHashMap<String, Integer>();
        for (String ver : List.of("2", "5", "7", "8")) {
            try (var conn = db.connect();
                 var ps = conn.prepareStatement("SELECT checksum FROM se214.flyway_schema_history WHERE version = ?")) {
                ps.setString(1, ver);
                try (var rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    checksumsBefore.put(ver, rs.getInt(1));
                }
            }
        }

        Path tamperedTargetDir = Files.createTempDirectory("tampered-v8-target");
        try {
            for (String m : List.of(
                    "V1__khoi_tao_schema_sprint_1.sql",
                    "V2__thiet_ke_goi_y_va_job_lease.sql",
                    "V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql",
                    "V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql",
                    "V5__them_fencing_token_cho_job_lease.sql",
                    "V6__them_last_processed_at_cho_job_lease.sql",
                    "V7__them_trang_thai_can_tinh_goi_y.sql",
                    "V8__them_phien_ban_cong_thuc_diem_goi_y.sql",
                    "V9__them_ngay_xem_lich_su_xem.sql",
                    "V10__bo_sung_rang_buoc_phien_ban_cong_thuc_diem_goi_y.sql"
            )) {
                try (var stream = getClass().getResourceAsStream("/db/migration/" + m)) {
                    Files.copy(java.util.Objects.requireNonNull(stream), tamperedTargetDir.resolve(m));
                }
            }
            Path targetV8 = tamperedTargetDir.resolve("V8__them_phien_ban_cong_thuc_diem_goi_y.sql");
            Files.writeString(targetV8, Files.readString(targetV8)
                    + "\nALTER TABLE se214.diem_goi_y ADD COLUMN IF NOT EXISTS unexpected_col integer;\n");

            String tamperedLocation = "filesystem:" + tamperedTargetDir.toAbsolutePath().toString().replace('\\', '/');
            var validateResult = db.flyway(tamperedLocation).validateWithResult();
            assertThat(validateResult.validationSuccessful).isFalse();
            for (var entry : checksumsBefore.entrySet()) {
                assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='"
                        + entry.getKey() + "' AND checksum=" + entry.getValue()))
                        .isEqualTo(1);
            }
        } finally {
            try (var walk = Files.walk(tamperedTargetDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            }
        }
    }

    @Test
    void runtimeRoleCanWriteViewAcquireLeaseAndUpdateRecommendationScore() throws Exception {
        ensureRuntimeRole();
        applyRuntimeGrants();
        UUID owner = createAccount();
        execute("UPDATE se214.tai_khoan SET email_da_xac_minh=true WHERE id='" + owner + "'");
        Listing listing = createListing(owner);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', phien_ban_da_duyet_id='"
                + listing.version() + "' WHERE id='" + listing.id() + "'");
        Instant now = Instant.now();

        try (var connection = db.connect()) {
            SingleConnectionDataSource runtimeDataSource = new SingleConnectionDataSource(connection, true);
            JdbcTemplate runtimeJdbc = new JdbcTemplate(runtimeDataSource);
            PostgreSqlTaiKhoanRepository tkRepo = new PostgreSqlTaiKhoanRepository(runtimeJdbc);
            PostgreSqlPhienXacThucRepository phienRepo = new PostgreSqlPhienXacThucRepository(runtimeJdbc);
            DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycle = new DefaultAuthBrowserSessionLifecycleAdapter(
                    "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM", phienRepo);
            CurrentPermissionAndCsrfService permService = new CurrentPermissionAndCsrfService(
                    tkRepo, phienRepo, sessionLifecycle, List.of("https://localhost"));
            String rawCookie = sessionLifecycle.generateRawSessionCookie();
            phienRepo.save(PhienXacThuc.taoPhienMoi(
                    UUID.randomUUID(), owner, sessionLifecycle.hashSessionCookie(rawCookie),
                    0L, now, UUID.randomUUID(),
                    "acc".getBytes(StandardCharsets.UTF_8), "ref".getBytes(StandardCharsets.UTF_8),
                    now.plusSeconds(3600), "v1"));

            PostgreSqlLichSuXemRepository lichSuRepo = new PostgreSqlLichSuXemRepository(runtimeJdbc);
            PostgreSqlDiemGoiYRepository diemRepo = new PostgreSqlDiemGoiYRepository(runtimeJdbc);
            PostgreSqlJobLeaseRepository leaseRepo = new PostgreSqlJobLeaseRepository(runtimeJdbc);
            PostgreSqlKiemTraTinChoGoiYAdapter tinAdapter = new PostgreSqlKiemTraTinChoGoiYAdapter(runtimeJdbc);

            runtimeJdbc.execute("SET ROLE se214_runtime");
            try {
                lichSuRepo.save(new LichSuXem(UUID.randomUUID(), owner, listing.id(), now.minusSeconds(10)));
                JobTinhDiemGoiYNenService job = new JobTinhDiemGoiYNenService(
                        leaseRepo, lichSuRepo, diemRepo, tinAdapter,
                        new ThuatToanTinhDiemGoiY(), Clock.fixed(now, ZoneOffset.UTC), "rt-worker");
                assertThat(job.chayJobTinhDiemNen().thanhCong()).isTrue();

                GoiYApplicationService goiYService = new GoiYApplicationService(
                        permService, tinAdapter, diemRepo, leaseRepo,
                        new ThuatToanTinhDiemGoiY(), Clock.fixed(now, ZoneOffset.UTC), new Random(1));
                var res = goiYService.layGoiY(rawCookie, null);
                assertThat(res.tongSoTuNhien()).isEqualTo(1);
                assertThat(res.goiYTuNhien().getFirst().tinId()).isEqualTo(listing.id());
            } finally {
                runtimeJdbc.execute("RESET ROLE");
            }
        }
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
        String version = db.flyway().info().current().getVersion() + ".1";
        Files.writeString(temporaryMigrations.resolve("V" + version + "__test_upgrade.sql"),
                "ALTER TABLE se214.tai_khoan ADD COLUMN test_upgrade_marker integer NOT NULL DEFAULT 7;");
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.tai_khoan WHERE test_upgrade_marker=7")).isEqualTo(1);
    }

    @Test
    void upgradeFromPreV6WithExistingLeasePreservesRowAndValidates() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V2__thiet_ke_goi_y_va_job_lease.sql");
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        copyMigration("V5__them_fencing_token_cho_job_lease.sql");
        String location = "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(5);

        execute("INSERT INTO se214.job_lease(job_name, instance_id, lease_until, lease_token) "
                + "VALUES ('tinh_diem_goi_y', 'worker-cu', CURRENT_TIMESTAMP, 'token-cu')");
        UUID legacyUser = createAccount();
        Listing legacyListing = createListing(legacyUser);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', phien_ban_da_duyet_id='"
                + legacyListing.version() + "' WHERE id='" + legacyListing.id() + "'");
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem) VALUES ('"
                + legacyUser + "','" + legacyListing.id() + "', 65)");

        copyMigration("V6__them_last_processed_at_cho_job_lease.sql");
        copyMigration("V7__them_trang_thai_can_tinh_goi_y.sql");
        copyMigration("V8__them_phien_ban_cong_thuc_diem_goi_y.sql");
        copyMigration("V9__them_ngay_xem_lich_su_xem.sql");
        copyMigration("V10__bo_sung_rang_buoc_phien_ban_cong_thuc_diem_goi_y.sql");
        copyMigration("V11__dua_tai_khoan_co_diem_cu_vao_hang_doi.sql");
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(6);
        assertThat(db.flyway(location).validateWithResult().validationSuccessful).isTrue();
        assertThat(count("SELECT count(*) FROM se214.job_lease "
                + "WHERE job_name='tinh_diem_goi_y' AND instance_id='worker-cu' AND lease_token='token-cu'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + legacyUser
                + "' AND tin_id='" + legacyListing.id() + "' AND phien_ban_cong_thuc=1")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='"
                + legacyUser + "'")).isEqualTo(1);

        // Chạy job tính điểm: phải ghi điểm phiên bản 2 rồi mới xóa dấu chờ trong goi_y_tai_khoan_can_tinh
        Instant now = Instant.now();
        try (var connection = db.connect()) {
            JdbcTemplate upgradeJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            var jobService = new JobTinhDiemGoiYNenService(
                    new PostgreSqlJobLeaseRepository(upgradeJdbc),
                    new PostgreSqlLichSuXemRepository(upgradeJdbc),
                    new PostgreSqlDiemGoiYRepository(upgradeJdbc),
                    new PostgreSqlKiemTraTinChoGoiYAdapter(upgradeJdbc),
                    new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(now, ZoneOffset.UTC),
                    "upgrade-worker"
            );
            var res = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(res.thanhCong()).isTrue();
            assertThat(res.soUserDaTinh()).isEqualTo(1);
        }
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + legacyUser
                + "' AND tin_id='" + legacyListing.id() + "' AND phien_ban_cong_thuc=2")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='"
                + legacyUser + "'")).isZero();
    }

    @Test
    void upgradeFromV10ToV11WithVersion2ScoreAndExistingCheckpointEnqueuesAndRecomputesOnce() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V2__thiet_ke_goi_y_va_job_lease.sql");
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        copyMigration("V5__them_fencing_token_cho_job_lease.sql");
        copyMigration("V6__them_last_processed_at_cho_job_lease.sql");
        copyMigration("V7__them_trang_thai_can_tinh_goi_y.sql");
        copyMigration("V8__them_phien_ban_cong_thuc_diem_goi_y.sql");
        copyMigration("V9__them_ngay_xem_lich_su_xem.sql");
        copyMigration("V10__bo_sung_rang_buoc_phien_ban_cong_thuc_diem_goi_y.sql");
        String location = "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(10);

        UUID userId = createAccount();
        Listing listing = createListing(userId);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', phien_ban_da_duyet_id='"
                + listing.version() + "' WHERE id='" + listing.id() + "'");
        execute("INSERT INTO se214.lich_su_xem(id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem) VALUES ('"
                + UUID.randomUUID() + "','" + userId + "','" + listing.id()
                + "', CURRENT_TIMESTAMP - interval '31 days', (CURRENT_DATE - 31))");
        execute("INSERT INTO se214.diem_goi_y(tai_khoan_id, tin_id, diem, cap_nhat_luc, phien_ban_cong_thuc) VALUES ('"
                + userId + "','" + listing.id() + "', 99.00, CURRENT_TIMESTAMP - interval '2 days', 2)");
        execute("INSERT INTO se214.job_lease(job_name, instance_id, lease_until, last_processed_at) "
                + "VALUES ('JOB_TINH_DIEM_GOI_Y', 'worker-v10', CURRENT_TIMESTAMP - interval '1 minute', "
                + "CURRENT_TIMESTAMP - interval '1 minute')");
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='"
                + userId + "'")).isZero();

        // Nâng cấp riêng từ V10 lên V11: phải đưa tài khoản có điểm v2 cũ vào hàng đợi một lần
        copyMigration("V11__dua_tai_khoan_co_diem_cu_vao_hang_doi.sql");
        assertThat(db.flyway(location).migrate().migrationsExecuted).isEqualTo(1);
        assertThat(db.flyway(location).validateWithResult().validationSuccessful).isTrue();
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='"
                + userId + "'")).isEqualTo(1);

        Instant now = Instant.now();
        try (var connection = db.connect()) {
            JdbcTemplate upgradeJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            var jobService = new JobTinhDiemGoiYNenService(
                    new PostgreSqlJobLeaseRepository(upgradeJdbc),
                    new PostgreSqlLichSuXemRepository(upgradeJdbc),
                    new PostgreSqlDiemGoiYRepository(upgradeJdbc),
                    new PostgreSqlKiemTraTinChoGoiYAdapter(upgradeJdbc),
                    new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(now, ZoneOffset.UTC),
                    "upgrade-v11-worker"
            );
            var res = jobService.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(res.thanhCong()).isTrue();
            assertThat(res.soUserDaTinh()).isEqualTo(1);

            var res2 = new JobTinhDiemGoiYNenService(
                    new PostgreSqlJobLeaseRepository(upgradeJdbc),
                    new PostgreSqlLichSuXemRepository(upgradeJdbc),
                    new PostgreSqlDiemGoiYRepository(upgradeJdbc),
                    new PostgreSqlKiemTraTinChoGoiYAdapter(upgradeJdbc),
                    new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(now.plusSeconds(60), ZoneOffset.UTC),
                    "upgrade-v11-worker-2"
            ).chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(res2.thanhCong()).isTrue();
            assertThat(res2.soUserDaTinh()).isZero();
        }
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + userId
                + "' AND tin_id='" + listing.id() + "' AND phien_ban_cong_thuc=2 AND diem < 99.00")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='"
                + userId + "'")).isZero();
    }

    @Test
    void v3OutOfOrderUpgradeAfterV4PreservesExistingWalletAndBoostPurchaseData() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        copyMigration("V4__vi_dien_tu_so_giao_dich_va_lan_mua_goi.sql");
        String location = "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');

        // Bước 1: Áp V1 -> V4 như trạng thái nhánh main trước khi áp V3
        Flyway.configure()
                .configuration(db.flyway(location).getConfiguration())
                .load()
                .migrate();
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='1' AND success"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='4' AND success"))
                .isEqualTo(1);

        // Bước 2: Chèn dữ liệu ví, mua gói và cộng dồn gói có sẵn trên V4
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        UUID walletId = UUID.randomUUID();
        execute("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES ('" + walletId + "','" + owner + "',500000)");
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

        // Bước 3: Bổ sung V3 và chạy Flyway với outOfOrder=true
        copyMigration("V3__bao_cao_vi_pham_yeu_cau_khoa_va_quan_tri.sql");
        var outOfOrderResult = Flyway.configure()
                .configuration(db.flyway(location).getConfiguration())
                .outOfOrder(true)
                .load()
                .migrate();
        assertThat(outOfOrderResult.migrationsExecuted).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version='3' AND success"))
                .isEqualTo(1);

        // Bước 4: Xác nhận dữ liệu cũ còn nguyên và các ràng buộc V3, V4 vẫn có hiệu lực
        assertThat(count("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id='" + walletId + "'")).isEqualTo(500000);
        assertThat(count("SELECT count(*) FROM se214.su_kien_goi WHERE loai IN ('mua_moi', 'cong_don')"))
                .isEqualTo(2);
        assertThat(count("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong IN ('mua_goi', 'cong_don_goi')"))
                .isEqualTo(2);
        execute("""
                INSERT INTO se214.su_kien_goi (id, goi_id, nguoi_thuc_hien_id, loai, thoi_luong_truoc, thoi_luong_sau)
                VALUES ('%s', '%s', '%s', 'cong_don', interval '37 days', interval '44 days')
                """.formatted(UUID.randomUUID(), goiId, owner));
        reject("23514", "UPDATE se214.vi_dien_tu SET so_du_vnd=-1 WHERE id='" + walletId + "'");
        reject("23514", "INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly) "
                + "VALUES ('" + UUID.randomUUID() + "','" + owner + "','gui_bao_cao','key-bc-bad','hash-bad','hoan_tat')");
    }

    @Test
    void v3AndV4ConstraintsProtectReportsEvidenceAndWallet() throws Exception {
        UUID owner = createAccount();
        UUID reporter = createAccount();
        Listing listing = createListing(owner);

        // Hạn chế V3: gui_bao_cao thiếu ket_qua_json bị CHECK từ chối, tao_tai_khoan_quan_tri hợp lệ được phép
        execute("INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly,provider_user_id) "
                + "VALUES ('" + UUID.randomUUID() + "','" + owner + "','tao_tai_khoan_quan_tri','key-ad-2','hash-3','can_thu_hoi_provider','" + UUID.randomUUID() + "')");
        reject("23514", "INSERT INTO se214.yeu_cau_ghi(id,tai_khoan_id,loai_thao_tac,ma_y_dinh,du_lieu_bam,trang_thai_xu_ly) "
                + "VALUES ('" + UUID.randomUUID() + "','" + reporter + "','gui_bao_cao','key-bc-bad','hash-bad','hoan_tat')");

        // Chèn báo cáo và ảnh bằng chứng hợp lệ (JPEG 10MB, PNG, WebP)
        UUID reportId = UUID.randomUUID();
        execute("INSERT INTO se214.bao_cao_vi_pham(id,tin_id,nguoi_gui_id,phien_ban_tham_chieu_id,ly_do,mo_ta,trang_thai) "
                + "VALUES ('" + reportId + "','" + listing.id() + "','" + reporter + "','" + listing.version() + "','Tin giả','Mô tả chi tiết','cho_xu_ly')");
        UUID evidenceId = UUID.randomUUID();
        execute("INSERT INTO se214.anh_bang_chung(id,nguoi_tai_id,bao_cao_id,khoa_tep_goc,mime_type,kich_thuoc_byte,thu_tu,trang_thai) "
                + "VALUES ('" + evidenceId + "','" + reporter + "','" + reportId + "','ev-1.jpg','image/jpeg',10000000,1,'da_gan')");
        reject("23514", "UPDATE se214.anh_bang_chung SET kich_thuoc_byte=10000001 WHERE id='" + evidenceId + "'");
        reject("23514", "UPDATE se214.anh_bang_chung SET thu_tu=6 WHERE id='" + evidenceId + "'");
        reject("23514", "UPDATE se214.anh_bang_chung SET mime_type='application/pdf' WHERE id='" + evidenceId + "'");

        // Ràng buộc V4: chặn âm số dư ví
        UUID walletId = UUID.randomUUID();
        execute("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES ('" + walletId + "','" + owner + "',500000)");
        reject("23514", "UPDATE se214.vi_dien_tu SET so_du_vnd=-1 WHERE id='" + walletId + "'");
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

    @Test
    void runtimeRoleCanWriteRecommendationTables() throws Exception {
        ensureRuntimeRole();
        applyRuntimeGrants();
        UUID owner = createAccount();
        Listing listing = createListing(owner);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', phien_ban_da_duyet_id='"
                + listing.version() + "' WHERE id='" + listing.id() + "'");
        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        String jobName = "runtime-rec-smoke-" + UUID.randomUUID();

        try (var connection = db.connect()) {
            JdbcTemplate runtimeJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            PostgreSqlLichSuXemRepository lichSuRepo = new PostgreSqlLichSuXemRepository(runtimeJdbc);
            PostgreSqlDiemGoiYRepository diemRepo = new PostgreSqlDiemGoiYRepository(runtimeJdbc);
            PostgreSqlJobLeaseRepository leaseRepo = new PostgreSqlJobLeaseRepository(runtimeJdbc);

            runtimeJdbc.execute("SET ROLE se214_runtime");
            try {
                assertThat(lichSuRepo.saveIfTinCongKhai(new LichSuXem(UUID.randomUUID(), owner, listing.id(), now)))
                        .isTrue();
                diemRepo.danhDauCanTinhLai(owner, now);
                diemRepo.saveAll(List.of(new DiemGoiY(owner, listing.id(), new BigDecimal("75"), now)));
                String token = leaseRepo.acquireLeaseToken(jobName, "runtime-smoke", Duration.ofMinutes(2), now)
                        .orElseThrow();
                assertThat(leaseRepo.updateLastProcessedAtWithToken(jobName, token, now)).isTrue();
            } finally {
                runtimeJdbc.execute("RESET ROLE");
            }
        }

        assertThat(count("SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id='" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.job_lease WHERE job_name='" + jobName
                + "' AND last_processed_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void runtimeRoleCanPurchasePackageWithWallet() throws Exception {
        ensureRuntimeRole();
        applyRuntimeGrants();
        UUID owner = createAccount();
        execute("UPDATE se214.tai_khoan SET email_da_xac_minh=true WHERE id='" + owner + "'");
        Listing listing = createListing(owner);
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet' WHERE id='" + listing.id() + "'");
        Instant now = Instant.now();

        KetQuaMuaGoiResponse ketQua;
        try (var connection = db.connect()) {
            SingleConnectionDataSource runtimeDataSource = new SingleConnectionDataSource(connection, true);
            JdbcTemplate runtimeJdbc = new JdbcTemplate(runtimeDataSource);
            PostgreSqlTaiKhoanRepository tkRepo = new PostgreSqlTaiKhoanRepository(runtimeJdbc);
            PostgreSqlPhienXacThucRepository phienRepo = new PostgreSqlPhienXacThucRepository(runtimeJdbc);
            DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycle = new DefaultAuthBrowserSessionLifecycleAdapter(
                    "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM",
                    phienRepo
            );
            CurrentPermissionAndCsrfService permissionService = new CurrentPermissionAndCsrfService(
                    tkRepo,
                    phienRepo,
                    sessionLifecycle,
                    List.of("https://localhost")
            );
            PostgreSqlKiemTraTinAdapter tinAdapter = new PostgreSqlKiemTraTinAdapter(runtimeJdbc);
            PostgreSqlViDienTuRepository viRepo = new PostgreSqlViDienTuRepository(runtimeJdbc);
            PostgreSqlGiaoDichViRepository gdRepo = new PostgreSqlGiaoDichViRepository(runtimeJdbc);
            PostgreSqlGoiDayTinRepository goiRepo = new PostgreSqlGoiDayTinRepository(runtimeJdbc);
            PostgreSqlLanMuaGoiRepository lanMuaRepo = new PostgreSqlLanMuaGoiRepository(runtimeJdbc);
            QuanLyGoiDayTinApplicationService service = new QuanLyGoiDayTinApplicationService(
                    permissionService,
                    tkRepo,
                    tinAdapter,
                    viRepo,
                    gdRepo,
                    goiRepo,
                    lanMuaRepo,
                    Clock.fixed(now, ZoneOffset.UTC)
            );

            String rawCookie = sessionLifecycle.generateRawSessionCookie();
            phienRepo.save(PhienXacThuc.taoPhienMoi(
                    UUID.randomUUID(),
                    owner,
                    sessionLifecycle.hashSessionCookie(rawCookie),
                    0L,
                    now,
                    UUID.randomUUID(),
                    "acc".getBytes(StandardCharsets.UTF_8),
                    "ref".getBytes(StandardCharsets.UTF_8),
                    now.plusSeconds(3600),
                    "v1"
            ));
            ViDienTu vi = viRepo.createIfAbsent(owner).congTien(new BigDecimal("500000"), now);
            viRepo.save(vi);

            runtimeJdbc.execute("SET ROLE se214_runtime");
            try {
                ketQua = service.muaGoi(
                        rawCookie,
                        listing.id(),
                        "RUNTIME_SMOKE_" + owner,
                        new YeuCauMuaGoiRequest("7_ngay", null, false)
                );
            } finally {
                runtimeJdbc.execute("RESET ROLE");
            }
        }

        assertThat(ketQua.thanhCong()).isTrue();
        assertThat(ketQua.soDuConLaiVnd()).isEqualByComparingTo("451000");
        assertThat(count("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE tai_khoan_id='" + owner + "'")).isEqualTo(451000);
        assertThat(count("SELECT count(*) FROM se214.giao_dich_vi WHERE loai='mua_goi' AND ma_y_dinh='RUNTIME_SMOKE_" + owner + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.lan_mua_goi")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_day_tin WHERE tin_id='" + listing.id() + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE tin_id='" + listing.id() + "' AND hanh_dong='mua_goi'")).isEqualTo(1);
    }

    private void ensureRuntimeRole() throws SQLException {
        boolean exists;
        try (var connection = db.connect(); var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='se214_runtime')")) {
            result.next();
            exists = result.getBoolean(1);
        }
        if (!exists) {
            execute("CREATE ROLE se214_runtime NOLOGIN");
        }
    }

    private void applyRuntimeGrants() throws Exception {
        Path script = Path.of("scripts/database/cap-quyen-runtime.sql");
        String sql = Files.readString(script).lines()
                .filter(line -> !line.trim().startsWith("\\"))
                .collect(java.util.stream.Collectors.joining("\n"));
        execute(sql);
    }

    @Test
    @DisplayName("TS2-01: nâng từ V1 có tin đã duyệt, gói và báo cáo lên bản mới nhất, giữ dữ liệu cũ")
    void nangTuV1GiuTinGoiBaoCaoVaTaoViKhongDong() throws Exception {
        db.resetSchema();
        copyMigration("V1__khoi_tao_schema_sprint_1.sql");
        db.flyway(temporaryLocation()).migrate();
        UUID chu = createAccount();
        UUID nguoiGui = createAccount();
        UUID nguoiDuyet = createAccount();
        Listing tin = createListing(chu);
        execute("UPDATE se214.phien_ban_tin SET ket_qua_kiem_duyet='da_duyet', nguoi_duyet_id='" + nguoiDuyet
                + "', thoi_diem_quyet_dinh=CURRENT_TIMESTAMP WHERE id='" + tin.version() + "'");
        execute("UPDATE se214.tin_bat_dong_san SET trang_thai='da_duyet', ngay_dang=CURRENT_TIMESTAMP, "
                + "phien_ban_da_duyet_id='" + tin.version() + "' WHERE id='" + tin.id() + "'");
        UUID goi = UUID.randomUUID();
        execute("INSERT INTO se214.goi_day_tin(id,tin_id,trang_thai,thoi_luong_con_lai,het_han_luc) VALUES ('"
                + goi + "','" + tin.id() + "','dang_hoat_dong',interval '7 days',CURRENT_TIMESTAMP + interval '7 days')");
        UUID baoCao = UUID.randomUUID();
        execute("INSERT INTO se214.bao_cao_vi_pham(id,tin_id,nguoi_gui_id,phien_ban_tham_chieu_id,ly_do) VALUES ('"
                + baoCao + "','" + tin.id() + "','" + nguoiGui + "','" + tin.version() + "','Lý do cũ')");

        db.flyway().migrate();

        assertThat(count("SELECT count(*) FROM se214.tin_bat_dong_san WHERE id='" + tin.id()
                + "' AND trang_thai='da_duyet' AND phien_ban_da_duyet_id='" + tin.version() + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.goi_day_tin WHERE id='" + goi
                + "' AND trang_thai='dang_hoat_dong' AND thoi_luong_con_lai=interval '7 days'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.bao_cao_vi_pham WHERE id='" + baoCao
                + "' AND trang_thai='cho_xu_ly' AND ly_do='Lý do cũ'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.vi_dien_tu WHERE so_du_vnd=0 AND tai_khoan_id IN ('"
                + chu + "','" + nguoiGui + "','" + nguoiDuyet + "')")).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM se214.giao_dich_vi")).isZero();
        assertThat(db.flyway().migrate().migrationsExecuted).isZero();
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    @DisplayName("S3-03: nâng từ V13 có ví và bút toán lên bản mới nhất, giữ số dư/sổ và cấp quyền runtime bảng tài chính")
    void nangTuV13GiuViSoGiaoDichVaCapQuyenBangTaiChinh() throws Exception {
        db.resetSchema();
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                int version = Integer.parseInt(name.substring(1, name.indexOf("__")).split("_")[0]);
                if (version <= 13) copyMigration(name);
            }
        }
        db.flyway(temporaryLocation()).migrate();
        UUID chu = createAccount();
        UUID vi = createWallet(chu, 100000);
        UUID napCu = createLedgerEntry(vi, 100000);

        assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 13);

        assertThat(count("SELECT count(*) FROM se214.vi_dien_tu WHERE id='" + vi + "' AND so_du_vnd=100000"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.giao_dich_vi WHERE id='" + napCu + "'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM se214.flyway_schema_history WHERE version IN ('14','15','16','16.1','17','18') AND success"))
                .isEqualTo(6);
        ensureRuntimeRole();
        applyRuntimeGrants();
        assertThat(count("""
                SELECT count(*) FROM (VALUES
                    (has_table_privilege('se214_runtime','se214.yeu_cau_nap_vi','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.khieu_nai_giao_dich','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.anh_khieu_nai','DELETE')),
                    (has_table_privilege('se214_runtime','se214.boi_hoan_dieu_chinh_vi','INSERT')),
                    (has_table_privilege('se214_runtime','se214.phien_doi_soat','UPDATE')),
                    (has_table_privilege('se214_runtime','se214.sai_lech_doi_soat','INSERT')),
                    (NOT has_table_privilege('se214_runtime','se214.boi_hoan_dieu_chinh_vi','UPDATE')),
                    (NOT has_table_privilege('se214_runtime','se214.sai_lech_doi_soat','DELETE'))
                ) AS runtime_grants(ok) WHERE ok
                """)).isEqualTo(8);
        assertThat(db.flyway().migrate().migrationsExecuted).isZero();
        assertThat(db.flyway().validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    @DisplayName("TS3-007: V16.1 tính lại cờ quá hạn cho yêu cầu nạp đã thanh toán đúng hạn ở V14")
    void tinhLaiCoQuaHanKhiNangTuV14() throws Exception {
        db.resetSchema();
        Flyway.configure().configuration(db.flyway().getConfiguration()).target("14").load().migrate();
        UUID vi = createWallet(createAccount(), 0);
        execute("""
                INSERT INTO se214.yeu_cau_nap_vi(id,vi_id,ma_yeu_cau_nap,ma_y_dinh,du_lieu_bam,ma_nha_cung_cap,
                    la_mo_phong,so_tien_vnd,tao_luc,han_thanh_toan,thoi_diem_thanh_toan_tai_cong)
                VALUES ('%s','%s','NAP-V14','y-14','bam','MO_PHONG',true,10000,
                    '2026-12-15T10:00:00Z','2026-12-15T10:05:00Z','2026-12-15T10:05:00Z')
                """.formatted(UUID.randomUUID(), vi));
        String quaHanSql = "SELECT thanh_toan_qua_han::text FROM se214.yeu_cau_nap_vi WHERE ma_yeu_cau_nap='NAP-V14'";
        assertThat(queryString(quaHanSql)).isEqualTo("true");

        Flyway.configure().configuration(db.flyway().getConfiguration()).target("16.1").load().migrate();
        assertThat(queryString(quaHanSql)).isEqualTo("false");
    }

    @Test
    @DisplayName("S3-04: nâng từ V16 giữ yêu cầu nạp và liên kết bút toán")
    void nangTuV16GiuYeuCauNapVaLienKetButToan() throws Exception {
        db.resetSchema();
        Flyway.configure().dataSource(db.url(), db.username(), db.password())
                .schemas("se214").defaultSchema("se214").locations("classpath:db/migration")
                .target("16").load().migrate();
        UUID chu = createAccount();
        UUID vi = createWallet(chu, 10000);
        UUID butToanId = createLedgerEntry(vi, 10000);
        UUID yeuCauId = UUID.randomUUID();
        try (var connection = db.connect()) {
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            jdbc.update("""
                    INSERT INTO se214.yeu_cau_nap_vi
                        (id, vi_id, ma_yeu_cau_nap, ma_y_dinh, du_lieu_bam, ma_nha_cung_cap, la_mo_phong,
                         so_tien_vnd, tao_luc, han_thanh_toan, trang_thai, ly_do_dong_phien,
                         ma_thu_tien_cong, thoi_diem_thanh_toan_tai_cong, giao_dich_vi_id)
                    VALUES (?, ?, 'nap-cu', 'y-dinh-cu', 'bam', 'sim', true, 10000,
                            '2026-12-15T10:00:00Z', '2026-12-15T10:05:00Z', 'thanh_cong', 'het_han',
                            'thu-cu', '2026-12-15T10:06:00Z', ?)
                    """, yeuCauId, vi, butToanId);
            var ghiNhanLuc = jdbc.queryForObject(
                    "SELECT thoi_diem_ghi_nhan FROM se214.giao_dich_vi WHERE id = ?", Timestamp.class, butToanId);
            assertThat(db.flyway().migrate().migrationsExecuted).isEqualTo(VERSIONS.size() - 16);
            var yeuCau = new PostgreSqlYeuCauNapViRepository(jdbc).findByIdAndTaiKhoanId(yeuCauId, chu).orElseThrow();
            assertThat(yeuCau.donViTienTe()).isEqualTo("VND");
            assertThat(yeuCau.phien().nhanHienThi()).contains("[MÔ PHỎNG]");
            assertThat(yeuCau.ketQua().giaoDichViId()).isEqualTo(butToanId);
            assertThat(yeuCau.ketQua().thoiDiemGhiNhan()).isEqualTo(ghiNhanLuc.toInstant());
            assertThat(yeuCau.ketQua().thanhToanQuaHan()).isTrue();
            assertThat(yeuCau.ketQua().lyDoDongPhien()).isEqualTo("het_han");
        }
    }

    @Test
    @DisplayName("S3-03: ràng buộc DB chặn nạp sai bội, khiếu nại chéo chủ, hai phiếu chờ, bù sai hình dạng và báo khớp khi thiếu nguồn")
    void rangBuocTaiChinhSprint3ChanDuLieuSaiBatBien() throws Exception {
        UUID chu = createAccount();
        UUID nguoiKhac = createAccount();
        UUID qtv = createAccount();
        UUID vi = createWallet(chu, 100000);
        createWallet(nguoiKhac, 0);
        UUID goc = createLedgerEntry(vi, 100000);

        // AC-11.1: nạp 10.000–10.000.000 và chia hết 10.000; hạn đúng 5 phút.
        String napSql = """
                INSERT INTO se214.yeu_cau_nap_vi(id,vi_id,ma_yeu_cau_nap,ma_y_dinh,du_lieu_bam,ma_nha_cung_cap,
                la_mo_phong,so_tien_vnd,tao_luc,han_thanh_toan)
                VALUES ('%s','%s','%s','%s','bam','MO_PHONG',true,%d,'2026-12-15T10:00:00Z','%s')
                """;
        execute(napSql.formatted(UUID.randomUUID(), vi, "NAP-1", "y-1", 10000, "2026-12-15T10:05:00Z"));
        reject("23514", napSql.formatted(UUID.randomUUID(), vi, "NAP-2", "y-2", 15000, "2026-12-15T10:05:00Z"));
        reject("23514", napSql.formatted(UUID.randomUUID(), vi, "NAP-3", "y-3", 20000, "2026-12-15T10:06:00Z"));
        reject("23505", napSql.formatted(UUID.randomUUID(), vi, "NAP-4", "y-1", 20000, "2026-12-15T10:05:00Z"));

        // TS3-007: thanh toán đúng mốc han_thanh_toan vẫn trong hạn, sau mốc một giây mới là quá hạn.
        String thanhToanSql = "UPDATE se214.yeu_cau_nap_vi SET thoi_diem_thanh_toan_tai_cong='%s' WHERE ma_yeu_cau_nap='NAP-1'";
        String quaHanSql = "SELECT thanh_toan_qua_han::text FROM se214.yeu_cau_nap_vi WHERE ma_yeu_cau_nap='NAP-1'";
        execute(thanhToanSql.formatted("2026-12-15T10:05:00Z"));
        assertThat(queryString(quaHanSql)).isEqualTo("false");
        execute(thanhToanSql.formatted("2026-12-15T10:05:01Z"));
        assertThat(queryString(quaHanSql)).isEqualTo("true");

        // AC-12.1: chỉ chủ giao dịch gửi; tối đa một phiếu chờ mỗi giao dịch gốc.
        String phieuSql = """
                INSERT INTO se214.khieu_nai_giao_dich(id,nguoi_gui_id,vi_id,giao_dich_goc_id,ly_do,ma_y_dinh,du_lieu_bam)
                VALUES ('%s','%s','%s','%s','Sai tiền','%s','bam')
                """;
        reject("23503", phieuSql.formatted(UUID.randomUUID(), nguoiKhac, vi, goc, "k-2"));
        UUID phieu = UUID.randomUUID();
        execute(phieuSql.formatted(phieu, chu, vi, goc, "k-1"));
        reject("23505", phieuSql.formatted(UUID.randomUUID(), chu, vi, goc, "k-3"));
        reject("23514", "UPDATE se214.khieu_nai_giao_dich SET trang_thai='da_tu_choi' WHERE id='" + phieu + "'");

        // AC-13.3/14.3: bồi hoàn phải gắn phiếu + giao dịch gốc; điều chỉnh thường không gắn gốc.
        UUID buSai = createLedgerEntry(vi, 5000);
        reject("23514", "INSERT INTO se214.boi_hoan_dieu_chinh_vi(giao_dich_vi_id,vi_id,nguoi_thuc_hien_id,loai,"
                + "la_bu_thiet_hai,giao_dich_goc_id,ly_do) VALUES ('" + buSai + "','" + vi + "','" + qtv
                + "','boi_hoan',true,'" + goc + "','Bù')");
        reject("23514", "INSERT INTO se214.boi_hoan_dieu_chinh_vi(giao_dich_vi_id,vi_id,nguoi_thuc_hien_id,loai,"
                + "la_bu_thiet_hai,giao_dich_goc_id,ly_do) VALUES ('" + buSai + "','" + vi + "','" + qtv
                + "','dieu_chinh',false,'" + goc + "','Điều chỉnh')");

        // AC-13.2: thiếu nguồn cổng không được kết luận khớp hoàn toàn.
        reject("23514", """
                INSERT INTO se214.phien_doi_soat(id,loai_chay,tu_luc,den_luc,ma_nguon_cong,la_mo_phong,trang_thai_xu_ly,
                moc_chot,trang_thai,trang_thai_nguon_cong,ly_do_thieu_nguon,tong_so_du_dau_ky_vnd,tong_nap_trong_ky_vnd,
                tong_hoan_trong_ky_vnd,tong_dieu_chinh_rong_vnd,tong_mua_goi_trong_ky_vnd,tong_so_du_cuoi_ky_vnd,hoan_tat_luc)
                VALUES ('%s','tu_dong_02h','2026-12-13T17:00:00Z','2026-12-14T17:00:00Z','MO_PHONG',true,'da_xong',
                '2026-12-14T19:00:00Z','khop_hoan_toan','THIEU_NGUON','Cổng không trả nguồn',0,0,0,0,0,0,now())
                """.formatted(UUID.randomUUID()));
    }

    @Test
    @DisplayName("S3-03 (V16): Replay quyết định khiếu nại, audit chay_doi_soat không cần đối tượng và tổng thu cổng khi nguồn SAN_SANG")
    void rangBuocBoSungV16() throws Exception {
        UUID chu = createAccount();
        UUID qtv = createAccount();
        UUID vi = createWallet(chu, 100000);
        UUID goc1 = createLedgerEntry(vi, 10000);
        UUID goc2 = createLedgerEntry(vi, 20000);
        UUID goc3 = createLedgerEntry(vi, 30000);

        // Quyết định khiếu nại phải có băm payload; chỉ phiếu đã quyết định mới được có.
        String phieuSql = """
                INSERT INTO se214.khieu_nai_giao_dich(id,nguoi_gui_id,vi_id,giao_dich_goc_id,ly_do,ma_y_dinh,du_lieu_bam)
                VALUES ('%s','%s','%s','%s','Sai tiền','%s','bam')
                """;
        UUID phieu1 = UUID.randomUUID();
        UUID phieu2 = UUID.randomUUID();
        UUID phieu3 = UUID.randomUUID();
        execute(phieuSql.formatted(phieu1, chu, vi, goc1, "k-1"));
        execute(phieuSql.formatted(phieu2, chu, vi, goc2, "k-2"));
        execute(phieuSql.formatted(phieu3, chu, vi, goc3, "k-3"));
        String quyetDinhSql = "UPDATE se214.khieu_nai_giao_dich SET trang_thai='da_tu_choi', nguoi_quyet_dinh_id='" + qtv
                + "', ly_do_quyet_dinh='Không đủ căn cứ', ma_y_dinh_quyet_dinh='q-1', quyet_dinh_luc=now()%s WHERE id='%s'";
        reject("23514", quyetDinhSql.formatted("", phieu1));
        execute(quyetDinhSql.formatted(", du_lieu_bam_quyet_dinh='bam-q1'", phieu1));
        reject("23505", quyetDinhSql.formatted(", du_lieu_bam_quyet_dinh='bam-q2'", phieu2));
        reject("23514", "UPDATE se214.khieu_nai_giao_dich SET du_lieu_bam_quyet_dinh='x' WHERE id='" + phieu3 + "'");

        // Đối soát chạy toàn hệ thống: audit chay_doi_soat không cần tin hay tài khoản mục tiêu, hành động khác thì vẫn cần.
        execute("INSERT INTO se214.nhat_ky_kiem_toan(id,nguoi_thuc_hien_id,hanh_dong,du_lieu_truoc_sau) VALUES ('"
                + UUID.randomUUID() + "','" + qtv + "','chay_doi_soat','{}'::jsonb)");
        reject("23514", "INSERT INTO se214.nhat_ky_kiem_toan(id,nguoi_thuc_hien_id,hanh_dong,du_lieu_truoc_sau,ly_do) VALUES ('"
                + UUID.randomUUID() + "','" + qtv + "','dieu_chinh_vi','{}'::jsonb,'Lý do')");

        // Phiên đã xong với nguồn SAN_SANG bắt buộc có tổng thu từ cổng.
        String phienSql = """
                INSERT INTO se214.phien_doi_soat(id,loai_chay,tu_luc,den_luc,ma_nguon_cong,la_mo_phong,trang_thai_xu_ly,
                moc_chot,trang_thai,trang_thai_nguon_cong,tong_so_du_dau_ky_vnd,tong_nap_trong_ky_vnd,
                tong_hoan_trong_ky_vnd,tong_dieu_chinh_rong_vnd,tong_mua_goi_trong_ky_vnd,tong_so_du_cuoi_ky_vnd,
                tong_thu_cong_vnd,hoan_tat_luc)
                VALUES ('%s','tu_dong_02h','2026-12-13T17:00:00Z','2026-12-14T17:00:00Z','MO_PHONG',true,'da_xong',
                '2026-12-14T19:00:00Z','khop_hoan_toan','SAN_SANG',0,0,0,0,0,0,%s,now())
                """;
        reject("23514", phienSql.formatted(UUID.randomUUID(), "NULL"));
        execute(phienSql.formatted(UUID.randomUUID(), "0"));
    }

    private UUID createWallet(UUID owner, long balance) throws Exception {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES ('" + id + "','" + owner + "',"
                + balance + ") ON CONFLICT (tai_khoan_id) DO UPDATE SET so_du_vnd=EXCLUDED.so_du_vnd");
        return UUID.fromString(String.valueOf(queryString(
                "SELECT id FROM se214.vi_dien_tu WHERE tai_khoan_id='" + owner + "'")));
    }

    private UUID createLedgerEntry(UUID wallet, long amount) throws Exception {
        UUID id = UUID.randomUUID();
        execute("INSERT INTO se214.giao_dich_vi(id,vi_id,loai,chieu_bien_dong,so_tien,so_du_truoc,so_du_sau) VALUES ('"
                + id + "','" + wallet + "','nap_tien','cong'," + amount + ",0," + amount + ")");
        return id;
    }

    private String queryString(String sql) throws SQLException {
        try (var connection = db.connect(); var statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    private String temporaryLocation() {
        return "filesystem:" + temporaryMigrations.toAbsolutePath().toString().replace('\\', '/');
    }

    private String copyBaseline() throws Exception {
        for (var migration : db.flyway().info().applied()) {
            if (migration.getVersion() != null) {
                copyMigration(migration.getScript());
            }
        }
        return temporaryLocation();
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
