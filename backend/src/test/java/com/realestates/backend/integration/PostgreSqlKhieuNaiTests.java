package com.realestates.backend.integration;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.controller.CsrfAndOriginProtectionFilter;
import com.realestates.backend.auth.domain.*;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.complaint.application.AnhKhieuNaiService;
import com.realestates.backend.complaint.application.KhieuNaiService;
import com.realestates.backend.complaint.controller.KhieuNaiController;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.infrastructure.PostgreSqlKhieuNaiRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.KiemTraAnh;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.wallet.infrastructure.PostgreSqlDieuChinhViRepository;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlKhieuNaiTests {
    private static final String PHIEU = "/api/me/complaints";
    private static final String ANH = "/api/complaint-images";
    private static final String LY_DO = "Gói đã mua chưa được kích hoạt";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] WEBP = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");

    @Autowired JdbcTemplate db;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository phien;
    @Autowired AuthBrowserSessionLifecyclePort session;
    @Autowired AuthSessionCookieConfig cookies;
    private JdbcTemplate runtime;
    private PostgreSqlKhieuNaiRepository repo;
    private MockMvc mvc;
    private AnhKhieuNaiService worker;
    private Nguoi u1, u2, admin, kdv;
    private UUID vi, goc;
    private final KhoThu kho = new KhoThu();

    record Nguoi(UUID id, String cookie) {}

    @BeforeEach
    void setup() {
        QuanTriRuntimeRole.apQuyen(db);
        runtime = new JdbcTemplate(QuanTriRuntimeRole.dataSource(db.getDataSource()));
        assertThat(runtime.queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        repo = new PostgreSqlKhieuNaiRepository(runtime);
        mvc = api(repo);
        worker = new AnhKhieuNaiService(quyen(), repo, new AnhBangChungStorage(kho));
        u1 = nguoi(NGUOI_DUNG);
        u2 = nguoi(NGUOI_DUNG);
        admin = nguoi(QUAN_TRI_VIEN);
        kdv = nguoi(KIEM_DUYET_VIEN);
        vi = UUID.randomUUID();
        db.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 0)", vi, u1.id());
        goc = muaGoi();
    }

    private CurrentPermissionAndCsrfService quyen() {
        DataSource ds = runtime.getDataSource();
        return new CurrentPermissionAndCsrfService(new PostgreSqlTaiKhoanRepository(runtime),
                new PostgreSqlPhienXacThucRepository(runtime), session, List.of("https://localhost"), null,
                new TransactionTemplate(new DataSourceTransactionManager(ds)));
    }

    private MockMvc api(KhieuNaiRepository adapter) {
        var auth = quyen();
        var khieuNai = new KhieuNaiService(auth, adapter, new PostgreSqlDieuChinhViRepository(runtime));
        var anh = new AnhKhieuNaiService(auth, adapter, new AnhBangChungStorage(kho));
        return MockMvcBuilders.standaloneSetup(new KhieuNaiController(khieuNai, anh, cookies))
                .setControllerAdvice(new AuthExceptionHandler())
                .addFilters(new CsrfAndOriginProtectionFilter(auth, cookies)).build();
    }

    @Test
    void ts011KhacChuVaKhongTonTaiDeu404() throws Exception {
        UUID id = tai(u2);
        for (UUID tx : List.of(goc, UUID.randomUUID())) {
            gui(mvc, u2, key(), body(tx, List.of(id))).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        }
        gui(mvc, u1, key(), body(goc, List.of(id))).andExpect(status().isBadRequest());
        assertThat(soPhieu()).isZero();
        assertThat(repo.timAnh(id).orElseThrow().trangThai()).isEqualTo("tam");
    }

    @Test
    void ts012Lo06HaiYeuCauDongThoiChiMotPhieuCho() throws Exception {
        MockMvc mayHai = api(new PostgreSqlKhieuNaiRepository(runtime));
        var a = body(goc, List.of(tai(u1)));
        var b = body(goc, List.of(tai(u1)));
        CountDownLatch sanSang = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = List.of(mvc, mayHai).stream().map(client -> pool.submit(() -> {
                sanSang.countDown();
                cho(sanSang);
                return gui(client, u1, key(), client == mvc ? a : b).andReturn().getResponse();
            })).toList();
            List<Integer> codes = new ArrayList<>();
            for (var result : results) {
                var response = result.get(20, TimeUnit.SECONDS);
                codes.add(response.getStatus());
                if (response.getStatus() == 409) {
                    assertThat(response.getContentAsString()).contains("DA_CO_PHIEU_CHO_GIAI_QUYET");
                }
            }
            assertThat(codes).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(soPhieu()).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM se214.anh_khieu_nai WHERE nguoi_tai_id=? AND trang_thai='da_gan'",
                Integer.class, u1.id())).isOne();
    }

    @Test
    void ts013GuiLaiSauTuChoiVaSauBuMotPhan() throws Exception {
        for (int bu : List.of(0, 100000)) {
            UUID tx = muaGoi();
            UUID cu = id(gui(mvc, u1, key(), body(tx, List.of(tai(u1)))));
            quyetDinhMau(tx, cu, bu);
            UUID anhMoi = tai(u1);
            var yc = body(tx, List.of(anhMoi));
            gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
            yc.put("phieuTruocId", cu);
            gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
            for (String sai : Arrays.asList(null, "", " ", "\u2003", "\u00a0", "\u00a0\u2003 ", "\u0085")) {
                yc.put("canCuBoSung", sai);
                gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
            }
            assertThat(repo.dem(new KhieuNaiRepository.BoLoc(u1.id(), tx, null))).isOne();
            assertThat(repo.timAnh(anhMoi).orElseThrow().trangThai()).isEqualTo("tam");
            yc.put("canCuBoSung", "\u00a0Ảnh mới\u2003");
            yc.put("phieuTruocId", UUID.randomUUID());
            gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
            yc.put("phieuTruocId", cu);
            gui(mvc, u1, key(), yc).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.phieuTruocId").value(cu.toString()))
                    .andExpect(jsonPath("$.canCuBoSung").value("Ảnh mới"))
                    .andExpect(jsonPath("$.tongDaBuGiaoDichGocVnd").value(bu))
                    .andExpect(jsonPath("$.phanThietHaiChuaBuVnd").value(179000 - bu))
                    .andExpect(jsonPath("$.soTienDaBuPhieuNayVnd").value(0))
                    .andExpect(jsonPath("$.lichSuPhieuLienQuan[0].soTienDaBuPhieuNayVnd").value(bu));
        }
    }

    @Test
    void d15DocTongBuGomCaBoiHoanVaDieuChinh() throws Exception {
        UUID p = id(gui(mvc, u1, key(), body(goc, List.of(tai(u1)))));
        quyetDinhMau(goc, p, 100000);
        UUID gd = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    giao_dich_goc_id, ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, 'dieu_chinh_admin', 'cong', 20000, 100000, 120000, ?, ?, 'bam', '{}'::jsonb)
                """, gd, vi, goc, key());
        db.update("""
                INSERT INTO se214.boi_hoan_dieu_chinh_vi(giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai,
                    la_bu_thiet_hai, giao_dich_goc_id, ly_do)
                VALUES (?, ?, ?, 'dieu_chinh', true, ?, 'Điều chỉnh bù thêm')
                """, gd, vi, admin.id(), goc);
        mvc.perform(get(PHIEU + "/" + p).cookie(cookie(u1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.soTienDaBuPhieuNayVnd").value(100000))
                .andExpect(jsonPath("$.tongDaBuGiaoDichGocVnd").value(120000))
                .andExpect(jsonPath("$.phanThietHaiChuaBuVnd").value(59000));
    }

    @Test
    void ts014KiemSoLuongThuTuVaHanAnh() throws Exception {
        for (int n : List.of(0, 1, 5, 6)) {
            List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ids.add(tai(u1));
            }
            var kq = gui(mvc, u1, key(), body(muaGoi(), ids));
            if (n == 0 || n == 6) {
                kq.andExpect(status().isBadRequest());
            } else {
                UUID id = id(kq);
                assertThat(repo.anhCuaPhieu(id)).extracting(KhieuNaiRepository.Anh::id).containsExactlyElementsOf(ids);
                gui(mvc, u1, key(), body(muaGoi(), ids)).andExpect(status().isBadRequest());
            }
        }
        UUID hetHan = tai(u1);
        db.update("UPDATE se214.anh_khieu_nai SET tao_luc = ? WHERE id=?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(3601)), hetHan);
        var moi = tai(u1);
        gui(mvc, u1, key(), body(goc, List.of(moi, moi))).andExpect(status().isBadRequest());
        gui(mvc, u1, key(), body(goc, List.of(moi, hetHan))).andExpect(status().isBadRequest());
        assertThat(repo.timAnh(moi).orElseThrow().trangThai()).isEqualTo("tam");
        assertThat(db.queryForObject("SELECT count(*) FROM se214.khieu_nai_giao_dich WHERE vi_id=?", Integer.class, vi))
                .isEqualTo(2);
    }

    @Test
    void ts015KiemByteThucVaBienMuoiTrieu() throws Exception {
        upload(u1, key(), anh("jpg")).andExpect(status().isCreated()).andExpect(jsonPath("$.dinhDang").value("image/jpeg"));
        upload(u1, key(), WEBP).andExpect(status().isCreated()).andExpect(jsonPath("$.dinhDang").value("image/webp"));
        byte[] png = pngDung10M();
        upload(u1, key(), png).andExpect(status().isCreated()).andExpect(jsonPath("$.dinhDang").value("image/png"))
                .andExpect(jsonPath("$.kichThuocByte").value(10000000));
        upload(u1, key(), "%PDF-1.7".getBytes()).andExpect(status().isBadRequest());
        upload(u1, key(), new byte[0]).andExpect(status().isBadRequest());
        upload(u1, key(), Arrays.copyOf(png, 10000001)).andExpect(status().is(413))
                .andExpect(jsonPath("$.maLoi").value("NOI_DUNG_QUA_LON"));
    }

    @Test
    void ts015PngDungCrcNhungIdatRongBiTuChoiTruocKhiGhi() throws Exception {
        byte[] hong = HexFormat.of().parseHex("89504e470d0a1a0a"
                + "0000000d49484452000000010000000108060000001f15c489"
                + "000000004944415435af061e"
                + "0000000049454e44ae426082");
        assertThat(KiemTraAnh.nhanDang(hong)).contains(DinhDangAnh.PNG);
        String key = key();
        upload(u1, key, hong).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        assertThat(kho.khoa).isNull();
        assertThat(repo.phatLaiAnh(u1.id(), key)).isEmpty();
        assertThat(soPhieu()).isZero();
    }

    @Test
    void ts016ReplayAnhVaPhieuKiemLaiQuyen() throws Exception {
        String key = key();
        UUID anh = id(upload(u1, key, WEBP));
        upload(u1, key, WEBP).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(anh.toString()));
        upload(u1, key, anh("png")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        var yc = body(goc, List.of(anh));
        UUID id = id(gui(mvc, u1, key, yc));
        gui(mvc, u1, key, yc).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
        var khac = new HashMap<>(yc);
        khac.put("lyDo", "Lý do khác với lần trước");
        gui(mvc, u1, key, khac).andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        assertThat(soPhieu()).isOne();
        db.update("UPDATE se214.tai_khoan SET vai_tro='kiem_duyet_vien' WHERE id=?", u1.id());
        gui(mvc, u1, key, yc).andExpect(status().isForbidden());
        upload(u1, key, WEBP).andExpect(status().isForbidden());
    }

    @Test
    void ts017ChiChuVaAdminDuocDocAnhDaGan() throws Exception {
        UUID id = tai(u1);
        String url = ANH + "/" + id + "/content";
        mvc.perform(get(url).cookie(cookie(admin))).andExpect(status().isNotFound());
        mvc.perform(get(url).cookie(cookie(u1))).andExpect(status().isOk());
        UUID p = id(gui(mvc, u1, key(), body(goc, List.of(id)))
                .andExpect(jsonPath("$.anhBangChung[0].urlNoiDung").value(url))
                .andExpect(jsonPath("$.nguoiGuiId").value(u1.id().toString()))
                .andExpect(jsonPath("$.thietHaiXacMinhToiDaVnd").value(179000)));
        for (var req : List.of(get(url), get(url).cookie(cookie(u2)), get(url).cookie(cookie(kdv)))) {
            mvc.perform(req).andExpect(status().isNotFound()).andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        }
        for (Nguoi n : List.of(u1, admin)) {
            mvc.perform(get(url).cookie(cookie(n))).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("Vary", "Cookie"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(content().contentType("image/webp")).andExpect(content().bytes(WEBP));
        }
        mvc.perform(get(PHIEU + "/" + p).cookie(cookie(u2))).andExpect(status().isNotFound());
        mvc.perform(get(PHIEU + "/" + p).cookie(cookie(u1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(p.toString())).andExpect(jsonPath("$.lichSuPhieuLienQuan").isEmpty());
        mvc.perform(get(PHIEU).cookie(cookie(u2))).andExpect(jsonPath("$.tongSo").value(0));
        mvc.perform(get(PHIEU).cookie(cookie(u1)).param("trangThai", "cho_giai_quyet")
                .param("giaoDichGocId", goc.toString())).andExpect(jsonPath("$.tongSo").value(1))
                .andExpect(jsonPath("$.noiDung[0].soLuongAnh").value(1))
                .andExpect(jsonPath("$.noiDung[0].soTienGiaoDichGocVnd").value(179000))
                .andExpect(jsonPath("$.trang").value(0)).andExpect(jsonPath("$.kichThuoc").value(20));
        mvc.perform(get(PHIEU).cookie(cookie(u1)).param("trang", "1")).andExpect(jsonPath("$.noiDung").isEmpty());
        mvc.perform(get(PHIEU).cookie(cookie(u1)).param("trangThai", "da_tu_choi")).andExpect(jsonPath("$.tongSo").value(0));
        mvc.perform(get(PHIEU).cookie(cookie(admin))).andExpect(status().isForbidden());
        mvc.perform(get(PHIEU)).andExpect(status().isUnauthorized());
    }

    @Test
    void chanCsrfKhoaNganVaLyDoToanKhoangTrang() throws Exception {
        mvc.perform(post(PHIEU).cookie(cookie(u1))).andExpect(status().isForbidden());
        UUID a = tai(u1);
        var yc = body(goc, List.of(a));
        gui(mvc, u1, "1234567", yc).andExpect(status().isBadRequest());
        yc.put("nguoiGuiId", u2.id());
        gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
        yc.remove("nguoiGuiId");
        yc.put("lyDo", 123456789012L);
        gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
        for (String lyDo : List.of("\u2003".repeat(12), "\u00a0".repeat(12), "123456789", "a".repeat(2001))) {
            yc.put("lyDo", lyDo);
            gui(mvc, u1, key(), yc).andExpect(status().isBadRequest());
        }
        yc.put("lyDo", "\u00a0" + LY_DO + "\u2003");
        gui(mvc, u1, "12345678", yc).andExpect(status().isCreated()).andExpect(jsonPath("$.lyDo").value(LY_DO));
    }

    @Test
    void lo07GanVaDonAnhTranhChapCaHaiThuTu() throws Exception {
        for (boolean ganTruoc : List.of(false, true)) {
            UUID a = tai(u1);
            UUID tx = muaGoi();
            CountDownLatch denMoc = new CountDownLatch(1);
            CountDownLatch tiepTuc = new CountDownLatch(1);
            var client = api(new PostgreSqlKhieuNaiRepository(runtime) {
                @Override
                public void taoVaGanAnh(Phieu p, List<UUID> ids, Clock clock) {
                    if (ganTruoc) {
                        super.taoVaGanAnh(p, ids, clock);
                    }
                    denMoc.countDown();
                    cho(tiepTuc);
                    if (!ganTruoc) {
                        super.taoVaGanAnh(p, ids, clock);
                    }
                }
            });
            try (var pool = Executors.newFixedThreadPool(2)) {
                var gui = pool.submit(() -> gui(client, u1, key(), body(tx, List.of(a))).andReturn().getResponse());
                try {
                    cho(denMoc);
                    var don = pool.submit(() -> worker.donQuaHan(Instant.now().plusSeconds(3601)));
                    if (ganTruoc) {
                        // Xác nhận UPDATE của worker đang chờ khóa ảnh cho tới khi giao dịch gửi commit.
                        long han = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                        while (!workerDangChoKhoa() && System.nanoTime() < han) {
                            Thread.sleep(20);
                        }
                        assertThat(workerDangChoKhoa()).isTrue();
                    } else {
                        don.get(10, TimeUnit.SECONDS);
                    }
                    tiepTuc.countDown();
                    don.get(10, TimeUnit.SECONDS);
                    assertThat(gui.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(ganTruoc ? 201 : 400);
                } finally {
                    tiepTuc.countDown();
                }
            }
            if (ganTruoc) {
                assertThat(repo.timAnh(a).orElseThrow().trangThai()).isEqualTo("da_gan");
                assertThat(kho.tonTai(repo.timAnh(a).orElseThrow().khoaTep())).isTrue();
            } else {
                assertThat(repo.timAnh(a)).isEmpty();
                assertThat(repo.dem(new KhieuNaiRepository.BoLoc(u1.id(), tx, null))).isZero();
            }
        }
    }

    private boolean workerDangChoKhoa() {
        return db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE wait_event_type = 'Lock'
                               AND query LIKE '%UPDATE se214.anh_khieu_nai SET trang_thai%cho_don%')
                """, Boolean.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void khoGhiMuonSauTimeoutVaXoaBuKhongThayTep(boolean donTruocKhiThuLai) throws Exception {
        String key = key();
        kho.truocKhiLuu = () -> { throw new AuthProviderUnavailableException("Timeout khi lưu"); };
        upload(u1, key, WEBP).andExpect(status().isServiceUnavailable());
        String cu = kho.xoaKhongThay;
        assertThat(cu).isNotNull();
        assertThat(repo.phatLaiAnh(u1.id(), key)).isEmpty();
        Instant moc = Instant.now();
        if (donTruocKhiThuLai) {
            worker.donQuaHan(moc);
        }
        assertThat(runtime.queryForObject("""
                SELECT count(*) FROM se214.anh_khieu_nai
                WHERE khoa_tep=? AND trang_thai='cho_don' AND ma_y_dinh<>?
                """, Integer.class, cu, key)).isOne();

        kho.truocKhiLuu = () -> {};
        UUID moi = id(upload(u1, key, WEBP));
        id(gui(mvc, u1, key(), body(goc, List.of(moi))));
        String khoaMoi = repo.timAnh(moi).orElseThrow().khoaTep();
        assertThat(khoaMoi).isNotEqualTo(cu);
        if (!donTruocKhiThuLai) {
            worker.donQuaHan(moc.plusSeconds(301));
        }
        assertThat(kho.tonTai(cu)).isFalse();
        assertThat(runtime.queryForObject("""
                SELECT count(*) FROM se214.anh_khieu_nai WHERE khoa_tep=? AND trang_thai='cho_don'
                """, Integer.class, cu)).isOne();
        kho.luu(cu, WEBP, "image/webp"); // Kho hoàn tất lần ghi đầu sau khi client đã thử lại.
        assertThat(kho.tonTai(cu)).isTrue();
        worker.donQuaHan(moc.plusSeconds(7200));
        assertThat(kho.tonTai(cu)).isFalse();
        assertThat(runtime.queryForObject("SELECT count(*) FROM se214.anh_khieu_nai WHERE khoa_tep=?",
                Integer.class, cu)).isZero();
        assertThat(repo.phatLaiAnh(u1.id(), key).orElseThrow().id()).isEqualTo(moi);
        assertThat(kho.doc(khoaMoi)).containsExactly(WEBP);
        mvc.perform(get(ANH + "/" + moi + "/content").cookie(cookie(u1)))
                .andExpect(status().isOk()).andExpect(content().bytes(WEBP));
    }

    @Test
    @Timeout(30)
    void choTaiQuaHanSauKhiTienTrinhDungKhongChanLoDonTiepTheo() throws Exception {
        Instant moc = Instant.now();
        List<String> khoaCu = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            UUID id = UUID.randomUUID();
            String khoa = "complaints/" + id + ".webp";
            khoaCu.add(khoa);
            repo.themAnh(new KhieuNaiRepository.Anh(id, u1.id(), khoa, "a.webp", "image/webp",
                    WEBP.length, "a".repeat(64), key(), moc.minusSeconds(3601), "cho_tai"));
        }
        UUID tam = tai(u1);
        String khoaTam = repo.timAnh(tam).orElseThrow().khoaTep();
        worker.donQuaHan(moc.plusSeconds(7200));
        assertThat(repo.timAnh(tam)).isEmpty();
        assertThat(kho.tonTai(khoaTam)).isFalse();

        var sauKhoiDong = new AnhKhieuNaiService(quyen(), new PostgreSqlKhieuNaiRepository(runtime),
                new AnhBangChungStorage(kho));
        Instant sau30Ngay = moc.plusSeconds(TimeUnit.DAYS.toSeconds(30));
        sauKhoiDong.donQuaHan(sau30Ngay);
        assertThat(runtime.queryForList("""
                SELECT khoa_tep FROM se214.anh_khieu_nai WHERE nguoi_tai_id=? AND trang_thai='cho_don'
                """, String.class, u1.id())).containsExactlyInAnyOrderElementsOf(khoaCu);
        khoaCu.forEach(khoa -> kho.luu(khoa, WEBP, "image/webp"));
        sauKhoiDong.donQuaHan(sau30Ngay.plusSeconds(7200));
        assertThat(khoaCu).noneMatch(kho::tonTai);
        assertThat(runtime.queryForObject("SELECT count(*) FROM se214.anh_khieu_nai WHERE nguoi_tai_id=?",
                Integer.class, u1.id())).isZero();
    }

    @Test
    void anhTamQuaHanDaMatTepVanDonDuocHang() throws Exception {
        UUID id = tai(u1);
        var anh = repo.timAnh(id).orElseThrow();
        kho.xoa(anh.khoaTep());
        worker.donQuaHan(Instant.now().plusSeconds(3601));
        assertThat(repo.timAnh(id)).isEmpty();
        assertThat(repo.phatLaiAnh(u1.id(), anh.maYDinh())).isEmpty();
    }

    @Test
    void thuLaiKhiLuuVaXoaBuCungLoi() throws Exception {
        String key = key();
        kho.matPhanHoiPut = true;
        kho.loiXoaSauPut = true;
        upload(u1, key, WEBP).andExpect(status().isServiceUnavailable());
        String cu = kho.khoa;
        assertThat(kho.tonTai(cu)).isTrue();
        assertThat(repo.phatLaiAnh(u1.id(), key)).isEmpty();
        kho.matPhanHoiPut = false;
        kho.loiXoaSauPut = false;
        UUID moi = id(upload(u1, key, WEBP));
        kiemTraHaiTep(key, cu, moi);
    }

    @Test
    void tiepQuanChoTaiSauKhiTienTrinhDung() throws Exception {
        String key = key();
        UUID cu = UUID.randomUUID();
        String khoa = "complaints/" + cu + ".webp";
        String bam = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(WEBP));
        repo.themAnh(new KhieuNaiRepository.Anh(cu, u1.id(), khoa, "a.webp", "image/webp",
                WEBP.length, bam, key, Instant.now(), "cho_tai"));
        upload(u1, key, WEBP).andExpect(status().isServiceUnavailable());
        quaHanTai(key);
        upload(u1, key, anh("png")).andExpect(status().isConflict());
        UUID moi = id(upload(u1, key, WEBP));
        assertThat(moi).isNotEqualTo(cu);
        assertThat(repo.xacNhan(cu, Instant.EPOCH)).isFalse();
        kiemTraHaiTep(key, khoa, moi);
    }

    @Test
    void putCuVeMuonSauTiepQuanVaDonKhongMatTepMoi() throws Exception {
        String key = key();
        var batDau = new CountDownLatch(1);
        var choVe = new CountDownLatch(1);
        kho.truocKhiLuu = () -> {
            batDau.countDown();
            cho(choVe);
        };
        try (var pool = Executors.newSingleThreadExecutor()) {
            var cu = pool.submit(() -> upload(u1, key, WEBP).andReturn().getResponse());
            UUID moi;
            String khoaCu;
            try {
                cho(batDau);
                khoaCu = repo.phatLaiAnh(u1.id(), key).orElseThrow().khoaTep();
                kho.truocKhiLuu = () -> {};
                quaHanTai(key);
                moi = id(upload(u1, key, WEBP));
                // Worker khác tiến trình chạy trước khi PUT cũ ghi tệp vào kho.
                worker.donQuaHan(Instant.now());
                assertThat(runtime.queryForObject("""
                        SELECT count(*) FROM se214.anh_khieu_nai WHERE khoa_tep=? AND trang_thai='cho_don'
                        """, Integer.class, khoaCu)).isOne();
                kho.loiXoaSauPut = true;
            } finally {
                choVe.countDown();
            }
            assertThat(cu.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(400);
            assertThat(kho.tonTai(khoaCu)).isTrue();
            kho.loiXoaSauPut = false;
            kiemTraHaiTep(key, khoaCu, moi);
        }
    }

    private void quaHanTai(String key) {
        assertThat(runtime.update("""
                UPDATE se214.anh_khieu_nai SET tao_luc = now() - interval '6 minutes'
                WHERE nguoi_tai_id=? AND ma_y_dinh=? AND trang_thai='cho_tai'
                """, u1.id(), key)).isOne();
    }

    private void kiemTraHaiTep(String key, String cu, UUID moi) throws Exception {
        var a = repo.phatLaiAnh(u1.id(), key).orElseThrow();
        assertThat(a.id()).isEqualTo(moi);
        assertThat(a.khoaTep()).isNotEqualTo(cu);
        assertThat(runtime.queryForObject("""
                SELECT count(*) FROM se214.anh_khieu_nai
                WHERE khoa_tep=? AND trang_thai='cho_don' AND ma_y_dinh<>?
                """, Integer.class, cu, key)).isOne();
        worker.donQuaHan(Instant.now());
        assertThat(kho.tonTai(cu)).isFalse();
        assertThat(kho.doc(a.khoaTep())).containsExactly(WEBP);
        upload(u1, key, WEBP).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(moi.toString()));
    }

    @Test
    void tenTepChuaNulBiChanTruocKhiGhi() throws Exception {
        String key = key();
        var file = new MockMultipartFile("file", "anh\0loi.webp", "image/webp", WEBP);
        var client = api(new PostgreSqlKhieuNaiRepository(runtime) {
            @Override
            public void themAnh(Anh a) {
                fail("Không được INSERT tên tệp chứa NUL");
            }
        });
        client.perform(ghi(multipart(ANH).file(file), u1, key)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
        assertThat(repo.phatLaiAnh(u1.id(), key)).isEmpty();
        assertThat(kho.khoa).isNull();
    }

    @Test
    void workerDonTruocKhiTaiXongVaXoaBuLoiVanGiuKhoaTep() {
        kho.truocKhiLuu = () -> worker.donQuaHan(Instant.now().plusSeconds(3601));
        kho.loiXoaSauPut = true;
        var service = new AnhKhieuNaiService(quyen(), repo, new AnhBangChungStorage(kho));
        assertThatThrownBy(() -> service.tai(u1.cookie(), key(), () -> new AnhKhieuNaiService.Tep("a.webp", WEBP)))
                .isInstanceOf(com.realestates.backend.complaint.domain.LoiKhieuNai.class);
        kiemTraDonLai();
    }

    @Test
    void loiGhiTx2VaXoaBuKhongLamMoCoiTep() {
        kho.loiXoaSauPut = true;
        var loiDb = new PostgreSqlKhieuNaiRepository(runtime) {
            @Override
            public boolean xacNhan(UUID id, Instant hanDuoi) {
                super.xacNhan(id, hanDuoi);
                throw new IllegalStateException("Lỗi TX2");
            }
        };
        var service = new AnhKhieuNaiService(quyen(), loiDb, new AnhBangChungStorage(kho));
        assertThatThrownBy(() -> service.tai(u1.cookie(), key(), () -> new AnhKhieuNaiService.Tep("a.webp", WEBP)))
                .hasMessage("Lỗi TX2");
        kiemTraDonLai();
    }

    private void kiemTraDonLai() {
        assertThat(kho.tonTai(kho.khoa)).isTrue();
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.anh_khieu_nai WHERE khoa_tep=?", String.class,
                kho.khoa)).isEqualTo("cho_don");
        kho.loiXoaSauPut = false;
        worker.donQuaHan(Instant.now());
        assertThat(kho.tonTai(kho.khoa)).isFalse();
        assertThat(db.queryForObject("SELECT count(*) FROM se214.anh_khieu_nai WHERE khoa_tep=?", Integer.class,
                kho.khoa)).isZero();
    }

    private static class KhoThu extends InMemoryAnhStorageAdapter {
        Runnable truocKhiLuu = () -> {};
        boolean loiXoaSauPut;
        boolean matPhanHoiPut;
        String khoa;
        String xoaKhongThay;

        @Override
        public void luu(String key, byte[] bytes, String mime) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(key).startsWith("complaints/");
            truocKhiLuu.run();
            super.luu(key, bytes, mime);
            khoa = key;
            if (matPhanHoiPut) {
                throw new AuthProviderUnavailableException("Mất phản hồi sau khi lưu");
            }
        }

        @Override
        public boolean xoaNeuTonTai(String key) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (loiXoaSauPut && key.equals(khoa)) {
                throw new IllegalStateException("Kho chưa xóa được tệp");
            }
            boolean daXoa = super.xoaNeuTonTai(key);
            if (!daXoa) {
                xoaKhongThay = key;
            }
            return daXoa;
        }
    }

    private static void cho(CountDownLatch chot) {
        try {
            assertThat(chot.await(15, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    static byte[] anh(String loai) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), loai, out);
        return out.toByteArray();
    }

    static byte[] pngDung10M() throws Exception {
        byte[] goc = anh("png");
        // Thêm chunk phụ hợp lệ trước IEND, tính CRC để kiểm đúng biên dung lượng.
        ByteBuffer buf = ByteBuffer.allocate(10_000_000);
        int n = buf.capacity() - goc.length - 12;
        buf.put(goc, 0, goc.length - 12).putInt(n);
        int start = buf.position();
        buf.putInt(0x726e4474).position(start + 4 + n);
        CRC32 crc = new CRC32();
        crc.update(buf.array(), start, n + 4);
        return buf.putInt((int) crc.getValue()).put(goc, goc.length - 12, 12).array();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static Map<String, Object> body(UUID tx, List<UUID> ids) {
        return new HashMap<>(Map.of("giaoDichGocId", tx, "lyDo", LY_DO, "anhBangChungIds", ids));
    }

    private static UUID id(ResultActions kq) throws Exception {
        var bytes = kq.andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Vary", "Cookie")).andReturn().getResponse().getContentAsByteArray();
        return UUID.fromString(JSON.readTree(bytes).get("id").asString());
    }

    private Cookie cookie(Nguoi u) {
        return new Cookie(cookies.getSessionCookieName(), u.cookie());
    }

    private <T extends AbstractMockHttpServletRequestBuilder<T>> T ghi(T req, Nguoi u, String key) {
        String csrf = session.issueSessionCsrfToken(u.cookie());
        return req.cookie(cookie(u), new Cookie(cookies.getCsrfCookieName(), csrf))
                .header("X-CSRF-Token", csrf).header("Origin", "https://localhost").header("Idempotency-Key", key);
    }

    private ResultActions gui(MockMvc client, Nguoi u, String key, Map<String, Object> data) throws Exception {
        return client.perform(ghi(post(PHIEU), u, key).contentType("application/json").content(JSON.writeValueAsBytes(data)));
    }

    private ResultActions upload(Nguoi u, String key, byte[] bytes) throws Exception {
        var file = new MockMultipartFile("file", "test.jpg", "image/jpeg", bytes);
        return mvc.perform(ghi(multipart(ANH).file(file), u, key));
    }

    private UUID tai(Nguoi u) throws Exception {
        return id(upload(u, key(), WEBP));
    }

    private int soPhieu() {
        return db.queryForObject("SELECT count(*) FROM se214.khieu_nai_giao_dich WHERE giao_dich_goc_id=?", Integer.class, goc);
    }

    private UUID muaGoi() {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, 'mua_goi', 'tru', 179000, 179000, 0, ?, 'bam', '{}'::jsonb)
                """, id, vi, key());
        return id;
    }

    private void quyetDinhMau(UUID tx, UUID p, int bu) {
        db.update("""
                UPDATE se214.khieu_nai_giao_dich SET trang_thai=?, nguoi_quyet_dinh_id=?, ly_do_quyet_dinh='Đã kiểm',
                    ma_y_dinh_quyet_dinh=?, du_lieu_bam_quyet_dinh='bam', quyet_dinh_luc=now() WHERE id=?
                """, bu == 0 ? "da_tu_choi" : "da_chap_thuan", admin.id(), key(), p);
        if (bu > 0) {
            UUID gd = UUID.randomUUID();
            db.update("""
                    INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau, giao_dich_goc_id)
                    VALUES (?, ?, 'hoan_tien', 'cong', ?, 0, ?, ?)
                    """, gd, vi, bu, bu, tx);
            db.update("""
                    INSERT INTO se214.boi_hoan_dieu_chinh_vi(giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai,
                        la_bu_thiet_hai, giao_dich_goc_id, khieu_nai_id, ly_do)
                    VALUES (?, ?, ?, 'boi_hoan', true, ?, ?, 'Bù một phần')
                    """, gd, vi, admin.id(), tx, p);
        }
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
