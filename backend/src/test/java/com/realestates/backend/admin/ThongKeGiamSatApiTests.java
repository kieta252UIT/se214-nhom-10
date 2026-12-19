package com.realestates.backend.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.admin.application.BoDoApiGanDay;
import com.realestates.backend.admin.application.GiamSatService;
import com.realestates.backend.admin.application.ThongKeService;
import com.realestates.backend.admin.controller.DoApiGanDayFilter;
import com.realestates.backend.admin.controller.ThongKeGiamSatController;
import com.realestates.backend.admin.domain.ThongKeRepository;
import com.realestates.backend.admin.exception.AdminExceptionHandler;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthSessionSecurityExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository.PhienDoiSoat;
import com.realestates.backend.wallet.infrastructure.InMemoryDoiSoatRepository;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S3-11 (UC-19..21) qua HTTP với kho thống kê điều khiển được: gom ngày/tháng, truy vết khác kỳ, kỳ rỗng, 400 khi kỳ
 * sai, header no-store/Vary, trường null của giám sát và khóa JSON khớp đúng schema OpenAPI Sprint 3.
 */
class ThongKeGiamSatApiTests {

    private static final String ORIGIN = "https://localhost";
    private static final String CSRF_SECRET = "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM";
    private static final Instant NOW = Instant.parse("2026-12-19T03:00:00Z");
    private static final ObjectMapper JSON = new ObjectMapper();

    private InMemoryTaiKhoanRepository taiKhoanRepository;
    private InMemoryPhienXacThucRepository phienXacThucRepository;
    private DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycleAdapter;
    private AuthSessionCookieConfig cookieConfig;
    private KhoGia kho;
    private InMemoryDoiSoatRepository doiSoat;
    private InMemoryJobLeaseRepository jobLease;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        taiKhoanRepository = new InMemoryTaiKhoanRepository();
        phienXacThucRepository = new InMemoryPhienXacThucRepository();
        sessionLifecycleAdapter = new DefaultAuthBrowserSessionLifecycleAdapter(CSRF_SECRET, phienXacThucRepository);
        cookieConfig = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookieConfig, "cookieSecure", true);
        ReflectionTestUtils.setField(cookieConfig, "sessionCookieName", AuthSessionCookieConfig.SESSION_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "sessionMaxAgeSeconds", AuthSessionCookieConfig.SESSION_MAX_AGE_SECONDS);
        ReflectionTestUtils.setField(cookieConfig, "csrfCookieName", AuthSessionCookieConfig.CSRF_COOKIE_NAME);
        ReflectionTestUtils.setField(cookieConfig, "sessionPersistent", true);
        CurrentPermissionAndCsrfService permission = new CurrentPermissionAndCsrfService(
                taiKhoanRepository, phienXacThucRepository, sessionLifecycleAdapter, List.of(ORIGIN));
        kho = new KhoGia();
        doiSoat = new InMemoryDoiSoatRepository();
        jobLease = new InMemoryJobLeaseRepository();
        BoDoApiGanDay boDo = new BoDoApiGanDay(Clock.systemUTC());
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ThongKeGiamSatController(new ThongKeService(permission, kho),
                                new GiamSatService(permission, kho, doiSoat, jobLease, boDo,
                                        Clock.fixed(NOW, ZoneOffset.UTC)),
                                cookieConfig),
                        new ApiGia())
                .setControllerAdvice(new AuthSessionSecurityExceptionHandler(), new AuthExceptionHandler(),
                        new AdminExceptionHandler(), new GlobalApiExceptionHandler())
                .addFilters(new DoApiGanDayFilter(boDo), new CsrfAndOriginProtectionFilter(permission, cookieConfig))
                .build();
    }

    @Test
    @DisplayName("TS3-032/034 (logic): gom theo ngày, bồi hoàn trừ đúng kỳ ghi nhận, khác kỳ khi mua ngoài khoảng/khác ngày")
    void doanhThuTheoNgay() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        kho.tongNgay = List.of(
                new ThongKeRepository.TongNgay(LocalDate.parse("2026-12-02"), 179000, 500000),
                new ThongKeRepository.TongNgay(LocalDate.parse("2026-12-07"), 49000, 0));
        UUID buCungThang = UUID.randomUUID(), buThangTruoc = UUID.randomUUID();
        kho.boiHoan = List.of(
                new ThongKeRepository.BoiHoanGoi(buCungThang, UUID.randomUUID(), UUID.randomUUID(),
                        vn("2026-12-02T10:00:00"), vn("2026-12-05T09:00:00"), 79000),
                new ThongKeRepository.BoiHoanGoi(buThangTruoc, UUID.randomUUID(), UUID.randomUUID(),
                        vn("2026-11-20T10:00:00"), vn("2026-12-06T23:59:59"), 20000));

        JsonNode r = doc(lay(admin, "/api/admin/statistics/revenue",
                "tuNgay", "2026-12-01", "denNgay", "2026-12-07", "nhomTheo", "ngay")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(kq -> assertThat(kq.getResponse().getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.COOKIE)));
        assertThat(r.get("tuNgay").asString()).isEqualTo("2026-12-01");
        assertThat(r.get("denNgay").asString()).isEqualTo("2026-12-07");
        assertThat(r.get("tongTienMuaGoiThanhCongVnd").asLong()).isEqualTo(228000);
        assertThat(r.get("tongBoiHoanLienQuanGoiVnd").asLong()).isEqualTo(99000);
        assertThat(r.get("doanhThuSauBoiHoanVnd").asLong()).isEqualTo(129000);
        assertThat(r.get("tongTienNapViVnd").asLong()).isEqualTo(500000);
        JsonNode chuoi = r.get("chuoiTheoKy");
        assertThat(chuoi).hasSize(7);
        assertThat(chuoi.get(0).get("ky").asString()).isEqualTo("2026-12-01");
        assertThat(chuoi.get(1).get("tongTienMuaGoiThanhCongVnd").asLong()).isEqualTo(179000);
        assertThat(chuoi.get(1).get("tongTienNapViVnd").asLong()).isEqualTo(500000);
        assertThat(chuoi.get(4).get("ky").asString()).isEqualTo("2026-12-05");
        assertThat(chuoi.get(4).get("tongBoiHoanLienQuanGoiVnd").asLong()).isEqualTo(79000);
        assertThat(chuoi.get(4).get("doanhThuSauBoiHoanVnd").asLong()).isEqualTo(-79000);
        // 23:59:59 giờ VN ngày 06 vẫn thuộc ngày 06 (không lệch sang UTC).
        assertThat(chuoi.get(5).get("tongBoiHoanLienQuanGoiVnd").asLong()).isEqualTo(20000);
        JsonNode truyVet = r.get("truyVetBoiHoanLienQuanGoi");
        assertThat(truyVet).hasSize(2);
        assertThat(truyVet.get(0).get("giaoDichBoiHoanId").asString()).isEqualTo(buCungThang.toString());
        assertThat(truyVet.get(0).get("khacKyMuaVaBoiHoan").asBoolean()).isTrue(); // mua ngày 02, bù ngày 05
        assertThat(truyVet.get(1).get("khacKyMuaVaBoiHoan").asBoolean()).isTrue();  // mua ngoài khoảng
        assertThat(truyVet.get(1).get("thoiDiemMuaGoc").asString()).isEqualTo("2026-11-20T03:00:00Z");
        khopSchema(r, "ThongKeDoanhThuResponse");
        khopSchema(chuoi.get(0), "ChuoiThongKeDoanhThuItemDto");
        khopSchema(truyVet.get(0), "TruyVetBoiHoanKhacKyDto");

        JsonNode thang = doc(lay(admin, "/api/admin/statistics/revenue",
                "tuNgay", "2026-11-25", "denNgay", "2027-01-03", "nhomTheo", "thang").andExpect(status().isOk()));
        assertThat(thang.get("chuoiTheoKy")).extracting(n -> n.get("ky").asString())
                .containsExactly("2026-11", "2026-12", "2027-01");
        assertThat(thang.get("chuoiTheoKy").get(1).get("doanhThuSauBoiHoanVnd").asLong()).isEqualTo(129000);
        // Theo tháng: mua 02/12 bù 05/12 cùng kỳ; mua 20/11 nằm ngoài khoảng (từ 25/11) nên vẫn khác kỳ.
        assertThat(thang.get("truyVetBoiHoanLienQuanGoi")).extracting(n -> n.get("khacKyMuaVaBoiHoan").asBoolean())
                .containsExactly(false, true);
    }

    @Test
    @DisplayName("Kỳ không có dữ liệu: các số 0, chuỗi đủ kỳ, truy vết rỗng; báo cáo đủ 4 trạng thái")
    void kyRong() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        JsonNode r = doc(lay(admin, "/api/admin/statistics/revenue", "tuNgay", "2026-12-01", "denNgay", "2026-12-19")
                .andExpect(status().isOk()));
        assertThat(List.of(r.get("tongTienMuaGoiThanhCongVnd").asLong(), r.get("tongBoiHoanLienQuanGoiVnd").asLong(),
                r.get("doanhThuSauBoiHoanVnd").asLong(), r.get("tongTienNapViVnd").asLong())).containsOnly(0L);
        assertThat(r.get("chuoiTheoKy")).hasSize(19);
        assertThat(r.get("truyVetBoiHoanLienQuanGoi")).isEmpty();

        JsonNode tin = doc(lay(admin, "/api/admin/statistics/listings", "tuNgay", "2026-12-01", "denNgay", "2026-12-19")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")));
        assertThat(tin.get("soTinMoi").asLong()).isZero();
        assertThat(tin.get("baoCaoTheoTrangThai").properties()).extracting(Map.Entry::getKey)
                .containsExactly("cho_xu_ly", "da_xac_nhan", "da_bac_bo", "da_dong");
        khopSchema(tin, "ThongKeTinVaViPhamResponse");
    }

    @Test
    @DisplayName("Thống kê tin: chuyển nguyên số từ kho, giữ trạng thái báo cáo lạ nếu có")
    void thongKeTin() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        kho.tongTin = new ThongKeRepository.TongTin(12, 7, 3, 2, Map.of("cho_xu_ly", 4L, "da_xac_nhan", 2L));
        lay(admin, "/api/admin/statistics/listings", "tuNgay", "2026-12-01", "denNgay", "2026-12-19")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.soTinMoi").value(12))
                .andExpect(jsonPath("$.soQuyetDinhPheDuyet").value(7))
                .andExpect(jsonPath("$.soQuyetDinhTuChoi").value(3))
                .andExpect(jsonPath("$.soTinViPhamDuyNhat").value(2))
                .andExpect(jsonPath("$.baoCaoTheoTrangThai.cho_xu_ly").value(4))
                .andExpect(jsonPath("$.baoCaoTheoTrangThai.da_bac_bo").value(0));
        assertThat(kho.kyTin).containsExactly(vn("2026-12-01T00:00:00"), vn("2026-12-20T00:00:00"));
    }

    @Test
    @DisplayName("Kỳ sai trả 400 DU_LIEU_KHONG_HOP_LE: thiếu ngày, sai định dạng, đảo ngày, quá 366 ngày, nhomTheo lạ")
    void kySai() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        List<String[]> sai = List.of(
                new String[]{"denNgay", "2026-12-19"},
                new String[]{"tuNgay", "2026-12-01"},
                new String[]{"tuNgay", "01/12/2026", "denNgay", "2026-12-19"},
                new String[]{"tuNgay", "2026-12-19", "denNgay", "2026-12-01"},
                new String[]{"tuNgay", "2025-11-30", "denNgay", "2026-12-01"},
                new String[]{"tuNgay", "2026-12-01", "denNgay", "2026-12-19", "nhomTheo", "tuan"});
        for (String[] thamSo : sai) {
            lay(admin, "/api/admin/statistics/revenue", thamSo)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        }
        lay(admin, "/api/admin/statistics/listings", "tuNgay", "2026-12-19", "denNgay", "2026-12-01")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.truongLoi[0].truong").value("denNgay"));
        // Đủ 366 ngày (tính cả hai đầu) là hợp lệ.
        lay(admin, "/api/admin/statistics/revenue", "tuNgay", "2025-12-02", "denNgay", "2026-12-02")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chuoiTheoKy.length()").value(366));
    }

    @Test
    @DisplayName("Review #84 (4): năm có dấu/hơn 4 chữ số trả 400 trước khi đọc kho; khách vẫn 401")
    void namMoRongTra400() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        for (String url : List.of("/api/admin/statistics/revenue", "/api/admin/statistics/listings")) {
            mockMvc.perform(get(url + "?tuNgay=%2B999999999-12-31&denNgay=%2B999999999-12-31").cookie(admin))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"))
                    .andExpect(jsonPath("$.truongLoi[0].truong").value("tuNgay"));
            mockMvc.perform(get(url + "?tuNgay=%2B999999999-12-31&denNgay=%2B999999999-12-31"))
                    .andExpect(status().isUnauthorized());
            lay(admin, url, "tuNgay", "2026-12-01", "denNgay", "12026-12-01")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.truongLoi[0].truong").value("denNgay"));
        }
        assertThat(kho.soLanDoc).isZero();
    }

    @Test
    @DisplayName("Review #84 (3): ngưỡng 5% so bằng tỷ lệ chưa làm tròn, cần tối thiểu 20 yêu cầu")
    void nguongLoiKhongLamTron() {
        String raw = rawCookie(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        record Ca(int loi, int tong, String trangThai, double hienThi) {
        }
        for (Ca ca : List.of(new Ca(51, 1021, "hoat_dong", 5.0), new Ca(51, 1020, "suy_giam", 5.0),
                new Ca(1, 19, "hoat_dong", 5.26))) {
            BoDoApiGanDay boDo = new BoDoApiGanDay(Clock.systemUTC());
            for (int i = 0; i < ca.tong(); i++) {
                boDo.ghiNhan(BoDoApiGanDay.NhomApi.KHAC, i < ca.loi() ? 500 : 200, 1);
            }
            var r = new GiamSatService(quyen(), kho, doiSoat, jobLease, boDo, Clock.fixed(NOW, ZoneOffset.UTC))
                    .layTongQuan(raw);
            assertThat(r.trangThaiDichVu()).as(ca.loi() + "/" + ca.tong()).isEqualTo(ca.trangThai());
            assertThat(r.tyLeLoiApiPhanTram()).as(ca.loi() + "/" + ca.tong()).isEqualTo(ca.hienThi());
        }
    }

    @Test
    @DisplayName("TS3-035 (HTTP): khách 401, người dùng và KDV 403 KHONG_DU_QUYEN dù tham số sai")
    void phanQuyen() throws Exception {
        for (String url : List.of("/api/admin/statistics/revenue", "/api/admin/statistics/listings",
                "/api/admin/monitoring/overview")) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
            for (VaiTroTaiKhoan vaiTro : List.of(VaiTroTaiKhoan.NGUOI_DUNG, VaiTroTaiKhoan.KIEM_DUYET_VIEN)) {
                mockMvc.perform(get(url).cookie(phien(vaiTro)))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
            }
        }
    }

    @Test
    @DisplayName("Giám sát chưa có dữ liệu: trường null có mặt, tỷ lệ lỗi 0, hoat_dong, chưa có phiên đối soát")
    void giamSatRong() throws Exception {
        JsonNode r = doc(lay(phien(VaiTroTaiKhoan.QUAN_TRI_VIEN), "/api/admin/monitoring/overview")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(kq -> assertThat(kq.getResponse().getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.COOKIE)));
        assertThat(r.get("trangThaiDichVu").asString()).isEqualTo("hoat_dong");
        assertThat(r.get("tyLeLoiApiPhanTram").isNumber()).isTrue();
        assertThat(r.get("tyLeLoiApiPhanTram").asDouble()).isZero();
        for (String truong : List.of("p95TimKiemMs", "p95GoiYMs", "tuoiDiemGoiYPhut", "phienDoiSoatGanNhat")) {
            assertThat(r.has(truong)).as(truong).isTrue();
            assertThat(r.get(truong).isNull()).as(truong).isTrue();
        }
        assertThat(r.get("soJobThatBai24h").asLong()).isZero();
        assertThat(r.get("capNhatLuc").asString()).isEqualTo("2026-12-19T03:00:00Z");
        khopSchema(r, "GiamSatHeThongResponse");
    }

    @Test
    @DisplayName("Giám sát có dữ liệu: phiên đã xong mới nhất, tuổi điểm gợi ý, job lỗi 24h, P95 và tỷ lệ lỗi từ yêu cầu thật")
    void giamSatCoDuLieu() throws Exception {
        Cookie admin = phien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        PhienDoiSoat cu = phienXong(vn("2026-12-17T02:00:00"), "khop_hoan_toan");
        PhienDoiSoat moi = phienXong(vn("2026-12-18T02:00:00"), "co_sai_lech");
        doiSoat.luu(cu, List.of());
        doiSoat.luu(moi, List.of());
        String job = JobTinhDiemGoiYNenService.TEN_JOB;
        String token = jobLease.acquireLeaseToken(job, "thu", Duration.ofMinutes(5), NOW).orElseThrow();
        jobLease.updateLastProcessedAtWithToken(job, token, NOW.minus(Duration.ofSeconds(17 * 60 + 59)));
        jobLease.recordFailure(job, token, NOW.minus(Duration.ofHours(3)));
        kho.soJobDoiSoatThatBai = 2;

        for (int i = 0; i < 19; i++) {
            mockMvc.perform(get("/api/listings")).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/thu-loi")).andExpect(status().isServiceUnavailable());

        JsonNode r = doc(lay(admin, "/api/admin/monitoring/overview").andExpect(status().isOk()));
        assertThat(r.get("phienDoiSoatGanNhat").get("id").asString()).isEqualTo(moi.id().toString());
        assertThat(r.get("phienDoiSoatGanNhat").get("trangThai").asString()).isEqualTo("co_sai_lech");
        khopSchema(r.get("phienDoiSoatGanNhat"), "PhienDoiSoatTomTatResponse");
        assertThat(r.get("tuoiDiemGoiYPhut").asLong()).isEqualTo(17);
        assertThat(r.get("soJobThatBai24h").asLong()).isEqualTo(3);
        assertThat(r.get("trangThaiDichVu").asString()).isEqualTo("suy_giam");
        assertThat(r.get("tyLeLoiApiPhanTram").asDouble()).isEqualTo(5.0); // 1/20; API giám sát không tự đếm
        assertThat(r.get("p95TimKiemMs").isNumber()).isTrue();
        assertThat(r.get("p95TimKiemMs").asDouble()).isGreaterThanOrEqualTo(0.0);
        assertThat(r.get("p95GoiYMs").isNull()).isTrue();

        // Lỗi gợi ý quá 24 giờ thì không tính nữa.
        kho.soJobDoiSoatThatBai = 0;
        InMemoryJobLeaseRepository leaseMoi = new InMemoryJobLeaseRepository();
        String t2 = leaseMoi.acquireLeaseToken(job, "thu", Duration.ofMinutes(5), NOW).orElseThrow();
        leaseMoi.recordFailure(job, t2, NOW.minus(Duration.ofHours(25)));
        assertThat(new GiamSatService(quyen(), kho, doiSoat, leaseMoi, new BoDoApiGanDay(Clock.systemUTC()),
                Clock.fixed(NOW, ZoneOffset.UTC)).layTongQuan(rawCookie(VaiTroTaiKhoan.QUAN_TRI_VIEN)).soJobThatBai24h())
                .isZero();
    }

    // ================================================================== Tiện ích

    private ResultActions lay(Cookie phien, String url, String... thamSo) throws Exception {
        var req = get(url).cookie(phien);
        for (int i = 0; i < thamSo.length; i += 2) {
            req = req.param(thamSo[i], thamSo[i + 1]);
        }
        return mockMvc.perform(req);
    }

    private static JsonNode doc(ResultActions kq) throws Exception {
        return JSON.readTree(kq.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Khóa JSON trả về đúng bằng tập properties của schema và có đủ required. */
    @SuppressWarnings("unchecked")
    private static void khopSchema(JsonNode node, String schema) throws IOException {
        Path yaml = Files.exists(Path.of("docs/sprint-3/openapi-sprint-3.yaml"))
                ? Path.of("docs/sprint-3/openapi-sprint-3.yaml") : Path.of("../docs/sprint-3/openapi-sprint-3.yaml");
        Map<String, Object> openApi = new Yaml().load(Files.readString(yaml, StandardCharsets.UTF_8));
        Map<String, Object> s = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                openApi.get("components")).get("schemas")).get(schema);
        Set<String> khoa = new LinkedHashSet<>();
        node.properties().forEach(e -> khoa.add(e.getKey()));
        assertThat(khoa).as(schema).containsExactlyInAnyOrderElementsOf(((Map<String, Object>) s.get("properties")).keySet());
        assertThat(khoa).as(schema).containsAll((List<String>) s.getOrDefault("required", List.of()));
    }

    private PhienDoiSoat phienXong(Instant taoLuc, String trangThai) {
        Instant tu = taoLuc.minus(Duration.ofHours(26));
        return new PhienDoiSoat(UUID.randomUUID(), DoiSoatRepository.TU_DONG, null, null, null, tu, tu.plus(Duration.ofDays(1)),
                null, "NGUON_MO_PHONG", true, "da_xong", taoLuc, trangThai, "SAN_SANG", null, "checksum", 0L, 0L, 0L, 0L,
                0L, 0L, 0L, taoLuc, taoLuc, null, null, 0);
    }

    private CurrentPermissionAndCsrfService quyen() {
        return new CurrentPermissionAndCsrfService(taiKhoanRepository, phienXacThucRepository, sessionLifecycleAdapter,
                List.of(ORIGIN));
    }

    private Cookie phien(VaiTroTaiKhoan vaiTro) {
        return new Cookie(cookieConfig.getSessionCookieName(), rawCookie(vaiTro));
    }

    private String rawCookie(VaiTroTaiKhoan vaiTro) {
        Instant t0 = Instant.now();
        UUID id = UUID.randomUUID();
        taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "tk-" + id + "@example.test", "Người thử", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, t0, t0, t0));
        String raw = "sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), id, sessionLifecycleAdapter.hashSessionCookie(raw), 0L, t0, null, null,
                UUID.randomUUID(), "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                t0.plusSeconds(3600), "v1", 0L, null, null, false));
        return raw;
    }

    private static Instant vn(String localDateTime) {
        return OffsetDateTime.parse(localDateTime + "+07:00").toInstant();
    }

    /** Kho thống kê điều khiển được; ghi lại kỳ được hỏi. */
    private static final class KhoGia implements ThongKeRepository {
        List<TongNgay> tongNgay = List.of();
        List<BoiHoanGoi> boiHoan = List.of();
        TongTin tongTin = new TongTin(0, 0, 0, 0, Map.of());
        long soJobDoiSoatThatBai;
        int soLanDoc;
        final List<Instant> kyTin = new ArrayList<>();

        @Override
        public DuLieuDoanhThu docDoanhThu(Instant tuLuc, Instant denLuc) {
            soLanDoc++;
            return new DuLieuDoanhThu(tongNgay, boiHoan);
        }

        @Override
        public TongTin tongTinVaViPham(Instant tuLuc, Instant denLuc) {
            soLanDoc++;
            kyTin.add(tuLuc);
            kyTin.add(denLuc);
            return tongTin;
        }

        @Override
        public long demJobDoiSoatThatBai(Instant tuLuc) {
            assertThat(tuLuc).isEqualTo(NOW.minus(Duration.ofHours(24)));
            return soJobDoiSoatThatBai;
        }
    }

    /** API giả để bộ đo ghi nhận yêu cầu tìm kiếm thành công và một phản hồi 5xx. */
    @RestController
    static class ApiGia {
        @GetMapping("/api/listings")
        ResponseEntity<String> timKiem() {
            return ResponseEntity.ok("{}");
        }

        @GetMapping("/api/thu-loi")
        ResponseEntity<String> loi() {
            return ResponseEntity.status(503).body("{}");
        }
    }
}
