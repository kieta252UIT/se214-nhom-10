package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.admin.application.GiamSatService;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.InvalidCsrfException;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository.PhienDoiSoat;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S3-12: Kiểm thử HTTP đầu-cuối trên PostgreSQL thật cho đối soát (AC-13.1..13.2) và thống kê/giám sát (AC-10.1..10.3)
 * bằng SQL Oracle độc lập viết trực tiếp trên bảng gốc.
 * Truy vết TSP-S3: TS3-028..TS3-036.
 * Dùng năm 2025 cho đối soát và năm 2034 cho thống kê để không trùng dữ liệu với các lớp kiểm thử khác.
 */
@SpringBootTest(properties = {
        "app.repository.type=postgres",
        "app.security.allowed-origins=https://localhost",
        "app.payment.mode=mo_phong",
        "app.payment.webhook-secret=s3-12-oracle-simulator-secret"
})
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlS312OracleHttpTests {

    private static final String ORIGIN = "https://localhost";

    @TempDir
    static Path thuMucTam;

    @DynamicPropertySource
    static void cauHinhCong(DynamicPropertyRegistry registry) {
        registry.add("app.payment.simulator-store-path", () -> thuMucTam.resolve("s3-12-cong.json").toString());
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate db;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AuthBrowserSessionLifecyclePort sessionLifecycle;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private CongThanhToanMoPhongAdapter cong;
    @Autowired private DoiSoatRepository doiSoatRepository;

    @Test
    @DisplayName("TS3-028..031 (HTTP + SQL Oracle): đối soát kỳ, mốc chốt, thiếu nguồn, đủ sai lệch cổng-ví, CSV [MÔ PHỎNG], chạy lại không sửa tiền")
    void doiSoatQuaHttpKhopSqlOracle() throws Exception {
        Phien admin = taoPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chuNgoaiKy = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        UUID viNgoaiKy = taoVi(chuNgoaiKy.id());

        Instant tu = vn("2025-05-10T00:00:00");
        Instant den = vn("2025-05-11T00:00:00");
        Instant truocKy = vn("2025-05-09T23:59:59");
        Instant trongKy = vn("2025-05-10T10:00:00");
        Instant sauKy = vn("2025-05-11T00:00:00");
        String body = "{\"tuNgay\":\"2025-05-10\",\"denNgay\":\"2025-05-10\",\"ghiChu\":\"S3-12 đối soát\"}";

        // Chụp mốc nền cùng kỳ trước khi seed các ví mới để đối chiếu phần tăng độc lập với các ví từ test khác.
        cong.xoaDuLieuMoPhong();
        cong.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.SAN_SANG, null);
        cong.xacNhanDuLieuDayDuTuMoc(tu);
        JsonNode phienTruoc = docJson(postAdmin(admin, "/api/admin/reconciliations/run",
                "s312-ds-base-" + UUID.randomUUID(), body).andExpect(status().isCreated()));
        long dauKyTruoc = phienTruoc.get("tongSoDuDauKyVnd").asLong();
        long napTruoc = phienTruoc.get("tongNapTrongKyVnd").asLong();
        long hoanTruoc = phienTruoc.get("tongHoanTrongKyVnd").asLong();
        long dieuChinhTruoc = phienTruoc.get("tongDieuChinhRongVnd").asLong();
        long muaGoiTruoc = phienTruoc.get("tongMuaGoiTrongKyVnd").asLong();
        long cuoiKyTruoc = phienTruoc.get("tongSoDuCuoiKyVnd").asLong();

        // 1) Khoản thu cổng 200.000 không có bút toán ví -> CONG_THU_CHUA_CONG_VI.
        BangChungThuTienCong bcChuaCong = ghiKhoanThuCong(chu.id(), "S312-NAP-MISS-" + UUID.randomUUID(), 200_000, trongKy);
        // 2) Khoản thu cổng 150.000 nhưng ví ghi 200.000 cùng mã thu -> LECH_SO_TIEN.
        BangChungThuTienCong bcLechTien = ghiKhoanThuCong(chu.id(), "S312-NAP-AMT-" + UUID.randomUUID(), 150_000, trongKy);

        ghiButToan(vi, "khoi_tao_thu_nghiem", "cong", 1_000_000, truocKy, null, "thanh_cong");
        ghiButToan(vi, "nap_tien", "cong", 200_000, trongKy, bcLechTien.maThuTienCong(), "thanh_cong");
        // 3) Ví có bút toán nạp nhưng cổng không có -> VI_CONG_KHONG_CO_CONG.
        ghiButToan(vi, "nap_tien", "cong", 40_000, trongKy, "S312-VI-EXTRA-" + UUID.randomUUID(), "thanh_cong");
        ghiButToan(vi, "hoan_tien", "cong", 50_000, trongKy, null, "thanh_cong");
        ghiButToan(vi, "dieu_chinh", "cong", 30_000, trongKy, null, "thanh_cong");
        ghiButToan(vi, "dieu_chinh", "tru", 10_000, trongKy, null, "thanh_cong");
        UUID mua = ghiButToan(vi, "mua_goi", "tru", 49_000, trongKy, null, "thanh_cong");
        ghiLanMuaGoi(chu.id(), mua, 49_000, "30 days", 2_592_000L); // 4) LECH_THOI_LUONG_GOI (49k chỉ cấp 7 ngày).
        // Đặt bút toán sau kỳ trên ví riêng để ví chính không có giao dịch sau kỳ, giúp kiểm tra LECH_SO_DU_KY với so_du_vnd.
        ghiButToan(viNgoaiKy, "nap_tien", "cong", 90_000, sauKy, "S312-NAP-OUT-" + UUID.randomUUID(), "thanh_cong");
        dongBoSoDu(viNgoaiKy);
        dongBoSoDu(vi);
        // 5) Cố tình làm lệch số dư ví hiện tại +1 VNĐ -> LECH_SO_DU_KY (được khôi phục lại trong finally).
        db.update("UPDATE se214.vi_dien_tu SET so_du_vnd = so_du_vnd + 1 WHERE id = ?", vi);
        long soDuTruoc = soDu(vi);
        int soButToanTruoc = soButToan(vi);

        try {
            String khoaDs = "s312-ds-" + UUID.randomUUID();
            String khoaThieu = "s312-ds-thieu-" + UUID.randomUUID();
            JsonNode phien1 = docJson(postAdmin(admin, "/api/admin/reconciliations/run", khoaDs, body)
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")));
            UUID phien1Id = UUID.fromString(phien1.get("id").asString());

            assertThat(phien1.get("loaiChay").asString()).isEqualTo("thu_cong");
            assertThat(phien1.get("trangThai").asString()).isEqualTo("co_sai_lech");
            assertThat(phien1.get("mocChot").asString()).isNotBlank();
            assertThat(phien1.get("tongThuCongVnd").asLong()).isEqualTo(350_000L);

            // Đối chiếu phần tăng do fixture (vi, viNgoaiKy mở sổ = 0) với SQL Oracle độc lập trực tiếp trên se214.giao_dich_vi.
            long[] oracle = oracleDoiSoatCuaVi(vi, viNgoaiKy, tu, den);
            long dauKy = phien1.get("tongSoDuDauKyVnd").asLong();
            long nap = phien1.get("tongNapTrongKyVnd").asLong();
            long hoan = phien1.get("tongHoanTrongKyVnd").asLong();
            long dieuChinh = phien1.get("tongDieuChinhRongVnd").asLong();
            long muaGoi = phien1.get("tongMuaGoiTrongKyVnd").asLong();
            long cuoiKy = phien1.get("tongSoDuCuoiKyVnd").asLong();
            assertThat(new long[]{
                    dauKy - dauKyTruoc,
                    nap - napTruoc,
                    hoan - hoanTruoc,
                    dieuChinh - dieuChinhTruoc,
                    muaGoi - muaGoiTruoc,
                    cuoiKy - cuoiKyTruoc
            }).containsExactly(oracle)
                    .containsExactly(1_000_000L, 240_000L, 50_000L, 20_000L, 49_000L, 1_261_000L);
            assertThat(dauKy + nap + hoan + dieuChinh - muaGoi).isEqualTo(cuoiKy);

            List<String> loaiLoi = phien1.get("danhSachSaiLech").valueStream()
                    .map(n -> n.get("loaiSaiLech").asString())
                    .toList();
            assertThat(loaiLoi).contains(
                    "CONG_THU_CHUA_CONG_VI",
                    "VI_CONG_KHONG_CO_CONG",
                    "LECH_SO_TIEN",
                    "LECH_SO_DU_KY",
                    "LECH_THOI_LUONG_GOI"
            );

            // Replay cùng khóa trả 200 cùng ID; khác nội dung trả 409; xuất JSON/CSV có dòng dữ liệu và nhãn [MÔ PHỎNG].
            JsonNode replay = docJson(postAdmin(admin, "/api/admin/reconciliations/run", khoaDs, body)
                    .andExpect(status().isOk()));
            assertThat(replay.get("id").asString()).isEqualTo(phien1Id.toString());
            postAdmin(admin, "/api/admin/reconciliations/run", khoaDs,
                    "{\"tuNgay\":\"2025-05-09\",\"denNgay\":\"2025-05-10\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));

            mvc.perform(getAdmin(admin, "/api/admin/reconciliations/" + phien1Id + "/export"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.nhanMoPhong").value("[MÔ PHỎNG]"));
            String csv = mvc.perform(getAdmin(admin, "/api/admin/reconciliations/" + phien1Id + "/export")
                            .param("format", "csv"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(csv)
                    .startsWith("ma_thu_tien_cong,")
                    .contains("[MÔ PHỎNG]", bcChuaCong.maThuTienCong(), bcLechTien.maThuTienCong());

            // TS3-030: Thiếu nguồn cổng bắt buộc co_sai_lech kèm lý do.
            cong.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.THIEU_NGUON, "[MÔ PHỎNG] Cổng mất sao kê");
            JsonNode phienThieu = docJson(postAdmin(admin, "/api/admin/reconciliations/run", khoaThieu, body)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.trangThai").value("co_sai_lech"))
                    .andExpect(jsonPath("$.trangThaiNguonCong").value("THIEU_NGUON"))
                    .andExpect(jsonPath("$.lyDoThieuNguon").value("[MÔ PHỎNG] Cổng mất sao kê")));
            assertThat(phienThieu.get("danhSachSaiLech").valueStream()
                    .map(n -> n.get("loaiSaiLech").asString())
                    .toList()).contains("THIEU_NGUON_CONG");

            // TS3-031: Chạy lại đối soát không tự sửa số dư ví và không thêm bút toán.
            assertThat(soDu(vi)).isEqualTo(soDuTruoc);
            assertThat(soButToan(vi)).isEqualTo(soButToanTruoc);
        } finally {
            // Khôi phục số dư ví và trạng thái cổng mô phỏng để không ảnh hưởng test đối soát chạy sau.
            dongBoSoDu(vi);
            cong.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.SAN_SANG, null);
            cong.xoaDuLieuMoPhong();
        }
        assertThat(soDu(vi)).isEqualTo(tongSoVi(vi));
    }

    @Test
    @DisplayName("TS3-032..034 (HTTP + SQL Oracle): 3 số doanh thu, nạp tách riêng, bồi hoàn khác kỳ khớp SQL Oracle")
    void thongKeDoanhThuQuaHttpKhopSqlOracle() throws Exception {
        Phien admin = taoPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());

        try {
            ghiButToan(vi, "khoi_tao_thu_nghiem", "cong", 500_000, vn("2034-03-01T08:00:00"), null, "thanh_cong");
            UUID nap = ghiButToan(vi, "nap_tien", "cong", 500_000, vn("2034-03-10T09:00:00"), null, "thanh_cong");
            UUID muaT1 = ghiButToan(vi, "mua_goi", "tru", 179_000, vn("2034-03-10T10:00:00"), null, "thanh_cong");
            ghiLanMuaGoi(chu.id(), muaT1, 179_000, "30 days", 2_592_000L);
            lienKetBoiHoan(ghiButToan(vi, "dieu_chinh", "cong", 79_000, vn("2034-03-12T10:00:00"), muaT1, "thanh_cong"),
                    vi, admin.id(), "dieu_chinh", true, muaT1, null);
            // Hoàn tiền nạp ví & điều chỉnh không gắn gói: không được trừ nhầm doanh thu gói.
            ghiButToan(vi, "hoan_tien", "cong", 100_000, vn("2034-03-12T11:00:00"), nap, "thanh_cong");
            lienKetBoiHoan(ghiButToan(vi, "dieu_chinh", "cong", 50_000, vn("2034-03-13T11:00:00"), null, "thanh_cong"),
                    vi, admin.id(), "dieu_chinh", false, null, null);
            // Giao dịch thất bại không tính; biên cuối tháng VN.
            ghiButToan(vi, "nap_tien", "cong", 20_000, vn("2034-03-15T09:00:00"), null, "that_bai");
            ghiButToan(vi, "nap_tien", "cong", 10_000, vn("2034-03-31T23:59:59"), null, "thanh_cong");
            ghiButToan(vi, "nap_tien", "cong", 70_000, vn("2034-04-01T00:00:00"), null, "thanh_cong");

            // TS3-034: Mua ở tháng 4, bồi hoàn ở tháng 5.
            Instant lucMuaT4 = vn("2034-04-28T21:00:00");
            Instant lucBuT5 = vn("2034-05-03T09:00:00");
            UUID muaT4 = ghiButToan(vi, "mua_goi", "tru", 179_000, lucMuaT4, null, "thanh_cong");
            UUID lanMuaT4 = ghiLanMuaGoi(chu.id(), muaT4, 179_000, "30 days", 2_592_000L);
            UUID kn = ghiKhieuNaiChapThuan(chu.id(), vi, muaT4, admin.id(), lucBuT5);
            lienKetBoiHoan(ghiButToan(vi, "hoan_tien", "cong", 60_000, lucBuT5, muaT4, "thanh_cong"),
                    vi, admin.id(), "boi_hoan", true, muaT4, kn);
            dongBoSoDu(vi);
            long soDuTruoc = soDu(vi);
            int soButToanTruoc = soButToan(vi);

            JsonNode t3 = docJson(mvc.perform(getAdmin(admin, "/api/admin/statistics/revenue")
                            .param("tuNgay", "2034-03-01").param("denNgay", "2034-03-31").param("nhomTheo", "ngay"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")));
            long[] oracleT3 = oracleDoanhThu(LocalDate.parse("2034-03-01"), LocalDate.parse("2034-03-31"));
            assertThat(new long[]{
                    t3.get("tongTienMuaGoiThanhCongVnd").asLong(),
                    t3.get("tongBoiHoanLienQuanGoiVnd").asLong(),
                    t3.get("doanhThuSauBoiHoanVnd").asLong(),
                    t3.get("tongTienNapViVnd").asLong()
            }).containsExactly(oracleT3).containsExactly(179_000L, 79_000L, 100_000L, 510_000L);

            JsonNode t5 = docJson(mvc.perform(getAdmin(admin, "/api/admin/statistics/revenue")
                            .param("tuNgay", "2034-05-01").param("denNgay", "2034-05-31").param("nhomTheo", "thang"))
                    .andExpect(status().isOk()));
            long[] oracleT5 = oracleDoanhThu(LocalDate.parse("2034-05-01"), LocalDate.parse("2034-05-31"));
            assertThat(new long[]{
                    t5.get("tongTienMuaGoiThanhCongVnd").asLong(),
                    t5.get("tongBoiHoanLienQuanGoiVnd").asLong(),
                    t5.get("doanhThuSauBoiHoanVnd").asLong(),
                    t5.get("tongTienNapViVnd").asLong()
            }).containsExactly(oracleT5).containsExactly(0L, 60_000L, -60_000L, 0L);

            JsonNode truyVet = t5.get("truyVetBoiHoanLienQuanGoi");
            assertThat(truyVet).hasSize(1);
            assertThat(truyVet.get(0).get("lanMuaGocId").asString()).isEqualTo(lanMuaT4.toString());
            assertThat(truyVet.get(0).get("khacKyMuaVaBoiHoan").asBoolean()).isTrue();

            assertThat(soDu(vi)).isEqualTo(soDuTruoc);
            assertThat(soButToan(vi)).isEqualTo(soButToanTruoc);
        } finally {
            xoaDuLieuDoanhThuFixture(vi, chu.id());
        }
    }

    @Test
    @DisplayName("TS3-035 & TS3-036 (HTTP + SQL Oracle): tin vi phạm duy nhất, giám sát khớp Oracle; Guest 401, User/KDV 403 trên đủ endpoint")
    void tinViPhamGiamSatVaPhanQuyen() throws Exception {
        Phien admin = taoPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien user = taoPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien kdv = taoPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);

        UUID[] tin1 = taoTin(user.id(), vn("2034-06-05T08:00:00"));
        UUID[] tin2 = taoTin(user.id(), vn("2034-06-15T23:59:59"));
        try {
            // su_kien_vi_pham có UNIQUE(tin_id): tin1 trong kỳ (2034-06), tin2 ngoài kỳ (2034-05).
            ghiViPham(tin1, user.id(), vn("2034-06-06T08:00:00"));
            ghiViPham(tin2, user.id(), vn("2034-05-20T08:00:00"));
            ghiNhatKyTin(kdv.id(), tin1, "phe_duyet", vn("2034-06-06T09:00:00"));
            ghiNhatKyTin(kdv.id(), tin2, "tu_choi", vn("2034-06-16T09:00:00"));
            ghiBaoCao(admin.id(), tin1, "cho_xu_ly", null, vn("2034-06-08T08:00:00"));
            ghiBaoCao(admin.id(), tin2, "da_bac_bo", kdv.id(), vn("2034-06-17T08:00:00"));

            LocalDate tu = LocalDate.parse("2034-06-01"), den = LocalDate.parse("2034-06-30");
            JsonNode tkTin = docJson(mvc.perform(getAdmin(admin, "/api/admin/statistics/listings")
                            .param("tuNgay", "2034-06-01").param("denNgay", "2034-06-30"))
                    .andExpect(status().isOk()));
            assertThat(tkTin.get("soTinMoi").asLong()).isEqualTo(dem(
                    "SELECT count(*) FROM se214.tin_bat_dong_san WHERE " + ngayVn("ngay_dang"), tu, den));
            assertThat(tkTin.get("soQuyetDinhPheDuyet").asLong()).isEqualTo(dem(
                    "SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong = 'phe_duyet' AND " + ngayVn("thoi_diem"), tu, den));
            assertThat(tkTin.get("soQuyetDinhTuChoi").asLong()).isEqualTo(dem(
                    "SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong = 'tu_choi' AND " + ngayVn("thoi_diem"), tu, den));
            // su_kien_vi_pham đã có ràng buộc UNIQUE(tin_id) theo BR-05; kiểm tra đếm đúng tin vi phạm trong kỳ (loại trừ tin2 ngoài kỳ).
            assertThat(tkTin.get("soTinViPhamDuyNhat").asLong()).isEqualTo(1L).isEqualTo(dem(
                    "SELECT count(*) FROM se214.su_kien_vi_pham WHERE " + ngayVn("thoi_diem"), tu, den));
            JsonNode baoCaoNode = tkTin.get("baoCaoTheoTrangThai");
            for (String trangThai : List.of("cho_xu_ly", "da_xac_nhan", "da_bac_bo", "da_dong")) {
                assertThat(baoCaoNode.get(trangThai).asLong()).isEqualTo(dem(
                        "SELECT count(*) FROM se214.bao_cao_vi_pham WHERE trang_thai = ? AND " + ngayVn("gui_luc"),
                        trangThai, tu, den));
            }
            assertThat(baoCaoNode.get("cho_xu_ly").asLong()).isGreaterThanOrEqualTo(1L);
            assertThat(baoCaoNode.get("da_bac_bo").asLong()).isGreaterThanOrEqualTo(1L);
        } finally {
            xoaDuLieuTinFixture(tin1[0], tin2[0]);
        }

        // TS3-036 (monitoring): đối chiếu GET /api/admin/monitoring/overview với SQL Oracle trước và sau khi chèn 1 job đối soát thất bại trong 24h.
        JsonNode giamSatTruoc = docJson(mvc.perform(getAdmin(admin, "/api/admin/monitoring/overview"))
                .andExpect(status().isOk()));
        long thatBaiTruoc = giamSatTruoc.get("soJobThatBai24h").asLong();
        assertThat(thatBaiTruoc).isEqualTo(oracleJobThatBai24h(Instant.parse(giamSatTruoc.get("capNhatLuc").asString())));

        UUID phienThatBaiId = UUID.randomUUID();
        Instant lucLoi = Instant.now().truncatedTo(ChronoUnit.MICROS).minusSeconds(60);
        Instant kyLoi = vn("2034-07-01T00:00:00");
        doiSoatRepository.luu(new PhienDoiSoat(phienThatBaiId, DoiSoatRepository.TU_DONG, null, null, null,
                kyLoi, kyLoi.plus(Duration.ofDays(1)), "Lỗi: thử giám sát S3-12", "KHONG_KHA_DUNG", false,
                "that_bai", null, null, null, null, null, null, null, null, null, null, null, null,
                lucLoi, lucLoi, null, null, 0), List.of());
        try {
            JsonNode giamSatSau = docJson(mvc.perform(getAdmin(admin, "/api/admin/monitoring/overview"))
                    .andExpect(status().isOk()));
            Instant mocSau = Instant.parse(giamSatSau.get("capNhatLuc").asString());
            assertThat(giamSatSau.get("soJobThatBai24h").asLong())
                    .isEqualTo(thatBaiTruoc + 1)
                    .isEqualTo(oracleJobThatBai24h(mocSau));
            assertThat(giamSatSau.get("trangThaiDichVu").asString()).isEqualTo(GiamSatService.SUY_GIAM);
            List<UUID> ganNhat = db.queryForList("SELECT id FROM se214.phien_doi_soat"
                    + " WHERE trang_thai_xu_ly = 'da_xong' ORDER BY tao_luc DESC, id LIMIT 1", UUID.class);
            if (ganNhat.isEmpty()) {
                assertThat(giamSatSau.get("phienDoiSoatGanNhat").isNull()).isTrue();
            } else {
                assertThat(giamSatSau.get("phienDoiSoatGanNhat").get("id").asString())
                        .isEqualTo(ganNhat.get(0).toString());
            }
        } finally {
            db.update("DELETE FROM se214.phien_doi_soat WHERE id = ?", phienThatBaiId);
        }

        // TS3-035: Guest GET -> 401; Guest POST thiếu CSRF -> 403 CSRF_KHONG_HOP_LE; User & KDV -> 403 KHONG_DU_QUYEN trên đủ 7 endpoint.
        UUID phienId = UUID.randomUUID();
        List<String> getEndpoints = List.of(
                "/api/admin/statistics/revenue?tuNgay=2034-03-01&denNgay=2034-03-31",
                "/api/admin/statistics/listings?tuNgay=2034-03-01&denNgay=2034-03-31",
                "/api/admin/monitoring/overview",
                "/api/admin/reconciliations",
                "/api/admin/reconciliations/" + phienId,
                "/api/admin/reconciliations/" + phienId + "/export"
        );
        for (String url : getEndpoints) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(getAdmin(user, url))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
            mvc.perform(getAdmin(kdv, url))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        }
        String bodyDs = "{\"tuNgay\":\"2025-05-10\",\"denNgay\":\"2025-05-10\"}";
        // POST không có phiên & CSRF bị CsrfAndOriginProtectionFilter chặn với 403 CSRF_KHONG_HOP_LE.
        mvc.perform(post("/api/admin/reconciliations/run")
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyDs))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value(InvalidCsrfException.MA_LOI));
        postAdmin(user, "/api/admin/reconciliations/run", "s312-u-403", bodyDs)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        postAdmin(kdv, "/api/admin/reconciliations/run", "s312-k-403", bodyDs)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
    }

    // ================================================================== SQL Oracle độc lập

    /** SQL Oracle độc lập cho các ví fixture (đều mở sổ bằng 0), không dùng thứ tự UUID để suy luận ví khác. */
    private long[] oracleDoiSoatCuaVi(UUID vi1, UUID vi2, Instant tu, Instant den) {
        Timestamp tsTu = Timestamp.from(tu);
        Timestamp tsDen = Timestamp.from(den);
        Map<String, Object> o = db.queryForMap("""
                SELECT
                  COALESCE(SUM(CASE WHEN thoi_diem_ghi_nhan < ?
                    THEN (CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END) ELSE 0 END), 0) AS dau_ky,
                  COALESCE(SUM(so_tien) FILTER (WHERE thoi_diem_ghi_nhan >= ? AND thoi_diem_ghi_nhan < ?
                    AND loai = 'nap_tien' AND chieu_bien_dong = 'cong'), 0) AS nap,
                  COALESCE(SUM(so_tien) FILTER (WHERE thoi_diem_ghi_nhan >= ? AND thoi_diem_ghi_nhan < ?
                    AND loai IN ('hoan_tien', 'boi_hoan') AND chieu_bien_dong = 'cong'), 0) AS hoan,
                  COALESCE(SUM(CASE WHEN thoi_diem_ghi_nhan >= ? AND thoi_diem_ghi_nhan < ? AND loai = 'dieu_chinh'
                    THEN (CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END) ELSE 0 END), 0) AS dieu_chinh,
                  COALESCE(SUM(so_tien) FILTER (WHERE thoi_diem_ghi_nhan >= ? AND thoi_diem_ghi_nhan < ?
                    AND loai = 'mua_goi' AND chieu_bien_dong = 'tru'), 0) AS mua_goi,
                  COALESCE(SUM(CASE WHEN thoi_diem_ghi_nhan < ?
                    THEN (CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END) ELSE 0 END), 0) AS cuoi_ky
                FROM se214.giao_dich_vi
                WHERE trang_thai = 'thanh_cong' AND vi_id IN (?, ?)
                """, tsTu, tsTu, tsDen, tsTu, tsDen, tsTu, tsDen, tsTu, tsDen, tsDen, vi1, vi2);
        return new long[]{
                ((Number) o.get("dau_ky")).longValue(),
                ((Number) o.get("nap")).longValue(),
                ((Number) o.get("hoan")).longValue(),
                ((Number) o.get("dieu_chinh")).longValue(),
                ((Number) o.get("mua_goi")).longValue(),
                ((Number) o.get("cuoi_ky")).longValue()
        };
    }

    private long[] oracleDoanhThu(LocalDate tu, LocalDate den) {
        Map<String, Object> o = db.queryForMap("""
                SELECT
                  COALESCE(SUM(g.so_tien) FILTER (WHERE g.loai = 'mua_goi'
                      AND g.id IN (SELECT giao_dich_vi_id FROM se214.lan_mua_goi)), 0) AS mua,
                  COALESCE(SUM(g.so_tien) FILTER (WHERE g.chieu_bien_dong = 'cong' AND EXISTS (
                      SELECT 1 FROM se214.boi_hoan_dieu_chinh_vi b
                      WHERE b.giao_dich_vi_id = g.id AND b.la_bu_thiet_hai
                        AND b.giao_dich_goc_id IN (SELECT giao_dich_vi_id FROM se214.lan_mua_goi))), 0) AS bu,
                  COALESCE(SUM(g.so_tien) FILTER (WHERE g.loai = 'nap_tien'), 0) AS nap
                FROM se214.giao_dich_vi g
                WHERE g.trang_thai = 'thanh_cong'
                  AND (g.thoi_diem_ghi_nhan AT TIME ZONE 'Asia/Ho_Chi_Minh')::date BETWEEN ? AND ?
                """, tu, den);
        long mua = ((Number) o.get("mua")).longValue(), bu = ((Number) o.get("bu")).longValue();
        return new long[]{mua, bu, mua - bu, ((Number) o.get("nap")).longValue()};
    }

    private static String ngayVn(String cot) {
        return "(" + cot + " AT TIME ZONE 'Asia/Ho_Chi_Minh')::date BETWEEN ? AND ?";
    }

    private long dem(String sql, Object... thamSo) {
        Long so = db.queryForObject(sql, Long.class, thamSo);
        return so == null ? 0 : so;
    }

    private long oracleJobThatBai24h(Instant moc) {
        Timestamp motNgayTruoc = Timestamp.from(moc.minus(Duration.ofHours(24)));
        long doiSoatLoi = dem("""
                SELECT count(*) FROM se214.phien_doi_soat
                WHERE loai_chay = 'tu_dong_02h' AND trang_thai_xu_ly = 'that_bai' AND hoan_tat_luc >= ?
                """, motNgayTruoc);
        long goiYLoi = dem("""
                SELECT count(*) FROM se214.job_lease
                WHERE job_name = ? AND last_failed_at IS NOT NULL AND last_failed_at >= ?
                """, JobTinhDiemGoiYNenService.TEN_JOB, motNgayTruoc);
        return doiSoatLoi + (goiYLoi > 0 ? 1L : 0L);
    }

    private BangChungThuTienCong ghiKhoanThuCong(UUID taiKhoanId, String maYeuCauNap, long soTienVnd, Instant lucThu) {
        cong.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                maYeuCauNap,
                "s312-yd-" + maYeuCauNap,
                taiKhoanId,
                BigDecimal.valueOf(soTienVnd),
                "VND",
                lucThu.minusSeconds(300),
                lucThu.plusSeconds(300),
                "Nạp thử S3-12",
                ORIGIN + "/vi"
        ));
        return cong.ghiNhanThuTienDocLapKhongGuiCallback(maYeuCauNap, lucThu, "S3-12 khoản thu cổng độc lập");
    }

    private long tongSoVi(UUID vi) {
        return dem("""
                SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END), 0)
                FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong'
                """, vi);
    }

    private void xoaDuLieuDoanhThuFixture(UUID vi, UUID chuId) {
        new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource())).executeWithoutResult(s -> {
            db.update("DELETE FROM se214.boi_hoan_dieu_chinh_vi WHERE vi_id = ?", vi);
            db.update("DELETE FROM se214.khieu_nai_giao_dich WHERE vi_id = ?", vi);
            db.update("DELETE FROM se214.lan_mua_goi WHERE giao_dich_vi_id IN (SELECT id FROM se214.giao_dich_vi WHERE vi_id = ?)", vi);
            db.update("DELETE FROM se214.goi_day_tin WHERE tin_id IN (SELECT id FROM se214.tin_bat_dong_san WHERE chu_id = ?)", chuId);
            db.update("UPDATE se214.giao_dich_vi SET giao_dich_goc_id = NULL WHERE vi_id = ?", vi);
            db.update("DELETE FROM se214.giao_dich_vi WHERE vi_id = ?", vi);
            db.update("DELETE FROM se214.vi_dien_tu WHERE id = ?", vi);
            db.update("""
                    WITH xoa_ban AS (
                        DELETE FROM se214.phien_ban_tin
                        WHERE tin_id IN (SELECT id FROM se214.tin_bat_dong_san WHERE chu_id = ?)
                    )
                    DELETE FROM se214.tin_bat_dong_san WHERE chu_id = ?
                    """, chuId, chuId);
        });
    }

    private void xoaDuLieuTinFixture(UUID... tinIds) {
        new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource())).executeWithoutResult(s -> {
            for (UUID tinId : tinIds) {
                db.update("DELETE FROM se214.su_kien_vi_pham WHERE tin_id = ?", tinId);
                db.update("DELETE FROM se214.bao_cao_vi_pham WHERE tin_id = ?", tinId);
                db.update("DELETE FROM se214.nhat_ky_kiem_toan WHERE tin_id = ?", tinId);
                db.update("""
                        WITH xoa_ban AS (DELETE FROM se214.phien_ban_tin WHERE tin_id = ?)
                        DELETE FROM se214.tin_bat_dong_san WHERE id = ?
                        """, tinId, tinId);
            }
        });
    }

    // ================================================================== Helpers HTTP & Seed

    private MockHttpServletRequestBuilder getAdmin(Phien p, String path) {
        return get(path).cookie(new Cookie(cookieConfig.getSessionCookieName(), p.cookie()));
    }

    private ResultActions postAdmin(Phien p, String path, String key, String jsonBody) throws Exception {
        String csrf = sessionLifecycle.issueSessionCsrfToken(p.cookie());
        return mvc.perform(post(path)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .header("Idempotency-Key", key)
                .cookie(new Cookie(cookieConfig.getSessionCookieName(), p.cookie()),
                        new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody));
    }

    private JsonNode docJson(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray());
    }

    private static Instant vn(String localDateTime) {
        return OffsetDateTime.parse(localDateTime + "+07:00").toInstant();
    }

    private Phien taoPhien(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        Instant t0 = Instant.now();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "s312-" + id + "@example.test", "Người thử S3-12", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, t0, t0, t0));
        String rawCookie = "s312-sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), tk.getId(), sessionLifecycle.hashSessionCookie(rawCookie), tk.getMocThuHoi(),
                t0, null, null, UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                t0.plusSeconds(3600), "v1", 0L, null, null, false));
        return new Phien(tk.getId(), rawCookie);
    }

    private UUID taoVi(UUID taiKhoanId) {
        UUID vi = UUID.randomUUID();
        db.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 0)", vi, taiKhoanId);
        return vi;
    }

    private UUID ghiButToan(UUID vi, String loai, String chieu, long soTien, Instant luc, Object gocOrMaThu, String trangThai) {
        UUID id = UUID.randomUUID();
        long truoc = db.queryForObject("""
                SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END), 0)
                FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong'""", Long.class, vi);
        long sau = "cong".equals(chieu) ? truoc + soTien : truoc - soTien;
        UUID goc = gocOrMaThu instanceof UUID u ? u : null;
        String maThu = gocOrMaThu instanceof String s ? s : null;
        boolean muaGoi = "mua_goi".equals(loai);
        db.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    giao_dich_goc_id, ma_thu_tien_cong, thoi_diem_ghi_nhan, ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, id, vi, loai, trangThai, chieu, soTien, truoc, sau, goc, maThu, Timestamp.from(luc),
                muaGoi ? "s312-mg-" + id : null, muaGoi ? "bam" : null, muaGoi ? "{}" : null);
        return id;
    }

    private void lienKetBoiHoan(UUID butToan, UUID vi, UUID nguoiThucHien, String loai, boolean laBu, UUID goc, UUID khieuNai) {
        db.update("""
                INSERT INTO se214.boi_hoan_dieu_chinh_vi
                    (giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai, la_bu_thiet_hai, giao_dich_goc_id, khieu_nai_id, ly_do)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'Thử S3-12')""", butToan, vi, nguoiThucHien, loai, laBu, goc, khieuNai);
    }

    private UUID ghiKhieuNaiChapThuan(UUID chu, UUID vi, UUID goc, UUID quanTri, Instant luc) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.khieu_nai_giao_dich(id, nguoi_gui_id, vi_id, giao_dich_goc_id, ly_do, ma_y_dinh,
                    du_lieu_bam, trang_thai, nguoi_quyet_dinh_id, ly_do_quyet_dinh, ma_y_dinh_quyet_dinh,
                    du_lieu_bam_quyet_dinh, quyet_dinh_luc, tao_luc)
                VALUES (?, ?, ?, ?, 'Kiểm tra S3-12', ?, 'bam', 'da_chap_thuan', ?, 'Xác minh', ?,
                    'bam-qd', ?, ?)""",
                id, chu, vi, goc, "s312-kn-" + id, quanTri, "s312-qd-" + id,
                Timestamp.from(luc), Timestamp.from(luc.minusSeconds(300)));
        return id;
    }

    private UUID ghiLanMuaGoi(UUID chuId, UUID giaoDichMuaGoi, long gia, String thoiLuong, long giay) {
        UUID[] tin = taoTin(chuId, Instant.now());
        UUID goi = UUID.randomUUID(), lanMua = UUID.randomUUID();
        db.update("INSERT INTO se214.goi_day_tin(id, tin_id, trang_thai, thoi_luong_con_lai) VALUES (?, ?, 'het_han', interval '0 seconds')",
                goi, tin[0]);
        db.update("""
                INSERT INTO se214.lan_mua_goi(id, goi_id, giao_dich_vi_id, gia_da_mua, thoi_luong_da_cap, thoi_luong_da_cap_giay)
                VALUES (?, ?, ?, ?, CAST(? AS interval), ?)""", lanMua, goi, giaoDichMuaGoi, gia, thoiLuong, giay);
        return lanMua;
    }

    private UUID[] taoTin(UUID chuId, Instant ngayDang) {
        UUID tin = UUID.randomUUID(), phienBan = UUID.randomUUID();
        new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource())).executeWithoutResult(s -> {
            db.update("INSERT INTO se214.tin_bat_dong_san(id, chu_id, phien_ban_hien_tai_id, ngay_dang) VALUES (?, ?, ?, ?)",
                    tin, chuId, phienBan, Timestamp.from(ngayDang));
            db.update("""
                    INSERT INTO se214.phien_ban_tin(id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds,
                        gia_goc, don_vi_gia, dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo)
                    VALUES (?, ?, 1, 'Tin thử S3-12', 'Mô tả', 'ban', 'can_ho', 100, 'vnd_tong', 25, 'Địa chỉ',
                        'thu_duc', 10, 106, 'dat')""", phienBan, tin);
        });
        return new UUID[]{tin, phienBan};
    }

    private void ghiNhatKyTin(UUID nguoi, UUID[] tin, String hanhDong, Instant luc) {
        db.update("""
                INSERT INTO se214.nhat_ky_kiem_toan(id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong,
                    du_lieu_truoc_sau, ly_do, thoi_diem)
                VALUES (?, ?, ?, ?, ?, '{}'::jsonb, 'S3-12', ?)""",
                UUID.randomUUID(), nguoi, tin[0], tin[1], hanhDong, Timestamp.from(luc));
    }

    private void ghiBaoCao(UUID nguoiGui, UUID[] tin, String trangThai, UUID nguoiXuLy, Instant luc) {
        if ("cho_xu_ly".equals(trangThai)) {
            db.update("""
                    INSERT INTO se214.bao_cao_vi_pham(id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, trang_thai, gui_luc)
                    VALUES (?, ?, ?, ?, 'tin_sai_su_that', 'cho_xu_ly', ?)""",
                    UUID.randomUUID(), tin[0], nguoiGui, tin[1], Timestamp.from(luc));
        } else {
            db.update("""
                    INSERT INTO se214.bao_cao_vi_pham(id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, trang_thai,
                        gui_luc, phien_ban_ket_luan_id, nguoi_xu_ly_id, xu_ly_luc, ly_do_quyet_dinh)
                    VALUES (?, ?, ?, ?, 'tin_sai_su_that', ?, ?, ?, ?, ?, 'Không vi phạm')""",
                    UUID.randomUUID(), tin[0], nguoiGui, tin[1], trangThai, Timestamp.from(luc),
                    tin[1], nguoiXuLy, Timestamp.from(luc));
        }
    }

    private void ghiViPham(UUID[] tin, UUID chu, Instant luc) {
        db.update("""
                INSERT INTO se214.su_kien_vi_pham(id, tin_id, chu_tin_id, phien_ban_ket_luan_id, thoi_diem)
                VALUES (?, ?, ?, ?, ?)""", UUID.randomUUID(), tin[0], chu, tin[1], Timestamp.from(luc));
    }

    private void dongBoSoDu(UUID vi) {
        db.update("""
                UPDATE se214.vi_dien_tu SET so_du_vnd = (SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien
                    ELSE -so_tien END), 0) FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong')
                WHERE id = ?""", vi, vi);
    }

    private long soDu(UUID vi) {
        return db.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id = ?", Long.class, vi);
    }

    private int soButToan(UUID vi) {
        return db.queryForObject("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ?", Integer.class, vi);
    }

    private record Phien(UUID id, String cookie) {}
}
