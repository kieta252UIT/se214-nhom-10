package com.realestates.backend.integration;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.realestates.backend.admin.application.DieuChinhViService;
import com.realestates.backend.admin.controller.DieuChinhViController;
import com.realestates.backend.admin.controller.GiaiQuyetKhieuNaiController;
import com.realestates.backend.admin.controller.QuanTriPayloadReader;
import com.realestates.backend.admin.exception.AdminExceptionHandler;
import com.realestates.backend.admin.infrastructure.PostgreSqlQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.*;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.complaint.application.AnhKhieuNaiService;
import com.realestates.backend.complaint.application.GiaiQuyetKhieuNaiService;
import com.realestates.backend.complaint.application.KhieuNaiService;
import com.realestates.backend.complaint.controller.KhieuNaiController;
import com.realestates.backend.complaint.infrastructure.PostgreSqlKhieuNaiRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.infrastructure.PostgreSqlDieuChinhViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlGiaiQuyetKhieuNaiTests {
    private static final String API = "/api/admin/complaints";
    private static final String VUOT = "VUOT_THIET_HAI_CHUA_BU";
    private static final String SAI = "TRANG_THAI_KHONG_HOP_LE";
    @Autowired JdbcTemplate db;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository phien;
    @Autowired AuthBrowserSessionLifecyclePort session;
    @Autowired AuthSessionCookieConfig cookies;
    @Autowired ObjectMapper json;
    private JdbcTemplate runtime;
    private MockMvc mvc;
    private Nguoi chu, a, b;
    private UUID vi, goc, p;
    private final InMemoryAnhStorageAdapter kho = new InMemoryAnhStorageAdapter();

    record Nguoi(UUID id, String cookie) {}

    @BeforeEach
    void setup() throws Exception {
        QuanTriRuntimeRole.apQuyen(db);
        runtime = new JdbcTemplate(QuanTriRuntimeRole.dataSource(db.getDataSource()));
        assertThat(runtime.queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        mvc = api(new PostgreSqlKhieuNaiRepository(runtime), new PostgreSqlDieuChinhViRepository(runtime),
                new PostgreSqlQuanTriTaiKhoanRepository(runtime));
        chu = nguoi(NGUOI_DUNG);
        a = nguoi(QUAN_TRI_VIEN);
        b = nguoi(QUAN_TRI_VIEN);
        vi = UUID.randomUUID();
        db.update("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES (?,?,0)", vi, chu.id());
        goc = tru(179000, "thanh_cong");
        p = gui(goc, null);
    }

    private MockMvc api(PostgreSqlKhieuNaiRepository repo, PostgreSqlDieuChinhViRepository bu,
            PostgreSqlQuanTriTaiKhoanRepository audit) {
        return api(repo, bu, audit, new PostgreSqlViDienTuRepository(runtime),
                new PostgreSqlGiaoDichViRepository(runtime));
    }

    private MockMvc api(PostgreSqlKhieuNaiRepository repo, PostgreSqlDieuChinhViRepository bu,
            PostgreSqlQuanTriTaiKhoanRepository audit, PostgreSqlViDienTuRepository wallet,
            PostgreSqlGiaoDichViRepository so) {
        var tk = new PostgreSqlTaiKhoanRepository(runtime);
        var auth = new CurrentPermissionAndCsrfService(tk, new PostgreSqlPhienXacThucRepository(runtime),
                session, List.of("https://localhost"), null,
                new TransactionTemplate(new DataSourceTransactionManager(runtime.getDataSource())));
        var doc = new KhieuNaiService(auth, repo, bu);
        var xuLy = new GiaiQuyetKhieuNaiService(auth, repo, doc, tk, wallet, so, bu, audit, json);
        var dieuChinh = new DieuChinhViService(auth, audit, wallet, so, bu);
        var reader = new QuanTriPayloadReader(json);
        var anh = new AnhKhieuNaiService(auth, repo, new AnhBangChungStorage(kho));
        return MockMvcBuilders.standaloneSetup(new GiaiQuyetKhieuNaiController(xuLy, cookies, reader),
                        new DieuChinhViController(dieuChinh, cookies, reader), new KhieuNaiController(doc, anh, cookies))
                .setControllerAdvice(new AdminExceptionHandler(), new AuthExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(auth, cookies)).build();
    }

    @Test
    void khongBoiHoanLapTrenChinhDongHoanTien179kNhungVanTuChoiDuoc() throws Exception {
        JsonNode lanDau = thanhCong(duyet(mvc, a, p, key(), 179000));
        UUID hoan = UUID.fromString(lanDau.get("giaoDichHoanTienId").asString());
        assertThat(runtime.queryForMap("SELECT loai,chieu_bien_dong,trang_thai FROM se214.giao_dich_vi WHERE id=?", hoan))
                .containsEntry("loai", "hoan_tien").containsEntry("chieu_bien_dong", "cong")
                .containsEntry("trang_thai", "thanh_cong");
        UUID phieuMoi = gui(hoan, null);
        xungDot(duyet(mvc, b, phieuMoi, key(), 179000), SAI);
        kiemSo(179000, 1, 1);
        assertThat(trangThai(phieuMoi)).isEqualTo("cho_giai_quyet");
        assertThat(thanhCong(tuChoi(phieuMoi, key())).get("trangThai").asString()).isEqualTo("da_tu_choi");
        assertThat(trangThai(phieuMoi)).isEqualTo("da_tu_choi");
        kiemSo(179000, 1, 2);
    }

    @Test
    void chanTruChuaThanhCong() throws Exception {
        for (String tt : List.of("cho_thanh_toan", "that_bai", "da_huy")) {
            UUID id = gui(tru(179000, tt), null);
            xungDot(duyet(mvc, a, id, key(), 1), SAI);
            assertThat(trangThai(id)).isEqualTo("cho_giai_quyet");
        }
        kiemSo(0, 0, 0);
    }

    @Test
    void ts019PhieuDaXuLyVaReplayTheoAdmin() throws Exception {
        String k = key();
        var dau = thanhCong(duyet(mvc, a, p, k, 100000));
        assertThat(dau.get("soDuViSauBuVnd").asLong()).isEqualTo(100000);
        xungDot(duyet(mvc, a, p, key(), 1000), "PHIEU_DA_XU_LY");
        xungDot(duyet(mvc, a, p, k, 99999), "XUNG_DOT_MA_Y_DINH");
        xungDot(duyet(mvc, b, p, k, 100000), "PHIEU_DA_XU_LY");
        var p2 = gui(goc, p);
        xungDot(duyet(mvc, a, p2, k, 100000), "XUNG_DOT_MA_Y_DINH");
        thanhCong(duyet(mvc, b, p2, k, 79000));
        assertThat(thanhCong(duyet(mvc, a, p, k, 100000))).isEqualTo(dau);
        kiemSo(179000, 2, 2);
        mvc.perform(get(API).cookie(cookie(a)).param("tuKhoa", chu.id().toString()))
                .andExpect(jsonPath("$.tongSo").value(2))
                .andExpect(jsonPath("$.noiDung[0].tongDaBuGiaoDichGocVnd").value(179000))
                .andExpect(jsonPath("$.noiDung[1].tongDaBuGiaoDichGocVnd").value(179000));
        db.update("UPDATE se214.tai_khoan SET vai_tro='kiem_duyet_vien' WHERE id=?", a.id());
        duyet(mvc, a, p, k, 100000).andExpect(status().isForbidden());
    }

    @Test
    void ts022TuChoiLyDoUnicodeVaReplayKhongGhiVi() throws Exception {
        String k = key();
        for (var yc : List.of(Map.of("quyetDinh", "da_tu_choi"),
                Map.of("quyetDinh", "da_tu_choi", "lyDo", "\u00a0\u2003".repeat(6)),
                Map.of("quyetDinh", "da_tu_choi", "lyDo", "abcd\u00a0"),
                Map.of("quyetDinh", "da_tu_choi", "lyDo", "Lý do từ chối", "soTienBuVnd", 0))) {
            ghiJson(mvc, a, duong(p), k, yc).andExpect(status().isBadRequest());
        }
        var tuChoi = thanhCong(tuChoi(p, k));
        assertThat(tuChoi.get("trangThai").asString()).isEqualTo("da_tu_choi");
        assertThat(tuChoi.get("soTienDaBuPhieuNayVnd").asLong()).isZero();
        assertThat(runtime.queryForObject("SELECT ly_do_quyet_dinh FROM se214.khieu_nai_giao_dich WHERE id=?",
                String.class, p)).isEqualTo("Thiếu căn cứ");
        kiemSo(0, 0, 1);
        xungDot(ghiJson(mvc, a, duong(p), k, Map.of("quyetDinh","da_tu_choi","lyDo","Lý do khác")),
                "XUNG_DOT_MA_Y_DINH");
        thanhCong(duyet(mvc, b, gui(goc, p), key(), 79000));
        assertThat(thanhCong(tuChoi(p, k))).isEqualTo(tuChoi);
        kiemSo(79000, 1, 2);
    }

    @Test
    void ts026DieuChinh100kKhongTheBuThem80k() throws Exception {
        dieuChinh(mvc).andExpect(status().isCreated());
        xungDot(duyet(mvc, a, p, key(), 80000), VUOT);
        assertThat(trangThai(p)).isEqualTo("cho_giai_quyet");
        kiemSo(100000, 1, 1);
        mvc.perform(get(API + "/" + p).cookie(cookie(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.tongDaBuGiaoDichGocVnd").value(100000))
                .andExpect(jsonPath("$.phanThietHaiChuaBuVnd").value(79000));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void chuPhieuLenAdminVanXemDuocNhungKhongTheTuQuyetDinh(boolean chapThuan) throws Exception {
        db.update("UPDATE se214.tai_khoan SET vai_tro='quan_tri_vien' WHERE id=?", chu.id());
        mvc.perform(get(API).cookie(cookie(chu)).param("tuKhoa", p.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.noiDung[0].id").value(p.toString()));
        mvc.perform(get(API + "/" + p).cookie(cookie(chu))).andExpect(status().isOk());

        String sqlPhieu = "SELECT * FROM se214.khieu_nai_giao_dich WHERE id=?";
        String sqlVi = "SELECT * FROM se214.vi_dien_tu WHERE id=?";
        var phieuTruoc = runtime.queryForMap(sqlPhieu, p);
        var viTruoc = runtime.queryForMap(sqlVi, vi);
        var kq = chapThuan ? duyet(mvc, chu, p, key(), 179000)
                : ghiJson(mvc, chu, duong(p), key(), Map.of("quyetDinh", "da_tu_choi", "lyDo", "Thiếu căn cứ"));
        kq.andExpect(status().isForbidden()).andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));
        assertThat(runtime.queryForMap(sqlPhieu, p)).isEqualTo(phieuTruoc);
        assertThat(runtime.queryForMap(sqlVi, vi)).isEqualTo(viTruoc);
        assertThat(runtime.queryForList("SELECT id FROM se214.giao_dich_vi WHERE vi_id=?", UUID.class, vi))
                .containsExactly(goc);
        kiemSo(0, 0, 0);

        thanhCong(duyet(mvc, a, p, key(), 179000));
        assertThat(trangThai(p)).isEqualTo("da_chap_thuan");
        kiemSo(179000, 1, 1);
    }

    @Test
    void tuKhoaChuaKyTuNulTra400() throws Exception {
        mvc.perform(get(API).cookie(cookie(a)).param("tuKhoa", "a\0b"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
    }

    @Test
    void chiAdminXemTimVaQuyetDinh() throws Exception {
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        for (var u : List.of(chu, nguoi(KIEM_DUYET_VIEN))) {
            mvc.perform(get(API).cookie(cookie(u))).andExpect(status().isForbidden());
            mvc.perform(get(API + "/" + p).cookie(cookie(u))).andExpect(status().isForbidden());
            duyet(mvc, u, p, key(), 1).andExpect(status().isForbidden());
        }
        mvc.perform(post(duong(p)).cookie(cookie(a))).andExpect(status().isForbidden());
        mvc.perform(get(API + "/" + UUID.randomUUID()).cookie(cookie(a))).andExpect(status().isNotFound());
        mvc.perform(get(API + "/" + p).cookie(cookie(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailNguoiGui").value(chu.id() + "@example.test"))
                .andExpect(jsonPath("$.anhBangChung[0].urlNoiDung").exists());
        for (String q : List.of(p.toString(), chu.id() + "@EXAMPLE.TEST", "LỖI GÓI " + goc)) {
            mvc.perform(get(API).cookie(cookie(a)).param("tuKhoa", q).param("trangThai", "cho_giai_quyet"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.tongSo").value(1))
                    .andExpect(jsonPath("$.noiDung[0].id").value(p.toString()))
                    .andExpect(jsonPath("$.noiDung[0].soLuongAnh").value(1));
        }
        mvc.perform(get(API).cookie(cookie(a)).param("tuKhoa", p.toString()).param("trang", "1"))
                .andExpect(jsonPath("$.tongSo").value(1)).andExpect(jsonPath("$.noiDung").isEmpty());
        kiemSo(0, 0, 0);
    }

    @Test
    void kiemInt64VaTranSoDu() throws Exception {
        for (Object sai : List.of("1", 0, -2, 1.25, true, new java.math.BigInteger("9223372036854775808"))) {
            duyet(mvc, a, p, key(), sai).andExpect(status().isBadRequest());
        }
        duyet(mvc, a, p, "short", 1).andExpect(status().isBadRequest());
        db.update("UPDATE se214.vi_dien_tu SET so_du_vnd=? WHERE id=?", Long.MAX_VALUE, vi);
        xungDot(duyet(mvc, a, p, key(), 1), SAI);
        kiemSo(Long.MAX_VALUE, 0, 0);
        db.update("UPDATE se214.vi_dien_tu SET so_du_vnd=0 WHERE id=?", vi);
        var lon = gui(tru(Long.MAX_VALUE, "thanh_cong"), null);
        assertThat(thanhCong(duyet(mvc, a, lon, key(), Long.MAX_VALUE)).get("soDuViSauBuVnd").asLong())
                .isEqualTo(Long.MAX_VALUE);
    }

    private enum BuocGhi {
        VI, SO_GIAO_DICH, LIEN_KET_BOI_HOAN, AUDIT, PHIEU;

        void gayLoiSau(BuocGhi buoc) {
            if (this == buoc) {
                throw new IllegalStateException("TS3-021 sau " + buoc);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(BuocGhi.class)
    void ts021RollbackTungBuocVaThuLaiCungKhoa(BuocGhi diemLoi) throws Exception {
        var viLoi = new PostgreSqlViDienTuRepository(runtime) {
            @Override
            public ViDienTu save(ViDienTu vi) {
                var daGhi = super.save(vi);
                diemLoi.gayLoiSau(BuocGhi.VI);
                return daGhi;
            }
        };
        var soLoi = new PostgreSqlGiaoDichViRepository(runtime) {
            @Override
            public GiaoDichVi save(GiaoDichVi giaoDich) {
                var daGhi = super.save(giaoDich);
                diemLoi.gayLoiSau(BuocGhi.SO_GIAO_DICH);
                return daGhi;
            }
        };
        var buLoi = new PostgreSqlDieuChinhViRepository(runtime) {
            @Override
            public void luuBoiHoan(UUID phieuId, UUID adminId, GiaoDichVi hoan) {
                super.luuBoiHoan(phieuId, adminId, hoan);
                diemLoi.gayLoiSau(BuocGhi.LIEN_KET_BOI_HOAN);
            }
        };
        var nhatKy = new PostgreSqlQuanTriTaiKhoanRepository(runtime) {
            @Override
            public void ghiNhatKyTaiKhoanTrongGiaoDich(UUID actor, UUID target, String action, String data,
                    String lyDo, Instant luc) {
                super.ghiNhatKyTaiKhoanTrongGiaoDich(actor, target, action, data, lyDo, luc);
                diemLoi.gayLoiSau(BuocGhi.AUDIT);
            }
        };
        var phieuLoi = new PostgreSqlKhieuNaiRepository(runtime) {
            @Override
            public void ghiQuyetDinh(Phieu phieu, QuyetDinh q) {
                super.ghiQuyetDinh(phieu, q);
                diemLoi.gayLoiSau(BuocGhi.PHIEU);
            }
        };
        String k = key();
        MockMvc loi = api(phieuLoi, buLoi, nhatKy, viLoi, soLoi);
        assertThatThrownBy(() -> duyet(loi, a, p, k, 120000))
                .hasRootCauseMessage("TS3-021 sau " + diemLoi);
        kiemSo(0, 0, 0);
        assertThat(trangThai(p)).isEqualTo("cho_giai_quyet");

        var ketQua = thanhCong(duyet(mvc, a, p, k, 120000));
        assertThat(trangThai(p)).isEqualTo("da_chap_thuan");
        kiemSo(120000, 1, 1);
        assertThat(thanhCong(duyet(mvc, a, p, k, 120000))).isEqualTo(ketQua);
        kiemSo(120000, 1, 1);
    }

    @Test
    void ts020BuHaiLanKhongDoiHanGoi() throws Exception {
        UUID tin = UUID.randomUUID(), ban = UUID.randomUUID(), goi = UUID.randomUUID();
        new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource())).executeWithoutResult(tx -> {
            db.update("""
                    INSERT INTO se214.tin_bat_dong_san(id,chu_id,trang_thai,phien_ban_hien_tai_id,phien_ban_da_duyet_id)
                    VALUES (?,?,'da_duyet',?,?)
                    """, tin, chu.id(), ban, ban);
            db.update("""
                    INSERT INTO se214.phien_ban_tin(id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,
                       gia_goc,don_vi_gia,dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                       nguoi_duyet_id,thoi_diem_quyet_dinh)
                    VALUES (?,?,1,'Tin thử','Mô tả','ban','can_ho',1500000000,'vnd_tong',50,'Địa chỉ','TS3-020',
                       10.7,106.7,'hop_le','da_duyet',?,now())
                    """, ban, tin, b.id());
            db.update("""
                    INSERT INTO se214.goi_day_tin(id,tin_id,trang_thai,thoi_luong_con_lai,het_han_luc)
                    VALUES (?,?,'dang_hoat_dong',interval '20 days',now()+interval '20 days')
                    """, goi, tin);
            db.update("""
                    INSERT INTO se214.lan_mua_goi(id,goi_id,giao_dich_vi_id,gia_da_mua,thoi_luong_da_cap,
                        thoi_luong_da_cap_giay,thoi_diem_mua)
                    VALUES (?,?,?,179000,interval '30 days',2592000,now()-interval '10 days')
                    """, UUID.randomUUID(), goi, goc);
        });
        String sql = "SELECT het_han_luc,thoi_luong_con_lai::text FROM se214.goi_day_tin WHERE id=?";
        var truoc = db.queryForMap(sql, goi);
        thanhCong(duyet(mvc, a, p, key(), 100000));
        assertThat(db.queryForMap(sql, goi)).isEqualTo(truoc);
        var kq = thanhCong(duyet(mvc, b, gui(goc, p), key(), 79000));
        assertThat(kq.get("phanThietHaiChuaBuConLaiVnd").asLong()).isZero();
        assertThat(db.queryForMap(sql, goi)).isEqualTo(truoc);
        kiemSo(179000, 2, 2);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "chiTiet={0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void docPhieuVaTongBuNhatQuanKhiAdminKhacDuyetXenGiua(boolean chiTiet) throws Exception {
        var daDocPhieu = new CountDownLatch(1);
        var daDuyet = new CountDownLatch(1);
        var repo = new PostgreSqlKhieuNaiRepository(runtime) {
            @Override
            public TrangQuanTri trangQuanTri(String trangThai, String tuKhoa, long boQua, int gioiHan) {
                var trang = super.trangQuanTri(trangThai, tuKhoa, boQua, gioiHan);
                choDuyet();
                return trang;
            }

            @Override
            public Optional<Phieu> timPhieu(UUID chu, UUID id) {
                var phieu = super.timPhieu(chu, id);
                choDuyet();
                return phieu;
            }

            private void choDuyet() {
                daDocPhieu.countDown();
                try {
                    assertThat(daDuyet.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
            }
        };
        var doc = api(repo, new PostgreSqlDieuChinhViRepository(runtime), new PostgreSqlQuanTriTaiKhoanRepository(runtime));
        var yeuCau = chiTiet ? get(API + "/" + p) : get(API).param("tuKhoa", p.toString());
        String dong = chiTiet ? "$" : "$.noiDung[0]";
        try (var pool = Executors.newSingleThreadExecutor()) {
            var ketQua = pool.submit(() -> doc.perform(yeuCau.cookie(cookie(a))));
            try {
                assertThat(daDocPhieu.await(10, TimeUnit.SECONDS)).isTrue();
                thanhCong(duyet(mvc, b, p, key(), 179000));
                assertThat(trangThai(p)).isEqualTo("da_chap_thuan");
            } finally {
                daDuyet.countDown();
            }
            // GET đã đọc phiếu trước khi duyệt nên cả hai khoản bù vẫn phải bằng 0.
            ketQua.get(10, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath(dong + ".id").value(p.toString()))
                    .andExpect(jsonPath(dong + ".trangThai").value("cho_giai_quyet"))
                    .andExpect(jsonPath(dong + ".soTienDaBuPhieuNayVnd").value(0))
                    .andExpect(jsonPath(dong + ".tongDaBuGiaoDichGocVnd").value(0));
        }
        kiemSo(179000, 1, 1);
    }

    @Test
    void lo01HaiAdminCungQuyetDinhChiMotLanCongVi() throws Exception {
        var sanSang = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var ketQua = List.of(a, b).stream().map(u -> pool.submit(() -> {
                sanSang.countDown();
                assertThat(sanSang.await(10, TimeUnit.SECONDS)).isTrue();
                return duyet(mvc, u, p, key(), 50000);
            })).toList();
            List<Integer> ma = new ArrayList<>();
            for (var f : ketQua) {
                var r = f.get(15, TimeUnit.SECONDS);
                int code = r.andReturn().getResponse().getStatus();
                ma.add(code);
                if (code == 409) xungDot(r, "PHIEU_DA_XU_LY");
            }
            assertThat(ma).containsExactlyInAnyOrder(200, 409);
        }
        kiemSo(50000, 1, 1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void ts018Lo02BoiHoanVaDieuChinhCaHaiThuTu(boolean duyetTruoc) throws Exception {
        var dangKhoa = new CountDownLatch(1);
        var tiepTuc = new CountDownLatch(1);
        var bu = new PostgreSqlDieuChinhViRepository(runtime) {
            @Override
            public BigDecimal tongDaBuThietHai(UUID id) {
                BigDecimal tong = super.tongDaBuThietHai(id);
                dangKhoa.countDown();
                try {
                    assertThat(tiepTuc.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
                return tong;
            }
        };
        var dau = api(new PostgreSqlKhieuNaiRepository(runtime), bu, new PostgreSqlQuanTriTaiKhoanRepository(runtime));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var thang = pool.submit(() -> duyetTruoc ? duyet(dau, a, p, key(), 120000) : dieuChinh(dau));
            Future<ResultActions> sau;
            try {
                assertThat(dangKhoa.await(10, TimeUnit.SECONDS)).isTrue();
                // Xác nhận giao dịch đầu đang giữ khóa dòng thật trên một kết nối khác.
                assertThatThrownBy(() -> runtime.queryForObject(
                        "SELECT id FROM se214.tai_khoan WHERE id=? FOR UPDATE NOWAIT", UUID.class, chu.id()))
                        .rootCause().isInstanceOfSatisfying(java.sql.SQLException.class,
                                ex -> assertThat(ex.getSQLState()).isEqualTo("55P03"));
                var daVao = new CountDownLatch(1);
                sau = pool.submit(() -> {
                    daVao.countDown();
                    return duyetTruoc ? dieuChinh(mvc) : duyet(mvc, a, p, key(), 120000);
                });
                assertThat(daVao.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> sau.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                tiepTuc.countDown();
            }
            thang.get(10, TimeUnit.SECONDS).andExpect(status().is(duyetTruoc ? 200 : 201));
            xungDot(sau.get(10, TimeUnit.SECONDS), VUOT);
        }
        int tien = duyetTruoc ? 120000 : 100000;
        kiemSo(tien, 1, 1);
        assertThat(trangThai(p)).isEqualTo(duyetTruoc ? "da_chap_thuan" : "cho_giai_quyet");
        mvc.perform(get(API + "/" + p).cookie(cookie(a))).andExpect(jsonPath("$.tongDaBuGiaoDichGocVnd").value(tien));
    }

    private UUID tru(long tien, String tt) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.giao_dich_vi(id,vi_id,loai,trang_thai,chieu_bien_dong,so_tien,so_du_truoc,
                    so_du_sau,ma_y_dinh,du_lieu_bam,ket_qua_json)
                VALUES (?,?,'mua_goi',?,'tru',?,?,0,?,'bam','{}'::jsonb)
                """, id, vi, tt, tien, tien, key());
        return id;
    }

    private UUID gui(UUID tx, UUID truoc) throws Exception {
        var file = new MockMultipartFile("file", "a.png", "image/png", PostgreSqlKhieuNaiTests.anh("png"));
        var anh = mvc.perform(ghi(multipart("/api/complaint-images").file(file), chu, key()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        Map<String, Object> data = new HashMap<>();
        data.put("lyDo", "Lỗi gói " + tx);
        data.put("giaoDichGocId", tx);
        data.put("anhBangChungIds", List.of(json.readTree(anh.getContentAsByteArray()).get("id").asString()));
        if (truoc != null) {
            data.put("phieuTruocId", truoc);
            data.put("canCuBoSung", "Có bằng chứng mới");
        }
        var res = ghiJson(mvc, chu, "/api/me/complaints", key(), data).andExpect(status().isCreated());
        return UUID.fromString(json.readTree(res.andReturn().getResponse().getContentAsByteArray()).get("id").asString());
    }

    private ResultActions ghiJson(MockMvc client, Nguoi u, String url, String key, Object body) throws Exception {
        return client.perform(ghi(post(url), u, key).contentType("application/json").content(json.writeValueAsBytes(body)));
    }

    private static String duong(UUID id) {
        return API + "/" + id + "/decision";
    }

    private ResultActions duyet(MockMvc client, Nguoi u, UUID id, String key, Object tien) throws Exception {
        return ghiJson(client, u, duong(id), key, Map.of("quyetDinh", "da_chap_thuan",
                "soTienBuVnd", tien, "lyDo", "Xác nhận thiệt hại"));
    }

    private ResultActions tuChoi(UUID id, String key) throws Exception {
        var data = new HashMap<String,Object>();
        data.put("quyetDinh", "da_tu_choi");
        data.put("lyDo", "\u2003Thiếu căn cứ\u00a0");
        data.put("soTienBuVnd", null);
        return ghiJson(mvc, a, duong(id), key, data);
    }

    private ResultActions dieuChinh(MockMvc client) throws Exception {
        return ghiJson(client, b, "/api/admin/wallets/" + chu.id() + "/adjustments", key(),
                Map.of("chieuBienDong", "cong", "soTienVnd", 100000, "laBuThietHai", true,
                        "giaoDichGocId", goc, "lyDo", "Bù thiệt hại"));
    }

    private JsonNode thanhCong(ResultActions kq) throws Exception {
        var res = kq.andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Vary", "Cookie")).andReturn().getResponse();
        return json.readTree(res.getContentAsByteArray());
    }

    private void xungDot(ResultActions kq, String ma) throws Exception {
        kq.andExpect(status().isConflict()).andExpect(jsonPath("$.maLoi").value(ma));
    }

    private String trangThai(UUID id) {
        return runtime.queryForObject("SELECT trang_thai FROM se214.khieu_nai_giao_dich WHERE id=?", String.class, id);
    }

    private void kiemSo(long soDu, int soDong, int soAudit) {
        assertThat(runtime.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id=?", Long.class, vi))
                .isEqualTo(soDu);
        assertThat(runtime.queryForObject("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id=? AND chieu_bien_dong='cong'",
                Integer.class, vi)).isEqualTo(soDong);
        assertThat(runtime.queryForObject("SELECT count(*) FROM se214.boi_hoan_dieu_chinh_vi WHERE vi_id=?",
                Integer.class, vi)).isEqualTo(soDong);
        assertThat(runtime.queryForObject("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id=?",
                Integer.class, chu.id())).isEqualTo(soAudit);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private Cookie cookie(Nguoi u) {
        return new Cookie(cookies.getSessionCookieName(), u.cookie());
    }

    private <T extends AbstractMockHttpServletRequestBuilder<T>> T ghi(T req, Nguoi u, String key) {
        String csrf = session.issueSessionCsrfToken(u.cookie());
        return req.cookie(cookie(u), new Cookie(cookies.getCsrfCookieName(), csrf))
                .header("X-CSRF-Token", csrf).header("Origin", "https://localhost").header("Idempotency-Key", key);
    }

    private Nguoi nguoi(VaiTroTaiKhoan role) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(id, UUID.randomUUID(), id + "@example.test", "Người thử",
                "0901234567", role, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, now, now, now));
        String raw = key();
        phien.save(new PhienXacThuc(UUID.randomUUID(), id, session.hashSessionCookie(raw), 0L, now, null, null,
                UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1", 0L, null, null, false));
        return new Nguoi(id, raw);
    }
}
