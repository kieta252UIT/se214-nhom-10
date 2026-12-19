package com.realestates.backend.integration;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.exception.GlobalApiExceptionHandler;
import com.realestates.backend.listing.application.BanDoPort;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.TinDangRepository;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.notification.application.ThongBaoService;
import com.realestates.backend.notification.dto.ThongBao;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import com.realestates.backend.report.controller.BaoCaoViPhamController;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import com.realestates.backend.report.exception.ReportConflictException;
import com.realestates.backend.report.exception.ReportExceptionHandler;
import com.realestates.backend.report.exception.ReportRateLimitExceededException;
import com.realestates.backend.report.infrastructure.PostgreSqlBaoCaoViPhamRepository;
import jakarta.servlet.http.Cookie;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import com.realestates.backend.auth.exception.AuthValidationException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.report.application.AnhBangChungService;
import com.realestates.backend.report.application.AnhBangChungService.TepTaiLen;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlGuiBaoCaoTests {

    private static final Instant T0 = Instant.parse("2026-11-09T03:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TaiKhoanRepository taiKhoanRepository;

    @Autowired
    private PhienXacThucRepository phienXacThucRepository;

    @Autowired
    private AnhTinRepository anhTinRepository;

    @Autowired
    private TinDangRepository tinDangRepository;

    @Autowired
    private TinDangService tinDangService;

    @Autowired
    private CurrentPermissionAndCsrfService permissionAndCsrfService;

    @Autowired
    private AuthBrowserSessionLifecyclePort sessionLifecyclePort;

    @Autowired
    private BanDoPort banDoPort;

    @Autowired
    private BaoCaoViPhamRepository baoCaoViPhamRepository;

    @Autowired
    private AuthSessionCookieConfig authSessionCookieConfig;

    private static final String ORIGIN = "https://localhost";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private AnhBangChungRepository anhBangChungRepository;

    @Autowired
    private ThongBaoService thongBaoService;

    @Test
    void docThongBaoPostgresTheoNguoiNhanTrongPhien() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession a = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession b = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-thong-bao");
        GuiBaoCaoViPhamService service = reportService(T0);
        var baoCaoA = service.guiBaoCao(a.rawCookie(), tin.tinId(), "pg-tb-a", Map.of("lyDo", "Báo cáo A"));
        var baoCaoB = service.guiBaoCao(b.rawCookie(), tin.tinId(), "pg-tb-b", Map.of("lyDo", "Báo cáo B"));
        String insert = """
                INSERT INTO se214.thong_bao(id, nguoi_nhan_id, bao_cao_id, loai_thong_bao, tieu_de, noi_dung, tao_luc)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(insert, UUID.randomUUID(), a.taiKhoan().getId(), baoCaoA.baoCaoId(),
                "bao_cao_bac_bo", "Cũ của A", "Riêng tư", Timestamp.from(T0));
        jdbcTemplate.update(insert, UUID.randomUUID(), a.taiKhoan().getId(), baoCaoA.baoCaoId(),
                "bao_cao_xac_nhan", "Mới của A", "Riêng tư", Timestamp.from(T0.plusSeconds(1)));
        jdbcTemplate.update(insert, UUID.randomUUID(), b.taiKhoan().getId(), baoCaoB.baoCaoId(),
                "bao_cao_dong_tin_xoa", "Riêng B", "Riêng tư", Timestamp.from(T0.plusSeconds(2)));

        var trangDau = thongBaoService.danhSach(a.rawCookie(), null, "1");
        assertThat(trangDau.noiDung()).extracting(ThongBao::tieuDe).containsExactly("Mới của A");
        assertThat(trangDau.coTrangTiep()).isTrue();
        var trangTiep = thongBaoService.danhSach(a.rawCookie(), "1", "1");
        assertThat(trangTiep.noiDung()).extracting(ThongBao::tieuDe).containsExactly("Cũ của A");
        assertThat(trangTiep.coTrangTiep()).isFalse();
        assertThat(thongBaoService.danhSach(b.rawCookie(), null, null).noiDung())
                .extracting(ThongBao::tieuDe).containsExactly("Riêng B");
        assertThat(thongBaoService.danhSach(chu.rawCookie(), null, null).noiDung()).isEmpty();
    }

    @Test
    @DisplayName("TS2-03: ảnh bằng chứng chưa gắn hết hạn đúng mốc 1 giờ; tác vụ dọn xóa ảnh quá hạn, giữ ảnh đã gắn")
    void anhBangChungTamHetHanSauMotGioVaDuocDon() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-anh-het-han");
        var kho = new InMemoryAnhStorageAdapter();
        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(kho));
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        UUID dungMoc = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        UUID conHan = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        datTaoLuc(dungMoc, T0.minus(Duration.ofHours(1)));
        datTaoLuc(conHan, T0.minus(Duration.ofMinutes(59)));

        assertThatThrownBy(() -> reportService(T0).guiBaoCao(gui.rawCookie(), tin.tinId(), "pg-anh-het-han-1",
                Map.of("lyDo", "Ảnh quá hạn", "anhIds", List.of(dungMoc.toString()))))
                .isInstanceOf(AuthValidationException.class);
        reportService(T0).guiBaoCao(gui.rawCookie(), tin.tinId(), "pg-anh-het-han-2",
                Map.of("lyDo", "Ảnh còn hạn", "anhIds", List.of(conHan.toString())));

        UUID quaHan = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        UUID moiTai = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        datTaoLuc(quaHan, T0.minus(Duration.ofHours(2)));
        datTaoLuc(moiTai, T0);

        // Có thể dọn thêm ảnh chờ dọn do ca khác để lại.
        assertThat(service.donDepAnhQuaHan(T0)).isGreaterThanOrEqualTo(2);
        assertThat(jdbcTemplate.queryForList("SELECT id FROM se214.anh_bang_chung WHERE id IN (?,?,?,?)",
                UUID.class, dungMoc, conHan, quaHan, moiTai)).containsExactlyInAnyOrder(conHan, moiTai);
        assertThat(kho.tonTai("reports/" + quaHan + ".webp")).isFalse();
        assertThat(kho.tonTai("reports/" + conHan + ".webp")).isTrue();

        // Ảnh đã gắn cũ hơn 1 giờ vẫn không bị dọn, còn ảnh tạm cùng tuổi thì bị dọn.
        datTaoLuc(conHan, T0.minus(Duration.ofHours(3)));
        datTaoLuc(moiTai, T0.minus(Duration.ofHours(3)));
        service.donDepAnhQuaHan(T0);
        assertThat(jdbcTemplate.queryForList(
                "SELECT id FROM se214.anh_bang_chung WHERE id IN (?,?) AND bao_cao_id IS NOT NULL",
                UUID.class, conHan, moiTai)).containsExactly(conHan);
        assertThat(kho.tonTai("reports/" + conHan + ".webp")).isTrue();
        assertThat(kho.tonTai("reports/" + moiTai + ".webp")).isFalse();
    }

    @Test
    @DisplayName("TS2-03: xác nhận và xóa bù cùng lỗi thì lần dọn sau khởi động lại vẫn xóa tệp, giữ ảnh đã gắn")
    void anhTaiLoiKepVanDuocDonSauKhoiDongLai() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-anh-loi-kep");
        var kho = new InMemoryAnhStorageAdapter();
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        var binhThuong = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(kho));
        UUID daGan = binhThuong.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        datTaoLuc(daGan, T0.minus(Duration.ofMinutes(10)));
        reportService(T0).guiBaoCao(gui.rawCookie(), tin.tinId(), "pg-anh-loi-kep-1",
                Map.of("lyDo", "Ảnh đã gắn", "anhIds", List.of(daGan.toString())));

        // Xác nhận lỗi rồi: (1) lần xóa tệp bù cũng lỗi; (2) cơ sở dữ liệu lỗi luôn ở bước bù.
        var khoXoaLoi = spy(kho);
        doThrow(new IllegalStateException("kho gián đoạn")).when(khoXoaLoi).xoaNeuTonTai(anyString());
        AnhBangChungRepository xoaLoi = mock(AnhBangChungRepository.class, delegatesTo(anhBangChungRepository));
        doThrow(new IllegalStateException("mất kết nối")).when(xoaLoi).xacNhanDaTai(any());
        AnhBangChungRepository matKetNoi = mock(AnhBangChungRepository.class, delegatesTo(anhBangChungRepository));
        doThrow(new IllegalStateException("mất kết nối")).when(matKetNoi).xacNhanDaTai(any());
        doThrow(new IllegalStateException("mất kết nối")).when(matKetNoi).boAnhChoTai(any());
        for (var service : List.of(
                new AnhBangChungService(permissionAndCsrfService, xoaLoi, new AnhBangChungStorage(khoXoaLoi)),
                new AnhBangChungService(permissionAndCsrfService, matKetNoi, new AnhBangChungStorage(kho)))) {
            assertThatThrownBy(() -> service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")))
                    .isInstanceOf(AuthProviderUnavailableException.class);
        }
        List<Map<String, Object>> sot = jdbcTemplate.queryForList(
                "SELECT id, trang_thai FROM se214.anh_bang_chung WHERE nguoi_tai_id = ? AND trang_thai <> 'da_gan'",
                gui.taiKhoan().getId());
        assertThat(sot).extracting(dong -> dong.get("trang_thai")).containsExactlyInAnyOrder("cho_don", "cho_tai");
        List<UUID> idSot = sot.stream().map(dong -> (UUID) dong.get("id")).toList();
        assertThat(idSot).allMatch(id -> kho.tonTai("reports/" + id + ".webp"));

        idSot.forEach(id -> datTaoLuc(id, T0.minus(Duration.ofHours(2))));
        datTaoLuc(daGan, T0.minus(Duration.ofHours(2)));
        new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository, new AnhBangChungStorage(kho))
                .donDepAnhQuaHan(T0);

        assertThat(idSot).noneMatch(id -> kho.tonTai("reports/" + id + ".webp"));
        assertThat(kho.tonTai("reports/" + daGan + ".webp")).isTrue();
        assertThat(jdbcTemplate.queryForList("SELECT id FROM se214.anh_bang_chung WHERE nguoi_tai_id = ?",
                UUID.class, gui.taiKhoan().getId())).containsExactly(daGan);
    }

    @Test
    @DisplayName("TS2-03: tác vụ dọn nhận ảnh đang tải quá 1 giờ thì lần tải đó thất bại và không để lại tệp")
    void anhTaiQuaHanBiDonTrongLucDangTai() {
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        var kho = new InMemoryAnhStorageAdapter();
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        var khoCham = spy(kho);
        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(khoCham));
        doAnswer(goi -> {
            jdbcTemplate.update("UPDATE se214.anh_bang_chung SET tao_luc = ? WHERE nguoi_tai_id = ?",
                    java.sql.Timestamp.from(T0.minus(Duration.ofHours(2))), gui.taiKhoan().getId());
            service.donDepAnhQuaHan(T0);
            return goi.callRealMethod();
        }).when(khoCham).luu(anyString(), any(), anyString());

        assertThatThrownBy(() -> service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")))
                .isInstanceOf(AuthProviderUnavailableException.class);

        var khoa = ArgumentCaptor.forClass(String.class);
        verify(khoCham).luu(khoa.capture(), any(), anyString());
        assertThat(kho.tonTai(khoa.getValue())).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.anh_bang_chung WHERE nguoi_tai_id = ?",
                Integer.class, gui.taiKhoan().getId())).isZero();
    }

    private void datTaoLuc(UUID anhId, Instant taoLuc) {
        jdbcTemplate.update("UPDATE se214.anh_bang_chung SET tao_luc = ? WHERE id = ?",
                java.sql.Timestamp.from(taoLuc), anhId);
    }

    @Test
    void docAnhDaGanTheoCanCuPhieuKhoaVaChanChuTinOMoiVaiTro() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        TaiKhoanSession nguoiKhac = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-anh-bang-chung");
        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(new InMemoryAnhStorageAdapter()));
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        UUID anhId = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        assertThat(service.docAnh(anhId, gui.rawCookie())).isPresent();
        assertThat(service.docAnh(anhId, kdv.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        var baoCao = reportService(T0).guiBaoCao(gui.rawCookie(), tin.tinId(), "pg-report-with-image",
                Map.of("lyDo", "Thông tin sai lệch", "anhIds", List.of(anhId.toString())));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT bao_cao_id FROM se214.anh_bang_chung WHERE id = ? AND trang_thai = 'da_gan'",
                UUID.class, anhId)).isEqualTo(baoCao.baoCaoId());
        assertThat(service.docAnh(anhId, gui.rawCookie()).orElseThrow().noiDung()).containsExactly(webp);
        assertThat(service.docAnh(anhId, kdv.rawCookie())).isPresent();
        assertThat(service.docAnh(anhId, null)).isEmpty();
        assertThat(service.docAnh(anhId, nguoiKhac.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, chu.rawCookie())).isEmpty();
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        UUID phieuId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO se214.yeu_cau_khoa_tai_khoan
                    (id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, ly_do_de_xuat, snapshot_can_cu)
                VALUES (?, ?, ?, 'Căn cứ kiểm thử', CAST(? AS jsonb))
                """, phieuId, chu.taiKhoan().getId(), kdv.taiKhoan().getId(),
                "{\"baoCaoIds\":[\"" + baoCao.baoCaoId() + "\"]}");
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();
        jdbcTemplate.update("""
                UPDATE se214.bao_cao_vi_pham
                SET trang_thai = 'da_xac_nhan', nguoi_xu_ly_id = ?, phien_ban_ket_luan_id = ?,
                    xu_ly_luc = CURRENT_TIMESTAMP, ly_do_quyet_dinh = 'Vi phạm'
                WHERE id = ?
                """, kdv.taiKhoan().getId(), tin.phienBanId(), baoCao.baoCaoId());
        assertThat(service.docAnh(anhId, admin.rawCookie())).isPresent();

        for (String vaiTro : List.of("kiem_duyet_vien", "quan_tri_vien")) {
            jdbcTemplate.update("UPDATE se214.tai_khoan SET vai_tro = ? WHERE id = ?", vaiTro, chu.taiKhoan().getId());
            assertThat(service.docAnh(anhId, chu.rawCookie())).isEmpty();
        }
        jdbcTemplate.update("""
                UPDATE se214.yeu_cau_khoa_tai_khoan SET tai_khoan_bi_de_xuat_id = ? WHERE id = ?
                """, nguoiKhac.taiKhoan().getId(), phieuId);
        assertThat(service.docAnh(anhId, admin.rawCookie())).isEmpty();

        UUID anhChoDon = service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")).id();
        baoCaoViPhamRepository.danhDauAnhBangChungTamChoDon(gui.taiKhoan().getId(), List.of(anhChoDon));
        assertThat(service.docAnh(anhChoDon, gui.rawCookie())).isEmpty();
    }

    private GuiBaoCaoViPhamService reportService(Instant moc) {
        return new GuiBaoCaoViPhamService(
                permissionAndCsrfService,
                baoCaoViPhamRepository,
                Clock.fixed(moc, ZoneOffset.UTC)
        );
    }

    private QuanLyTinService quanLyTinService(Instant moc) {
        return new QuanLyTinService(
                permissionAndCsrfService,
                tinDangRepository,
                banDoPort,
                Clock.fixed(moc, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-02): 6 yêu cầu báo cáo đồng thời khi chưa có báo cáo nào -> đúng 5 thành công, 1 bị 429")
    void gui6BaoCaoDongThoiKhiChuaCoBaoCaoNao() throws Exception {
        assertThat(baoCaoViPhamRepository).isInstanceOf(PostgreSqlBaoCaoViPhamRepository.class);
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct02");

        int total = 6;
        ExecutorService pool = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        List<BaoCaoGhiKetQua> thanhCong = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> loi = Collections.synchronizedList(new ArrayList<>());

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        BaoCaoGhiKetQua kq = reportService(T0).guiBaoCao(
                                r1.rawCookie(),
                                tin.tinId(),
                                "pg-ct02-key-" + idx,
                                Map.of("lyDo", "Báo cáo đồng thời #" + idx)
                        );
                        thanhCong.add(kq);
                    } catch (Throwable ex) {
                        loi.add(ex);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(thanhCong).hasSize(5);
        assertThat(loi).hasSize(1);
        assertThat(loi.get(0)).isInstanceOf(ReportRateLimitExceededException.class);
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(countDb).isEqualTo(5);
    }

    @Test
    void demLaiBien24GioSauKhiChoKhoaTin() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession nguoiGui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-cho-khoa");
        String insert = """
                INSERT INTO se214.bao_cao_vi_pham
                    (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, 'Báo cáo đã nhận', ?)
                """;
        for (int i = 0; i < 5; i++) {
            Instant guiLuc = i == 0 ? T0.minus(Duration.ofHours(24)) : T0;
            jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGui.taiKhoan().getId(),
                    tin.phienBanId(), Timestamp.from(guiLuc));
        }

        Clock clock = mock(Clock.class);
        AtomicReference<Instant> moc = new AtomicReference<>(T0);
        when(clock.instant()).thenAnswer(invocation -> moc.get());
        GuiBaoCaoViPhamService service = new GuiBaoCaoViPhamService(
                permissionAndCsrfService, baoCaoViPhamRepository, clock);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (var connection = jdbcTemplate.getDataSource().getConnection();
             var lockTin = connection.prepareStatement(
                     "SELECT id FROM se214.tin_bat_dong_san WHERE id = ? FOR UPDATE")) {
            connection.setAutoCommit(false);
            lockTin.setObject(1, tin.tinId());
            try (var row = lockTin.executeQuery()) {
                assertThat(row.next()).isTrue();
            }

            Future<BaoCaoGhiKetQua> request = executor.submit(() -> service.guiBaoCao(
                    nguoiGui.rawCookie(), tin.tinId(), "qua-bien-24h", Map.of("lyDo", "Gửi sau khi nhả khóa")));
            long hanCho = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Boolean dangChoKhoa;
            do {
                dangChoKhoa = jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity
                            WHERE datname = current_database() AND wait_event_type = 'Lock'
                              AND query LIKE '%FROM se214.tin_bat_dong_san%FOR UPDATE%'
                        )
                        """, Boolean.class);
                if (Boolean.TRUE.equals(dangChoKhoa)) {
                    break;
                }
                Thread.sleep(20);
            } while (System.nanoTime() < hanCho);
            assertThat(dangChoKhoa).isTrue();
            verifyNoInteractions(clock);
            Instant sauKhiQuaBien = T0.plusSeconds(1);
            moc.set(sauKhiQuaBien);
            connection.commit();

            BaoCaoGhiKetQua ketQua = request.get(10, TimeUnit.SECONDS);
            assertThat(ketQua.guiLuc()).isEqualTo(sauKhiQuaBien);
            assertThat(jdbcTemplate.queryForObject("SELECT gui_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                    Timestamp.class, ketQua.baoCaoId()).toInstant()).isEqualTo(sauKhiQuaBien);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-BC-02 c): gui_luc đúng T0 - 24h vẫn được đếm, T0 - 24h - 1s thì không")
    void kiemTraBienDung24GioTrongCuaSoDong() {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession nguoiGuiA = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession nguoiGuiB = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-bien-24h-dong");

        String insert = """
                INSERT INTO se214.bao_cao_vi_pham
                    (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, 'Báo cáo đã nhận', ?)
                """;
        for (int i = 1; i <= 4; i++) {
            Instant guiLuc = T0.minus(Duration.ofHours(i));
            jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGuiA.taiKhoan().getId(),
                    tin.phienBanId(), Timestamp.from(guiLuc));
            jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGuiB.taiKhoan().getId(),
                    tin.phienBanId(), Timestamp.from(guiLuc));
        }
        jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGuiA.taiKhoan().getId(),
                tin.phienBanId(), Timestamp.from(T0.minus(Duration.ofHours(24))));
        jdbcTemplate.update(insert, UUID.randomUUID(), tin.tinId(), nguoiGuiB.taiKhoan().getId(),
                tin.phienBanId(), Timestamp.from(T0.minus(Duration.ofHours(24)).minusSeconds(1)));

        GuiBaoCaoViPhamService service = new GuiBaoCaoViPhamService(
                permissionAndCsrfService, baoCaoViPhamRepository, Clock.fixed(T0, ZoneOffset.UTC));

        // Nhánh A: đúng biên T0 - 24h00m00s vẫn tính -> đủ 5 -> bị chặn
        assertThatThrownBy(() -> service.guiBaoCao(
                nguoiGuiA.rawCookie(), tin.tinId(), "pg-bien-24h-chan",
                Map.of("lyDo", "Báo cáo vượt hạn mức tại đúng biên 24h")))
                .isInstanceOf(ReportRateLimitExceededException.class);
        Integer countA = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class, tin.tinId(), nguoiGuiA.taiKhoan().getId());
        assertThat(countA).isEqualTo(5);

        // Nhánh B đối chứng: T0 - 24h00m01s nằm ngoài cửa sổ -> còn 4 -> gửi mới thành công
        BaoCaoGhiKetQua ketQuaB = service.guiBaoCao(
                nguoiGuiB.rawCookie(), tin.tinId(), "pg-bien-24h-1s-ok",
                Map.of("lyDo", "Báo cáo hợp lệ ngoài biên 24h"));
        assertThat(ketQuaB.guiLuc()).isEqualTo(T0);
        Integer countB = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class, tin.tinId(), nguoiGuiB.taiKhoan().getId());
        assertThat(countB).isEqualTo(6);
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-03 & KV-BC-10): Cùng Idempotency-Key gửi đồng thời chỉ tạo 1 báo cáo và phát lại kể cả sau khi tin xóa")
    void cungIdempotencyKeyDongThoiVaReplaySauKhiXoaTin() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct03");
        UUID anhTamId = taoAnhBangChungTam(r1.taiKhoan().getId());

        Map<String, Object> body = Map.of(
                "lyDo", "Thông tin sai lệch",
                "moTa", "Ảnh không đúng thực tế",
                "anhIds", List.of(anhTamId.toString())
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<BaoCaoGhiKetQua> results = Collections.synchronizedList(new ArrayList<>());

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    results.add(reportService(T0).guiBaoCao(r1.rawCookie(), tin.tinId(), "pg-same-key", body));
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(results).hasSize(2);
        assertThat(results.get(0).baoCaoId()).isEqualTo(results.get(1).baoCaoId());
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(countDb).isEqualTo(1);
        String trangThaiAnh = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.anh_bang_chung WHERE id = ?",
                String.class,
                anhTamId
        );
        assertThat(trangThaiAnh).isEqualTo("da_gan");

        // Chủ xóa tin -> retry cùng Idempotency-Key vẫn trả đúng báo cáo cũ (AC-06.4)
        quanLyTinService(T0.plusSeconds(10)).xoaTin(chu.rawCookie(), tin.tinId(), "xoa-sau-bao-cao", "\"0\"");
        BaoCaoGhiKetQua replayAfterDelete = reportService(T0.plusSeconds(20))
                .guiBaoCao(r1.rawCookie(), tin.tinId(), "pg-same-key", body);
        assertThat(replayAfterDelete.baoCaoId()).isEqualTo(results.get(0).baoCaoId());

        // Ý định mới trên tin đã xóa bị chặn 404 và dọn ảnh tạm
        UUID anhTamBiChan = taoAnhBangChungTam(r1.taiKhoan().getId());
        assertThatThrownBy(() -> reportService(T0.plusSeconds(30)).guiBaoCao(
                r1.rawCookie(),
                tin.tinId(),
                "pg-new-after-delete",
                Map.of("lyDo", "Báo cáo mới", "anhIds", List.of(anhTamBiChan.toString()))
        )).isInstanceOf(ListingNotFoundException.class);
        String trangThaiAnhBiChan = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.anh_bang_chung WHERE id = ?",
                String.class,
                anhTamBiChan
        );
        assertThat(trangThaiAnhBiChan).isEqualTo("cho_don");
    }

    @Test
    @DisplayName("PostgreSQL thật với đúng role se214_runtime: Gửi báo cáo mới qua API trả 201, 2 yêu cầu đồng thời cùng key/payload trả cùng baoCaoId (1 bản ghi), khác payload trả 409 XUNG_DOT_MA_Y_DINH")
    void guiBaoCaoMoiReplayDongThoiVaXungDotKeyBangRoleSe214RuntimeQuaApi() throws Exception {
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-runtime-role");
        UUID anhTam1 = taoAnhBangChungTam(r1.taiKhoan().getId());
        UUID anhTam2 = taoAnhBangChungTam(r1.taiKhoan().getId());

        // Áp quyền của se214_runtime giống hệt backend/scripts/database/cap-quyen-runtime.sql
        // (trong đó se214.yeu_cau_ghi chỉ có SELECT, INSERT — không có UPDATE/DELETE)
        apQuyenRoleSe214RuntimeTrenSchemaHienTai();

        DataSource runtimeDataSource = taoDataSourceChayBangRoleSe214Runtime(jdbcTemplate.getDataSource());
        JdbcTemplate runtimeJdbcTemplate = new JdbcTemplate(runtimeDataSource);

        // Xác nhận kết nối từ runtimeDataSource thực sự chạy dưới current_user = 'se214_runtime'
        // và không có quyền UPDATE hay SELECT ... FOR UPDATE trên se214.yeu_cau_ghi (SQLState 42501)
        String currentRole = runtimeJdbcTemplate.queryForObject("SELECT current_user", String.class);
        assertThat(currentRole).isEqualTo("se214_runtime");
        Boolean coQuyenUpdateYeuCauGhi = runtimeJdbcTemplate.queryForObject(
                "SELECT has_table_privilege('se214_runtime', 'se214.yeu_cau_ghi', 'UPDATE')",
                Boolean.class
        );
        assertThat(coQuyenUpdateYeuCauGhi).isFalse();

        CurrentPermissionAndCsrfService runtimePermissionService = new CurrentPermissionAndCsrfService(
                new PostgreSqlTaiKhoanRepository(runtimeJdbcTemplate),
                new PostgreSqlPhienXacThucRepository(runtimeJdbcTemplate),
                sessionLifecyclePort,
                List.of(ORIGIN),
                null,
                new TransactionTemplate(new DataSourceTransactionManager(runtimeDataSource))
        );
        PostgreSqlBaoCaoViPhamRepository runtimeBaoCaoRepository =
                new PostgreSqlBaoCaoViPhamRepository(runtimeJdbcTemplate);
        GuiBaoCaoViPhamService runtimeReportService = new GuiBaoCaoViPhamService(
                runtimePermissionService,
                runtimeBaoCaoRepository,
                Clock.fixed(T0, ZoneOffset.UTC)
        );
        BaoCaoViPhamController runtimeController = new BaoCaoViPhamController(
                runtimeReportService,
                authSessionCookieConfig,
                OBJECT_MAPPER
        );
        MockMvc runtimeMockMvc = MockMvcBuilders.standaloneSetup(runtimeController)
                .addFilters(new CsrfAndOriginProtectionFilter(runtimePermissionService, authSessionCookieConfig))
                .setControllerAdvice(
                        new ReportExceptionHandler(),
                        new ListingExceptionHandler(),
                        new AuthExceptionHandler(),
                        new AuthSessionSecurityExceptionHandler(),
                        new GlobalApiExceptionHandler()
                )
                .build();

        String csrfToken = sessionLifecyclePort.issueSessionCsrfToken(r1.rawCookie());
        Cookie sessionCookie = new Cookie(authSessionCookieConfig.getSessionCookieName(), r1.rawCookie());
        Cookie csrfCookie = new Cookie(authSessionCookieConfig.getCsrfCookieName(), csrfToken);

        // 1. Gửi báo cáo mới qua API bằng role se214_runtime -> 201 Created
        String body1Json = ChuanHoaJson.toJsonString(Map.of(
                "lyDo", "Báo cáo mới qua role se214_runtime",
                "moTa", "Kiểm chứng không dính lỗi 42501 trên yeu_cau_ghi",
                "anhIds", List.of(anhTam1.toString())
        ));
        MvcResult createRes = runtimeMockMvc.perform(post("/api/listings/{listingId}/reports", tin.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfToken)
                        .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, "runtime-new-key-1")
                        .cookie(sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body1Json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trangThai").value("cho_xu_ly"))
                .andExpect(jsonPath("$.phienBanThamChieuId").value(tin.phienBanId().toString()))
                .andReturn();
        JsonNode createNode = OBJECT_MAPPER.readTree(createRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        UUID baoCao1Id = UUID.fromString(createNode.get("baoCaoId").asString());
        assertThat(baoCao1Id).isNotNull();

        // 2. Hai yêu cầu đồng thời cùng Idempotency-Key và cùng payload qua API với role se214_runtime ->
        //    cả hai đều nhận 201 Created với cùng baoCaoId và chỉ tạo đúng 1 báo cáo
        String bodyConcurrentJson = ChuanHoaJson.toJsonString(Map.of(
                "lyDo", "Báo cáo đồng thời cùng key dưới role se214_runtime",
                "moTa", "Hai luồng gửi cùng lúc với cùng Idempotency-Key",
                "anhIds", List.of(anhTam2.toString())
        ));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<UUID> concurrentIds = Collections.synchronizedList(new ArrayList<>());
        List<Integer> concurrentStatuses = Collections.synchronizedList(new ArrayList<>());
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                    MvcResult res = runtimeMockMvc.perform(post("/api/listings/{listingId}/reports", tin.tinId())
                                    .header(HttpHeaders.ORIGIN, ORIGIN)
                                    .header("X-CSRF-Token", csrfToken)
                                    .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, "runtime-concurrent-key")
                                    .cookie(sessionCookie, csrfCookie)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(bodyConcurrentJson))
                            .andReturn();
                    concurrentStatuses.add(res.getResponse().getStatus());
                    JsonNode node = OBJECT_MAPPER.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
                    concurrentIds.add(UUID.fromString(node.get("baoCaoId").asString()));
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(concurrentStatuses).containsExactly(201, 201);
        assertThat(concurrentIds).hasSize(2);
        assertThat(concurrentIds.get(0)).isEqualTo(concurrentIds.get(1));

        Integer totalReportsInDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(totalReportsInDb).isEqualTo(2);

        // 3. Gửi lại cùng Idempotency-Key nhưng khác payload dưới role se214_runtime -> 409 XUNG_DOT_MA_Y_DINH
        String bodyConflictJson = ChuanHoaJson.toJsonString(Map.of(
                "lyDo", "Nội dung báo cáo khác nhưng trùng Idempotency-Key",
                "moTa", "Phải trả về 409 XUNG_DOT_MA_Y_DINH"
        ));
        runtimeMockMvc.perform(post("/api/listings/{listingId}/reports", tin.tinId())
                        .header(HttpHeaders.ORIGIN, ORIGIN)
                        .header("X-CSRF-Token", csrfToken)
                        .header(GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, "runtime-concurrent-key")
                        .cookie(sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyConflictJson))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.maLoi").value(ReportConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH));
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-04 — Lịch A & Lịch B): Gửi báo cáo đồng thời với chủ sửa tin, kiểm chứng cả 2 thứ tự commit và đọc lại DB sau khi sửa tin")
    void guiBaoCaoDongThoiVoiChuSuaTin() throws Exception {
        // =========================================================================
        // LỊCH A: Chủ sửa tin gọi QuanLyTinService.suaTin trong transaction, chạy xong nghiệp vụ
        //         và giữ transaction mở; luồng gửi báo cáo chạy trên kết nối riêng bị chặn
        //         bởi đúng pg_backend_pid() của luồng sửa tin -> sau khi sửa tin commit, báo cáo nhận 409
        // =========================================================================
        TaiKhoanSession chuA = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdvA = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1A = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tinA = taoTinDaDuyet(chuA, kdvA, "pg-bc-ct04-lich-a");

        CapKetQuaCanhTranh<TinGhiKetQua, BaoCaoGhiKetQua> lichA = chayCapGiaoDichCoXacNhanChanKhoaPostgres(
                () -> quanLyTinService(T0.plusSeconds(1)).suaTin(
                        chuA.rawCookie(),
                        tinA.tinId(),
                        "pg-sua-ct04-a",
                        "\"0\"",
                        payloadSua(tinA, "Tiêu đề sửa mới Lịch A")
                ),
                () -> reportService(T0.plusSeconds(2)).guiBaoCao(
                        r1A.rawCookie(),
                        tinA.tinId(),
                        "pg-bc-ct04-a-key",
                        Map.of("lyDo", "Báo cáo chờ sau sửa tin Lịch A")
                )
        );

        assertThat(lichA.loiThang()).isNull();
        assertThat(lichA.ketQuaThang()).isNotNull();
        assertThat(lichA.ketQuaThang().trangThai()).isEqualTo("cho_kiem_duyet");
        assertThat(lichA.ketQuaThang().phienBanHienTaiId()).isNotEqualTo(tinA.phienBanId());

        assertThat(lichA.ketQuaThua()).isNull();
        assertThat(lichA.loiThua()).isInstanceOf(ReportConflictException.class);
        assertThat(((ReportConflictException) lichA.loiThua()).getMaLoi())
                .isEqualTo(ReportConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE);

        Integer countDbA = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tinA.tinId(),
                r1A.taiKhoan().getId()
        );
        assertThat(countDbA).isZero();

        // =========================================================================
        // LỊCH B: Gửi báo cáo gọi GuiBaoCaoViPhamService.guiBaoCao trong transaction, chạy xong nghiệp vụ
        //         và giữ transaction mở; luồng chủ sửa tin chạy trên kết nối riêng bị chặn bởi đúng
        //         pg_backend_pid() của luồng báo cáo -> báo cáo commit trước, sửa tin commit ngay sau.
        //         Đọc lại DB sau khi sửa tin xác nhận báo cáo vẫn ở cho_xu_ly và tham chiếu V1.
        // =========================================================================
        TaiKhoanSession chuB = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdvB = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1B = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tinB = taoTinDaDuyet(chuB, kdvB, "pg-bc-ct04-lich-b");

        CapKetQuaCanhTranh<BaoCaoGhiKetQua, TinGhiKetQua> lichB = chayCapGiaoDichCoXacNhanChanKhoaPostgres(
                () -> reportService(T0.plusSeconds(1)).guiBaoCao(
                        r1B.rawCookie(),
                        tinB.tinId(),
                        "pg-bc-ct04-b-key",
                        Map.of("lyDo", "Báo cáo giữ khóa trước sửa tin Lịch B")
                ),
                () -> quanLyTinService(T0.plusSeconds(2)).suaTin(
                        chuB.rawCookie(),
                        tinB.tinId(),
                        "pg-sua-ct04-b",
                        "\"0\"",
                        payloadSua(tinB, "Tiêu đề sửa mới Lịch B")
                )
        );

        assertThat(lichB.loiThang()).isNull();
        assertThat(lichB.loiThua()).isNull();
        BaoCaoGhiKetQua kqBaoCaoB = lichB.ketQuaThang();
        TinGhiKetQua kqSuaB = lichB.ketQuaThua();
        assertThat(kqBaoCaoB).isNotNull();
        assertThat(kqSuaB).isNotNull();
        assertThat(kqSuaB.trangThai()).isEqualTo("cho_kiem_duyet");
        assertThat(kqSuaB.phienBanHienTaiId()).isNotEqualTo(tinB.phienBanId());

        // Đọc lại DB sau khi sửa tin đã commit để xác nhận báo cáo B1 vẫn ở cho_xu_ly và tham chiếu đúng V1
        String trangThaiTinDb = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class,
                tinB.tinId()
        );
        assertThat(trangThaiTinDb).isEqualTo("cho_kiem_duyet");

        Map<String, Object> baoCaoRowB = jdbcTemplate.queryForMap(
                "SELECT trang_thai, phien_ban_tham_chieu_id, ly_do_dong, dong_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                kqBaoCaoB.baoCaoId()
        );
        assertThat(baoCaoRowB.get("trang_thai")).isEqualTo("cho_xu_ly");
        assertThat(baoCaoRowB.get("phien_ban_tham_chieu_id")).isEqualTo(tinB.phienBanId());
        assertThat(baoCaoRowB.get("ly_do_dong")).isNull();
        assertThat(baoCaoRowB.get("dong_luc")).isNull();
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-01): Đã có 4 báo cáo B(4), 2 yêu cầu gửi đồng thời ở biên 5 -> đúng 1 thành công (201), 1 bị chặn (429), tổng = 5")
    void gui2BaoCaoDongThoiOBien5KhiDaCo4BaoCao() throws Exception {
        assertThat(baoCaoViPhamRepository).isInstanceOf(PostgreSqlBaoCaoViPhamRepository.class);
        TaiKhoanSession chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tin = taoTinDaDuyet(chu, kdv, "pg-bc-ct01");

        String insert = """
                INSERT INTO se214.bao_cao_vi_pham
                    (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        for (int i = 1; i <= 4; i++) {
            jdbcTemplate.update(
                    insert,
                    UUID.randomUUID(),
                    tin.tinId(),
                    r1.taiKhoan().getId(),
                    tin.phienBanId(),
                    "Báo cáo sẵn có #" + i,
                    Timestamp.from(T0.minusSeconds(i * 600L))
            );
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<BaoCaoGhiKetQua> thanhCong = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> loi = Collections.synchronizedList(new ArrayList<>());

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        BaoCaoGhiKetQua kq = reportService(T0).guiBaoCao(
                                r1.rawCookie(),
                                tin.tinId(),
                                "pg-ct01-key-" + idx,
                                Map.of("lyDo", "Báo cáo đua biên 5 #" + idx)
                        );
                        thanhCong.add(kq);
                    } catch (Throwable ex) {
                        loi.add(ex);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(thanhCong).hasSize(1);
        assertThat(loi).hasSize(1);
        assertThat(loi.get(0)).isInstanceOf(ReportRateLimitExceededException.class);
        Integer countDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tin.tinId(),
                r1.taiKhoan().getId()
        );
        assertThat(countDb).isEqualTo(5);
    }

    @Test
    @DisplayName("PostgreSQL thật (KV-CT-05 — Lịch A & Lịch B): Gửi báo cáo đồng thời với chủ xóa tin, kiểm chứng cả 2 thứ tự commit; xóa trước chặn 404, báo cáo trước tự động đóng sang da_dong (tin_da_xoa)")
    void guiBaoCaoDongThoiVoiChuXoaTin() throws Exception {
        // =========================================================================
        // LỊCH A: Chủ xóa tin gọi QuanLyTinService.xoaTin trong transaction, chạy xong nghiệp vụ
        //         và giữ transaction mở; luồng gửi báo cáo chạy trên kết nối riêng bị chặn
        //         bởi đúng pg_backend_pid() của luồng xóa tin -> sau khi xóa tin commit, báo cáo nhận 404
        // =========================================================================
        TaiKhoanSession chuA = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdvA = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1A = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tinA = taoTinDaDuyet(chuA, kdvA, "pg-bc-ct05-lich-a");

        CapKetQuaCanhTranh<TinGhiKetQua, BaoCaoGhiKetQua> lichA = chayCapGiaoDichCoXacNhanChanKhoaPostgres(
                () -> quanLyTinService(T0.plusSeconds(1)).xoaTin(
                        chuA.rawCookie(),
                        tinA.tinId(),
                        "pg-xoa-ct05-a",
                        "\"0\""
                ),
                () -> reportService(T0.plusSeconds(2)).guiBaoCao(
                        r1A.rawCookie(),
                        tinA.tinId(),
                        "pg-bc-ct05-a-key",
                        Map.of("lyDo", "Báo cáo chờ sau xóa tin Lịch A")
                )
        );

        assertThat(lichA.loiThang()).isNull();
        assertThat(lichA.ketQuaThang()).isNotNull();
        assertThat(lichA.ketQuaThang().trangThai()).isEqualTo("da_xoa");

        assertThat(lichA.ketQuaThua()).isNull();
        assertThat(lichA.loiThua()).isInstanceOf(ListingNotFoundException.class);

        Integer countDbA = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE tin_id = ? AND nguoi_gui_id = ?",
                Integer.class,
                tinA.tinId(),
                r1A.taiKhoan().getId()
        );
        assertThat(countDbA).isZero();

        // =========================================================================
        // LỊCH B: Gửi báo cáo gọi GuiBaoCaoViPhamService.guiBaoCao trong transaction, chạy xong nghiệp vụ
        //         và giữ transaction mở; luồng chủ xóa tin chạy trên kết nối riêng bị chặn bởi đúng
        //         pg_backend_pid() của luồng báo cáo -> báo cáo commit trước, xóa tin commit ngay sau.
        //         Đọc lại DB sau khi xóa tin xác nhận báo cáo đã chuyển sang da_dong (ly_do_dong = 'tin_da_xoa').
        // =========================================================================
        TaiKhoanSession chuB = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TaiKhoanSession kdvB = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        TaiKhoanSession r1B = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        TinDaTao tinB = taoTinDaDuyet(chuB, kdvB, "pg-bc-ct05-lich-b");

        CapKetQuaCanhTranh<BaoCaoGhiKetQua, TinGhiKetQua> lichB = chayCapGiaoDichCoXacNhanChanKhoaPostgres(
                () -> reportService(T0.plusSeconds(1)).guiBaoCao(
                        r1B.rawCookie(),
                        tinB.tinId(),
                        "pg-bc-ct05-b-key",
                        Map.of("lyDo", "Báo cáo giữ khóa trước xóa tin Lịch B")
                ),
                () -> quanLyTinService(T0.plusSeconds(2)).xoaTin(
                        chuB.rawCookie(),
                        tinB.tinId(),
                        "pg-xoa-ct05-b",
                        "\"0\""
                )
        );

        assertThat(lichB.loiThang()).isNull();
        assertThat(lichB.loiThua()).isNull();
        BaoCaoGhiKetQua kqBaoCaoB = lichB.ketQuaThang();
        TinGhiKetQua kqXoaB = lichB.ketQuaThua();
        assertThat(kqBaoCaoB).isNotNull();
        assertThat(kqXoaB).isNotNull();
        assertThat(kqXoaB.trangThai()).isEqualTo("da_xoa");

        // Đọc lại DB sau khi xóa tin đã commit: tin da_xoa, báo cáo B1 tự động chuyển sang da_dong (tin_da_xoa), 0 thông báo
        String trangThaiTinDb = jdbcTemplate.queryForObject(
                "SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class,
                tinB.tinId()
        );
        assertThat(trangThaiTinDb).isEqualTo("da_xoa");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT trang_thai, ly_do_dong, dong_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                kqBaoCaoB.baoCaoId()
        );
        assertThat(row.get("trang_thai")).isEqualTo("da_dong");
        assertThat(row.get("ly_do_dong")).isEqualTo("tin_da_xoa");
        assertThat(row.get("dong_luc")).isNotNull();

        Integer countThongBao = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM se214.thong_bao WHERE bao_cao_id = ?",
                Integer.class,
                kqBaoCaoB.baoCaoId()
        );
        assertThat(countThongBao).isZero();
    }

    /**
     * Thực thi hai thao tác service thật trên hai kết nối giao dịch PostgreSQL riêng biệt theo thứ tự commit cố định:
     * 1. Luồng thắng mở transaction, lấy {@code pg_backend_pid()}, chạy xong toàn bộ hàm service thật (nhả khóa JVM
     *    trong {@code CurrentPermissionAndCsrfService} nhưng giữ nguyên khóa dòng PostgreSQL) rồi dừng ở latch trước khi commit.
     * 2. Luồng thua mở transaction trên kết nối thứ hai, lấy {@code pg_backend_pid()}, gọi hàm service thật và bị chặn
     *    trên khóa dòng PostgreSQL.
     * 3. Xác nhận qua {@code pg_stat_activity} và {@code pg_blocking_pids(loserPid)} rằng đúng {@code winnerPid}
     *    đang chặn {@code loserPid}; nếu hết timeout không thấy quan hệ chặn, test fail ngay lập tức.
     * 4. Nhả latch trong {@code finally} để luồng thắng commit và dọn sạch cả hai luồng trong mọi trường hợp.
     */
    private <W, L> CapKetQuaCanhTranh<W, L> chayCapGiaoDichCoXacNhanChanKhoaPostgres(
            Supplier<W> thaoTacThang,
            Supplier<L> thaoTacThua
    ) throws Exception {
        TransactionTemplate txTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(jdbcTemplate.getDataSource())
        );
        CountDownLatch luongThangDaGiuKhoa = new CountDownLatch(1);
        CountDownLatch choPhepLuongThangCommit = new CountDownLatch(1);
        CountDownLatch luongThuaDaMoKetNoi = new CountDownLatch(1);
        AtomicInteger winnerPid = new AtomicInteger();
        AtomicInteger loserPid = new AtomicInteger();
        AtomicReference<W> ketQuaThang = new AtomicReference<>();
        AtomicReference<Throwable> loiThang = new AtomicReference<>();
        AtomicReference<L> ketQuaThua = new AtomicReference<>();
        AtomicReference<Throwable> loiThua = new AtomicReference<>();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> futureThang = pool.submit(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        Integer pid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        winnerPid.set(pid != null ? pid : 0);
                        W kq = thaoTacThang.get();
                        ketQuaThang.set(kq);
                        luongThangDaGiuKhoa.countDown();
                        try {
                            if (!choPhepLuongThangCommit.await(10, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Hết thời gian chờ mở latch commit cho luồng thắng.");
                            }
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Luồng thắng bị ngắt khi đang giữ khóa transaction.", ex);
                        }
                    });
                } catch (Throwable ex) {
                    loiThang.set(ex);
                    luongThangDaGiuKhoa.countDown();
                }
            });

            assertThat(luongThangDaGiuKhoa.await(5, TimeUnit.SECONDS))
                    .as("Luồng thắng phải chạy xong nghiệp vụ và giữ khóa trong transaction trước timeout")
                    .isTrue();
            if (loiThang.get() != null) {
                throw new AssertionError("Luồng thắng gặp lỗi không mong đợi trước khi commit", loiThang.get());
            }
            assertThat(winnerPid.get()).isPositive();

            Future<?> futureThua = pool.submit(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        Integer pid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        loserPid.set(pid != null ? pid : 0);
                        luongThuaDaMoKetNoi.countDown();
                        L kq = thaoTacThua.get();
                        ketQuaThua.set(kq);
                    });
                } catch (Throwable ex) {
                    loiThua.set(ex);
                    luongThuaDaMoKetNoi.countDown();
                }
            });

            try {
                assertThat(luongThuaDaMoKetNoi.await(5, TimeUnit.SECONDS))
                        .as("Luồng thua phải mở kết nối riêng và lấy được pg_backend_pid() trước timeout")
                        .isTrue();
                assertThat(loserPid.get())
                        .as("Kết nối của luồng thua phải khác kết nối của luồng thắng")
                        .isPositive()
                        .isNotEqualTo(winnerPid.get());

                xacNhanPidBiChanBoiPidPostgres(loserPid.get(), winnerPid.get());
            } finally {
                choPhepLuongThangCommit.countDown();
            }

            futureThang.get(15, TimeUnit.SECONDS);
            futureThua.get(15, TimeUnit.SECONDS);
        } finally {
            choPhepLuongThangCommit.countDown();
            pool.shutdownNow();
        }

        return new CapKetQuaCanhTranh<>(ketQuaThang.get(), loiThang.get(), ketQuaThua.get(), loiThua.get());
    }

    private void xacNhanPidBiChanBoiPidPostgres(int blockedPid, int blockingPid) throws InterruptedException {
        long hanCho = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < hanCho) {
            Boolean dangBiChanDungPid = jdbcTemplate.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_stat_activity
                        WHERE datname = current_database()
                          AND pid = ?
                          AND wait_event_type = 'Lock'
                          AND ? = ANY(pg_blocking_pids(pid))
                    )
                    """, Boolean.class, blockedPid, blockingPid);
            if (Boolean.TRUE.equals(dangBiChanDungPid)) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Hết 5 giây nhưng không quan sát thấy session PID " + blockedPid
                + " bị chặn khóa PostgreSQL bởi session PID " + blockingPid);
    }

    private record CapKetQuaCanhTranh<W, L>(
            W ketQuaThang,
            Throwable loiThang,
            L ketQuaThua,
            Throwable loiThua
    ) {
    }

    private void apQuyenRoleSe214RuntimeTrenSchemaHienTai() {
        jdbcTemplate.execute("""
                DO $runtime_grant$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'se214_runtime') THEN
                        CREATE ROLE se214_runtime NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
                    END IF;
                END
                $runtime_grant$
                """);
        jdbcTemplate.execute("REVOKE ALL ON SCHEMA se214 FROM PUBLIC, se214_runtime");
        jdbcTemplate.execute("GRANT USAGE ON SCHEMA se214 TO se214_runtime");
        jdbcTemplate.execute("REVOKE ALL ON ALL TABLES IN SCHEMA se214 FROM PUBLIC, se214_runtime");
        jdbcTemplate.execute("REVOKE ALL ON ALL SEQUENCES IN SCHEMA se214 FROM PUBLIC, se214_runtime");
        jdbcTemplate.execute("""
                GRANT SELECT, INSERT, UPDATE ON
                    se214.tai_khoan,
                    se214.phien_xac_thuc,
                    se214.tin_bat_dong_san,
                    se214.phien_ban_tin,
                    se214.han_muc_thang,
                    se214.bao_cao_vi_pham,
                    se214.thong_bao,
                    se214.yeu_cau_khoa_tai_khoan,
                    se214.goi_day_tin,
                    se214.vi_dien_tu
                TO se214_runtime
                """);
        jdbcTemplate.execute("""
                GRANT SELECT, INSERT, UPDATE, DELETE ON
                    se214.anh_tin,
                    se214.anh_bang_chung
                TO se214_runtime
                """);
        jdbcTemplate.execute("GRANT SELECT, INSERT, DELETE ON se214.yeu_thich_tin TO se214_runtime");
        jdbcTemplate.execute("""
                GRANT SELECT, INSERT ON
                    se214.su_kien_goi,
                    se214.su_kien_vi_pham,
                    se214.giao_dich_vi,
                    se214.lan_mua_goi,
                    se214.yeu_cau_ghi,
                    se214.nhat_ky_kiem_toan
                TO se214_runtime
                """);
    }

    private DataSource taoDataSourceChayBangRoleSe214Runtime(DataSource delegate) {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> {
                    if ("getConnection".equals(method.getName())) {
                        Connection rawConn = (Connection) method.invoke(delegate, args);
                        try (Statement st = rawConn.createStatement()) {
                            st.execute("SET ROLE se214_runtime");
                        }
                        return bocKetNoiResetRoleKhiDong(rawConn);
                    }
                    return method.invoke(delegate, args);
                }
        );
    }

    private Connection bocKetNoiResetRoleKhiDong(Connection rawConn) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("close".equals(method.getName())) {
                        try {
                            if (!rawConn.isClosed()) {
                                if (!rawConn.getAutoCommit()) {
                                    rawConn.rollback();
                                }
                                try (Statement st = rawConn.createStatement()) {
                                    st.execute("RESET ROLE");
                                }
                            }
                        } catch (Exception ignored) {
                            // Bỏ qua lỗi khi đóng kết nối trả về pool
                        }
                    }
                    return method.invoke(rawConn, args);
                }
        );
    }

    @Test
    void donChayTruocKhiTepXuatHienThiGhiLaiKhoaDeLanDonSauXoaDuoc() {
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        var kho = new InMemoryAnhStorageAdapter();
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        var donDep = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(kho));
        // Mốc rất cũ để lượt dọn chỉ chạm bản ghi của ca này, không đụng ảnh của ca khác.
        Instant cu = Instant.parse("2000-01-01T00:00:00Z");
        Instant mocDon = cu.plus(Duration.ofDays(1));
        var khoLoi = spy(kho);
        var khoa = new java.util.concurrent.atomic.AtomicReference<String>();
        doAnswer(goi -> {
            khoa.set(goi.getArgument(0));
            String ten = khoa.get().substring("reports/".length(), khoa.get().lastIndexOf('.'));
            datTaoLuc(UUID.fromString(ten), cu);
            donDep.donDepAnhQuaHan(mocDon);
            return goi.callRealMethod();
        }).when(khoLoi).luu(anyString(), any(), anyString());
        doThrow(new IllegalStateException("kho gián đoạn")).when(khoLoi).xoaNeuTonTai(anyString());

        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(khoLoi));
        assertThatThrownBy(() -> service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")))
                .isInstanceOf(AuthProviderUnavailableException.class);
        assertThat(kho.tonTai(khoa.get())).isTrue();

        donDep.donDepAnhQuaHan(mocDon);

        assertThat(kho.tonTai(khoa.get())).isFalse();
        assertThat(jdbcTemplate.queryForList("SELECT id FROM se214.anh_bang_chung WHERE nguoi_tai_id = ?",
                UUID.class, gui.taiKhoan().getId())).isEmpty();
    }

    @Test
    void ghiHangChoDonLoiThiVanXoaBuDuocTepKhiKhoBinhThuong() {
        TaiKhoanSession gui = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        var kho = new InMemoryAnhStorageAdapter();
        byte[] webp = Base64.getDecoder().decode("UklGRiAAAABXRUJQVlA4TBQAAAAvAAAAAAdQgVQIIAAKmv7HiIj+Bw==");
        var donDep = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(kho));
        Instant cu = Instant.parse("2000-01-01T00:00:00Z");
        Instant mocDon = cu.plus(Duration.ofDays(1));
        var khoa = new java.util.concurrent.atomic.AtomicReference<String>();
        var khoGiaLoi = spy(kho);
        doAnswer(goi -> {
            khoa.set(goi.getArgument(0));
            String ten = khoa.get().substring("reports/".length(), khoa.get().lastIndexOf('.'));
            datTaoLuc(UUID.fromString(ten), cu);
            donDep.donDepAnhQuaHan(mocDon);
            // Chỉ lệnh ghi hàng chờ dọn bị lỗi: ràng buộc tạm này không chặn các hàng đã có.
            jdbcTemplate.execute("ALTER TABLE se214.anh_bang_chung ADD CONSTRAINT zz_ep_loi_cho_don "
                    + "CHECK (trang_thai <> 'cho_don') NOT VALID");
            return goi.callRealMethod();
        }).when(khoGiaLoi).luu(anyString(), any(), anyString());
        var service = new AnhBangChungService(permissionAndCsrfService, anhBangChungRepository,
                new AnhBangChungStorage(khoGiaLoi));
        try {
            assertThatThrownBy(() -> service.taiAnh(gui.rawCookie(), () -> new TepTaiLen(webp, "image/webp")))
                    .isInstanceOf(AuthProviderUnavailableException.class);
        } finally {
            jdbcTemplate.execute("ALTER TABLE se214.anh_bang_chung DROP CONSTRAINT IF EXISTS zz_ep_loi_cho_don");
        }

        assertThat(kho.tonTai(khoa.get())).isFalse();
        assertThat(jdbcTemplate.queryForList("SELECT id FROM se214.anh_bang_chung WHERE nguoi_tai_id = ?",
                UUID.class, gui.taiKhoan().getId())).isEmpty();
    }

    private UUID taoAnhBangChungTam(UUID nguoiTaiId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO se214.anh_bang_chung (id, nguoi_tai_id, khoa_tep_goc, mime_type, kich_thuoc_byte, trang_thai, tao_luc) "
                        + "VALUES (?, ?, ?, 'image/jpeg', 2048, 'tam', ?)",
                id,
                nguoiTaiId,
                "ev-" + id + ".jpg",
                Timestamp.from(T0)
        );
        return id;
    }

    private TaiKhoanSession taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID taiKhoanId = UUID.randomUUID();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                taiKhoanId,
                UUID.randomUUID(),
                "pg-bc-" + taiKhoanId + "@example.test",
                "Người thử PG",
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
        String rawCookie = "pg-sess-" + UUID.randomUUID();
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

    private TinDaTao taoTinDaDuyet(TaiKhoanSession chu, TaiKhoanSession kdv, String idempotencyKey) {
        UUID anhId = UUID.randomUUID();
        anhTinRepository.luuAnhTam(anhId, chu.taiKhoan().getId(), anhId + ".jpg", anhId + "-d.jpg", DinhDangAnh.JPEG, 1024);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tieuDe", "Tin công khai PG " + idempotencyKey);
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
        return new TinDaTao(kq.tinId(), kq.phienBanHienTaiId(), anhId);
    }

    private static Map<String, Object> payloadSua(TinDaTao tin, String tieuDeMoi) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("phienBanDaXemId", tin.phienBanId().toString());
        payload.put("tieuDe", tieuDeMoi);
        payload.put("moTa", "Mô tả cập nhật mới của căn hộ quận 1");
        payload.put("loaiGiaoDich", "ban");
        payload.put("loaiBds", "can_ho");
        payload.put("giaGoc", "2600000000");
        payload.put("donViGia", "vnd_tong");
        payload.put("dienTichM2", "65");
        payload.put("diaChi", "123 Lê Lợi, Quận 1");
        payload.put("khuVuc", "quan_1");
        payload.put("viDo", "10.7769");
        payload.put("kinhDo", "106.7009");
        payload.put("anhIds", List.of(tin.anhId().toString()));
        return payload;
    }

    private record TaiKhoanSession(TaiKhoan taiKhoan, String rawCookie) {
    }

    private record TinDaTao(UUID tinId, UUID phienBanId, UUID anhId) {
    }
}
