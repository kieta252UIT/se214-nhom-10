package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.realestates.backend.admin.application.BoDoApiGanDay;
import com.realestates.backend.admin.application.GiamSatService;
import com.realestates.backend.admin.application.ThongKeService;
import com.realestates.backend.admin.domain.ThongKeRepository;
import com.realestates.backend.admin.dto.ChuoiThongKeDoanhThuItemDto;
import com.realestates.backend.admin.dto.GiamSatHeThongResponse;
import com.realestates.backend.admin.dto.ThongKeDoanhThuResponse;
import com.realestates.backend.admin.dto.ThongKeTinVaViPhamResponse;
import com.realestates.backend.admin.dto.TruyVetBoiHoanKhacKyDto;
import com.realestates.backend.admin.infrastructure.PostgreSqlThongKeRepository;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository.PhienDoiSoat;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S3-11 (UC-19..21, FR-10) trên PostgreSQL thật, kho thống kê chạy dưới role se214_runtime.
 * Truy vết TSP-S3: TS3-032..TS3-035. Số liệu đối chiếu bằng SQL oracle viết độc lập (lọc theo ngày VN bằng
 * {@code AT TIME ZONE}, bồi hoàn gói bằng EXISTS trên bảng liên kết), không gọi lại kho cần kiểm.
 * CSDL thử dùng chung nên mỗi ca dùng một kỳ năm 2033 riêng không lớp nào khác ghi vào.
 */
@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlThongKeTests {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private DataSource dataSource;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AuthBrowserSessionLifecyclePort sessionLifecycleAdapter;
    @Autowired private CurrentPermissionAndCsrfService permissionAndCsrfService;
    @Autowired private DoiSoatRepository doiSoatRepository;
    @Autowired private JobLeaseRepository jobLeaseRepository;
    @Autowired private ThongKeRepository thongKeRepositoryCuaUngDung;

    private ThongKeService thongKe;
    private ThongKeRepository khoRuntime;
    private String admin;

    @BeforeEach
    void setUp() {
        assertThat(thongKeRepositoryCuaUngDung).isInstanceOf(PostgreSqlThongKeRepository.class);
        QuanTriRuntimeRole.apQuyen(jdbcTemplate);
        khoRuntime = new PostgreSqlThongKeRepository(new JdbcTemplate(QuanTriRuntimeRole.dataSource(dataSource)));
        thongKe = new ThongKeService(permissionAndCsrfService, khoRuntime);
        admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN).cookie();
    }

    @Test
    @DisplayName("TS3-032/033: mua 179k, bù gói 79k, hoàn nạp 100k, điều chỉnh +50k → 179.000/79.000/100.000; nạp tách riêng, ví không đổi")
    void baSoDoanhThuVaNapTachRieng() {
        TaiKhoan chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        TaiKhoan quanTri = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN).taiKhoan();
        UUID vi = taoVi(chu.getId());
        ghi(vi, "khoi_tao_thu_nghiem", "cong", 300000, vn("2033-03-09T08:00:00"), null, "thanh_cong");
        UUID nap = ghi(vi, "nap_tien", "cong", 500000, vn("2033-03-10T00:00:00"), null, "thanh_cong");
        UUID mua = ghi(vi, "mua_goi", "tru", 179000, vn("2033-03-10T09:00:00"), null, "thanh_cong");
        ghiLanMuaGoi(chu.getId(), mua);
        // Bù thiệt hại cho lần mua gói (Admin điều chỉnh bù): trừ vào doanh thu gói.
        lienKet(ghi(vi, "dieu_chinh", "cong", 79000, vn("2033-03-12T10:00:00"), mua, "thanh_cong"),
                vi, quanTri.getId(), "dieu_chinh", true, mua, null);
        // Hoàn tiền nạp ví: bút toán hoan_tien gắn giao dịch nạp, không liên quan gói.
        ghi(vi, "hoan_tien", "cong", 100000, vn("2033-03-12T11:00:00"), nap, "thanh_cong");
        // Điều chỉnh +50k không có giao dịch gốc.
        lienKet(ghi(vi, "dieu_chinh", "cong", 50000, vn("2033-03-13T11:00:00"), null, "thanh_cong"),
                vi, quanTri.getId(), "dieu_chinh", false, null, null);
        // Admin trừ nhầm 30k rồi bù lại 30k: là bù thiệt hại nhưng gốc không phải lần mua gói.
        UUID truNham = ghi(vi, "dieu_chinh", "tru", 30000, vn("2033-03-14T08:00:00"), null, "thanh_cong");
        lienKet(truNham, vi, quanTri.getId(), "dieu_chinh", false, null, null);
        lienKet(ghi(vi, "dieu_chinh", "cong", 30000, vn("2033-03-14T09:00:00"), truNham, "thanh_cong"),
                vi, quanTri.getId(), "dieu_chinh", true, truNham, null);
        // Giao dịch không thành công không được tính.
        ghi(vi, "nap_tien", "cong", 20000, vn("2033-03-15T09:00:00"), null, "that_bai");
        // Ngoài kỳ: 23:59:59 ngày 31/03 giờ VN nằm trong kỳ, 00:00 ngày 01/04 VN thì không.
        ghi(vi, "nap_tien", "cong", 10000, vn("2033-03-31T23:59:59"), null, "thanh_cong");
        ghi(vi, "nap_tien", "cong", 70000, vn("2033-04-01T00:00:00"), null, "thanh_cong");
        dongBoSoDu(vi);
        long soDuTruoc = soDu(vi);
        int soButToanTruoc = soButToan(vi);

        ThongKeDoanhThuResponse r = thongKe.layDoanhThu(admin, "2033-03-01", "2033-03-31", "ngay");

        assertThat(r.tongTienMuaGoiThanhCongVnd()).isEqualTo(179000L);
        assertThat(r.tongBoiHoanLienQuanGoiVnd()).isEqualTo(79000L);
        assertThat(r.doanhThuSauBoiHoanVnd()).isEqualTo(100000L);
        assertThat(r.tongTienNapViVnd()).isEqualTo(510000L);
        assertThat(r.truyVetBoiHoanLienQuanGoi()).singleElement().satisfies(t -> {
            assertThat(t.giaoDichMuaGocId()).isEqualTo(mua);
            assertThat(t.soTienBoiHoanVnd()).isEqualTo(79000L);
            assertThat(t.khacKyMuaVaBoiHoan()).isTrue(); // mua ngày 10, bù ngày 12
        });
        ChuoiThongKeDoanhThuItemDto ngay10 = theoKy(r, "2033-03-10");
        assertThat(List.of(ngay10.tongTienMuaGoiThanhCongVnd(), ngay10.tongTienNapViVnd())).containsExactly(179000L, 500000L);
        assertThat(theoKy(r, "2033-03-12").doanhThuSauBoiHoanVnd()).isEqualTo(-79000L);
        assertThat(theoKy(r, "2033-03-31").tongTienNapViVnd()).isEqualTo(10000L);
        assertThat(r.chuoiTheoKy()).hasSize(31);
        assertThat(r.chuoiTheoKy().stream().mapToLong(ChuoiThongKeDoanhThuItemDto::doanhThuSauBoiHoanVnd).sum())
                .isEqualTo(r.doanhThuSauBoiHoanVnd());

        long[] oracle = oracleDoanhThu(LocalDate.parse("2033-03-01"), LocalDate.parse("2033-03-31"));
        assertThat(new long[]{r.tongTienMuaGoiThanhCongVnd(), r.tongBoiHoanLienQuanGoiVnd(), r.doanhThuSauBoiHoanVnd(),
                r.tongTienNapViVnd()}).containsExactly(oracle);

        // Theo tháng: một kỳ, cùng 3 số. Thống kê chỉ đọc: ví và sổ không đổi.
        ThongKeDoanhThuResponse thang = thongKe.layDoanhThu(admin, "2033-03-01", "2033-03-31", "thang");
        assertThat(thang.chuoiTheoKy()).singleElement().satisfies(k -> {
            assertThat(k.ky()).isEqualTo("2033-03");
            assertThat(k.doanhThuSauBoiHoanVnd()).isEqualTo(100000L);
        });
        assertThat(thang.truyVetBoiHoanLienQuanGoi()).singleElement()
                .extracting(TruyVetBoiHoanKhacKyDto::khacKyMuaVaBoiHoan).isEqualTo(false);
        assertThat(soDu(vi)).isEqualTo(soDuTruoc);
        assertThat(soButToan(vi)).isEqualTo(soButToanTruoc);
    }

    @Test
    @DisplayName("Review #84 (1): mua và bù commit giữa hai truy vấn không lọt vào lần đọc đang chạy; lần sau thấy đủ 179k/79k/100k")
    void docDoanhThuTrongMotSnapshot() {
        TaiKhoan chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        TaiKhoan quanTri = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN).taiKhoan();
        UUID vi = taoVi(chu.getId());
        ghi(vi, "khoi_tao_thu_nghiem", "cong", 300000, vn("2033-07-20T08:00:00"), null, "thanh_cong");
        dongBoSoDu(vi);
        UUID[] mua = new UUID[1];
        AtomicInteger soLanChen = new AtomicInteger();
        // Chạy trên kết nối khác (jdbcTemplate quản trị, tự commit) khi lần đọc dưới se214_runtime vừa xong truy vấn đầu.
        ThongKeService chen = new ThongKeService(permissionAndCsrfService, new PostgreSqlThongKeRepository(
                new JdbcTemplate(QuanTriRuntimeRole.dataSource(dataSource)), () -> {
                    if (soLanChen.getAndIncrement() > 0) {
                        return;
                    }
                    mua[0] = ghi(vi, "mua_goi", "tru", 179000, vn("2033-08-10T09:00:00"), null, "thanh_cong");
                    ghiLanMuaGoi(chu.getId(), mua[0]);
                    lienKet(ghi(vi, "dieu_chinh", "cong", 79000, vn("2033-08-12T10:00:00"), mua[0], "thanh_cong"),
                            vi, quanTri.getId(), "dieu_chinh", true, mua[0], null);
                    dongBoSoDu(vi);
                }));

        ThongKeDoanhThuResponse dangChay = chen.layDoanhThu(admin, "2033-08-01", "2033-08-31", "thang");
        assertThat(soLanChen.get()).isEqualTo(1);
        assertThat(new long[]{dangChay.tongTienMuaGoiThanhCongVnd(), dangChay.tongBoiHoanLienQuanGoiVnd(),
                dangChay.doanhThuSauBoiHoanVnd(), dangChay.tongTienNapViVnd()}).containsOnly(0L);
        assertThat(dangChay.truyVetBoiHoanLienQuanGoi()).isEmpty();

        ThongKeDoanhThuResponse lanSau = chen.layDoanhThu(admin, "2033-08-01", "2033-08-31", "thang");
        assertThat(lanSau.tongTienMuaGoiThanhCongVnd()).isEqualTo(179000L);
        assertThat(lanSau.tongBoiHoanLienQuanGoiVnd()).isEqualTo(79000L);
        assertThat(lanSau.doanhThuSauBoiHoanVnd()).isEqualTo(100000L);
        assertThat(lanSau.truyVetBoiHoanLienQuanGoi()).singleElement()
                .extracting(TruyVetBoiHoanKhacKyDto::giaoDichMuaGocId).isEqualTo(mua[0]);
    }

    @Test
    @DisplayName("Review #84 (1): báo cáo gửi giữa hai truy vấn thống kê tin không lọt vào lần đọc đang chạy")
    void docTinTrongMotSnapshot() {
        TaiKhoan chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        UUID[] tin = taoTin(chu.getId(), vn("2033-09-02T08:00:00"));
        AtomicInteger soLanChen = new AtomicInteger();
        ThongKeService chen = new ThongKeService(permissionAndCsrfService, new PostgreSqlThongKeRepository(
                new JdbcTemplate(QuanTriRuntimeRole.dataSource(dataSource)), () -> {
                    if (soLanChen.getAndIncrement() == 0) {
                        baoCao(chu.getId(), tin, vn("2033-09-03T08:00:00"));
                    }
                }));

        ThongKeTinVaViPhamResponse dangChay = chen.layTinVaViPham(admin, "2033-09-01", "2033-09-30");
        assertThat(dangChay.soTinMoi()).isEqualTo(1);
        assertThat(dangChay.baoCaoTheoTrangThai().get("cho_xu_ly")).isZero();
        assertThat(chen.layTinVaViPham(admin, "2033-09-01", "2033-09-30").baoCaoTheoTrangThai().get("cho_xu_ly"))
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("TS3-034: mua gói tháng T1, bồi hoàn khiếu nại tháng T2 → kỳ T2 trừ bồi hoàn, truy vết khacKyMuaVaBoiHoan=true")
    void boiHoanKhacKyCoTruyVet() {
        TaiKhoan chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        TaiKhoan quanTri = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN).taiKhoan();
        UUID vi = taoVi(chu.getId());
        ghi(vi, "khoi_tao_thu_nghiem", "cong", 400000, vn("2033-04-01T08:00:00"), null, "thanh_cong");
        Instant luMua = vn("2033-04-28T21:00:00");
        UUID mua = ghi(vi, "mua_goi", "tru", 179000, luMua, null, "thanh_cong");
        UUID lanMua = ghiLanMuaGoi(chu.getId(), mua);
        UUID khieuNai = ghiKhieuNaiChapThuan(chu.getId(), vi, mua, quanTri.getId(), vn("2033-05-03T09:00:00"));
        Instant luBu = vn("2033-05-03T09:00:00");
        UUID bu = ghi(vi, "hoan_tien", "cong", 60000, luBu, mua, "thanh_cong");
        lienKet(bu, vi, quanTri.getId(), "boi_hoan", true, mua, khieuNai);
        dongBoSoDu(vi);

        ThongKeDoanhThuResponse thang5 = thongKe.layDoanhThu(admin, "2033-05-01", "2033-05-31", "thang");
        assertThat(thang5.tongTienMuaGoiThanhCongVnd()).isZero();
        assertThat(thang5.tongBoiHoanLienQuanGoiVnd()).isEqualTo(60000L);
        assertThat(thang5.doanhThuSauBoiHoanVnd()).isEqualTo(-60000L);
        assertThat(thang5.truyVetBoiHoanLienQuanGoi()).singleElement().satisfies(t -> {
            assertThat(t.giaoDichBoiHoanId()).isEqualTo(bu);
            assertThat(t.lanMuaGocId()).isEqualTo(lanMua);
            assertThat(t.giaoDichMuaGocId()).isEqualTo(mua);
            assertThat(t.thoiDiemMuaGoc()).isEqualTo(luMua);
            assertThat(t.thoiDiemGhiNhanBoiHoan()).isEqualTo(luBu);
            assertThat(t.khacKyMuaVaBoiHoan()).isTrue();
        });
        assertThat(new long[]{thang5.tongTienMuaGoiThanhCongVnd(), thang5.tongBoiHoanLienQuanGoiVnd(),
                thang5.doanhThuSauBoiHoanVnd(), thang5.tongTienNapViVnd()})
                .containsExactly(oracleDoanhThu(LocalDate.parse("2033-05-01"), LocalDate.parse("2033-05-31")));

        ThongKeDoanhThuResponse thang4 = thongKe.layDoanhThu(admin, "2033-04-01", "2033-04-30", "thang");
        assertThat(thang4.tongTienMuaGoiThanhCongVnd()).isEqualTo(179000L);
        assertThat(thang4.tongBoiHoanLienQuanGoiVnd()).isZero();
        assertThat(thang4.truyVetBoiHoanLienQuanGoi()).isEmpty();

        // Xem gộp T1..T2: lần mua nằm trong khoảng nhưng khác tháng với lúc bù → vẫn khác kỳ.
        ThongKeDoanhThuResponse gop = thongKe.layDoanhThu(admin, "2033-04-01", "2033-05-31", "thang");
        assertThat(gop.doanhThuSauBoiHoanVnd()).isEqualTo(119000L);
        assertThat(gop.chuoiTheoKy()).extracting(ChuoiThongKeDoanhThuItemDto::ky).containsExactly("2033-04", "2033-05");
        assertThat(gop.truyVetBoiHoanLienQuanGoi()).singleElement()
                .extracting(TruyVetBoiHoanKhacKyDto::khacKyMuaVaBoiHoan).isEqualTo(true);
    }

    @Test
    @DisplayName("TS3-036 (API): tin mới, quyết định duyệt/từ chối, tin vi phạm duy nhất, báo cáo theo trạng thái khớp oracle")
    void thongKeTinVaViPham() {
        TaiKhoan chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        TaiKhoan kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN).taiKhoan();
        TaiKhoan nguoiBao = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).taiKhoan();
        UUID[] tin1 = taoTin(chu.getId(), vn("2033-06-02T08:00:00"));
        UUID[] tin2 = taoTin(chu.getId(), vn("2033-06-30T23:59:00"));
        UUID[] tinCu = taoTin(chu.getId(), vn("2033-05-31T23:59:59"));
        nhatKy(kdv.getId(), tin1, "phe_duyet", null, vn("2033-06-03T08:00:00"));
        nhatKy(kdv.getId(), tin2, "tu_choi", "Ảnh không đúng thực tế", vn("2033-06-04T08:00:00"));
        nhatKy(kdv.getId(), tinCu, "phe_duyet", null, vn("2033-07-01T00:00:00"));
        baoCao(nguoiBao.getId(), tin1, vn("2033-06-05T08:00:00"));
        baoCao(nguoiBao.getId(), tin2, vn("2033-06-06T08:00:00"));
        baoCao(nguoiBao.getId(), tinCu, vn("2033-05-20T08:00:00"));
        viPham(tin1, chu.getId(), vn("2033-06-07T08:00:00"));
        viPham(tinCu, chu.getId(), vn("2033-05-07T08:00:00"));

        ThongKeTinVaViPhamResponse r = thongKe.layTinVaViPham(admin, "2033-06-01", "2033-06-30");
        assertThat(r.soTinMoi()).isEqualTo(2);
        assertThat(r.soQuyetDinhPheDuyet()).isEqualTo(1);
        assertThat(r.soQuyetDinhTuChoi()).isEqualTo(1);
        assertThat(r.soTinViPhamDuyNhat()).isEqualTo(1);
        assertThat(r.baoCaoTheoTrangThai()).containsExactly(entry("cho_xu_ly", 2L), entry("da_xac_nhan", 0L),
                entry("da_bac_bo", 0L), entry("da_dong", 0L));

        LocalDate tu = LocalDate.parse("2033-06-01"), den = LocalDate.parse("2033-06-30");
        assertThat(r.soTinMoi()).isEqualTo(dem("SELECT count(*) FROM se214.tin_bat_dong_san WHERE "
                + ngayVn("ngay_dang"), tu, den));
        assertThat(r.soQuyetDinhPheDuyet()).isEqualTo(dem("SELECT count(*) FROM se214.nhat_ky_kiem_toan"
                + " WHERE hanh_dong = 'phe_duyet' AND " + ngayVn("thoi_diem"), tu, den));
        assertThat(r.soQuyetDinhTuChoi()).isEqualTo(dem("SELECT count(*) FROM se214.nhat_ky_kiem_toan"
                + " WHERE hanh_dong = 'tu_choi' AND " + ngayVn("thoi_diem"), tu, den));
        assertThat(r.soTinViPhamDuyNhat()).isEqualTo(dem("SELECT count(DISTINCT tin_id) FROM se214.su_kien_vi_pham"
                + " WHERE " + ngayVn("thoi_diem"), tu, den));
        assertThat(r.baoCaoTheoTrangThai().values().stream().mapToLong(Long::longValue).sum())
                .isEqualTo(dem("SELECT count(*) FROM se214.bao_cao_vi_pham WHERE " + ngayVn("gui_luc"), tu, den));
    }

    @Test
    @DisplayName("UC-21: phiên đối soát gần nhất và job đối soát thất bại 24h đọc đúng từ PostgreSQL")
    void giamSatDocTuPostgreSql() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant tu = vn("2033-07-01T00:00:00");
        doiSoatRepository.luu(new PhienDoiSoat(UUID.randomUUID(), DoiSoatRepository.TU_DONG, null, null, null, tu,
                tu.plus(Duration.ofDays(1)), "Lỗi: thử giám sát", "KHONG_KHA_DUNG", false, "that_bai", null, null, null,
                null, null, null, null, null, null, null, null, null, now.minusSeconds(3600), now.minusSeconds(3600),
                null, null, 0), List.of());
        GiamSatService giamSat = new GiamSatService(permissionAndCsrfService, khoRuntime, doiSoatRepository,
                jobLeaseRepository, new BoDoApiGanDay(Clock.systemUTC()), Clock.fixed(now, ZoneOffset.UTC));

        GiamSatHeThongResponse r = giamSat.layTongQuan(admin);

        long thatBai = dem("SELECT count(*) FROM se214.phien_doi_soat WHERE loai_chay = 'tu_dong_02h'"
                + " AND trang_thai_xu_ly = 'that_bai' AND hoan_tat_luc >= ?", Timestamp.from(now.minus(Duration.ofHours(24))));
        assertThat(thatBai).isGreaterThanOrEqualTo(1);
        assertThat(r.soJobThatBai24h()).isGreaterThanOrEqualTo(thatBai);
        assertThat(r.trangThaiDichVu()).isEqualTo(GiamSatService.SUY_GIAM);
        List<UUID> ganNhat = jdbcTemplate.queryForList("SELECT id FROM se214.phien_doi_soat"
                + " WHERE trang_thai_xu_ly = 'da_xong' ORDER BY tao_luc DESC, id LIMIT 1", UUID.class);
        if (ganNhat.isEmpty()) {
            assertThat(r.phienDoiSoatGanNhat()).isNull();
        } else {
            assertThat(r.phienDoiSoatGanNhat().id()).isEqualTo(ganNhat.get(0));
        }
        assertThat(r.capNhatLuc()).isEqualTo(now);
    }

    @Test
    @DisplayName("TS3-035 (dịch vụ): người dùng và KDV không đọc được thống kê/giám sát")
    void chiQuanTriVien() {
        GiamSatService giamSat = new GiamSatService(permissionAndCsrfService, khoRuntime, doiSoatRepository,
                jobLeaseRepository, new BoDoApiGanDay(Clock.systemUTC()));
        for (VaiTroTaiKhoan vaiTro : List.of(VaiTroTaiKhoan.NGUOI_DUNG, VaiTroTaiKhoan.KIEM_DUYET_VIEN)) {
            String cookie = taoTaiKhoanVaPhien(vaiTro).cookie();
            assertThatThrownBy(() -> thongKe.layDoanhThu(cookie, "2033-03-01", "2033-03-31", null))
                    .isInstanceOf(InsufficientPermissionException.class);
            assertThatThrownBy(() -> thongKe.layTinVaViPham(cookie, "2033-03-01", "2033-03-31"))
                    .isInstanceOf(InsufficientPermissionException.class);
            assertThatThrownBy(() -> giamSat.layTongQuan(cookie)).isInstanceOf(InsufficientPermissionException.class);
        }
    }

    // ================================================================== Oracle độc lập

    /** {mua, bồi hoàn gói, doanh thu sau bồi hoàn, nạp} theo ngày VN [tu, den], viết lại từ bảng gốc. */
    private long[] oracleDoanhThu(LocalDate tu, LocalDate den) {
        Map<String, Object> o = jdbcTemplate.queryForMap("""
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
        Long so = jdbcTemplate.queryForObject(sql, Long.class, thamSo);
        return so == null ? 0 : so;
    }

    private static ChuoiThongKeDoanhThuItemDto theoKy(ThongKeDoanhThuResponse r, String ky) {
        return r.chuoiTheoKy().stream().filter(k -> k.ky().equals(ky)).findFirst().orElseThrow();
    }

    // ================================================================== Dữ liệu thử

    private static Instant vn(String localDateTime) {
        return OffsetDateTime.parse(localDateTime + "+07:00").toInstant();
    }

    private UUID taoVi(UUID taiKhoanId) {
        UUID vi = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 0)", vi, taiKhoanId);
        return vi;
    }

    /** Bút toán với số dư trước/sau nối tiếp sổ của ví (bút toán không thành công không đổi số dư sổ). */
    private UUID ghi(UUID vi, String loai, String chieu, long soTien, Instant luc, UUID goc, String trangThai) {
        UUID id = UUID.randomUUID();
        long truoc = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END), 0)
                FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong'""", Long.class, vi);
        long sau = "cong".equals(chieu) ? truoc + soTien : truoc - soTien;
        boolean muaGoi = "mua_goi".equals(loai);
        jdbcTemplate.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    giao_dich_goc_id, thoi_diem_ghi_nhan, ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, id, vi, loai, trangThai, chieu, soTien, truoc, sau, goc, Timestamp.from(luc),
                muaGoi ? "tk-" + id : null, muaGoi ? "bam" : null, muaGoi ? "{}" : null);
        return id;
    }

    private void lienKet(UUID butToan, UUID vi, UUID nguoiThucHien, String loai, boolean laBu, UUID goc, UUID khieuNai) {
        jdbcTemplate.update("""
                INSERT INTO se214.boi_hoan_dieu_chinh_vi
                    (giao_dich_vi_id, vi_id, nguoi_thuc_hien_id, loai, la_bu_thiet_hai, giao_dich_goc_id, khieu_nai_id, ly_do)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'Thử thống kê')""", butToan, vi, nguoiThucHien, loai, laBu, goc, khieuNai);
    }

    private UUID ghiKhieuNaiChapThuan(UUID chu, UUID vi, UUID goc, UUID quanTri, Instant luc) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO se214.khieu_nai_giao_dich(id, nguoi_gui_id, vi_id, giao_dich_goc_id, ly_do, ma_y_dinh,
                    du_lieu_bam, trang_thai, nguoi_quyet_dinh_id, ly_do_quyet_dinh, ma_y_dinh_quyet_dinh,
                    du_lieu_bam_quyet_dinh, quyet_dinh_luc, tao_luc)
                VALUES (?, ?, ?, ?, 'Gói không hiển thị', ?, 'bam', 'da_chap_thuan', ?, 'Xác minh lỗi hiển thị', ?,
                    'bam-qd', ?, ?)""",
                id, chu, vi, goc, "kn-" + id, quanTri, "qd-" + id, Timestamp.from(luc), Timestamp.from(luc.minusSeconds(600)));
        return id;
    }

    private void dongBoSoDu(UUID vi) {
        jdbcTemplate.update("""
                UPDATE se214.vi_dien_tu SET so_du_vnd = (SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien
                    ELSE -so_tien END), 0) FROM se214.giao_dich_vi WHERE vi_id = ? AND trang_thai = 'thanh_cong')
                WHERE id = ?""", vi, vi);
    }

    /** Lần mua gói 179.000 cấp 30 ngày cho bút toán mua; trả id lần mua. */
    private UUID ghiLanMuaGoi(UUID chuId, UUID giaoDichMuaGoi) {
        UUID[] tin = taoTin(chuId, Instant.now());
        UUID goi = UUID.randomUUID(), lanMua = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO se214.goi_day_tin(id, tin_id, trang_thai, thoi_luong_con_lai) VALUES (?, ?, 'het_han', interval '0 seconds')
                """, goi, tin[0]);
        jdbcTemplate.update("""
                INSERT INTO se214.lan_mua_goi(id, goi_id, giao_dich_vi_id, gia_da_mua, thoi_luong_da_cap, thoi_luong_da_cap_giay)
                VALUES (?, ?, ?, 179000, interval '30 days', 2592000)""", lanMua, goi, giaoDichMuaGoi);
        return lanMua;
    }

    /** Tin kèm phiên bản đầu; trả {tinId, phienBanId}. */
    private UUID[] taoTin(UUID chuId, Instant ngayDang) {
        UUID tin = UUID.randomUUID(), phienBan = UUID.randomUUID();
        new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(s -> {
            jdbcTemplate.update("INSERT INTO se214.tin_bat_dong_san(id, chu_id, phien_ban_hien_tai_id, ngay_dang)"
                    + " VALUES (?, ?, ?, ?)", tin, chuId, phienBan, Timestamp.from(ngayDang));
            jdbcTemplate.update("""
                    INSERT INTO se214.phien_ban_tin(id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds,
                        gia_goc, don_vi_gia, dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo)
                    VALUES (?, ?, 1, 'Tin thử thống kê', 'Mô tả thử', 'ban', 'can_ho', 100, 'vnd_tong', 25, 'Địa chỉ thử',
                        'thu_duc', 10, 106, 'dat')""", phienBan, tin);
        });
        return new UUID[]{tin, phienBan};
    }

    private void nhatKy(UUID nguoi, UUID[] tin, String hanhDong, String lyDo, Instant luc) {
        jdbcTemplate.update("""
                INSERT INTO se214.nhat_ky_kiem_toan(id, nguoi_thuc_hien_id, tin_id, phien_ban_tin_id, hanh_dong,
                    du_lieu_truoc_sau, ly_do, thoi_diem)
                VALUES (?, ?, ?, ?, ?, '{}'::jsonb, ?, ?)""",
                UUID.randomUUID(), nguoi, tin[0], tin[1], hanhDong, lyDo, Timestamp.from(luc));
    }

    private void baoCao(UUID nguoiGui, UUID[] tin, Instant luc) {
        jdbcTemplate.update("""
                INSERT INTO se214.bao_cao_vi_pham(id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, 'tin_sai_su_that', ?)""",
                UUID.randomUUID(), tin[0], nguoiGui, tin[1], Timestamp.from(luc));
    }

    private void viPham(UUID[] tin, UUID chu, Instant luc) {
        jdbcTemplate.update("""
                INSERT INTO se214.su_kien_vi_pham(id, tin_id, chu_tin_id, phien_ban_ket_luan_id, thoi_diem)
                VALUES (?, ?, ?, ?, ?)""", UUID.randomUUID(), tin[0], chu, tin[1], Timestamp.from(luc));
    }

    private long soDu(UUID vi) {
        return jdbcTemplate.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id = ?", Long.class, vi);
    }

    private int soButToan(UUID vi) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id = ?", Integer.class, vi);
    }

    private Phien taoTaiKhoanVaPhien(VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        Instant t0 = Instant.now();
        TaiKhoan tk = taiKhoanRepository.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), "pg-tk-" + id + "@example.test", "Người thử PG", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, t0, t0, t0));
        String rawCookie = "pg-tk-sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), tk.getId(), sessionLifecycleAdapter.hashSessionCookie(rawCookie), tk.getMocThuHoi(),
                t0, null, null, UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                t0.plusSeconds(3600), "v1", 0L, null, null, false));
        return new Phien(tk, rawCookie);
    }

    private record Phien(TaiKhoan taiKhoan, String cookie) {
    }
}
