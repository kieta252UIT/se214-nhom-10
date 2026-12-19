package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.BackendApplication;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.config.WebConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.favorite.application.YeuThichService;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.recommendation.application.GoiYApplicationService;
import com.realestates.backend.recommendation.application.ThuatToanTinhDiemGoiY;
import com.realestates.backend.recommendation.application.TuongTacApplicationService;
import com.realestates.backend.recommendation.controller.GoiYController;
import com.realestates.backend.recommendation.controller.LuotXemTinController;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.dto.GoiYQueryRequest;
import com.realestates.backend.recommendation.dto.GoiYResponse;
import com.realestates.backend.recommendation.dto.TinGoiYItemDto;
import com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlKiemTraTinChoGoiYAdapter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringBootTest(
        classes = BackendApplication.class,
        properties = {
                "app.repository.type=postgres",
                "spring.task.scheduling.enabled=false"
        }
)
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlGoiYIntegrationTests {

    private static final String ORIGIN = "https://localhost";
    private static final Instant T0 = Instant.parse("2026-11-24T10:00:00Z");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PostgreSqlKiemTraTinChoGoiYAdapter adapter;
    @Autowired private LichSuXemRepository lichSuXemRepository;
    @Autowired private DiemGoiYRepository diemGoiYRepository;
    @Autowired private JobLeaseRepository jobLeaseRepository;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private CurrentPermissionAndCsrfService permissionAndCsrfService;
    @Autowired private AuthBrowserSessionLifecyclePort sessionLifecyclePort;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private YeuThichService yeuThichService;

    private AnnotationConfigWebApplicationContext mvcContext;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    @Import({
            WebConfig.class,
            AuthSessionSecurityExceptionHandler.class,
            AuthExceptionHandler.class,
            ListingExceptionHandler.class,
            GlobalApiExceptionHandler.class
    })
    static class TestMvcConfig {
        static GoiYController goiYController;
        static LuotXemTinController luotXemTinController;

        @Bean GoiYController goiYController() { return goiYController; }
        @Bean LuotXemTinController luotXemTinController() { return luotXemTinController; }
    }

    @BeforeEach
    void setUpMvc() {
        configureMvc(T0);
    }

    private void configureMvc(Instant apiTime) {
        GoiYApplicationService goiYService = new GoiYApplicationService(
                permissionAndCsrfService, adapter, diemGoiYRepository, jobLeaseRepository,
                new ThuatToanTinhDiemGoiY(), Clock.fixed(apiTime, ZoneOffset.UTC), new Random(42));
        TuongTacApplicationService tuongTacService = new TuongTacApplicationService(
                permissionAndCsrfService, lichSuXemRepository, adapter, Clock.fixed(T0, ZoneOffset.UTC));
        TestMvcConfig.goiYController = new GoiYController(goiYService, cookieConfig);
        TestMvcConfig.luotXemTinController = new LuotXemTinController(tuongTacService, cookieConfig);

        mvcContext = new AnnotationConfigWebApplicationContext();
        mvcContext.setServletContext(new MockServletContext());
        mvcContext.register(TestMvcConfig.class);
        mvcContext.refresh();

        mockMvc = MockMvcBuilders.webAppContextSetup(mvcContext)
                .addFilters(new CsrfAndOriginProtectionFilter(permissionAndCsrfService, cookieConfig))
                .build();
    }

    @AfterEach
    void tearDownMvc() {
        if (mvcContext != null) {
            mvcContext.close();
        }
    }

    @Test
    @Transactional
    @DisplayName("Review Điểm 4: Bộ lọc giá và loại gói tài trợ chạy trong SQL trước khi giới hạn nên không cắt mất tin cũ hợp lệ")
    void priceAndNaturalFiltersRunBeforeLimit() {
        UUID owner = account("natural-owner");
        UUID reviewer = account("natural-rev");
        String khuVuc = "GOIY-NAT-" + UUID.randomUUID();
        UUID expected = null;
        for (int i = 0; i < 201; i++) {
            boolean oldMatching = i == 200;
            UUID listingId = UUID.randomUUID();
            UUID versionId = UUID.randomUUID();
            if (oldMatching) expected = listingId;
            Instant posted = oldMatching ? T0.minusSeconds(86400) : T0.minusSeconds(3600 - i);
            insertListing(listingId, versionId, owner, reviewer, khuVuc,
                    oldMatching ? new BigDecimal("1500000000") : new BigDecimal("1000000"), posted);
        }

        var result = adapter.layDanhSachTinCongKhaiHopLe(
                new TieuChiGoiY(null, null, new BigDecimal("1000000000"), null, khuVuc), T0);
        assertThat(result.stream().map(ThongTinTinGoiY::tinId).toList()).containsExactly(expected);
    }

    @Test
    @Transactional
    @DisplayName("Review Điểm 5: > 50 tin tài trợ đủ điều kiện + bộ lọc giá đều được trả về để lấy mẫu ngẫu nhiên toàn tập")
    void sponsoredPoolReturnsAllEligibleBeyond50AndFiltersPrice() {
        UUID owner = account("spon-owner");
        UUID reviewer = account("spon-rev");
        String khuVuc = "GOIY-SPON-" + UUID.randomUUID();
        for (int i = 0; i < 55; i++) {
            UUID listingId = UUID.randomUUID();
            UUID versionId = UUID.randomUUID();
            insertListing(listingId, versionId, owner, reviewer, khuVuc, new BigDecimal("2000000000"), T0.minusSeconds(i));
            jdbc.update("""
                    INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
                    VALUES (?, ?, 'dang_hoat_dong', interval '0 seconds', ?)
                    """, UUID.randomUUID(), listingId, Timestamp.from(T0.plusSeconds(3600)));
        }
        // Thêm 1 tin tài trợ ngoài khoảng giá
        UUID tooCheap = UUID.randomUUID();
        insertListing(tooCheap, UUID.randomUUID(), owner, reviewer, khuVuc, new BigDecimal("500000000"), T0);
        jdbc.update("""
                INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
                VALUES (?, ?, 'dang_hoat_dong', interval '0 seconds', ?)
                """, UUID.randomUUID(), tooCheap, Timestamp.from(T0.plusSeconds(3600)));

        var sponsored = adapter.layDanhSachTinTaiTroHopLe(
                new TieuChiGoiY(null, null, new BigDecimal("1000000000"), null, khuVuc), T0);
        assertThat(sponsored).hasSize(55);
        assertThat(sponsored.stream().map(ThongTinTinGoiY::tinId)).doesNotContain(tooCheap);
    }

    @Test
    @DisplayName("Review Điểm 12: POST /api/listings/{id}/views qua filter CSRF/Origin thật + đồng thời ON CONFLICT + qua nửa đêm VN")
    void viewEndpointWithRealFiltersAndPostgresDeduplication() throws Exception {
        UUID owner = account("view-owner");
        UUID reviewer = account("view-rev");
        UUID listingId = UUID.randomUUID();
        insertListing(listingId, UUID.randomUUID(), owner, reviewer, "GOIY-VIEW-" + UUID.randomUUID(),
                new BigDecimal("1500000000"), T0);

        var user = session(VaiTroTaiKhoan.NGUOI_DUNG);
        var kdv = session(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        String anonCsrf = sessionLifecyclePort.issueAnonymousCsrfToken();

        // 1. Khách -> 401
        mockMvc.perform(post("/api/listings/{listingId}/views", listingId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, anonCsrf)
                        .cookie(new Cookie(cookieConfig.getCsrfCookieName(), anonCsrf)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));

        // 2. KDV -> 403
        String kdvCsrf = sessionLifecyclePort.issueSessionCsrfToken(kdv.rawCookie());
        mockMvc.perform(post("/api/listings/{listingId}/views", listingId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, kdvCsrf)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), kdv.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), kdvCsrf)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        // 3. Tin không tồn tại -> 404 KHONG_TIM_THAY
        String userCsrf = sessionLifecyclePort.issueSessionCsrfToken(user.rawCookie());
        mockMvc.perform(post("/api/listings/{listingId}/views", UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, userCsrf)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), user.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), userCsrf)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        // 4. Hai request đồng thời cùng tài khoản/tin/ngày VN -> chỉ tạo 1 dòng
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var f1 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/listings/{listingId}/views", listingId)
                                .header(HttpHeaders.ORIGIN, ORIGIN)
                                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, userCsrf)
                                .cookie(new Cookie(cookieConfig.getSessionCookieName(), user.rawCookie()),
                                        new Cookie(cookieConfig.getCsrfCookieName(), userCsrf)))
                        .andExpect(status().isOk())
                        .andReturn();
            });
            var f2 = pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/listings/{listingId}/views", listingId)
                                .header(HttpHeaders.ORIGIN, ORIGIN)
                                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, userCsrf)
                                .cookie(new Cookie(cookieConfig.getSessionCookieName(), user.rawCookie()),
                                        new Cookie(cookieConfig.getCsrfCookieName(), userCsrf)))
                        .andExpect(status().isOk())
                        .andReturn();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            f1.get(10, TimeUnit.SECONDS);
            f2.get(10, TimeUnit.SECONDS);
        }
        assertThat(lichSuXemRepository.findByTaiKhoanId(user.taiKhoan().getId())).hasSize(1);
        Long phienBanHangDoi = jdbc.queryForObject(
                "SELECT phien_ban FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = ?",
                Long.class,
                user.taiKhoan().getId());
        assertThat(phienBanHangDoi).isEqualTo(1L);

        // Sau khi job đã xác nhận tính xong lượt đầu, request trùng cùng ngày không tạo lại dấu trong hàng đợi
        diemGoiYRepository.xacNhanDaTinhLai(java.util.Map.of(user.taiKhoan().getId(), phienBanHangDoi));
        mockMvc.perform(post("/api/listings/{listingId}/views", listingId)
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, userCsrf)
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), user.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), userCsrf)))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = ?",
                Integer.class,
                user.taiKhoan().getId())).isZero();

        // 5. Hai lượt qua nửa đêm giờ VN (23:59:59 VN vs 00:00:01 hôm sau VN) qua endpoint với se214_runtime và đồng hồ kiểm soát được -> 2 dòng với 2 ngay_xem khác nhau
        UUID runtimeOwner = account("runtime-owner");
        UUID runtimeListing = UUID.randomUUID();
        insertListing(runtimeListing, UUID.randomUUID(), runtimeOwner, reviewer, "GOIY-RT-" + UUID.randomUUID(),
                new BigDecimal("1500000000"), T0);
        var runtimeUser = session(VaiTroTaiKhoan.NGUOI_DUNG);

        // Đảm bảo role se214_runtime tồn tại và được cấp quyền đầy đủ trước khi chạy API bằng runtime role
        capQuyenRuntime();

        try (var conn = jdbc.getDataSource().getConnection()) {
            var runtimeDs = new org.springframework.jdbc.datasource.SingleConnectionDataSource(conn, true);
            var runtimeJdbc = new JdbcTemplate(runtimeDs);
            var rtTkRepo = new com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository(runtimeJdbc);
            var rtPhienRepo = new com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository(runtimeJdbc);
            var rtLifecycle = new com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter(
                    "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM", rtPhienRepo);
            var rtPerm = new CurrentPermissionAndCsrfService(rtTkRepo, rtPhienRepo, rtLifecycle, List.of(ORIGIN));
            var rtLichSuRepo = new com.realestates.backend.recommendation.infrastructure.PostgreSqlLichSuXemRepository(runtimeJdbc);
            var rtAdapter = new PostgreSqlKiemTraTinChoGoiYAdapter(runtimeJdbc);
            var controllableNow = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-11-24T16:59:59Z"));
            Clock controllableClock = new Clock() {
                @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(java.time.ZoneId zone) { return this; }
                @Override public Instant instant() { return controllableNow.get(); }
            };
            var rtService = new TuongTacApplicationService(rtPerm, rtLichSuRepo, rtAdapter, controllableClock);
            var rtController = new LuotXemTinController(rtService, cookieConfig);
            MockMvc runtimeMvc = MockMvcBuilders.standaloneSetup(rtController)
                    .setControllerAdvice(new AuthExceptionHandler(), new ListingExceptionHandler())
                    .addFilters(new CsrfAndOriginProtectionFilter(rtPerm, cookieConfig))
                    .build();
            String runtimeCsrf = rtLifecycle.issueSessionCsrfToken(runtimeUser.rawCookie());

            runtimeJdbc.execute("SET ROLE se214_runtime");
            try {
                runtimeMvc.perform(post("/api/listings/{listingId}/views", runtimeListing)
                                .header(HttpHeaders.ORIGIN, ORIGIN)
                                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, runtimeCsrf)
                                .cookie(new Cookie(cookieConfig.getSessionCookieName(), runtimeUser.rawCookie()),
                                        new Cookie(cookieConfig.getCsrfCookieName(), runtimeCsrf)))
                        .andExpect(status().isOk());

                controllableNow.set(Instant.parse("2026-11-24T17:00:01Z"));
                runtimeMvc.perform(post("/api/listings/{listingId}/views", runtimeListing)
                                .header(HttpHeaders.ORIGIN, ORIGIN)
                                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, runtimeCsrf)
                                .cookie(new Cookie(cookieConfig.getSessionCookieName(), runtimeUser.rawCookie()),
                                        new Cookie(cookieConfig.getCsrfCookieName(), runtimeCsrf)))
                        .andExpect(status().isOk());
            } finally {
                runtimeJdbc.execute("RESET ROLE");
            }
        }

        List<LichSuXem> midnightRows = lichSuXemRepository.findByTaiKhoanId(runtimeUser.taiKhoan().getId());
        assertThat(midnightRows).hasSize(2);
        assertThat(midnightRows.stream().map(LichSuXem::ngayXem).toList())
                .containsExactlyInAnyOrder(
                        java.time.LocalDate.of(2026, 11, 24),
                        java.time.LocalDate.of(2026, 11, 25));
    }

    @Test
    @DisplayName("Review Điểm 2: Lượt xem và luồng YeuThichService.luu() commit sau khi job đã tiến mốc vẫn được tính ở lượt chạy kế tiếp")
    void lateCommittedViewAndFavoriteAfterJobAdvancedCheckpointAreStillPickedUp() throws Exception {
        UUID viewUserId = account("late-commit-view-user");
        SessionFixture favUser = session(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID favUserId = favUser.taiKhoan().getId();
        UUID ownerId = account("late-commit-owner");
        UUID reviewer = account("late-commit-rev");
        UUID tinId = UUID.randomUUID();
        UUID tinKhacId = UUID.randomUUID();
        Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
        Instant t2 = t1.plusSeconds(60);
        Instant t3 = t2.plusSeconds(60);
        insertListing(tinId, UUID.randomUUID(), ownerId, reviewer, "GOIY-LATE-" + UUID.randomUUID(),
                new BigDecimal("1500000000"), t1);
        insertListing(tinKhacId, UUID.randomUUID(), ownerId, reviewer, "GOIY-LATE-OTHER-" + UUID.randomUUID(),
                new BigDecimal("1500000000"), t1);

        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch jobAdvanced = new CountDownLatch(1);
        var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();

        Thread txThread = new Thread(() -> {
            try {
                var jdbcTxManager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(
                        java.util.Objects.requireNonNull(jdbc.getDataSource()));
                new TransactionTemplate(jdbcTxManager).executeWithoutResult(status -> {
                    lichSuXemRepository.save(LichSuXem.taoMoi(viewUserId, tinId, t1));
                    // Tài khoản favUser chưa từng có lượt xem: chỉ đi qua YeuThichService.luu()
                    yeuThichService.luu(favUser.rawCookie(), tinId.toString());
                    inserted.countDown();
                    try {
                        if (!jobAdvanced.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timed out waiting for job checkpoint");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
            } catch (Throwable ex) {
                failure.set(ex);
                inserted.countDown();
            }
        });

        String jobName = com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService.TEN_JOB;
        jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", jobName);
        jdbc.update("DELETE FROM se214.goi_y_tai_khoan_can_tinh");
        jdbc.update("DELETE FROM se214.lich_su_xem");
        jdbc.update("DELETE FROM se214.diem_goi_y WHERE tai_khoan_id IN (?, ?)", viewUserId, favUserId);
        assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).isEmpty();

        txThread.start();
        assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(failure.get()).isNull();
        assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).isEmpty();

        var jobAtT2 = new com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService(
                jobLeaseRepository, lichSuXemRepository, diemGoiYRepository, adapter,
                new ThuatToanTinhDiemGoiY(), Clock.fixed(t2, ZoneOffset.UTC), "worker-t2");
        var resT2 = jobAtT2.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5));
        assertThat(resT2.thanhCong()).isTrue();
        assertThat(resT2.soUserDaTinh())
                .as("queue=%s, views=%s",
                        diemGoiYRepository.findTaiKhoanCanTinhLai(),
                        lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(t2.minusSeconds(300), t2))
                .isZero();
        assertThat(jobLeaseRepository.findLastProcessedAt(jobName)).contains(t2);

        jobAdvanced.countDown();
        txThread.join(10000);
        if (failure.get() != null) {
            throw new AssertionError("Late-commit transaction failed", failure.get());
        }

        var jobAtT3 = new com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService(
                jobLeaseRepository, lichSuXemRepository, diemGoiYRepository, adapter,
                new ThuatToanTinhDiemGoiY(), Clock.fixed(t3, ZoneOffset.UTC), "worker-t3");
        var resT3 = jobAtT3.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5));
        assertThat(resT3.thanhCong()).isTrue();
        assertThat(resT3.soUserDaTinh()).isEqualTo(2);
        assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(viewUserId, tinId)).isPresent();

        var diemFavTin = diemGoiYRepository.findByTaiKhoanIdAndTinId(favUserId, tinId);
        var diemOtherTin = diemGoiYRepository.findByTaiKhoanIdAndTinId(favUserId, tinKhacId);
        assertThat(diemFavTin).isPresent();
        assertThat(diemOtherTin).isPresent();
        assertThat(diemFavTin.get().diem()).isGreaterThan(diemOtherTin.get().diem());
    }

    @Test
    @DisplayName("PR28 P1: Test PostgreSQL 2 nhịp với A (xem lúc 10:00:01 khi job chốt 10:00:00) và B ở nhịp kế tiếp")
    void twoBeatsKeepQueueMarkerForViewAfterCheckpointAndRecomputeWithNextUser() {
        UUID owner = account("p1-owner");
        UUID reviewer = account("p1-rev");
        UUID userA = account("p1-user-a");
        UUID userB = account("p1-user-b");
        UUID tinCanHo = UUID.randomUUID();
        UUID tinNhaPho = UUID.randomUUID();
        Instant t1000 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t1001 = Instant.parse("2026-11-24T10:00:01Z");
        Instant t1005 = Instant.parse("2026-11-24T10:05:00Z");

        insertListing(tinCanHo, UUID.randomUUID(), owner, reviewer, "GOIY-P1-A-" + UUID.randomUUID(),
                new BigDecimal("1500000000"), t1000.minusSeconds(3600));
        insertListing(tinNhaPho, UUID.randomUUID(), owner, reviewer, "GOIY-P1-B-" + UUID.randomUUID(),
                new BigDecimal("3500000000"), t1000.minusSeconds(3600));

        String jobName = com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService.TEN_JOB;
        jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", jobName);
        jdbc.update("DELETE FROM se214.goi_y_tai_khoan_can_tinh");
        jdbc.update("DELETE FROM se214.lich_su_xem");
        jdbc.update("DELETE FROM se214.diem_goi_y WHERE tai_khoan_id IN (?, ?)", userA, userB);

        // Lượt xem của A ghi lúc 10:00:01 trước khi nhịp 1 (mốc 10:00:00) đọc hàng đợi
        lichSuXemRepository.save(LichSuXem.taoMoi(userA, tinCanHo, t1001));

        var jobBeat1 = new com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService(
                jobLeaseRepository, lichSuXemRepository, diemGoiYRepository, adapter,
                new ThuatToanTinhDiemGoiY(), Clock.fixed(t1000, ZoneOffset.UTC), "worker-beat-1");
        var res1 = jobBeat1.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5));
        assertThat(res1.thanhCong()).isTrue();
        assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).containsKey(userA);
        BigDecimal scoreABefore = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHo)
                .map(d -> d.diem()).orElse(BigDecimal.ZERO);

        // Nhịp 2 tại 10:05:00 có B trong hàng đợi -> tính cả A (với lượt xem 10:00:01) và B, rồi xóa dấu cả hai
        lichSuXemRepository.save(LichSuXem.taoMoi(userB, tinNhaPho, t1005.minusSeconds(60)));
        var jobBeat2 = new com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService(
                jobLeaseRepository, lichSuXemRepository, diemGoiYRepository, adapter,
                new ThuatToanTinhDiemGoiY(), Clock.fixed(t1005, ZoneOffset.UTC), "worker-beat-2");
        var res2 = jobBeat2.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5));
        assertThat(res2.thanhCong()).isTrue();
        assertThat(res2.soUserDaTinh()).isEqualTo(2);
        BigDecimal scoreAAfter = diemGoiYRepository.findByTaiKhoanIdAndTinId(userA, tinCanHo)
                .orElseThrow().diem();
        assertThat(scoreAAfter).isGreaterThan(scoreABefore);
        assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(userB, tinNhaPho)).isPresent();
        assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).isEmpty();
    }

    @Test
    @Transactional
    void p5FixtureGLuuVaBoY() throws Exception {
        var user = session(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID id = user.taiKhoan().getId();
        UUID owner = account("p5-owner");
        UUID reviewer = account("p5-reviewer");
        UUID x = UUID.randomUUID();
        UUID y = UUID.randomUUID();
        String area = "P5-" + y;
        Instant beat = Instant.parse("2030-11-24T10:00:00Z");
        insertListing(x, UUID.randomUUID(), owner, reviewer, "X", BigDecimal.TEN, beat.minusSeconds(604800));
        insertListing(y, UUID.randomUUID(), owner, reviewer, area, BigDecimal.TEN, beat.minusSeconds(3600));
        jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", JobTinhDiemGoiYNenService.TEN_JOB);
        for (int day = 1; day <= 5; day++) {
            lichSuXemRepository.save(LichSuXem.taoMoi(id, x, beat.minusSeconds(day * 86400L)));
        }
        assertThat(lichSuXemRepository.findByTaiKhoanIdTrongKhoang(id, beat.minusSeconds(604800), beat)).hasSize(5);
        yeuThichService.luu(user.rawCookie(), y.toString());
        for (int n = 0; n < 2; n++) {
            if (n == 1) {
                yeuThichService.bo(user.rawCookie(), y.toString());
            }
            assertThat(diemGoiYRepository.findTinYeuThichByTaiKhoanId(id).contains(y)).isEqualTo(n == 0);
            assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).containsKey(id);
            var job = new JobTinhDiemGoiYNenService(jobLeaseRepository, lichSuXemRepository,
                    diemGoiYRepository, adapter, new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(beat.plusSeconds(n * 300L), ZoneOffset.UTC), "p5-g-" + n);
            assertThat(job.chayJobTinhDiemNen(java.time.Duration.ofMinutes(5)).thanhCong()).isTrue();
            assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).doesNotContainKey(id);
            // Cùng loại, khác khu vực. Y có 1/6 rồi 0/5 lượt cùng khu vực.
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(id, y).orElseThrow().diem())
                    .isEqualByComparingTo(n == 0 ? "76.1929" : "71.4286");
            mvcContext.close();
            configureMvc(beat.plusSeconds(n * 300L));
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .get("/api/recommendations").param("khuVuc", area)
                            .param("viDo", "10.7").param("kinhDo", "106.7")
                            .cookie(new Cookie(cookieConfig.getSessionCookieName(), user.rawCookie())))
                    .andDo(com.realestates.backend.contract.P5HttpEvidence::record)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.goiYTuNhien[0].tinId").value(y.toString()))
                    .andExpect(jsonPath("$.goiYTuNhien[0].diemGoiY").value(n == 0 ? 83.335 : 80.0));
        }
    }

    @Test
    @Transactional
    @DisplayName("Đọc rút gọn khớp toàn bộ DTO của đường đọc đầy đủ ở C1–C4, cả khi thiếu điểm và hòa tại limit")
    void docRutGonKhopDuongCu() {
        var user = session(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID id = user.taiKhoan().getId();
        UUID owner = account("rank-owner");
        UUID reviewer = account("rank-reviewer");
        UUID chuTinGan = account("rank-near");
        String kv = "rank-" + UUID.randomUUID();
        UUID am = new UUID(Long.MIN_VALUE, UUID.randomUUID().getLeastSignificantBits());
        UUID duong = new UUID(1, UUID.randomUUID().getLeastSignificantBits());
        UUID gan = UUID.randomUUID();
        UUID anh = UUID.randomUUID();
        UUID phienBan = UUID.randomUUID();
        insertListing(am, phienBan, owner, reviewer, kv, BigDecimal.TEN, T0.minusSeconds(42));
        insertListing(duong, UUID.randomUUID(), owner, reviewer, kv, BigDecimal.TEN, T0.minusSeconds(42));
        insertListing(gan, UUID.randomUUID(), chuTinGan, reviewer, kv, BigDecimal.TEN, T0.minusSeconds(86400 * 31));
        jdbc.update("UPDATE se214.phien_ban_tin SET vi_do = 10.7769, kinh_do = 106.7009 WHERE tin_id = ?", gan);
        jdbc.update("""
                INSERT INTO se214.anh_tin (id, chu_id, phien_ban_tin_id, khoa_tep_goc, khoa_anh_hien_thi,
                                           mime_type, kich_thuoc_byte, thu_tu, trang_thai)
                VALUES (?, ?, ?, ?, ?, 'image/jpeg', 500, 1, 'da_gan')
                """, anh, owner, phienBan, anh.toString(), anh + ".jpg");
        for (int i = 0; i < 7; i++) {
            UUID tin = UUID.randomUUID();
            insertListing(tin, UUID.randomUUID(), owner, reviewer, kv, BigDecimal.TEN, T0.minusSeconds(i));
            jdbc.update("""
                    INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
                    VALUES (?, ?, 'dang_hoat_dong', interval '0 seconds', ?)
                    """, UUID.randomUUID(), tin, Timestamp.from(T0.plusSeconds(60)));
            diemGoiYRepository.save(new DiemGoiY(id, tin, BigDecimal.ONE, T0, 1));
        }
        String job = JobTinhDiemGoiYNenService.TEN_JOB;
        jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
        String token = jobLeaseRepository.acquireLeaseToken(job, "rank", java.time.Duration.ofMinutes(2), T0)
                .orElseThrow();
        assertThat(jobLeaseRepository.updateLastProcessedAtWithToken(job, token, T0.minusSeconds(1))).isTrue();

        var khongGps = new GoiYQueryRequest(null, null, "can_ho", "ban", null, null, kv, 1);
        var coGps = new GoiYQueryRequest(new BigDecimal("10.7"), new BigDecimal("106.7"),
                null, null, null, null, kv, 20);
        for (String cookie : new String[] {null, user.rawCookie()}) {
            assertThat(doiChieu(cookie, khongGps).goiYTuNhien()).extracting(TinGoiYItemDto::tinId).containsExactly(gan);
            assertThat(doiChieu(cookie, coGps).goiYTuNhien()).extracting(TinGoiYItemDto::tinId)
                    .containsExactly(am, duong, gan);
        }

        // Tin gần nhất chưa có điểm. Hai tin cùng điểm, tọa độ và ngày đăng phải so UUID có dấu như Java.
        diemGoiYRepository.saveAll(List.of(new DiemGoiY(id, duong, new BigDecimal("99.9999"), T0),
                new DiemGoiY(id, am, new BigDecimal("99.9999"), T0)));
        var top = doiChieu(user.rawCookie(), khongGps);
        assertThat(top.nguCanh()).isEqualTo(GoiYApplicationService.NGU_CANH_C3_NGUOI_DUNG_KHONG_GPS);
        assertThat(top.goiYTuNhien().getFirst().tinId()).isEqualTo(am);
        assertThat(top.goiYTuNhien().getFirst().anhDaiDienId()).isEqualTo(anh);
        assertThat(top.duocTaiTro()).hasSize(5);
        assertThat(doiChieu(user.rawCookie(), coGps).nguCanh()).isEqualTo(GoiYApplicationService.NGU_CANH_C4_NGUOI_DUNG_CO_GPS);

        diemGoiYRepository.save(new DiemGoiY(id, duong, BigDecimal.ONE, T0, 1));
        assertThat(doiChieu(user.rawCookie(), khongGps).goiYTuNhien().getFirst().tinId()).isEqualTo(gan);
        jdbc.update("UPDATE se214.tin_bat_dong_san SET trang_thai = 'bi_go_vi_pham' WHERE id = ?", duong);
        assertThat(doiChieu(user.rawCookie(), khongGps).goiYTuNhien().getFirst().tinId()).isEqualTo(am);
        assertThat(jobLeaseRepository.recordFailure(job, token, T0)).isTrue();
        assertThat(doiChieu(user.rawCookie(), khongGps).goiYTuNhien().getFirst().tinId()).isEqualTo(gan);
        jdbc.update("UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = ?", owner);
        var sauKhoa = doiChieu(user.rawCookie(), coGps);
        assertThat(sauKhoa.duocTaiTro()).isEmpty();
        assertThat(sauKhoa.goiYTuNhien()).extracting(TinGoiYItemDto::tinId).containsExactly(gan);
    }

    private GoiYResponse doiChieu(String cookie, GoiYQueryRequest query) {
        // Đường cũ đọc đầy đủ ứng viên từ PostgreSQL và đọc riêng điểm. Cùng đồng hồ và seed lấy mẫu.
        var dayDu = new InMemoryKiemTraTinChoGoiYAdapter();
        var loc = new TieuChiGoiY(query.loaiBds(), query.loaiGiaoDich(), query.giaMin(), query.giaMax(), query.khuVuc());
        adapter.layDanhSachUngVienBR01KemCoTaiTro(loc, T0).forEach(dayDu::mockThemTin);
        Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
        var cu = new GoiYApplicationService(permissionAndCsrfService, dayDu, diemGoiYRepository, jobLeaseRepository,
                new ThuatToanTinhDiemGoiY(), clock, new Random(42));
        var moi = new GoiYApplicationService(permissionAndCsrfService, adapter, diemGoiYRepository, jobLeaseRepository,
                new ThuatToanTinhDiemGoiY(), clock, new Random(42));
        GoiYResponse ketQua = moi.layGoiY(cookie, query);
        assertThat(ketQua).isEqualTo(cu.layGoiY(cookie, query));
        return ketQua;
    }

    private void capQuyenRuntime() throws java.io.IOException {
        Boolean roleExists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'se214_runtime')", Boolean.class);
        if (!Boolean.TRUE.equals(roleExists)) {
            jdbc.execute("CREATE ROLE se214_runtime NOLOGIN");
        }
        String grantsSql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/database/cap-quyen-runtime.sql"))
                .lines()
                .filter(line -> !line.trim().startsWith("\\"))
                .collect(java.util.stream.Collectors.joining("\n"));
        jdbc.execute(grantsSql);
    }

    @Test
    @DisplayName("se214_runtime ghi nhiều lô, giữ giá trị cuối của khóa trùng và chốt checkpoint")
    void ghiLoVoiQuyenRuntime() throws java.io.IOException {
        capQuyenRuntime();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            UUID tin = UUID.randomUUID();
            insertListing(tin, UUID.randomUUID(), account("batch-owner"), account("batch-reviewer"),
                    "batch", BigDecimal.TEN, T0);
            List<UUID> ids = jdbc.query("""
                    INSERT INTO se214.tai_khoan (id, supabase_auth_user_id, email, email_da_xac_minh)
                    SELECT gen_random_uuid(), gen_random_uuid(), gen_random_uuid()::text || '@example.test', true
                    FROM generate_series(1, 1001)
                    RETURNING id
                    """, (rs, i) -> rs.getObject(1, UUID.class));
            var lo = new java.util.ArrayList<DiemGoiY>();
            lo.add(new DiemGoiY(ids.getFirst(), tin, BigDecimal.ZERO, T0, 1));
            ids.forEach(id -> lo.add(new DiemGoiY(id, tin, BigDecimal.TEN, T0)));
            lo.add(new DiemGoiY(ids.get(1), tin, BigDecimal.ONE, T0.plusSeconds(1)));

            jdbc.execute("SET LOCAL ROLE se214_runtime");
            String job = "test-batch-" + tin;
            String token = jobLeaseRepository.acquireLeaseToken(job, "batch", java.time.Duration.ofMinutes(2), T0)
                    .orElseThrow();
            assertThat(jobLeaseRepository.executeWithRenewableLease(job, token, Clock.fixed(T0, ZoneOffset.UTC),
                    () -> {
                        diemGoiYRepository.saveAll(lo);
                        return true;
                    },
                    () -> jobLeaseRepository.updateLastProcessedAtWithToken(job, token, T0)))
                    .isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM se214.diem_goi_y WHERE tin_id = ?", Integer.class, tin))
                    .isEqualTo(1001);
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(ids.getFirst(), tin).orElseThrow())
                    .isEqualTo(new DiemGoiY(ids.getFirst(), tin, BigDecimal.TEN, T0));
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(ids.get(1), tin).orElseThrow())
                    .isEqualTo(lo.getLast());
            assertThat(jobLeaseRepository.findLastProcessedAt(job)).contains(T0);
        });
    }

    @Test
    @DisplayName("Worker khác chiếm lease sau khi ghi lô và xóa dấu chờ thì rollback, không retry hay bật fallback")
    void matLeaseGiuaGhiVaChot() throws java.io.IOException {
        capQuyenRuntime();
        String job = JobTinhDiemGoiYNenService.TEN_JOB;
        UUID id = account("lease-user");
        UUID tin = UUID.randomUUID();
        var diemCu = new DiemGoiY(id, tin, BigDecimal.TEN, T0.minusSeconds(60), 1);
        Duration ttl = Duration.ofMinutes(2);
        Instant tiepQuan = T0.plus(ttl).plusSeconds(1);
        try {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
            insertListing(tin, UUID.randomUUID(), id, id, "lease", BigDecimal.TEN, T0.minusSeconds(60));
            diemGoiYRepository.save(diemCu);
            diemGoiYRepository.danhDauCanTinhLai(id, T0.minusSeconds(1));
            var phienBan = diemGoiYRepository.findTaiKhoanCanTinhLai().get(id);
            assertThat(phienBan).isNotNull();

            // Chỉ bọc callback ghi của job. Giao dịch và kiểm tra token vẫn qua bean PostgreSQL thật.
            var leaseA = Mockito.mock(JobLeaseRepository.class, AdditionalAnswers.delegatesTo(jobLeaseRepository));
            var ketQuaGhi = new AtomicReference<Boolean>();
            Mockito.doAnswer(call -> {
                String token = call.getArgument(1);
                BooleanSupplier ghi = call.getArgument(3);
                boolean ok = jobLeaseRepository.executeWithRenewableLease(job, token, call.getArgument(2), () -> {
                    jdbc.execute("SET LOCAL ROLE se214_runtime");
                    assertThat(ghi.getAsBoolean()).isTrue();
                    assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(id, tin).orElseThrow().capNhatLuc())
                            .isEqualTo(T0);
                    assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).doesNotContainKey(id);
                    // Đồng hồ A vẫn ở T0 để phép kiểm tra cuối phải phát hiện token đã đổi.
                    trenKetNoiKhac(() -> assertThat(jobLeaseRepository.acquireLeaseToken(
                            job, "worker-b", ttl, tiepQuan)).isPresent());
                    return true;
                }, call.getArgument(4));
                ketQuaGhi.set(ok);
                return ok;
            }).when(leaseA).executeWithRenewableLease(Mockito.eq(job), Mockito.anyString(), Mockito.any(),
                    Mockito.any(), Mockito.any());

            var workerA = new JobTinhDiemGoiYNenService(leaseA, lichSuXemRepository, diemGoiYRepository, adapter,
                    new ThuatToanTinhDiemGoiY(), Clock.fixed(T0, ZoneOffset.UTC), "worker-a", ttl, 1, 0L);
            var ketQua = workerA.chayJobTinhDiemNen();
            assertThat(ketQuaGhi.get()).isFalse();
            Mockito.verify(leaseA, Mockito.never()).updateLastProcessedAtWithToken(
                    Mockito.anyString(), Mockito.anyString(), Mockito.any());
            assertThat(ketQua.thanhCong()).isFalse();
            assertThat(ketQua.soLanRetry()).isZero();
            assertThat(ketQua.daKichHoatFallback()).isFalse();
            assertThat(workerA.isDangKichHoatFallback()).isFalse();
            assertThat(jobLeaseRepository.findLastFailedAt(job)).isEmpty();
            assertThat(jobLeaseRepository.findLastProcessedAt(job)).isEmpty();
            assertThat(jobLeaseRepository.isLeaseHeldBy(job, "worker-b", tiepQuan)).isTrue();
            assertThat(diemGoiYRepository.findByTaiKhoanId(id)).containsExactly(diemCu);
            assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).containsEntry(id, phienBan);
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
            jdbc.update("""
                    WITH xoa_ban AS (DELETE FROM se214.phien_ban_tin WHERE tin_id = ?)
                    DELETE FROM se214.tin_bat_dong_san WHERE id = ?
                    """, tin, tin);
            jdbc.update("DELETE FROM se214.tai_khoan WHERE id = ?", id);
        }
    }

    @Test
    @DisplayName("Heartbeat trên kết nối khác commit trong lúc ghi, cho phép chốt sau hạn lease ban đầu")
    void giaHanSongSongTrongLucGhi() throws java.io.IOException {
        capQuyenRuntime();
        String job = "test-heartbeat-" + UUID.randomUUID();
        UUID id = account("heartbeat-user");
        Duration ttl = Duration.ofMinutes(2);
        Instant giaHan = T0.plusSeconds(90);
        Instant chot = T0.plusSeconds(150);
        Clock clock = Mockito.mock(Clock.class);
        Mockito.when(clock.instant()).thenReturn(T0);
        try {
            String token = jobLeaseRepository.acquireLeaseToken(job, "worker-a", ttl, T0).orElseThrow();
            assertThat(jobLeaseRepository.executeWithRenewableLease(job, token, clock, () -> {
                jdbc.execute("SET LOCAL ROLE se214_runtime");
                diemGoiYRepository.danhDauCanTinhLai(id, T0);
                trenKetNoiKhac(() -> {
                    assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).doesNotContainKey(id);
                    assertThat(jobLeaseRepository.renewLeaseWithToken(job, token, ttl, giaHan)).isTrue();
                });
                Mockito.when(clock.instant()).thenReturn(chot);
                return true;
            }, () -> jobLeaseRepository.updateLastProcessedAtWithToken(job, token, clock.instant()))).isTrue();
            assertThat(jobLeaseRepository.findLastProcessedAt(job)).contains(chot);
            assertThat(diemGoiYRepository.findTaiKhoanCanTinhLai()).containsEntry(id, 1L);
            assertThat(jobLeaseRepository.findByName(job).orElseThrow().leaseUntil()).isEqualTo(giaHan.plus(ttl));
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
            jdbc.update("DELETE FROM se214.tai_khoan WHERE id = ?", id);
        }
    }

    private void trenKetNoiKhac(Runnable thaoTac) {
        Integer pidGhi = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
        var daKetThuc = new CountDownLatch(1);
        var loi = new AtomicReference<Throwable>();
        Thread.ofPlatform().start(() -> {
            try {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL lock_timeout = '3s'");
                    jdbc.execute("SET LOCAL ROLE se214_runtime");
                    assertThat(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class)).isNotEqualTo(pidGhi);
                    thaoTac.run();
                });
            } catch (Throwable ex) {
                loi.set(ex);
            } finally {
                daKetThuc.countDown();
            }
        });
        try {
            assertThat(daKetThuc.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
        if (loi.get() != null) {
            throw new AssertionError("Giao dịch trên kết nối thứ hai thất bại", loi.get());
        }
    }

    private UUID account(String prefix) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tai_khoan (id, supabase_auth_user_id, email, ho_ten, vai_tro, trang_thai, email_da_xac_minh)
                VALUES (?, ?, ?, 'Nguoi dung test', 'nguoi_dung', 'hoat_dong', true)
                """, id, UUID.randomUUID(), prefix + "+" + id + "@example.test");
        return id;
    }

    private void insertListing(UUID listingId, UUID versionId, UUID owner, UUID reviewer,
            String khuVuc, BigDecimal price, Instant posted) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO se214.tin_bat_dong_san
                        (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                    VALUES (?, ?, 'da_duyet', ?, ?, ?)
                    """, listingId, owner, Timestamp.from(posted), versionId, versionId);
            jdbc.update("""
                    INSERT INTO se214.phien_ban_tin
                        (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                         dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                         nguoi_duyet_id,thoi_diem_quyet_dinh)
                    VALUES (?, ?, 1, 'Tin test', 'Mô tả test', 'ban', 'can_ho', ?, 'vnd_tong',
                            50, 'Địa chỉ', ?, 10.7, 106.7, 'hop_le', 'da_duyet', ?, ?)
                    """, versionId, listingId, price, khuVuc, reviewer, Timestamp.from(posted));
        });
    }

    private SessionFixture session(VaiTroTaiKhoan role) {
        UUID id = UUID.randomUUID();
        TaiKhoan tk = TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), role.name().toLowerCase() + "+" + id + "@example.test",
                "Test", "0901234567", role, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", T0, T0, T0);
        taiKhoanRepository.save(tk);
        String rawCookie = sessionLifecyclePort.generateRawSessionCookie();
        Instant phienTaoLuc = Instant.now();
        phienXacThucRepository.save(PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(), id, sessionLifecyclePort.hashSessionCookie(rawCookie),
                0L, phienTaoLuc, UUID.randomUUID(),
                "acc".getBytes(StandardCharsets.UTF_8), "ref".getBytes(StandardCharsets.UTF_8),
                phienTaoLuc.plusSeconds(3600), "v1"));
        return new SessionFixture(tk, rawCookie);
    }

    private record SessionFixture(TaiKhoan taiKhoan, String rawCookie) {}
}
