package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TaiKhoanSession;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TinCho;
import com.realestates.backend.moderation.application.KiemDuyetService;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.repository.type=postgres")
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlKhoaTaiKhoanAnhHuongTests {

    private static final String ORIGIN = "https://localhost";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper json;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private AuthBrowserSessionLifecyclePort phien;
    @Autowired private CurrentPermissionAndCsrfService kiemTraQuyen;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AnhTinRepository anhTinRepository;
    @Autowired private TinDangService tinDangService;
    @Autowired private QuanLyTinService quanLyTinService;
    @Autowired private KiemDuyetService kiemDuyetService;
    @MockitoBean private AnhStoragePort storage;

    private KiemDuyetPgTestSupport ht;
    private TaiKhoanSession kdv;
    private TaiKhoanSession chuBiKhoa;
    private TaiKhoanSession nguoiXem;
    private List<UUID> tinDaAn = List.of();

    @BeforeEach
    void setUp() {
        ht = new KiemDuyetPgTestSupport(
                db,
                transactionManager,
                taiKhoanRepository,
                phienXacThucRepository,
                anhTinRepository,
                tinDangService,
                quanLyTinService,
                kiemDuyetService,
                phien
        );
        kdv = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        chuBiKhoa = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        nguoiXem = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
    }

    @AfterEach
    void tearDown() {
        // @AfterEach chạy cả khi ca hỏng, nên tin của lớp khác luôn được trả lại.
        khoiPhucTinDaAn();
        if (nguoiXem != null) {
            UUID nguoiXemId = nguoiXem.taiKhoan().getId();
            db.update("DELETE FROM se214.yeu_thich_tin WHERE tai_khoan_id = ?", nguoiXemId);
            db.update("DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = ?", nguoiXemId);
            db.update("DELETE FROM se214.diem_goi_y WHERE tai_khoan_id = ?", nguoiXemId);
            db.update("DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = ?", nguoiXemId);
        }
        ht.donDep();
    }

    @Test
    void khoaTaiKhoanAnAnhTinGoiLuuVaGoiYNhungGiuNguyenTrangThaiTinVaGoi() throws Exception {
        TinCho tinCongKhai = ht.taoTinDaDuyet(chuBiKhoa, kdv);
        TinCho tinSuaChoDuyet = ht.taoTinDaDuyet(chuBiKhoa, kdv);
        TinCho tinTuNhien = ht.taoTinDaDuyet(chuBiKhoa, kdv);
        TinCho tinChuKhac = ht.taoTinDaDuyet(nguoiXem, kdv);
        List<TinCho> tinCuaChuBiKhoa = List.of(tinCongKhai, tinSuaChoDuyet, tinTuNhien);
        anTinNgoaiCa();

        Instant hanGoi = Instant.now().plus(Duration.ofDays(7));
        UUID goiDangChayId = ht.taoGoi(tinCongKhai.tinId(), "dang_hoat_dong", hanGoi, "7 days");
        UUID goiTamDungId = ht.taoGoi(tinSuaChoDuyet.tinId(), "dang_hoat_dong", hanGoi, "7 days");
        ht.suaTin(chuBiKhoa, tinSuaChoDuyet.tinId(), "Tin sua tam dung goi truoc khi khoa");

        String khoaAnh = db.queryForObject(
                "SELECT khoa_anh_hien_thi FROM se214.anh_tin WHERE id = ?",
                String.class,
                tinCongKhai.anhId()
        );
        when(storage.doc(khoaAnh)).thenReturn(new byte[]{1, 2, 3});

        String csrfChu = layCsrf(chuBiKhoa);
        String csrfNguoiXem = layCsrf(nguoiXem);
        mvc.perform(put("/api/me/favorites/{id}", tinCongKhai.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfNguoiXem)
                        .cookie(cookies(nguoiXem, csrfNguoiXem)))
                .andExpect(status().isNoContent());

        mvc.perform(post("/api/listings/{id}/views", tinTuNhien.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfNguoiXem)
                        .cookie(cookies(nguoiXem, csrfNguoiXem)))
                .andExpect(status().isOk());

        db.update(
                "INSERT INTO se214.diem_goi_y (tai_khoan_id, tin_id, diem, cap_nhat_luc, phien_ban_cong_thuc) "
                        + "VALUES (?, ?, 99.5, ?, 2) ON CONFLICT (tai_khoan_id, tin_id) "
                        + "DO UPDATE SET diem = EXCLUDED.diem, cap_nhat_luc = EXCLUDED.cap_nhat_luc, "
                        + "phien_ban_cong_thuc = EXCLUDED.phien_ban_cong_thuc",
                nguoiXem.taiKhoan().getId(),
                tinTuNhien.tinId(),
                Timestamp.from(Instant.now())
        );

        mvc.perform(get("/api/images/{id}/content", tinCongKhai.anhId()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/listings/{id}", tinCongKhai.tinId()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/me/favorites").cookie(cookie(nguoiXem)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(1));

        mvc.perform(get("/api/listings").param("khuVuc", "TP. Hồ Chí Minh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tuNhien.noiDung[*].id", hasItem(tinTuNhien.tinId().toString())))
                .andExpect(jsonPath("$.taiTro[*].id", hasItem(tinCongKhai.tinId().toString())));
        mvc.perform(get("/api/recommendations").cookie(cookie(nguoiXem)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nguCanh").value("C3_NGUOI_DUNG_KHONG_GPS"))
                .andExpect(jsonPath("$.goiYTuNhien[*].tinId", hasItem(tinTuNhien.tinId().toString())))
                .andExpect(jsonPath("$.duocTaiTro[*].tinId", hasItem(tinCongKhai.tinId().toString())));
        mvc.perform(get("/api/recommendations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nguCanh").value("C1_KHACH_KHONG_GPS"))
                .andExpect(jsonPath("$.goiYTuNhien[*].tinId", hasItem(tinTuNhien.tinId().toString())))
                .andExpect(jsonPath("$.duocTaiTro[*].tinId", hasItem(tinCongKhai.tinId().toString())));
        mvc.perform(get("/api/recommendations").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nguCanh").value("C3_NGUOI_DUNG_KHONG_GPS"));

        UUID chuId = chuBiKhoa.taiKhoan().getId();
        long mocThuHoiSauKhoa = chuBiKhoa.taiKhoan().getMocThuHoi() + 1;
        kiemTraQuyen.khoaTaiKhoanNguyenTu(chuId, Instant.now());
        assertThat(db.queryForObject("SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, chuId))
                .isEqualTo(mocThuHoiSauKhoa);
        assertThat(ht.dem(
                "SELECT count(*) FROM se214.phien_xac_thuc WHERE tai_khoan_id = ? AND thu_hoi_luc IS NOT NULL "
                        + "AND ly_do_thu_hoi = 'khoa_tai_khoan'",
                chuId
        )).isEqualTo(1);

        mvc.perform(get("/api/images/{id}/content", tinCongKhai.anhId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        mvc.perform(get("/api/images/{id}/content", tinCongKhai.anhId()).cookie(cookie(nguoiXem)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        mvc.perform(get("/api/images/{id}/content", tinCongKhai.anhId()).cookie(cookie(chuBiKhoa)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        String trangThaiTin1 = db.queryForObject(
                "SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class,
                tinCongKhai.tinId()
        );
        String trangThaiTin2 = db.queryForObject(
                "SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class,
                tinSuaChoDuyet.tinId()
        );
        assertThat(trangThaiTin1).isEqualTo("da_duyet");
        assertThat(trangThaiTin2).isEqualTo("cho_kiem_duyet");

        mvc.perform(get("/api/listings/{id}", tinCongKhai.tinId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        mvc.perform(get("/api/listings/{id}/contact", tinCongKhai.tinId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        mvc.perform(post("/api/listings/{id}/reports", tinCongKhai.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfNguoiXem)
                        .header("Idempotency-Key", "report-locked-owner")
                        .cookie(cookies(nguoiXem, csrfNguoiXem))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lyDo\":\"Tin vi pham\",\"moTa\":\"Mo ta\",\"anhIds\":[]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        var ketQuaTim = mvc.perform(get("/api/listings").param("khuVuc", "TP. Hồ Chí Minh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tuNhien.noiDung[*].id", hasItem(tinChuKhac.tinId().toString())));
        for (TinCho tin : tinCuaChuBiKhoa) {
            String id = tin.tinId().toString();
            ketQuaTim.andExpect(jsonPath("$.tuNhien.noiDung[*].id", not(hasItem(id))))
                    .andExpect(jsonPath("$.taiTro[*].id", not(hasItem(id))));
        }

        String trangThaiGoi1 = db.queryForObject(
                "SELECT trang_thai FROM se214.goi_day_tin WHERE id = ?",
                String.class,
                goiDangChayId
        );
        String trangThaiGoi2 = db.queryForObject(
                "SELECT trang_thai FROM se214.goi_day_tin WHERE id = ?",
                String.class,
                goiTamDungId
        );
        assertThat(trangThaiGoi1).isEqualTo("dang_hoat_dong");
        assertThat(trangThaiGoi2).isEqualTo("tam_dung_cho_duyet");

        mvc.perform(get("/api/me/listings").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        mvc.perform(get("/api/listings/{id}/boost-quote", tinCongKhai.tinId()).cookie(cookie(chuBiKhoa)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));

        kiemTraChanGhi(tinCongKhai, csrfChu, 401, "CHUA_DANG_NHAP");

        mvc.perform(get("/api/me/favorites").cookie(cookie(nguoiXem)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tongSo").value(0))
                .andExpect(jsonPath("$.noiDung.length()").value(0));
        mvc.perform(put("/api/me/favorites/{id}", tinCongKhai.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfNguoiXem)
                        .cookie(cookies(nguoiXem, csrfNguoiXem)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        mvc.perform(get("/api/me/favorites").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));

        kiemTraGoiY(tinCuaChuBiKhoa, "C1_KHACH_KHONG_GPS");
        kiemTraGoiY(tinCuaChuBiKhoa, "C3_NGUOI_DUNG_KHONG_GPS", cookie(nguoiXem));
        kiemTraGoiY(tinCuaChuBiKhoa, "C1_KHACH_KHONG_GPS", cookie(chuBiKhoa));

        mvc.perform(post("/api/listings/{id}/views", tinTuNhien.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrfNguoiXem)
                        .cookie(cookies(nguoiXem, csrfNguoiXem)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        db.update(
                "UPDATE se214.tai_khoan SET trang_thai = 'hoat_dong' WHERE id = ?",
                chuId
        );
        assertThat(db.queryForObject("SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, chuId))
                .isEqualTo(mocThuHoiSauKhoa);
        mvc.perform(get("/api/me/listings").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
    }

    @Test
    void phienChuaThuHoiCuaTaiKhoanBiKhoaTra403TaiKhoanBiKhoa() throws Exception {
        TinCho tinCongKhai = ht.taoTinDaDuyet(chuBiKhoa, kdv);
        String csrfChu = layCsrf(chuBiKhoa);
        db.update(
                "UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = ?",
                chuBiKhoa.taiKhoan().getId()
        );

        mvc.perform(get("/api/me/listings").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));
        mvc.perform(get("/api/me/favorites").cookie(cookie(chuBiKhoa)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));
        mvc.perform(get("/api/listings/{id}/boost-quote", tinCongKhai.tinId()).cookie(cookie(chuBiKhoa)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("TAI_KHOAN_BI_KHOA"));
        kiemTraChanGhi(tinCongKhai, csrfChu, 403, "TAI_KHOAN_BI_KHOA");
    }

    @Test
    void tinCuaLopKhacDuocTraLaiKeCaKhiCaHong() {
        TaiKhoanSession chuDocLap = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID tinDocLap = ht.taoTinDaDuyet(chuDocLap, kdv).tinId();

        assertThatThrownBy(() -> {
            try {
                anTinNgoaiCa();
                assertThat(trangThaiTin(tinDocLap)).isEqualTo("cho_kiem_duyet");
                throw new IllegalStateException("ca chính hỏng");
            } finally {
                khoiPhucTinDaAn();
            }
        }).hasMessage("ca chính hỏng");

        assertThat(trangThaiTin(tinDocLap)).isEqualTo("da_duyet");
    }

    /**
     * Gợi ý chỉ lấy 20 tin, xếp theo khoảng cách trước, còn các lớp kiểm thử dùng chung cơ sở dữ liệu:
     * tạm ẩn tin do lớp khác để lại để kết quả không phụ thuộc thứ tự chạy lớp. Ghi đúng các dòng đã đổi.
     */
    private void anTinNgoaiCa() {
        tinDaAn = db.queryForList(
                "UPDATE se214.tin_bat_dong_san SET trang_thai = 'cho_kiem_duyet' "
                        + "WHERE trang_thai = 'da_duyet' AND chu_id NOT IN (?, ?) RETURNING id",
                UUID.class, chuBiKhoa.taiKhoan().getId(), nguoiXem.taiKhoan().getId());
    }

    private void khoiPhucTinDaAn() {
        tinDaAn.forEach(id -> db.update(
                "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet' WHERE id = ?", id));
        tinDaAn = List.of();
    }

    private String trangThaiTin(UUID tinId) {
        return db.queryForObject("SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?", String.class, tinId);
    }

    private Cookie cookie(TaiKhoanSession session) {
        return new Cookie(cookieConfig.getSessionCookieName(), session.rawCookie());
    }

    private Cookie[] cookies(TaiKhoanSession session, String csrfToken) {
        return new Cookie[]{
                new Cookie(cookieConfig.getSessionCookieName(), session.rawCookie()),
                new Cookie(cookieConfig.getCsrfCookieName(), csrfToken)
        };
    }

    private String layCsrf(TaiKhoanSession session) throws Exception {
        var ketQua = mvc.perform(get("/api/csrf").cookie(cookie(session)))
                .andExpect(status().isOk())
                .andReturn();
        return json.readTree(ketQua.getResponse().getContentAsString()).get("csrfToken").asString();
    }

    private void kiemTraGoiY(List<TinCho> tinBiAn, String nguCanh, Cookie... cookies)
            throws Exception {
        var request = get("/api/recommendations");
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        var ketQua = mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nguCanh").value(nguCanh));
        for (TinCho tin : tinBiAn) {
            String id = tin.tinId().toString();
            ketQua.andExpect(jsonPath("$.goiYTuNhien[*].tinId", not(hasItem(id))))
                    .andExpect(jsonPath("$.duocTaiTro[*].tinId", not(hasItem(id))));
        }
    }

    private void kiemTraChanGhi(TinCho tin, String csrf, int httpStatus, String maLoi) throws Exception {
        Map<String, Object> duLieuSua = KiemDuyetPgTestSupport.duLieuTin(
                "Tin sua sau khi khoa", List.of(tin.anhId().toString())
        );
        duLieuSua.put("phienBanDaXemId", tin.phienBanId().toString());
        var cacYeuCau = List.of(
                multipart("/api/images")
                        .file(new MockMultipartFile("tep", "anh.png", "image/png", new byte[]{1, 2, 3})),
                put("/api/listings/{id}", tin.tinId())
                        .header(HttpHeaders.IF_MATCH, ht.etag(tin.tinId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(duLieuSua)),
                delete("/api/listings/{id}", tin.tinId()).header(HttpHeaders.IF_MATCH, ht.etag(tin.tinId())),
                post("/api/listings/{id}/boost-purchases", tin.tinId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maGoi\":\"7_ngay\",\"dongYCongDon\":false}")
        );
        for (var request : cacYeuCau) {
            mvc.perform(request
                            .header(HttpHeaders.ORIGIN, ORIGIN)
                            .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .cookie(cookies(chuBiKhoa, csrf)))
                    .andExpect(status().is(httpStatus))
                    .andExpect(jsonPath("$.maLoi").value(maLoi));
        }
    }
}
