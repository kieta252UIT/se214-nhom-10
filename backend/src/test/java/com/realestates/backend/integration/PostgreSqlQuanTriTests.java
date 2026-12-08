package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.admin.application.QuanTriTaiKhoanService;
import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.dto.YeuCauKhoaTaiKhoan;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.infrastructure.PostgreSqlQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL thật cho nhánh Quản trị (V3): unique phiếu cho_admin khi hai KDV gửi đồng thời,
 * audit với tai_khoan_muc_tieu_id và Replay trên yeu_cau_ghi. Truy vết TSP-S2: TS2-040, TS2-056, TS2-058.
 */
@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlQuanTriTests {

    private static final Instant T0 = Instant.parse("2026-11-28T03:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TaiKhoanRepository taiKhoanRepository;

    @Autowired
    private PhienXacThucRepository phienXacThucRepository;

    @Autowired
    private AuthBrowserSessionLifecyclePort sessionLifecyclePort;

    @Autowired
    private CurrentPermissionAndCsrfService permissionAndCsrfService;

    @Autowired
    private QuanTriTaiKhoanRepository quanTriRepository;

    @Autowired
    private AnhTinRepository anhTinRepository;

    @Autowired
    private TinDangService tinDangService;

    private YeuCauKhoaService yeuCauKhoaService() {
        return new YeuCauKhoaService(permissionAndCsrfService, quanTriRepository, Clock.fixed(T0, ZoneOffset.UTC));
    }

    private QuanTriTaiKhoanService taiKhoanService() {
        return new QuanTriTaiKhoanService(
                permissionAndCsrfService, quanTriRepository, taiKhoanRepository, Clock.fixed(T0, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("TS2-040: hai KDV gửi phiếu cho cùng tài khoản đồng thời -> đúng một phiếu cho_admin")
    void haiKdvGuiPhieuDongThoi() throws Exception {
        Phien kdv1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien kdv2 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        taoBaTinViPham(chu, kdv1, nguoiGui);
        Map<String, Object> body = Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin");

        List<Object> ketQua = chayDongThoi(List.of(
                () -> yeuCauKhoaService().taoYeuCauKhoa(kdv1.cookie(), "k1-" + chu.id(), body),
                () -> yeuCauKhoaService().taoYeuCauKhoa(kdv2.cookie(), "k2-" + chu.id(), body)
        ));

        assertThat(ketQua.stream().filter(YeuCauKhoaTaiKhoan.class::isInstance).count()).isEqualTo(1);
        assertThat(ketQua.stream().filter(AdminConflictException.class::isInstance)
                .map(e -> ((AdminConflictException) e).getMaLoi()).toList())
                .containsExactly("YEU_CAU_KHOA_DANG_CHO");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_khoa_tai_khoan WHERE tai_khoan_bi_de_xuat_id = ?",
                Integer.class, chu.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("TS2-056/058: PATCH vai trò ghi audit + yeu_cau_ghi trên PostgreSQL")
    void capNhatTrenPostgres() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien u1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);

        TaiKhoanQuanTri sauPatch = taiKhoanService().capNhatTaiKhoan(
                admin.cookie(), u1.id(), "pg-patch-" + u1.id(), new LinkedHashMap<>(Map.of("vaiTro", "kiem_duyet_vien"))
        );
        assertThat(sauPatch.vaiTro()).isEqualTo("kiem_duyet_vien");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT vai_tro FROM se214.tai_khoan WHERE id = ?", String.class, u1.id())).isEqualTo("kiem_duyet_vien");

        List<Map<String, Object>> audit = jdbcTemplate.queryForList(
                "SELECT hanh_dong FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND tin_id IS NULL",
                u1.id()
        );
        assertThat(audit).extracting(r -> r.get("hanh_dong")).containsExactly("cap_nhat_tai_khoan");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id = ? AND loai_thao_tac = 'cap_nhat_tai_khoan_quan_tri'",
                Integer.class, admin.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("PATCH dưới role se214_runtime: lần đầu 200, gửi lại cùng key phát lại; chỉ một audit, không 42501")
    void capNhatVaGuiLaiDuoiRoleRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien u1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        KhoRuntime rt = khoRuntime();
        assertThat(rt.jdbc().queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        assertThat(rt.jdbc().queryForObject(
                "SELECT has_table_privilege('se214_runtime', 'se214.yeu_cau_ghi', 'UPDATE')", Boolean.class)).isFalse();
        QuanTriTaiKhoanService service = rt.taiKhoanService();
        Map<String, Object> body = Map.of("vaiTro", "kiem_duyet_vien");

        TaiKhoanQuanTri lanDau = service.capNhatTaiKhoan(admin.cookie(), u1.id(), "rt-patch-" + u1.id(), new LinkedHashMap<>(body));
        TaiKhoanQuanTri guiLai = service.capNhatTaiKhoan(admin.cookie(), u1.id(), "rt-patch-" + u1.id(), new LinkedHashMap<>(body));

        assertThat(lanDau.vaiTro()).isEqualTo("kiem_duyet_vien");
        assertThat(guiLai).isEqualTo(lanDau);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'cap_nhat_tai_khoan'",
                Integer.class, u1.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id = ? AND loai_thao_tac = 'cap_nhat_tai_khoan_quan_tri'",
                Integer.class, admin.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("TS2-039/041 (Q03) dưới se214_runtime: phiếu bi_tu_choi -> 409 khi chưa có vi phạm mới; có vi phạm sau mốc -> 201, snapshot đúng; gửi lại phát lại")
    void deXuatLaiSauTuChoiDuoiRoleRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID tinCoBaoCao = taoBaTinViPham(chu, kdv, nguoiGui).get(0);
        UUID baoCaoId = jdbcTemplate.queryForObject(
                "SELECT id FROM se214.bao_cao_vi_pham WHERE tin_id = ?", UUID.class, tinCoBaoCao
        );
        Instant mocTuChoi = T0.minusSeconds(120);
        jdbcTemplate.update(
                """
                INSERT INTO se214.yeu_cau_khoa_tai_khoan
                    (id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, trang_thai, ly_do_de_xuat, snapshot_can_cu,
                     tao_luc, nguoi_quyet_dinh_id, quyet_dinh_luc, ly_do_quyet_dinh)
                VALUES (?, ?, ?, 'bi_tu_choi', 'Lần trước', '{}'::jsonb, ?, ?, ?, 'Chưa đủ nghiêm trọng')
                """,
                UUID.randomUUID(), chu.id(), kdv.id(), Timestamp.from(T0.minusSeconds(300)), admin.id(),
                Timestamp.from(mocTuChoi)
        );
        YeuCauKhoaService service = khoRuntime().yeuCauKhoaService();
        Map<String, Object> body = Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đề xuất lại");

        assertThatThrownBy(() -> service.taoYeuCauKhoa(kdv.cookie(), "rt-lai-1-" + chu.id(), body))
                .isInstanceOf(AdminConflictException.class)
                .extracting(e -> ((AdminConflictException) e).getMaLoi())
                .isEqualTo("CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA");

        // Tin thứ 4 vượt hạn mức 3 tin/tháng; fixture chỉ cần sự kiện vi phạm mới nên đặt lại hạn mức
        jdbcTemplate.update("DELETE FROM se214.han_muc_thang WHERE tai_khoan_id = ?", chu.id());
        themTinViPham(chu, kdv, null, "pg-qt-moi", mocTuChoi.plusSeconds(60));
        YeuCauKhoaTaiKhoan phieu = service.taoYeuCauKhoa(kdv.cookie(), "rt-lai-2-" + chu.id(), body);
        YeuCauKhoaTaiKhoan guiLai = service.taoYeuCauKhoa(kdv.cookie(), "rt-lai-2-" + chu.id(), body);

        assertThat(phieu.trangThai()).isEqualTo("cho_admin");
        assertThat(guiLai.id()).isEqualTo(phieu.id());
        Map<String, Object> canCu = jdbcTemplate.queryForMap(
                """
                SELECT (snapshot_can_cu ->> 'soTinViPham')::int AS so_tin,
                       jsonb_array_length(snapshot_can_cu -> 'suKienViPham') AS so_su_kien,
                       snapshot_can_cu ->> 'mocTuChoiGanNhat' AS moc_tu_choi,
                       snapshot_can_cu -> 'baoCaoIds' ?? ? AS co_bao_cao
                FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?
                """,
                baoCaoId.toString(), phieu.id()
        );
        assertThat(canCu.get("so_tin")).isEqualTo(4);
        assertThat(canCu.get("so_su_kien")).isEqualTo(4);
        assertThat(canCu.get("moc_tu_choi")).isEqualTo(mocTuChoi.toString());
        assertThat(canCu.get("co_bao_cao")).isEqualTo(true);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_khoa_tai_khoan WHERE tai_khoan_bi_de_xuat_id = ? AND trang_thai = 'cho_admin'",
                Integer.class, chu.id())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'tao_yeu_cau_khoa'",
                Integer.class, chu.id())).isEqualTo(1);
    }

    // ================================================================== Fixture

    /** Toàn bộ kho Quản trị + phiên chạy qua kết nối SET ROLE se214_runtime. */
    private KhoRuntime khoRuntime() {
        QuanTriRuntimeRole.apQuyen(jdbcTemplate);
        DataSource ds = QuanTriRuntimeRole.dataSource(jdbcTemplate.getDataSource());
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        PostgreSqlTaiKhoanRepository tkRepo = new PostgreSqlTaiKhoanRepository(jdbc);
        CurrentPermissionAndCsrfService quyen = new CurrentPermissionAndCsrfService(
                tkRepo, new PostgreSqlPhienXacThucRepository(jdbc), sessionLifecyclePort, List.of("https://localhost"),
                null, new TransactionTemplate(new DataSourceTransactionManager(ds))
        );
        return new KhoRuntime(jdbc, quyen, new PostgreSqlQuanTriTaiKhoanRepository(jdbc), tkRepo);
    }

    private record KhoRuntime(
            JdbcTemplate jdbc,
            CurrentPermissionAndCsrfService quyen,
            PostgreSqlQuanTriTaiKhoanRepository quanTri,
            PostgreSqlTaiKhoanRepository taiKhoan
    ) {
        QuanTriTaiKhoanService taiKhoanService() {
            return new QuanTriTaiKhoanService(quyen, quanTri, taiKhoan, Clock.fixed(T0, ZoneOffset.UTC));
        }

        YeuCauKhoaService yeuCauKhoaService() {
            return new YeuCauKhoaService(quyen, quanTri, Clock.fixed(T0, ZoneOffset.UTC));
        }
    }

    private List<Object> chayDongThoi(List<Callable<Object>> tacVu) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tacVu.size());
        CountDownLatch sanSang = new CountDownLatch(tacVu.size());
        CountDownLatch batDau = new CountDownLatch(1);
        List<Object> ketQua = Collections.synchronizedList(new ArrayList<>());
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Callable<Object> t : tacVu) {
                futures.add(pool.submit(() -> {
                    sanSang.countDown();
                    batDau.await(5, TimeUnit.SECONDS);
                    try {
                        ketQua.add(t.call());
                    } catch (Throwable ex) {
                        ketQua.add(ex);
                    }
                    return null;
                }));
            }
            assertThat(sanSang.await(5, TimeUnit.SECONDS)).isTrue();
            batDau.countDown();
            for (Future<?> f : futures) {
                f.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        return ketQua;
    }

    /** Tạo 3 tin da_duyet của chủ, mỗi tin 1 sự kiện vi phạm; tin đầu có 1 báo cáo da_xac_nhan. */
    private List<UUID> taoBaTinViPham(Phien chu, Phien kdv, Phien nguoiGui) {
        List<UUID> tinIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            tinIds.add(themTinViPham(chu, kdv, i == 0 ? nguoiGui : null, "pg-qt-" + i, T0.minusSeconds(600 - i)));
        }
        return tinIds;
    }

    /** Một tin da_duyet + một sự kiện vi phạm tại thoiDiem; nguoiGui != null thì thêm báo cáo da_xac_nhan. */
    private UUID themTinViPham(Phien chu, Phien kdv, Phien nguoiGui, String nhan, Instant thoiDiem) {
        UUID anhId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(anhId, chu.id(), anhId + ".jpg", anhId + "-d.jpg", DinhDangAnh.JPEG, 1024);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tieuDe", "Tin quản trị PG " + nhan + " " + chu.id());
        payload.put("moTa", "Mô tả chi tiết căn hộ trung tâm quận 1");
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
        TinGhiKetQua kq = tinDangService.dangTin(chu.cookie(), nhan + "-" + chu.id(), payload);
        jdbcTemplate.update(
                "UPDATE se214.phien_ban_tin SET ket_qua_kiem_duyet = 'da_duyet', nguoi_duyet_id = ?,"
                        + " thoi_diem_quyet_dinh = ? WHERE id = ?",
                kdv.id(), Timestamp.from(T0.minusSeconds(3600)), kq.phienBanHienTaiId()
        );
        jdbcTemplate.update(
                "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet', phien_ban_da_duyet_id = ? WHERE id = ?",
                kq.phienBanHienTaiId(), kq.tinId()
        );
        jdbcTemplate.update(
                "INSERT INTO se214.su_kien_vi_pham (id, tin_id, chu_tin_id, phien_ban_ket_luan_id, thoi_diem)"
                        + " VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), kq.tinId(), chu.id(), kq.phienBanHienTaiId(), Timestamp.from(thoiDiem)
        );
        if (nguoiGui != null) {
            jdbcTemplate.update(
                    """
                    INSERT INTO se214.bao_cao_vi_pham
                        (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc, trang_thai,
                         phien_ban_ket_luan_id, nguoi_xu_ly_id, xu_ly_luc, ly_do_quyet_dinh)
                    VALUES (?, ?, ?, ?, 'Tin sai sự thật', ?, 'da_xac_nhan', ?, ?, ?, 'Xác nhận vi phạm')
                    """,
                    UUID.randomUUID(), kq.tinId(), nguoiGui.id(), kq.phienBanHienTaiId(),
                    Timestamp.from(T0.minusSeconds(1200)), kq.phienBanHienTaiId(), kdv.id(),
                    Timestamp.from(T0.minusSeconds(600))
            );
        }
        return kq.tinId();
    }

    private Phien taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "pg-qt-" + id + "@example.test", "Người thử PG", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, T0, T0, T0
        ));
        return themPhien(tk);
    }

    private Phien themPhien(TaiKhoan tk) {
        String rawCookie = "pg-qt-sess-" + UUID.randomUUID();
        Instant taoLuc = Instant.now();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), tk.getId(), sessionLifecyclePort.hashSessionCookie(rawCookie), tk.getMocThuHoi(),
                taoLuc, null, null, UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                taoLuc.plusSeconds(3600), "v1", 0L, null, null, false
        ));
        return new Phien(tk, rawCookie);
    }

    private record Phien(TaiKhoan taiKhoan, String cookie) {
        UUID id() {
            return taiKhoan.getId();
        }
    }
}
