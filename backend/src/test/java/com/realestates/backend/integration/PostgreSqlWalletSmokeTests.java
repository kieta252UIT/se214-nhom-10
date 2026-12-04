package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.BackendApplication;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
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
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.wallet.application.KiemTraTinChoGoiPort;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.application.ViDienTuApplicationService;
import com.realestates.backend.wallet.controller.QuanLyGoiDayTinController;
import com.realestates.backend.wallet.controller.ViDienTuController;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.GoiDayTinRepository;
import com.realestates.backend.wallet.domain.LanMuaGoiRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.exception.WalletPackageExceptionHandler;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGoiDayTinRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlKiemTraTinAdapter;
import com.realestates.backend.wallet.infrastructure.PostgreSqlLanMuaGoiRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S2-17 [P2]: Smoke Ví & Gói đẩy tin chạy qua WebConfig + CsrfAndOriginProtectionFilter + PostgreSQL 17 thật
 * (với các headers X-Forwarded-Proto/Host mô phỏng đúng Reverse Proxy Caddy/Nginx cùng nguồn https://localhost).
 */
@SpringBootTest(
        classes = BackendApplication.class,
        properties = {
                "app.repository.type=postgres",
                "app.wallet.allow-test-balance-seed=true"
        }
)
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlWalletSmokeTests {

    private static final String ORIGIN = "https://localhost";
    private static final Instant T0 = Instant.parse("2026-11-29T10:00:00Z");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TaiKhoanRepository taiKhoanRepository;

    @Autowired
    private PhienXacThucRepository phienXacThucRepository;

    @Autowired
    private AnhTinRepository anhTinRepository;

    @Autowired
    private TinDangService tinDangService;

    @Autowired
    private CurrentPermissionAndCsrfService permissionAndCsrfService;

    @Autowired
    private AuthBrowserSessionLifecyclePort sessionLifecyclePort;

    @Autowired
    private AuthSessionCookieConfig cookieConfig;

    @Autowired
    private ViDienTuRepository viDienTuRepository;

    @Autowired
    private GiaoDichViRepository giaoDichViRepository;

    @Autowired
    private GoiDayTinRepository goiDayTinRepository;

    @Autowired
    private LanMuaGoiRepository lanMuaGoiRepository;

    @Autowired
    private KiemTraTinChoGoiPort kiemTraTinChoGoiPort;

    private AnnotationConfigWebApplicationContext mvcContext;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    @Import({
            WebConfig.class,
            WalletPackageExceptionHandler.class,
            AuthSessionSecurityExceptionHandler.class,
            AuthExceptionHandler.class,
            ListingExceptionHandler.class,
            GlobalApiExceptionHandler.class
    })
    static class PgSmokeWebMvcConfig {

        static AuthCsrfAndMeController authCsrfAndMeController;
        static ViDienTuController viDienTuController;
        static QuanLyGoiDayTinController quanLyGoiDayTinController;

        @Bean
        AuthCsrfAndMeController authCsrfAndMeController() {
            return authCsrfAndMeController;
        }

        @Bean
        ViDienTuController viDienTuController() {
            return viDienTuController;
        }

        @Bean
        QuanLyGoiDayTinController quanLyGoiDayTinController() {
            return quanLyGoiDayTinController;
        }
    }

    @BeforeEach
    void setUpMvcWithPostgreSqlRepositories() {
        assertThat(viDienTuRepository).isInstanceOf(PostgreSqlViDienTuRepository.class);
        assertThat(giaoDichViRepository).isInstanceOf(PostgreSqlGiaoDichViRepository.class);
        assertThat(goiDayTinRepository).isInstanceOf(PostgreSqlGoiDayTinRepository.class);
        assertThat(lanMuaGoiRepository).isInstanceOf(PostgreSqlLanMuaGoiRepository.class);
        assertThat(kiemTraTinChoGoiPort).isInstanceOf(PostgreSqlKiemTraTinAdapter.class);

        Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
        ViDienTuApplicationService viDienTuService = new ViDienTuApplicationService(
                permissionAndCsrfService,
                viDienTuRepository,
                giaoDichViRepository,
                fixedClock,
                true
        );
        QuanLyGoiDayTinApplicationService goiDayTinService = new QuanLyGoiDayTinApplicationService(
                permissionAndCsrfService,
                taiKhoanRepository,
                kiemTraTinChoGoiPort,
                viDienTuRepository,
                giaoDichViRepository,
                goiDayTinRepository,
                lanMuaGoiRepository,
                fixedClock
        );

        PgSmokeWebMvcConfig.authCsrfAndMeController = new AuthCsrfAndMeController(permissionAndCsrfService, cookieConfig);
        PgSmokeWebMvcConfig.viDienTuController = new ViDienTuController(viDienTuService, cookieConfig);
        PgSmokeWebMvcConfig.quanLyGoiDayTinController = new QuanLyGoiDayTinController(goiDayTinService, cookieConfig);

        mvcContext = new AnnotationConfigWebApplicationContext();
        mvcContext.setServletContext(new MockServletContext());
        mvcContext.register(PgSmokeWebMvcConfig.class);
        mvcContext.refresh();

        mockMvc = MockMvcBuilders.webAppContextSetup(mvcContext)
                .addFilters(new CsrfAndOriginProtectionFilter(permissionAndCsrfService, cookieConfig))
                .build();
    }

    @AfterEach
    void tearDown() {
        if (mvcContext != null) {
            mvcContext.close();
        }
    }

    @Test
    @DisplayName("PostgreSQL thật (S2-17 Smoke Ví): Toàn trình mở ví, nạp thử 500k, báo giá, mua gói 7 ngày, phát lại Replay jsonb và cộng dồn gói 30 ngày Q16 qua Reverse Proxy headers")
    void smokeViVaGoiDayTinTrenPostgreSqlThat() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        UUID listingId = taoTinDaDuyet(chu, kdv, "pg-smoke-wallet-s217");

        // Bước 1: Xin CSRF token qua GET /api/csrf với header X-Forwarded-Proto/Host của Reverse Proxy
        MvcResult csrfRes = mockMvc.perform(get("/api/csrf")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andReturn();
        String csrfToken = OBJECT_MAPPER.readTree(csrfRes.getResponse().getContentAsString())
                .get("csrfToken").asString();

        // Bước 2: Mở ví GET /api/me/wallet (= 0 VNĐ) -> Nạp thử nghiệm 500.000 VNĐ qua POST /api/me/wallet/seed-test-balance
        mockMvc.perform(get("/api/me/wallet")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(0))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(0));

        mockMvc.perform(post("/api/me/wallet/seed-test-balance")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"soTien\":500000,\"ghiChu\":\"Khởi tạo số dư thử nghiệm trên PostgreSQL 17\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soDuVnd").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay.length()").value(1))
                .andExpect(jsonPath("$.giaoDichGanDay[0].loai").value("khoi_tao_thu_nghiem"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].chieuBienDong").value("cong"))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soTien").value(500000))
                .andExpect(jsonPath("$.giaoDichGanDay[0].soDuSau").value(500000));

        // Bước 3: Báo giá gói đẩy tin trên tin đã duyệt
        mockMvc.perform(get("/api/listings/" + listingId + "/boost-quote")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .cookie(new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tinId").value(listingId.toString()))
                .andExpect(jsonPath("$.duDieuKienMua").value(true))
                .andExpect(jsonPath("$.canXacNhanCongDon").value(false))
                .andExpect(jsonPath("$.soDuHienTaiVnd").value(500000))
                .andExpect(jsonPath("$.cacGoiHoTro.length()").value(2));

        // Bước 4: Mua mới gói 7 ngày (49.000 VNĐ)
        String buy7dBody = "{\"maGoi\":\"GOI_7_NGAY\",\"maYDinh\":\"PG_SMOKE_BUY_7D\",\"dongYCongDon\":false}";
        MvcResult buy7dRes = mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "PG_SMOKE_BUY_7D")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buy7dBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000))
                .andExpect(jsonPath("$.goi.trangThai").value("dang_hoat_dong"))
                .andExpect(jsonPath("$.goi.thoiLuongConLaiGiay").value(7L * 24 * 3600))
                .andReturn();

        JsonNode buy7dJson = OBJECT_MAPPER.readTree(buy7dRes.getResponse().getContentAsString());
        String firstTxId = buy7dJson.get("maGiaoDich").asString();
        String goiId = buy7dJson.get("goi").get("id").asString();

        // Bước 5: Phát lại Replay cùng Idempotency-Key từ cột jsonb ket_qua_json của PostgreSQL
        mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "PG_SMOKE_BUY_7D")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buy7dBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maGiaoDich").value(firstTxId))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(451000))
                .andExpect(jsonPath("$.goi.id").value(goiId));

        // Bước 6: Mua cộng dồn gói 30 ngày (179.000 VNĐ) theo luật Q16 -> nối tiếp hạn lên 37 ngày, số dư còn 272.000 VNĐ
        long expectedStackedSec = (7L + 30L) * 24 * 3600;
        mockMvc.perform(post("/api/listings/" + listingId + "/boost-purchases")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfToken)
                        .header("Idempotency-Key", "PG_SMOKE_STACK_30D")
                        .cookie(
                                new Cookie(cookieConfig.getSessionCookieName(), chu.rawCookie()),
                                new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maGoi\":\"GOI_30_NGAY\",\"maYDinh\":\"PG_SMOKE_STACK_30D\",\"dongYCongDon\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.thanhCong").value(true))
                .andExpect(jsonPath("$.soDuConLaiVnd").value(272000))
                .andExpect(jsonPath("$.goi.id").value(goiId))
                .andExpect(jsonPath("$.goi.thoiLuongConLaiGiay").value(expectedStackedSec));

        // Bước 7: Đối chiếu trực tiếp trên các bảng PostgreSQL (vi_dien_tu, giao_dich_vi, goi_day_tin, lan_mua_goi, su_kien_goi, nhat_ky_kiem_toan)
        Integer soDuDb = jdbcTemplate.queryForObject(
                "SELECT so_du_vnd::integer FROM se214.vi_dien_tu WHERE tai_khoan_id = ?",
                Integer.class,
                chu.taiKhoan().getId()
        );
        assertThat(soDuDb).isEqualTo(272000);

        Integer soGiaoDichDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.giao_dich_vi gd JOIN se214.vi_dien_tu v ON v.id = gd.vi_id WHERE v.tai_khoan_id = ?",
                Integer.class,
                chu.taiKhoan().getId()
        );
        assertThat(soGiaoDichDb).isEqualTo(3);

        Integer soLanMuaDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.lan_mua_goi WHERE goi_id = ?",
                Integer.class,
                UUID.fromString(goiId)
        );
        assertThat(soLanMuaDb).isEqualTo(2);

        List<String> loaiSuKienGoi = jdbcTemplate.queryForList(
                "SELECT loai FROM se214.su_kien_goi WHERE goi_id = ? ORDER BY thoi_diem ASC, id ASC",
                String.class,
                UUID.fromString(goiId)
        );
        assertThat(loaiSuKienGoi).containsExactlyInAnyOrder("mua_moi", "cong_don");

        List<String> hanhDongAudit = jdbcTemplate.queryForList(
                "SELECT hanh_dong FROM se214.nhat_ky_kiem_toan WHERE tin_id = ? AND hanh_dong IN ('mua_goi', 'cong_don_goi')",
                String.class,
                listingId
        );
        assertThat(hanhDongAudit).containsExactlyInAnyOrder("mua_goi", "cong_don_goi");
    }

    private TaiKhoanSession taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID taiKhoanId = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                taiKhoanId,
                UUID.randomUUID(),
                "pg-smoke-" + taiKhoanId + "@example.test",
                "Người thử Smoke PG",
                "0901234567",
                vaiTro,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L,
                "san_sang",
                null,
                T0,
                T0,
                T0
        ));
        String rawCookie = "pg-smoke-sess-" + UUID.randomUUID();
        String hash = sessionLifecyclePort.hashSessionCookie(rawCookie);
        Instant phienTaoLuc = Instant.now();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(),
                taiKhoanId,
                hash,
                0L,
                phienTaoLuc,
                null,
                null,
                UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8),
                "refresh".getBytes(StandardCharsets.UTF_8),
                phienTaoLuc.plusSeconds(3600),
                "v1",
                0L,
                null,
                null,
                false
        ));
        return new TaiKhoanSession(tk, rawCookie);
    }

    private UUID taoTinDaDuyet(TaiKhoanSession chu, TaiKhoanSession kdv, String idempotencyKey) {
        UUID anhId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(anhId, chu.taiKhoan().getId(), anhId + ".jpg", anhId + "-d.jpg", DinhDangAnh.JPEG, 1024);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tieuDe", "Tin công khai Smoke Ví PG " + idempotencyKey);
        payload.put("moTa", "Mô tả chi tiết căn hộ trung tâm quận 1 phục vụ kiểm thử Smoke Ví");
        payload.put("loaiGiaoDich", "ban");
        payload.put("loaiBds", "can_ho");
        payload.put("giaGoc", "2500000000");
        payload.put("donViGia", "vnd_tong");
        payload.put("dienTichM2", "65");
        payload.put("diaChi", "123 Lê Lợi, Quận 1");
        payload.put("khuVuc", "quan_1");
        payload.put("viDo", "10.7769");
        payload.put("kinhDo", "106.7009");
        payload.put("anhIds", List.of(anhId.toString()));
        TinGhiKetQua kq = tinDangService.dangTin(chu.rawCookie(), idempotencyKey, payload);
        jdbcTemplate.update(
                "UPDATE se214.phien_ban_tin SET ket_qua_kiem_duyet = 'da_duyet', nguoi_duyet_id = ?, thoi_diem_quyet_dinh = ? WHERE id = ?",
                kdv.taiKhoan().getId(),
                Timestamp.from(T0),
                kq.phienBanHienTaiId()
        );
        jdbcTemplate.update(
                "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet', phien_ban_da_duyet_id = ? WHERE id = ?",
                kq.phienBanHienTaiId(),
                kq.tinId()
        );
        return kq.tinId();
    }

    @Test
    @DisplayName("Review Điểm 3: Khởi tạo ví dự phòng (createIfAbsent) không ghi đè số dư đã seed trên PostgreSQL")
    void createIfAbsentDoesNotOverwriteExistingFundedWallet() {
        TaiKhoanSession user = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID userId = user.taiKhoan().getId();
        ViDienTuApplicationService walletService = new ViDienTuApplicationService(
                permissionAndCsrfService,
                viDienTuRepository,
                giaoDichViRepository,
                Clock.fixed(T0, ZoneOffset.UTC),
                true
        );

        var seeded = walletService.khoiTaoSoDuThuNhatQuan(
                userId, new java.math.BigDecimal("500000"), "Seed 500k trước khi gọi createIfAbsent");
        var afterCreateIfAbsent = viDienTuRepository.createIfAbsent(userId);
        var fromDb = viDienTuRepository.findByTaiKhoanId(userId).orElseThrow();

        assertThat(afterCreateIfAbsent.id()).isEqualTo(seeded.id());
        assertThat(afterCreateIfAbsent.soDuVnd()).isEqualByComparingTo("500000");
        assertThat(fromDb.id()).isEqualTo(seeded.id());
        assertThat(fromDb.soDuVnd()).isEqualByComparingTo("500000");
    }

    private record TaiKhoanSession(TaiKhoan taiKhoan, String rawCookie) {
    }
}
