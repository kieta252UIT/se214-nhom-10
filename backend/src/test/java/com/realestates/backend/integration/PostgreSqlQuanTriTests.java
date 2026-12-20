package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.admin.application.QuanTriTaiKhoanService;
import com.realestates.backend.admin.application.TaoTaiKhoanService;
import com.realestates.backend.admin.domain.YDinhTaoTaiKhoanRepository;
import com.realestates.backend.auth.application.SupabaseAuthPort;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.wallet.infrastructure.PostgreSqlViDienTuRepository;
import com.realestates.backend.admin.infrastructure.PostgreSqlYDinhTaoTaiKhoanRepository;
import org.mockito.Mockito;
import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.KetQuaQuyetDinhYeuCauKhoa;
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
 * PostgreSQL thật cho nhánh Quản trị (V3): khóa dòng đa tài khoản, unique phiếu cho_admin,
 * thu hồi phiên khi khóa, audit với tai_khoan_muc_tieu_id và Replay trên yeu_cau_ghi.
 * Truy vết TSP-S2: TS2-039, TS2-040, TS2-043, TS2-045, TS2-047, TS2-049, TS2-056, TS2-058.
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

    @Autowired
    private YDinhTaoTaiKhoanRepository intents;

    private TaoTaiKhoanService taoService(SupabaseAuthPort provider) {
        var runtime = khoRuntime();
        return new TaoTaiKhoanService(runtime.quyen(), new PostgreSqlYDinhTaoTaiKhoanRepository(runtime.jdbc()),
                runtime.taiKhoan(), runtime.quanTri(), new PostgreSqlViDienTuRepository(runtime.jdbc()),
                provider, new SupabaseAuthProperties(), UUID.randomUUID().toString());
    }

    @Test
    void taoKemViVaAuditPhucHoiCungYDinhSauMatKetNoi() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        var provider = Mockito.mock(SupabaseAuthPort.class);
        var service = taoService(provider);
        UUID providerId = UUID.randomUUID();
        String email = "uc18-" + admin.id() + "@example.test";
        String password = UUID.randomUUID().toString();
        Map<String, Object> body = Map.of("email", email, "matKhau", password, "hoTen", "Tâm",
                "soDienThoai", "0912345678", "vaiTro", "kiem_duyet_vien");
        Mockito.when(provider.createManagedUser(Mockito.any(), Mockito.anyString(), Mockito.anyString(), Mockito.any()))
                .thenThrow(new AuthProviderUnavailableException()).thenReturn(providerId);
        assertThatThrownBy(() -> service.tao(admin.cookie(), "create", () -> body))
                .isInstanceOf(AuthProviderUnavailableException.class);
        var old = intents.khoa(admin.id(), "create").orElseThrow();
        assertThatThrownBy(() -> service.tao(admin.cookie(), "create", () -> body))
                .hasMessageContaining("đang được xử lý");
        jdbcTemplate.update("UPDATE se214.yeu_cau_ghi SET lease_den_luc = now() - interval '1 minute' WHERE id = ?", old.id());
        var created = service.tao(admin.cookie(), "create", () -> body).taiKhoan();
        assertThat(service.tao(admin.cookie(), "create", () -> body).taiKhoan()).isEqualTo(created);
        assertThat(taiKhoanRepository.findByEmail(email).orElseThrow().getVaiTro()).isEqualTo(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        assertThat(jdbcTemplate.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE tai_khoan_id = ?",
                Long.class, created.id())).isZero();
        String log = jdbcTemplate.queryForObject("""
                SELECT du_lieu_truoc_sau::text FROM se214.nhat_ky_kiem_toan
                WHERE nguoi_thuc_hien_id = ? AND tai_khoan_muc_tieu_id = ? AND hanh_dong = 'tao_tai_khoan'
                """, String.class, admin.id(), created.id());
        assertThat(log).contains(email).doesNotContain(password);
        assertThat(intents.ketThuc(old, providerId, null)).isFalse();
        var done = intents.khoa(admin.id(), "create").orElseThrow();
        assertThat(done.snapshot()).doesNotContain(password);
        assertThat(done.providerId()).isEqualTo(providerId);
        Mockito.verify(provider).sendSignupVerificationEmail(email);
        Mockito.verify(provider, Mockito.times(2)).createManagedUser(Mockito.any(), Mockito.anyString(),
                Mockito.eq("kiem_duyet_vien"), Mockito.eq(old.id()));
    }

    @Test
    void matQuyenSauKhiTaoAuthThiThuHoiVaKhongTaoHoSo() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        var provider = Mockito.mock(SupabaseAuthPort.class);
        var service = taoService(provider);
        UUID providerId = UUID.randomUUID();
        String email = "uc18-" + admin.id() + "@example.test";
        Mockito.when(provider.createManagedUser(Mockito.any(), Mockito.anyString(), Mockito.anyString(), Mockito.any()))
                .thenAnswer(i -> {
                    permissionAndCsrfService.capNhatVaiTroTaiKhoanNguyenTu(
                            admin.id(), VaiTroTaiKhoan.NGUOI_DUNG, Instant.now());
                    return providerId;
                });
        Mockito.when(provider.removeManagedUser(providerId)).thenReturn(false, true);
        assertThatThrownBy(() -> service.tao(admin.cookie(), "create", () -> Map.of("email", email,
                "matKhau", UUID.randomUUID().toString(), "hoTen", "Tâm", "vaiTro", "quan_tri_vien")))
                .isInstanceOf(InsufficientPermissionException.class);
        assertThat(taiKhoanRepository.existsByEmail(email)).isFalse();
        assertThat(intents.khoa(admin.id(), "create").orElseThrow().canThuHoi()).isTrue();
        service.thuHoiTaiKhoanTaoDo();
        assertThat(intents.khoa(admin.id(), "create")).isEmpty();
        Mockito.verify(provider, Mockito.times(2)).removeManagedUser(providerId);
    }

    private YeuCauKhoaService yeuCauKhoaService() {
        return new YeuCauKhoaService(permissionAndCsrfService, quanTriRepository, Clock.fixed(T0, ZoneOffset.UTC));
    }

    private QuanTriTaiKhoanService taiKhoanService() {
        return new QuanTriTaiKhoanService(
                permissionAndCsrfService, quanTriRepository, taiKhoanRepository, Clock.fixed(T0, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("TS2-039/043/049: KDV lập phiếu kèm căn cứ; Admin chấp thuận -> bi_khoa, moc+1, thu hồi phiên, tin giữ nguyên")
    void lapPhieuVaChapThuanKhoa() {
        assertThat(quanTriRepository).isInstanceOf(PostgreSqlQuanTriTaiKhoanRepository.class);
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien phienThuHaiCuaChu = themPhien(chu.taiKhoan());
        List<UUID> tinIds = taoBaTinViPham(chu, kdv, nguoiGui);
        UUID baoCaoDaXacNhan = jdbcTemplate.queryForObject(
                "SELECT id FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND trang_thai = 'da_xac_nhan'",
                UUID.class, tinIds.get(0)
        );

        YeuCauKhoaTaiKhoan phieu = yeuCauKhoaService().taoYeuCauKhoa(
                kdv.cookie(), "pg-phieu-" + chu.id(),
                Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Ba tin vi phạm đã xác nhận")
        );
        assertThat(phieu.trangThai()).isEqualTo("cho_admin");
        String canCu = jdbcTemplate.queryForObject(
                "SELECT snapshot_can_cu::text FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?", String.class, phieu.id()
        );
        // jsonb::text in ra "key": value (có khoảng trắng)
        assertThat(canCu).containsPattern("\"soTinViPham\":\\s*3").contains(baoCaoDaXacNhan.toString());
        Boolean adminDocDuocAnh = jdbcTemplate.queryForObject(
                "SELECT snapshot_can_cu -> 'baoCaoIds' ?? ? FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?",
                Boolean.class, baoCaoDaXacNhan.toString(), phieu.id()
        );
        assertThat(adminDocDuocAnh).isTrue();

        KetQuaQuyetDinhYeuCauKhoa kq = yeuCauKhoaService().quyetDinhYeuCauKhoa(
                admin.cookie(), phieu.id(), "pg-quyet-" + phieu.id(),
                Map.of("quyetDinh", "chap_thuan", "lyDo", "Vi phạm lặp lại")
        );
        assertThat(kq.yeuCau().trangThai()).isEqualTo("da_duyet");
        assertThat(kq.taiKhoan().trangThai()).isEqualTo("bi_khoa");

        Map<String, Object> tk = jdbcTemplate.queryForMap(
                "SELECT trang_thai, moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", chu.id()
        );
        assertThat(tk.get("trang_thai")).isEqualTo("bi_khoa");
        assertThat(((Number) tk.get("moc_thu_hoi")).longValue()).isEqualTo(1L);
        Integer phienConHieuLuc = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.phien_xac_thuc WHERE tai_khoan_id = ? AND thu_hoi_luc IS NULL",
                Integer.class, chu.id()
        );
        assertThat(phienConHieuLuc).isZero();
        Integer phienKhoa = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.phien_xac_thuc WHERE tai_khoan_id = ? AND ly_do_thu_hoi = 'khoa_tai_khoan'",
                Integer.class, chu.id()
        );
        assertThat(phienKhoa).isEqualTo(2);
        assertThat(phienThuHaiCuaChu.cookie()).isNotEqualTo(chu.cookie());

        Map<String, Object> phieuDb = jdbcTemplate.queryForMap(
                "SELECT trang_thai, nguoi_quyet_dinh_id, quyet_dinh_luc FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?",
                phieu.id()
        );
        assertThat(phieuDb.get("trang_thai")).isEqualTo("da_duyet");
        assertThat(phieuDb.get("nguoi_quyet_dinh_id")).isEqualTo(admin.id());
        assertThat(((Timestamp) phieuDb.get("quyet_dinh_luc")).toInstant()).isEqualTo(T0);

        // AC-09.3: trạng thái tin không đổi khi khóa
        Integer tinVanDaDuyet = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.tin_bat_dong_san WHERE chu_id = ? AND trang_thai = 'da_duyet'",
                Integer.class, chu.id()
        );
        assertThat(tinVanDaDuyet).isEqualTo(3);

        List<String> hanhDong = jdbcTemplate.queryForList(
                "SELECT hanh_dong FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? ORDER BY thoi_diem, hanh_dong",
                String.class, chu.id()
        );
        assertThat(hanhDong).containsExactlyInAnyOrder("tao_yeu_cau_khoa", "khoa_tai_khoan");

        // Retry cùng ý định: không tăng moc_thu_hoi lần hai, không ghi đúp audit
        yeuCauKhoaService().quyetDinhYeuCauKhoa(
                admin.cookie(), phieu.id(), "pg-quyet-" + phieu.id(),
                Map.of("quyetDinh", "chap_thuan", "lyDo", "Vi phạm lặp lại")
        );
        assertThat(jdbcTemplate.queryForObject(
                "SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, chu.id())).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND hanh_dong = 'khoa_tai_khoan'",
                Integer.class, chu.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("TS2-045: hai Admin quyết định cùng phiếu đồng thời -> đúng một thành công, người sau 409 YEU_CAU_KHOA_DA_XU_LY")
    void haiAdminQuyetDinhDongThoi() throws Exception {
        Phien admin1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien admin2 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        taoBaTinViPham(chu, kdv, nguoiGui);
        YeuCauKhoaTaiKhoan phieu = yeuCauKhoaService().taoYeuCauKhoa(
                kdv.cookie(), "pg-dt-" + chu.id(),
                Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin")
        );

        List<Object> ketQua = chayDongThoi(List.of(
                () -> yeuCauKhoaService().quyetDinhYeuCauKhoa(admin1.cookie(), phieu.id(), "a1-" + phieu.id(),
                        Map.of("quyetDinh", "chap_thuan", "lyDo", "Khóa")),
                () -> yeuCauKhoaService().quyetDinhYeuCauKhoa(admin2.cookie(), phieu.id(), "a2-" + phieu.id(),
                        Map.of("quyetDinh", "tu_choi", "lyDo", "Không khóa"))
        ));

        long thanhCong = ketQua.stream().filter(KetQuaQuyetDinhYeuCauKhoa.class::isInstance).count();
        List<Object> loi = ketQua.stream().filter(AdminConflictException.class::isInstance).toList();
        assertThat(thanhCong).isEqualTo(1);
        assertThat(loi).hasSize(1);
        assertThat(((AdminConflictException) loi.get(0)).getMaLoi()).isEqualTo("YEU_CAU_KHOA_DA_XU_LY");

        String trangThaiPhieu = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.yeu_cau_khoa_tai_khoan WHERE id = ?", String.class, phieu.id()
        );
        String trangThaiTk = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.tai_khoan WHERE id = ?", String.class, chu.id()
        );
        assertThat(trangThaiTk).isEqualTo("da_duyet".equals(trangThaiPhieu) ? "bi_khoa" : "hoat_dong");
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
    @DisplayName("TS2-047/056/058: PATCH vai trò và mở khóa ghi audit + yeu_cau_ghi trên PostgreSQL")
    void capNhatVaMoKhoaTrenPostgres() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien u1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);

        TaiKhoanQuanTri sauPatch = taiKhoanService().capNhatTaiKhoan(
                admin.cookie(), u1.id(), "pg-patch-" + u1.id(), new LinkedHashMap<>(Map.of("vaiTro", "kiem_duyet_vien"))
        );
        assertThat(sauPatch.vaiTro()).isEqualTo("kiem_duyet_vien");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT vai_tro FROM se214.tai_khoan WHERE id = ?", String.class, u1.id())).isEqualTo("kiem_duyet_vien");

        permissionAndCsrfService.khoaTaiKhoanNguyenTu(u1.id(), T0);
        TaiKhoanQuanTri sauMo = taiKhoanService().moKhoaTaiKhoan(
                admin.cookie(), u1.id(), "pg-mo-" + u1.id(),
                Map.of("lyDo", "Chấp thuận kháng cáo", "canCuEmail", "Email kháng cáo #PG")
        );
        assertThat(sauMo.trangThai()).isEqualTo("hoat_dong");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, u1.id())).isEqualTo(1L);

        List<Map<String, Object>> audit = jdbcTemplate.queryForList(
                "SELECT hanh_dong, ly_do, du_lieu_truoc_sau::text AS json FROM se214.nhat_ky_kiem_toan"
                        + " WHERE tai_khoan_muc_tieu_id = ? AND tin_id IS NULL ORDER BY thoi_diem, hanh_dong",
                u1.id()
        );
        assertThat(audit).extracting(r -> r.get("hanh_dong"))
                .containsExactlyInAnyOrder("cap_nhat_tai_khoan", "mo_khoa_tai_khoan");
        assertThat(audit.stream().filter(r -> "mo_khoa_tai_khoan".equals(r.get("hanh_dong")))
                .map(r -> (String) r.get("json")).findFirst().orElseThrow()).contains("Email kháng cáo #PG");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id = ? AND loai_thao_tac IN"
                        + " ('cap_nhat_tai_khoan_quan_tri', 'mo_khoa_tai_khoan')",
                Integer.class, admin.id())).isEqualTo(2);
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

    @Test
    @DisplayName("S2-09 dưới se214_runtime: chấp thuận khóa + gửi lại -> moc_thu_hoi tăng đúng 1, một audit; mở khóa + gửi lại -> một audit, không 42501")
    void chapThuanVaMoKhoaDuoiRoleRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Phien nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        taoBaTinViPham(chu, kdv, nguoiGui);
        KhoRuntime rt = khoRuntime();
        YeuCauKhoaService yeuCau = rt.yeuCauKhoaService();
        QuanTriTaiKhoanService taiKhoan = rt.taiKhoanService();
        YeuCauKhoaTaiKhoan phieu = yeuCau.taoYeuCauKhoa(
                kdv.cookie(), "rt-phieu-" + chu.id(), Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin")
        );
        Map<String, Object> quyetDinh = Map.of("quyetDinh", "chap_thuan", "lyDo", "Vi phạm lặp lại");

        KetQuaQuyetDinhYeuCauKhoa lanDau = yeuCau.quyetDinhYeuCauKhoa(admin.cookie(), phieu.id(), "rt-qd-" + phieu.id(), quyetDinh);
        KetQuaQuyetDinhYeuCauKhoa guiLai = yeuCau.quyetDinhYeuCauKhoa(admin.cookie(), phieu.id(), "rt-qd-" + phieu.id(), quyetDinh);

        assertThat(lanDau.taiKhoan().trangThai()).isEqualTo("bi_khoa");
        assertThat(guiLai.yeuCau().trangThai()).isEqualTo("da_duyet");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, chu.id())).isEqualTo(1L);

        Map<String, Object> moKhoa = Map.of("lyDo", "Chấp thuận kháng cáo", "canCuEmail", "Email kháng cáo #RT");
        TaiKhoanQuanTri mo1 = taiKhoan.moKhoaTaiKhoan(admin.cookie(), chu.id(), "rt-mo-" + chu.id(), moKhoa);
        TaiKhoanQuanTri mo2 = taiKhoan.moKhoaTaiKhoan(admin.cookie(), chu.id(), "rt-mo-" + chu.id(), moKhoa);

        assertThat(mo1.trangThai()).isEqualTo("hoat_dong");
        assertThat(mo2).isEqualTo(mo1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT moc_thu_hoi FROM se214.tai_khoan WHERE id = ?", Long.class, chu.id())).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForList(
                "SELECT hanh_dong FROM se214.nhat_ky_kiem_toan WHERE tai_khoan_muc_tieu_id = ? AND tin_id IS NULL",
                String.class, chu.id()))
                .containsExactlyInAnyOrder("tao_yeu_cau_khoa", "khoa_tai_khoan", "mo_khoa_tai_khoan");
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
