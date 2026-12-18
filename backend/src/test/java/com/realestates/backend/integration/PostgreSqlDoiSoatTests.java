package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.admin.application.DoiSoatService;
import com.realestates.backend.admin.application.DoiSoatService.KetQuaChayDoiSoat;
import com.realestates.backend.admin.dto.ChiTietPhienDoiSoatResponse;
import com.realestates.backend.admin.dto.DongSaiLechDoiSoatDto;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.KhoanThuDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.XuatNguonDoiSoatDocLapPort;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import com.realestates.backend.wallet.infrastructure.PostgreSqlDoiSoatRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S3-10 (UC-22, FR-13): đối soát 02:00 và thủ công trên PostgreSQL thật (V15–V17) với nguồn cổng điều khiển được.
 * Truy vết TSP-S3: TS3-027..TS3-031. CSDL thử dùng chung nên chỉ khẳng định trên ví/mã của chính ca kiểm thử;
 * các kỳ dùng năm 2030 để không trùng bút toán của lớp kiểm thử khác.
 */
@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlDoiSoatTests {

    private static final String NHAN = "[MÔ PHỎNG]";

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TaiKhoanRepository taiKhoanRepository;
    @Autowired private PhienXacThucRepository phienXacThucRepository;
    @Autowired private AuthBrowserSessionLifecyclePort sessionLifecyclePort;
    @Autowired private CurrentPermissionAndCsrfService permissionAndCsrfService;
    @Autowired private DoiSoatRepository doiSoatRepository;
    @Autowired private XuatNguonDoiSoatDocLapPort xuatNguonPort;
    @Autowired private JobLeaseRepository jobLeaseRepository;

    private DoiSoatService service(Instant now, BiFunction<Instant, Instant, NguonDoiSoatDocLap> nguon) {
        return service(now, nguon, Map.of());
    }

    /** {@code bangChung}: khoản thu cổng tra được theo mã (traCuuBangChungThuTien). */
    private DoiSoatService service(Instant now, BiFunction<Instant, Instant, NguonDoiSoatDocLap> nguon,
                                   Map<String, KhoanThuDoiSoatDocLap> bangChung) {
        return new DoiSoatService(permissionAndCsrfService, doiSoatRepository, new CongGia(nguon, now, bangChung),
                xuatNguonPort, jobLeaseRepository, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("TS3-027: job 02:00 VN đối soát đúng ngày hôm trước [00:00, 00:00) +07; chạy lại cùng kỳ không tạo phiên mới")
    void jobHaiGioDoiSoatDungKyNgayTruoc() {
        assertThat(doiSoatRepository).isInstanceOf(PostgreSqlDoiSoatRepository.class);
        xoaLease();
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        String maTrong = ma("MT-IN");
        ghiButToan(vi, "khoi_tao_thu_nghiem", "cong", 500000, vn("2030-06-14T10:00:00"), null);
        ghiButToan(vi, "nap_tien", "cong", 100000, vn("2030-06-15T23:59:59"), maTrong);
        ghiButToan(vi, "nap_tien", "cong", 50000, vn("2030-06-16T00:00:00"), ma("MT-OUT"));
        dongBoSoDu(vi);

        Instant haiGio = vn("2030-06-16T02:00:00");
        DoiSoatService svc = service(haiGio, (tu, den) -> nguonSanSang(tu, den, haiGio, khoan(maTrong, 100000, tu)));
        ChiTietPhienDoiSoatResponse p = svc.chayTuDong().orElseThrow();

        assertThat(p.loaiChay()).isEqualTo("tu_dong_02h");
        assertThat(p.tuLuc()).isEqualTo(vn("2030-06-15T00:00:00"));
        assertThat(p.denLuc()).isEqualTo(vn("2030-06-16T00:00:00"));
        assertThat(p.mocChot()).isEqualTo(haiGio);
        assertThat(p.tongNapTrongKyVnd()).isEqualTo(100000L);
        assertThat(p.tongThuCongVnd()).isEqualTo(100000L);
        assertThat(p.tongSoDuDauKyVnd() + p.tongNapTrongKyVnd() + p.tongHoanTrongKyVnd() + p.tongDieuChinhRongVnd()
                - p.tongMuaGoiTrongKyVnd()).isEqualTo(p.tongSoDuCuoiKyVnd());
        assertThat(cuaTaiKhoan(p, chu.id())).isEmpty();
        assertThat(p.danhSachSaiLech()).noneMatch(s -> maTrong.equals(s.maThuTienCong()));

        assertThat(svc.chayTuDong()).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.phien_doi_soat WHERE loai_chay = 'tu_dong_02h' AND tu_luc = ?",
                Integer.class, java.sql.Timestamp.from(p.tuLuc()))).isEqualTo(1);
    }

    @Test
    @DisplayName("TS3-028/029/031: thủ công phát hiện đủ loại sai lệch, xuất JSON/CSV [MÔ PHỎNG]; chạy lại không sửa tiền, replay đúng khóa")
    void thuCongPhatHienSaiLechVaChayLaiKhongSuaTien() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        String khop = ma("MT-OK"), chuaCong = ma("MT-MISS"), lap = ma("MT-DUP"), lechTien = ma("MT-AMT"), viThua = ma("MT-EXTRA");
        Instant trongKy = vn("2030-07-15T09:00:00");
        ghiButToan(vi, "khoi_tao_thu_nghiem", "cong", 1000000, vn("2030-07-01T09:00:00"), null);
        ghiButToan(vi, "nap_tien", "cong", 200000, trongKy, khop);
        ghiButToan(vi, "nap_tien", "cong", 100000, trongKy, lap);
        ghiButToan(vi, "nap_tien", "cong", 70000, trongKy, lechTien);
        ghiButToan(vi, "nap_tien", "cong", 40000, trongKy, viThua);
        UUID muaGoi = ghiButToan(vi, "mua_goi", "tru", 49000, trongKy, null);
        ghiLanMuaGoiSaiThoiLuong(chu.id(), muaGoi);
        dongBoSoDu(vi);
        jdbcTemplate.update("UPDATE se214.vi_dien_tu SET so_du_vnd = so_du_vnd + 1 WHERE id = ?", vi);
        long soDuTruoc = soDu(vi);
        int soButToanTruoc = soButToan(vi);

        Instant now = vn("2030-07-20T10:00:00");
        boolean[] daoThuTu = {false};
        DoiSoatService svc = service(now, (tu, den) -> nguonSanSang(tu, den, now,
                khoan(khop, 200000, trongKy), khoan(chuaCong, 300000, trongKy),
                khoan(lap, daoThuTu[0] ? 70000 : 100000, trongKy), khoan(lap, daoThuTu[0] ? 100000 : 70000, trongKy),
                khoan(lechTien, 90000, trongKy)));
        Map<String, Object> body = Map.of("tuNgay", "2030-07-15", "denNgay", "2030-07-15", "ghiChu", "Kiểm tra ngày 15/07");

        KetQuaChayDoiSoat kq = svc.chayThuCong(admin.cookie(), "ds-khoa-1", () -> body);
        ChiTietPhienDoiSoatResponse p = kq.body();
        assertThat(kq.phatLai()).isFalse();
        assertThat(p.loaiChay()).isEqualTo("thu_cong");
        assertThat(p.nguoiChayId()).isEqualTo(admin.id());
        assertThat(p.trangThai()).isEqualTo("co_sai_lech");
        assertThat(p.trangThaiNguonCong()).isEqualTo("SAN_SANG");
        assertThat(theoMa(p, chuaCong)).extracting(DongSaiLechDoiSoatDto::loaiSaiLech).containsExactly("CONG_THU_CHUA_CONG_VI");
        // Mã trùng 100.000 + 70.000, ví cộng 100.000: một dòng, tổng 170.000, chênh 70.000.
        assertThat(theoMa(p, lap)).singleElement().satisfies(s -> {
            assertThat(s.loaiSaiLech()).isEqualTo("CONG_LAP_MA_THU_TIEN");
            assertThat(s.soTienCongVnd()).isEqualTo(170000L);
            assertThat(s.soTienNoiBoVnd()).isEqualTo(100000L);
            assertThat(s.chenhLechVnd()).isEqualTo(70000L);
        });
        assertThat(theoMa(p, lechTien)).singleElement().satisfies(s -> {
            assertThat(s.loaiSaiLech()).isEqualTo("LECH_SO_TIEN");
            assertThat(s.chenhLechVnd()).isEqualTo(20000L);
        });
        assertThat(theoMa(p, viThua)).extracting(DongSaiLechDoiSoatDto::loaiSaiLech).containsExactly("VI_CONG_KHONG_CO_CONG");
        assertThat(theoMa(p, khop)).isEmpty();
        assertThat(cuaTaiKhoan(p, chu.id())).extracting(DongSaiLechDoiSoatDto::loaiSaiLech)
                .contains("LECH_SO_DU_KY", "LECH_THOI_LUONG_GOI");

        // AC-13.1: xuất đúng ảnh chụp nguồn đã đối chiếu.
        DoiSoatService.TepXuat json = svc.xuatNguon(admin.cookie(), p.id(), null);
        DoiSoatService.TepXuat csv = svc.xuatNguon(admin.cookie(), p.id(), "csv");
        assertThat(json.laCsv()).isFalse();
        assertThat(json.noiDung()).contains(NHAN, chuaCong, p.checksumNguonCong());
        assertThat(csv.laCsv()).isTrue();
        assertThat(csv.noiDung()).startsWith("ma_thu_tien_cong,").contains("\r\n", NHAN, lechTien);
        assertThatThrownBy(() -> svc.xuatNguon(admin.cookie(), p.id(), "xml")).isInstanceOf(AuthValidationException.class);

        // Replay cùng khóa trả lại phiên cũ; khóa cũ khác nội dung 409; chạy lại khóa mới tạo phiên mới.
        KetQuaChayDoiSoat lai = svc.chayThuCong(admin.cookie(), "ds-khoa-1", () -> body);
        assertThat(lai.phatLai()).isTrue();
        assertThat(lai.body().id()).isEqualTo(p.id());
        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), "ds-khoa-1",
                () -> Map.of("tuNgay", "2030-07-14", "denNgay", "2030-07-15")))
                .isInstanceOf(AdminConflictException.class).extracting("maLoi").isEqualTo("XUNG_DOT_MA_Y_DINH");
        daoThuTu[0] = true;
        ChiTietPhienDoiSoatResponse lan2 = svc.chayThuCong(admin.cookie(), "ds-khoa-2", () -> body).body();
        assertThat(lan2.id()).isNotEqualTo(p.id());
        assertThat(theoMa(lan2, chuaCong)).hasSize(1);
        assertThat(theoMa(lan2, lap)).singleElement()
                .satisfies(s -> assertThat(List.of(s.soTienCongVnd(), s.chenhLechVnd())).containsExactly(170000L, 70000L));

        // Audit chay_doi_soat: mỗi phiên thủ công một dòng, replay không thêm.
        assertThat(soAudit(p.id())).isEqualTo(1);
        assertThat(soAudit(lan2.id())).isEqualTo(1);

        // TS3-031: đối soát không sửa tiền ví và không thêm bút toán.
        assertThat(soDu(vi)).isEqualTo(soDuTruoc);
        assertThat(soButToan(vi)).isEqualTo(soButToanTruoc);
        assertThat(svc.layDanhSach(admin.cookie(), "co_sai_lech", null, null).noiDung())
                .anyMatch(t -> t.id().equals(p.id()) && t.soDongSaiLech() == p.danhSachSaiLech().size());
    }

    @Test
    @DisplayName("TS3-030: thiếu nguồn hoặc cổng lỗi luôn co_sai_lech kèm lý do; DB chặn khop_hoan_toan khi thiếu nguồn")
    void thieuNguonKhongBaoGioKhop() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Instant now = vn("2030-08-20T10:00:00");
        DoiSoatService thieu = service(now, (tu, den) -> new NguonDoiSoatDocLap("SRC-THIEU", "Nguồn " + NHAN, "MO_PHONG",
                CheDoCongThanhToan.MO_PHONG, true, NHAN, tu, den, now, TrangThaiNguonDoiSoat.THIEU_NGUON,
                NHAN + " Sổ cổng chưa đầy đủ", List.of(), 0, BigDecimal.ZERO, "abc"));
        ChiTietPhienDoiSoatResponse p = thieu.chayThuCong(admin.cookie(), "thieu-khoa-1",
                () -> Map.of("tuNgay", "2030-08-10", "denNgay", "2030-08-11")).body();
        assertThat(p.trangThai()).isEqualTo("co_sai_lech");
        assertThat(p.trangThaiNguonCong()).isEqualTo("THIEU_NGUON");
        assertThat(p.lyDoThieuNguon()).contains("chưa đầy đủ");
        assertThat(p.danhSachSaiLech()).extracting(DongSaiLechDoiSoatDto::loaiSaiLech).contains("THIEU_NGUON_CONG");

        DoiSoatService loi = service(now, (tu, den) -> {
            throw new IllegalStateException("cổng timeout");
        });
        ChiTietPhienDoiSoatResponse p2 = loi.chayThuCong(admin.cookie(), "loi-khoa-1",
                () -> Map.of("tuNgay", "2030-08-12", "denNgay", "2030-08-12")).body();
        assertThat(p2.trangThai()).isEqualTo("co_sai_lech");
        assertThat(p2.trangThaiNguonCong()).isEqualTo("LOI_KET_NOI_CONG");
        assertThat(p2.lyDoThieuNguon()).contains("cổng timeout");
        assertThatThrownBy(() -> loi.xuatNguon(admin.cookie(), p2.id(), "json")).isInstanceOf(AdminNotFoundException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE se214.phien_doi_soat SET trang_thai = 'khop_hoan_toan' WHERE id = ?", p.id()))
                .hasMessageContaining("ck_phien_doi_soat_khop_can_nguon");
    }

    @Test
    @DisplayName("Chỉ Admin chạy/xem đối soát; kỳ sai, tương lai, quá 366 ngày, trường lạ bị 400")
    void phanQuyenVaDauVao() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien kdv = taoTaiKhoanVaPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        Instant now = vn("2030-09-20T10:00:00");
        DoiSoatService svc = service(now, (tu, den) -> nguonSanSang(tu, den, now));
        Map<String, Object> hopLe = Map.of("tuNgay", "2030-09-01", "denNgay", "2030-09-01");

        assertThatThrownBy(() -> svc.chayThuCong(kdv.cookie(), "q-khoa-1", () -> hopLe))
                .isInstanceOf(InsufficientPermissionException.class);
        assertThatThrownBy(() -> svc.layDanhSach(kdv.cookie(), null, null, null))
                .isInstanceOf(InsufficientPermissionException.class);
        for (Map<String, Object> sai : List.<Map<String, Object>>of(
                Map.of("tuNgay", "2030-09-02", "denNgay", "2030-09-01"),
                Map.of("tuNgay", "2030-09-01", "denNgay", "2030-09-21"),
                Map.of("tuNgay", "2029-01-01", "denNgay", "2030-09-01"),
                Map.of("tuNgay", "01/09/2030", "denNgay", "2030-09-01"),
                Map.of("tuNgay", "2030-09-01", "denNgay", "2030-09-01", "x", 1)
        )) {
            assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), "q-" + UUID.randomUUID(), () -> sai))
                    .isInstanceOf(AuthValidationException.class);
        }
        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), null, () -> hopLe)).isInstanceOf(AuthValidationException.class);
        assertThatThrownBy(() -> svc.layChiTiet(admin.cookie(), UUID.randomUUID())).isInstanceOf(AdminNotFoundException.class);
    }

    @Test
    @DisplayName("Review #64 (2, 6): bút toán sau mốc chốt chưa tính; callback qua nửa đêm không báo thiếu ở ngày kế tiếp")
    void mocChotVaCallbackQuaNuaDem() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        UUID vi = taoVi(taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG).id());
        String muon = ma("MT-LATE"), dungMoc = ma("MT-CUT"), thieuThat = ma("MT-NONE");
        Instant ngay1 = vn("2030-10-10T00:00:00"), ngay2 = vn("2030-10-11T00:00:00");
        ghiButToan(vi, "nap_tien", "cong", 80000, ngay2.minusSeconds(1), dungMoc);   // đúng mốc chốt 23:59:59
        ghiButToan(vi, "nap_tien", "cong", 100000, ngay2.plusSeconds(1), muon);      // ví cộng 00:00:01 hôm sau
        ghiButToan(vi, "nap_tien", "cong", 30000, ngay2.plusSeconds(3600), thieuThat);
        dongBoSoDu(vi);

        Instant now = vn("2030-10-15T10:00:00");
        DoiSoatService svc = service(now, (tu, den) -> tu.equals(ngay1)
                ? nguonSanSang(tu, den, den.minusSeconds(1), khoan(muon, 100000, den.minusSeconds(2)),
                        khoan(dungMoc, 80000, den.minusSeconds(2)))
                : nguonSanSang(tu, den, den.minusSeconds(1)),
                Map.of(muon, khoan(muon, 100000, ngay2.minusSeconds(2))));

        ChiTietPhienDoiSoatResponse d1 = svc.chayThuCong(admin.cookie(), "moc-khoa-1",
                () -> Map.of("tuNgay", "2030-10-10", "denNgay", "2030-10-10")).body();
        assertThat(theoMa(d1, muon)).extracting(DongSaiLechDoiSoatDto::loaiSaiLech).containsExactly("CONG_THU_CHUA_CONG_VI");
        assertThat(theoMa(d1, dungMoc)).isEmpty();

        ChiTietPhienDoiSoatResponse d2 = svc.chayThuCong(admin.cookie(), "moc-khoa-2",
                () -> Map.of("tuNgay", "2030-10-11", "denNgay", "2030-10-11")).body();
        assertThat(theoMa(d2, muon)).isEmpty();
        assertThat(theoMa(d2, thieuThat)).extracting(DongSaiLechDoiSoatDto::loaiSaiLech).containsExactly("VI_CONG_KHONG_CO_CONG");
    }

    @Test
    @DisplayName("Review #64 (3): sổ đứt quãng tại ranh giới kỳ báo LECH_SO_DU_KY kể cả khi ví có giao dịch sau kỳ")
    void soDutQuangKhiCoGiaoDichSauKy() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien lech = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien lienTuc = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID viLech = taoVi(lech.id());
        UUID viLienTuc = taoVi(lienTuc.id());
        ghiButToanTho(viLech, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, vn("2030-11-09T10:00:00"), null);
        ghiButToanTho(viLech, "khoi_tao_thu_nghiem", "cong", 50000, 110000, 160000, vn("2030-11-10T10:00:00"), null);
        ghiButToan(viLech, "khoi_tao_thu_nghiem", "cong", 1000, vn("2030-11-11T10:00:00"), null);
        dongBoSoDu(viLech);
        ghiButToan(viLienTuc, "khoi_tao_thu_nghiem", "cong", 100000, vn("2030-11-09T10:00:00"), null);
        ghiButToan(viLienTuc, "khoi_tao_thu_nghiem", "cong", 50000, vn("2030-11-10T10:00:00"), null);
        ghiButToan(viLienTuc, "khoi_tao_thu_nghiem", "cong", 1000, vn("2030-11-11T10:00:00"), null);
        dongBoSoDu(viLienTuc);

        Instant now = vn("2030-11-15T10:00:00");
        ChiTietPhienDoiSoatResponse p = service(now, (tu, den) -> nguonSanSang(tu, den, den)).chayThuCong(admin.cookie(),
                "lech-khoa-1", () -> Map.of("tuNgay", "2030-11-10", "denNgay", "2030-11-10")).body();
        assertThat(cuaTaiKhoan(p, lech.id())).singleElement().satisfies(s -> {
            assertThat(s.loaiSaiLech()).isEqualTo("LECH_SO_DU_KY");
            assertThat(s.soTienNoiBoVnd()).isEqualTo(150000L);
            assertThat(s.chenhLechVnd()).isEqualTo(10000L);
        });
        assertThat(cuaTaiKhoan(p, lienTuc.id())).isEmpty();
    }

    @Test
    @DisplayName("Review #64 (4): job mất lease giữa lúc đọc và ghi không công bố; instance giữ lease sau đó công bố được")
    void jobMatLeaseKhongCongBo() {
        xoaLease();
        Instant haiGio = vn("2030-12-02T02:00:00");
        String[] tokenB = new String[1];
        DoiSoatService a = service(haiGio, (tu, den) -> {
            // Instance B lấy lease sau khi lease 15 phút của A hết hạn, khi A còn đang đọc nguồn.
            tokenB[0] = jobLeaseRepository.acquireLeaseToken("JOB_DOI_SOAT_02H", "instance-B", Duration.ofMinutes(15),
                    haiGio.plusSeconds(901)).orElseThrow();
            return nguonSanSang(tu, den, haiGio);
        });
        assertThat(a.chayTuDong()).isEmpty();
        assertThat(soPhienTuDong(vn("2030-12-01T00:00:00"))).isZero();

        jobLeaseRepository.releaseLeaseWithToken("JOB_DOI_SOAT_02H", tokenB[0], haiGio.plusSeconds(901));
        Instant sau = haiGio.plusSeconds(902);
        assertThat(service(sau, (tu, den) -> nguonSanSang(tu, den, sau)).chayTuDong()).isPresent();
        assertThat(soPhienTuDong(vn("2030-12-01T00:00:00"))).isEqualTo(1);
        xoaLease();
    }

    @Test
    @DisplayName("Review #64 (7): phiên that_bai không xuất hiện ở danh sách, đếm và chi tiết")
    void phienThatBaiKhongLoRa() {
        xoaLease();
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Instant haiGio = vn("2031-01-05T02:00:00");
        XuatNguonDoiSoatDocLapPort hong = new XuatNguonDoiSoatDocLapPort() {
            @Override
            public String xuatJson(NguonDoiSoatDocLap nguon) {
                throw new IllegalStateException("xuất JSON lỗi");
            }

            @Override
            public String xuatCsv(NguonDoiSoatDocLap nguon) {
                throw new IllegalStateException("xuất CSV lỗi");
            }
        };
        DoiSoatService loi = new DoiSoatService(permissionAndCsrfService, doiSoatRepository,
                new CongGia((tu, den) -> nguonSanSang(tu, den, haiGio), haiGio, Map.of()), hong, jobLeaseRepository,
                Clock.fixed(haiGio, ZoneOffset.UTC));
        assertThatThrownBy(loi::chayTuDong).hasMessageContaining("xuất JSON lỗi");
        UUID thatBai = jdbcTemplate.queryForObject(
                "SELECT id FROM se214.phien_doi_soat WHERE loai_chay = 'tu_dong_02h' AND tu_luc = ? AND trang_thai_xu_ly = 'that_bai'",
                UUID.class, java.sql.Timestamp.from(vn("2031-01-04T00:00:00")));
        long tongTruoc = doiSoatRepository.dem(null);

        UUID thanhCong = service(haiGio.plusSeconds(1), (tu, den) -> nguonSanSang(tu, den, haiGio)).chayTuDong().orElseThrow().id();
        assertThat(doiSoatRepository.dem(null)).isEqualTo(tongTruoc + 1);
        assertThatThrownBy(() -> loi.layChiTiet(admin.cookie(), thatBai)).isInstanceOf(AdminNotFoundException.class);
        assertThat(loi.layChiTiet(admin.cookie(), thanhCong).trangThai()).isNotNull();
        assertThat(loi.layDanhSach(admin.cookie(), null, null, "50").noiDung())
                .noneMatch(t -> t.id().equals(thatBai))
                .allMatch(t -> t.trangThai() != null && t.mocChot() != null && t.trangThaiNguonCong() != null);
        xoaLease();
    }

    @Test
    @DisplayName("Review #64 lần 2 (1): callback qua nửa đêm vẫn so số tiền; thu trước kỳ hơn 1 ngày đúng tiền không báo")
    void callbackQuaNuaDemVanSoSoTien() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        String thieuTien = ma("MT-UNDER"), tre25h = ma("MT-25H");
        Instant ngayB = vn("2031-02-11T00:00:00");
        KhoanThuDoiSoatDocLap thu70k = khoan(thieuTien, 70000, ngayB.minusSeconds(2));       // 23:59:58 hôm trước
        KhoanThuDoiSoatDocLap thu25h = khoan(tre25h, 60000, ngayB.minus(Duration.ofHours(25))); // 23:00 hai ngày trước
        ghiButToan(vi, "nap_tien", "cong", 100000, ngayB.plusSeconds(1), thieuTien);
        ghiButToan(vi, "nap_tien", "cong", 60000, ngayB.plusSeconds(60), tre25h);
        dongBoSoDu(vi);

        Instant now = vn("2031-02-15T10:00:00");
        DoiSoatService svc = service(now, (tu, den) -> nguonSanSang(tu, den, den,
                        java.util.stream.Stream.of(thu70k, thu25h)
                                .filter(k -> !k.thoiDiemThanhToanTaiCong().isBefore(tu)
                                        && k.thoiDiemThanhToanTaiCong().isBefore(den))
                                .toArray(KhoanThuDoiSoatDocLap[]::new)),
                Map.of(thieuTien, thu70k, tre25h, thu25h));
        ChiTietPhienDoiSoatResponse p = svc.chayThuCong(admin.cookie(), "nua-dem-1",
                () -> Map.of("tuNgay", "2031-02-11", "denNgay", "2031-02-11")).body();

        assertThat(theoMa(p, thieuTien)).singleElement().satisfies(s -> {
            assertThat(s.loaiSaiLech()).isEqualTo("LECH_SO_TIEN");
            assertThat(s.soTienCongVnd()).isEqualTo(70000L);
            assertThat(s.soTienNoiBoVnd()).isEqualTo(100000L);
            assertThat(s.chenhLechVnd()).isEqualTo(-30000L);
        });
        assertThat(theoMa(p, tre25h)).isEmpty();
        assertThat(p.trangThai()).isEqualTo("co_sai_lech");
    }

    @Test
    @DisplayName("Review #64 lần 2 (2): hai bút toán đầu cùng thời điểm, UUID đảo thứ tự vẫn mở sổ đúng, không báo lệch số dư")
    void butToanDauCungThoiDiemMoSoDung() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        Instant luc = vn("2031-03-10T09:00:00");
        long r = UUID.randomUUID().getLeastSignificantBits();
        // Mắt xích thứ hai (100.000 -> 150.000) có UUID nhỏ hơn mắt xích đầu (0 -> 100.000).
        ghiButToanTho(new UUID(-1L, r), vi, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, luc, null);
        ghiButToanTho(new UUID(0L, r), vi, "khoi_tao_thu_nghiem", "cong", 50000, 100000, 150000, luc, null);
        dongBoSoDu(vi);

        Instant tu = vn("2031-03-10T00:00:00"), den = vn("2031-03-11T00:00:00");
        DoiSoatRepository.SoLieuVi so = doiSoatRepository.docSoCai(tu, den, den, List.of()).soLieuVi().stream()
                .filter(v -> v.viId().equals(vi)).findFirst().orElseThrow();
        assertThat(so.soDuDauKy()).isZero();
        assertThat(so.soDuCuoiKy()).isEqualTo(150000L);
        assertThat(so.soDuSauButToanCuoi()).isEqualTo(150000L);

        ChiTietPhienDoiSoatResponse p = service(vn("2031-03-15T10:00:00"), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "cung-luc-1", () -> Map.of("tuNgay", "2031-03-10", "denNgay", "2031-03-10"))
                .body();
        assertThat(cuaTaiKhoan(p, chu.id())).isEmpty();
    }

    @Test
    @DisplayName("Review #64 lần 2 (3): Admin bị khóa giữa lúc đọc nguồn và ghi thì không công bố, không phát lại")
    void adminBiKhoaGiuaChungKhongNhanKetQua() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Instant now = vn("2031-04-15T10:00:00");
        Map<String, Object> body = Map.of("tuNgay", "2031-04-10", "denNgay", "2031-04-10");
        DoiSoatService svc = service(now, (tu, den) -> {
            khoaTaiKhoan(admin.id());
            return nguonSanSang(tu, den, den);
        });
        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), "khoa-giua-1", () -> body))
                .isNotInstanceOf(AuthValidationException.class);
        assertThat(soPhienCuaAdmin(admin.id())).isZero();
        assertThat(trangThaiXuLyCuaAdmin(admin.id())).containsExactly("that_bai");

        // Phiên bị thu hồi khi đang đọc nguồn: cũng không công bố.
        Phien adminThuHoi = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        DoiSoatService thuHoi = service(now, (tu, den) -> {
            jdbcTemplate.update("UPDATE se214.phien_xac_thuc SET thu_hoi_luc = now(), ly_do_thu_hoi = 'thu_nghiem'"
                    + " WHERE tai_khoan_id = ?", adminThuHoi.id());
            return nguonSanSang(tu, den, den);
        });
        assertThatThrownBy(() -> thuHoi.chayThuCong(adminThuHoi.cookie(), "thu-hoi-1", () -> body))
                .isNotInstanceOf(AuthValidationException.class);
        assertThat(soPhienCuaAdmin(adminThuHoi.id())).isZero();

        // Replay: phiên đã chạy trước khi Admin bị khóa cũng không được trả lại.
        Phien admin2 = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        DoiSoatService thuong = service(now, (tu, den) -> nguonSanSang(tu, den, den));
        thuong.chayThuCong(admin2.cookie(), "khoa-giua-2", () -> body);
        khoaTaiKhoan(admin2.id());
        assertThatThrownBy(() -> thuong.chayThuCong(admin2.cookie(), "khoa-giua-2", () -> body))
                .isNotInstanceOf(AuthValidationException.class);
        assertThat(soPhienCuaAdmin(admin2.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("Review #64 lần 2 (4): Idempotency-Key 8..128 ký tự, kichThuoc 1..100 theo openapi-sprint-3")
    void gioiHanDauVaoTheoOpenApi() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Instant now = vn("2031-05-15T10:00:00");
        DoiSoatService svc = service(now, (tu, den) -> nguonSanSang(tu, den, den));
        Map<String, Object> body = Map.of("tuNgay", "2031-05-10", "denNgay", "2031-05-10");
        String goc = UUID.randomUUID().toString().replace("-", "");
        String k128 = (goc + goc + goc + goc).substring(0, 128);

        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), goc.substring(0, 7), () -> body))
                .isInstanceOf(AuthValidationException.class);
        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), k128 + "x", () -> body))
                .isInstanceOf(AuthValidationException.class);
        assertThat(svc.chayThuCong(admin.cookie(), goc.substring(0, 8), () -> body).phatLai()).isFalse();
        assertThat(svc.chayThuCong(admin.cookie(), k128, () -> body).phatLai()).isFalse();

        assertThat(svc.layDanhSach(admin.cookie(), null, null, "50").kichThuoc()).isEqualTo(50);
        assertThat(svc.layDanhSach(admin.cookie(), null, null, "51").kichThuoc()).isEqualTo(51);
        assertThat(svc.layDanhSach(admin.cookie(), null, null, "100").kichThuoc()).isEqualTo(100);
        assertThatThrownBy(() -> svc.layDanhSach(admin.cookie(), null, null, "101"))
                .isInstanceOf(AuthValidationException.class);
    }

    @Test
    @DisplayName("Review #64 lần 3 (1): ví đã trừ tiền mua gói nhưng thiếu lan_mua_goi báo LECH_THOI_LUONG_GOI; mua 7 ngày đúng thì không")
    void muaGoiThieuLanMuaBaoLech() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien thieu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien dung = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID viThieu = taoVi(thieu.id());
        UUID viDung = taoVi(dung.id());
        Instant luc = vn("2031-06-10T09:00:00");
        ghiButToan(viThieu, "khoi_tao_thu_nghiem", "cong", 100000, luc.minusSeconds(3600), null);
        UUID muaThieu = ghiButToan(viThieu, "mua_goi", "tru", 49000, luc, null);
        dongBoSoDu(viThieu);
        ghiButToan(viDung, "khoi_tao_thu_nghiem", "cong", 100000, luc.minusSeconds(3600), null);
        UUID muaDung = ghiButToan(viDung, "mua_goi", "tru", 49000, luc, null);
        ghiLanMuaGoi(dung.id(), muaDung, "7 days", 604800);
        dongBoSoDu(viDung);
        assertThat(soDu(viThieu)).isEqualTo(51000L);

        ChiTietPhienDoiSoatResponse p = service(vn("2031-06-15T10:00:00"), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "mua-thieu-1", () -> Map.of("tuNgay", "2031-06-10", "denNgay", "2031-06-10"))
                .body();
        assertThat(p.trangThai()).isEqualTo("co_sai_lech");
        assertThat(cuaTaiKhoan(p, thieu.id())).singleElement().satisfies(s -> {
            assertThat(s.loaiSaiLech()).isEqualTo("LECH_THOI_LUONG_GOI");
            assertThat(s.giaoDichViId()).isEqualTo(muaThieu);
            assertThat(s.soTienNoiBoVnd()).isEqualTo(49000L);
            assertThat(s.chenhLechVnd()).isEqualTo(49000L);
        });
        assertThat(cuaTaiKhoan(p, dung.id())).isEmpty();
        assertThat(soDu(viThieu)).isEqualTo(51000L);
    }

    @Test
    @DisplayName("Review #64 lần 3 (2): chuỗi cùng thời điểm có số dư lặp lại (0→100k→0→50k, vòng khép kín) không phụ thuộc UUID")
    void chuoiCungThoiDiemSoDuLapLai() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien vong = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        UUID viVong = taoVi(vong.id());
        Instant luc = vn("2031-07-10T09:00:00");
        long r = UUID.randomUUID().getLeastSignificantBits();
        // Bút toán thứ hai (100.000 -> 0) có UUID nhỏ nhất.
        ghiButToanTho(new UUID(-2L, r), vi, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, luc, null);
        ghiButToanTho(new UUID(-3L, r), vi, "khoi_tao_thu_nghiem", "tru", 100000, 100000, 0, luc, null);
        ghiButToanTho(new UUID(-1L, r), vi, "khoi_tao_thu_nghiem", "cong", 50000, 0, 50000, luc, null);
        dongBoSoDu(vi);
        // Vòng khép kín 0 -> 100.000 -> 0 trong kỳ, bút toán đóng vòng có UUID nhỏ hơn; kỳ sau cộng tiếp từ 0.
        long r2 = UUID.randomUUID().getLeastSignificantBits();
        ghiButToanTho(new UUID(-1L, r2), viVong, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, luc, null);
        ghiButToanTho(new UUID(-2L, r2), viVong, "khoi_tao_thu_nghiem", "tru", 100000, 100000, 0, luc, null);
        ghiButToanTho(viVong, "khoi_tao_thu_nghiem", "cong", 20000, 0, 20000, vn("2031-07-12T09:00:00"), null);
        dongBoSoDu(viVong);

        Instant tu = vn("2031-07-10T00:00:00"), den = vn("2031-07-11T00:00:00");
        List<DoiSoatRepository.SoLieuVi> so = doiSoatRepository.docSoCai(tu, den, den, List.of()).soLieuVi();
        DoiSoatRepository.SoLieuVi a = so.stream().filter(v -> v.viId().equals(vi)).findFirst().orElseThrow();
        assertThat(List.of(a.soDuDauKy(), a.soDuCuoiKy(), a.soDuSauButToanCuoi())).containsExactly(0L, 50000L, 50000L);
        DoiSoatRepository.SoLieuVi b = so.stream().filter(v -> v.viId().equals(viVong)).findFirst().orElseThrow();
        assertThat(List.of(b.soDuDauKy(), b.soDuCuoiKy(), b.soDuSauButToanCuoi())).containsExactly(0L, 0L, 0L);

        ChiTietPhienDoiSoatResponse p = service(vn("2031-07-15T10:00:00"), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "lap-lai-1", () -> Map.of("tuNgay", "2031-07-10", "denNgay", "2031-07-10"))
                .body();
        assertThat(cuaTaiKhoan(p, chu.id())).isEmpty();
        assertThat(cuaTaiKhoan(p, vong.id())).isEmpty();
    }

    @Test
    @DisplayName("Review #64 lần 4 (1): hai nhóm khép kín liên tiếp 0→100k→0, UUID bút toán trừ nhỏ hơn, vẫn mở/chốt sổ ở 0")
    void haiNhomKhepKinLienTiep() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Phien chu = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        Phien coSau = taoTaiKhoanVaPhien(VaiTroTaiKhoan.NGUOI_DUNG);
        UUID vi = taoVi(chu.id());
        UUID viCoSau = taoVi(coSau.id());
        Instant luc1 = vn("2031-08-10T09:00:00"), luc2 = vn("2031-08-10T09:00:01");
        for (UUID v : List.of(vi, viCoSau)) {
            long r = UUID.randomUUID().getLeastSignificantBits();
            ghiButToanTho(new UUID(-1L, r), v, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, luc1, null);
            ghiButToanTho(new UUID(-2L, r), v, "khoi_tao_thu_nghiem", "tru", 100000, 100000, 0, luc1, null);
            ghiButToanTho(new UUID(-3L, r), v, "khoi_tao_thu_nghiem", "cong", 100000, 0, 100000, luc2, null);
            ghiButToanTho(new UUID(-4L, r), v, "khoi_tao_thu_nghiem", "tru", 100000, 100000, 0, luc2, null);
        }
        // Ví thứ hai có nhóm không khép kín ở kỳ sau: mốc mở/chốt lấy từ nhóm đó thay vì số dư ví hiện tại.
        ghiButToanTho(viCoSau, "khoi_tao_thu_nghiem", "cong", 20000, 0, 20000, vn("2031-08-12T09:00:00"), null);
        dongBoSoDu(vi);
        dongBoSoDu(viCoSau);

        Instant tu = vn("2031-08-10T00:00:00"), den = vn("2031-08-11T00:00:00");
        List<DoiSoatRepository.SoLieuVi> so = doiSoatRepository.docSoCai(tu, den, den, List.of()).soLieuVi();
        for (UUID v : List.of(vi, viCoSau)) {
            DoiSoatRepository.SoLieuVi x = so.stream().filter(s -> s.viId().equals(v)).findFirst().orElseThrow();
            assertThat(List.of(x.soDuDauKy(), x.soDuCuoiKy(), x.soDuSauButToanCuoi())).containsExactly(0L, 0L, 0L);
            assertThat(x.dieuChinhRongTrongKy()).isZero();
        }

        ChiTietPhienDoiSoatResponse p = service(vn("2031-08-15T10:00:00"), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "hai-vong-1", () -> Map.of("tuNgay", "2031-08-10", "denNgay", "2031-08-10"))
                .body();
        assertThat(cuaTaiKhoan(p, chu.id())).isEmpty();
        assertThat(cuaTaiKhoan(p, coSau.id())).isEmpty();
    }

    @Test
    @DisplayName("Review #64 lần 4 (2): gửi lại cùng khóa khi lần đầu đang đọc nguồn thì 409, cổng chỉ đọc 1 lần, 1 phiên, 1 audit")
    void cungKhoaKhiDangChayChiDocNguonMotLan() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Map<String, Object> body = Map.of("tuNgay", "2031-09-10", "denNgay", "2031-09-10");
        Map<String, Object> khac = Map.of("tuNgay", "2031-09-09", "denNgay", "2031-09-10");
        AtomicInteger soLanDoc = new AtomicInteger();
        AtomicReference<DoiSoatService> svc = new AtomicReference<>();
        svc.set(service(vn("2031-09-15T10:00:00"), (t, d) -> {
            if (soLanDoc.incrementAndGet() == 1) {
                // Lần đọc nguồn đầu còn dở: phiên dang_chay đã commit, yêu cầu trùng khóa không được gọi cổng.
                for (Map<String, Object> b : List.of(body, khac)) {
                    assertThatThrownBy(() -> svc.get().chayThuCong(admin.cookie(), "dong-thoi-1", () -> b))
                            .isInstanceOfSatisfying(AdminConflictException.class, ex ->
                                    assertThat(ex.getMaLoi()).isEqualTo(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH));
                }
            }
            return nguonSanSang(t, d, d);
        }));

        KetQuaChayDoiSoat dau = svc.get().chayThuCong(admin.cookie(), "dong-thoi-1", () -> body);
        assertThat(dau.phatLai()).isFalse();
        KetQuaChayDoiSoat lai = svc.get().chayThuCong(admin.cookie(), "dong-thoi-1", () -> body);
        assertThat(lai.phatLai()).isTrue();
        assertThat(lai.body().id()).isEqualTo(dau.body().id());
        assertThat(lai.body().taoLuc()).isEqualTo(dau.body().taoLuc());
        assertThatThrownBy(() -> svc.get().chayThuCong(admin.cookie(), "dong-thoi-1", () -> khac))
                .isInstanceOf(AdminConflictException.class);
        assertThat(soLanDoc).hasValue(1);
        assertThat(soPhienCuaAdmin(admin.id())).isEqualTo(1);
        assertThat(soAudit(dau.body().id())).isEqualTo(1);
    }

    @Test
    @DisplayName("Review #64 lần 4 (3): ghiChu chứa NUL ở đầu/giữa/cuối bị từ chối trước khi gọi cổng, không ghi phiên hay audit")
    void ghiChuChuaNulBiTuChoi() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        AtomicInteger soLanDoc = new AtomicInteger();
        DoiSoatService svc = service(vn("2031-10-15T10:00:00"), (t, d) -> {
            soLanDoc.incrementAndGet();
            return nguonSanSang(t, d, d);
        });
        int i = 0;
        for (String ghiChu : List.of("\u0000abc", "abc\u0000def", "abc\u0000")) {
            String khoa = "nul-ghi-chu-" + i++;
            assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), khoa,
                    () -> Map.of("tuNgay", "2031-10-10", "denNgay", "2031-10-10", "ghiChu", ghiChu)))
                    .isInstanceOf(AuthValidationException.class);
        }
        assertThat(soLanDoc).hasValue(0);
        assertThat(soPhienCuaAdmin(admin.id())).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE nguoi_thuc_hien_id = ?",
                Integer.class, admin.id())).isZero();
    }

    @Test
    @DisplayName("Phiên dang_chay bỏ dở (tiến trình chết) kẹt dưới 15 phút trả 409, quá 15 phút được thu hồi và chạy lại")
    void datChoBoDoDuocThuHoiSauThoiHan() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        Map<String, Object> body = Map.of("tuNgay", "2031-11-10", "denNgay", "2031-11-10");
        Map<String, Object> canonical = new java.util.LinkedHashMap<>();
        canonical.put("tuNgay", "2031-11-10");
        canonical.put("denNgay", "2031-11-10");
        canonical.put("ghiChu", null);
        Instant chet = vn("2031-11-15T10:00:00");
        // Tiến trình chết sau khi commit phiên dang_chay: không hoàn tất, không hủy chỗ.
        jdbcTemplate.update("""
                INSERT INTO se214.phien_doi_soat(id, loai_chay, nguoi_chay_id, ma_y_dinh, du_lieu_bam, tu_luc, den_luc,
                    ma_nguon_cong, la_mo_phong, trang_thai_xu_ly, tao_luc)
                VALUES (?, 'thu_cong', ?, 'bo-do-001', ?, ?, ?, 'MO_PHONG', true, 'dang_chay', ?)""",
                UUID.randomUUID(), admin.id(),
                com.realestates.backend.listing.domain.ChuanHoaJson.bamYeuCau("POST", "/api/admin/reconciliations/run", canonical),
                java.sql.Timestamp.from(vn("2031-11-10T00:00:00")), java.sql.Timestamp.from(vn("2031-11-11T00:00:00")),
                java.sql.Timestamp.from(chet));

        assertThatThrownBy(() -> service(chet.plusSeconds(14 * 60), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "bo-do-001", () -> body))
                .isInstanceOfSatisfying(AdminConflictException.class,
                        ex -> assertThat(ex.getMessage()).contains("đang được xử lý"));
        KetQuaChayDoiSoat sau = service(chet.plusSeconds(16 * 60), (t, d) -> nguonSanSang(t, d, d))
                .chayThuCong(admin.cookie(), "bo-do-001", () -> body);
        assertThat(sau.phatLai()).isFalse();
        assertThat(sau.body().taoLuc()).isEqualTo(chet.plusSeconds(16 * 60));
        assertThat(soPhienCuaAdmin(admin.id())).isEqualTo(1);
        assertThat(soAudit(sau.body().id())).isEqualTo(1);
    }

    @Test
    @DisplayName("Review #64 lần 5: dưới se214_runtime (không có DELETE), lỗi sau đặt chỗ để lại that_bai; đăng nhập lại gửi "
            + "cùng khóa chạy lại được, một kết quả, một audit; khác nội dung vẫn 409")
    void loiSauDatChoChayLaiDuoiQuyenRuntime() {
        Phien admin = taoTaiKhoanVaPhien(VaiTroTaiKhoan.QUAN_TRI_VIEN);
        QuanTriRuntimeRole.apQuyen(jdbcTemplate);
        javax.sql.DataSource ds = QuanTriRuntimeRole.dataSource(jdbcTemplate.getDataSource());
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("se214_runtime");
        CurrentPermissionAndCsrfService quyen = new CurrentPermissionAndCsrfService(
                new com.realestates.backend.auth.infrastructure.PostgreSqlTaiKhoanRepository(jdbc),
                new com.realestates.backend.auth.infrastructure.PostgreSqlPhienXacThucRepository(jdbc),
                sessionLifecyclePort, List.of("https://localhost"), null,
                new TransactionTemplate(new DataSourceTransactionManager(ds)));
        DoiSoatRepository kho = new PostgreSqlDoiSoatRepository(jdbc);
        Instant now = vn("2031-12-15T10:00:00");
        Map<String, Object> body = Map.of("tuNgay", "2031-12-10", "denNgay", "2031-12-10");
        AtomicInteger soLanDoc = new AtomicInteger();
        DoiSoatService svc = new DoiSoatService(quyen, kho, new CongGia((t, d) -> {
            if (soLanDoc.incrementAndGet() == 1) {
                // Phiên Admin bị thu hồi khi đang đọc nguồn: không được công bố.
                jdbcTemplate.update("UPDATE se214.phien_xac_thuc SET thu_hoi_luc = now(), ly_do_thu_hoi = 'thu_nghiem'"
                        + " WHERE tai_khoan_id = ?", admin.id());
            }
            return nguonSanSang(t, d, d);
        }, now, Map.of()), xuatNguonPort, jobLeaseRepository, Clock.fixed(now, ZoneOffset.UTC));

        assertThatThrownBy(() -> svc.chayThuCong(admin.cookie(), "rt-doi-soat-1", () -> body))
                .isNotInstanceOf(AuthValidationException.class);
        assertThat(trangThaiXuLyCuaAdmin(admin.id())).containsExactly("that_bai");

        String cookieMoi = phienMoi(admin.taiKhoan());
        // Khác nội dung trên phiên that_bai: 409, không nhận lại.
        assertThatThrownBy(() -> svc.chayThuCong(cookieMoi, "rt-doi-soat-1",
                () -> Map.of("tuNgay", "2031-12-11", "denNgay", "2031-12-11")))
                .isInstanceOf(AdminConflictException.class);
        assertThat(trangThaiXuLyCuaAdmin(admin.id())).containsExactly("that_bai");
        KetQuaChayDoiSoat lai = svc.chayThuCong(cookieMoi, "rt-doi-soat-1", () -> body);
        assertThat(lai.phatLai()).isFalse();
        assertThat(svc.chayThuCong(cookieMoi, "rt-doi-soat-1", () -> body).body().id()).isEqualTo(lai.body().id());
        assertThatThrownBy(() -> svc.chayThuCong(cookieMoi, "rt-doi-soat-1",
                () -> Map.of("tuNgay", "2031-12-09", "denNgay", "2031-12-10")))
                .isInstanceOfSatisfying(AdminConflictException.class,
                        ex -> assertThat(ex.getMaLoi()).isEqualTo(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH));
        assertThat(soLanDoc).hasValue(2);
        assertThat(trangThaiXuLyCuaAdmin(admin.id())).containsExactly("da_xong");
        assertThat(soAudit(lai.body().id())).isEqualTo(1);
    }

    // ================================================================== Tiện ích

    private void khoaTaiKhoan(UUID id) {
        jdbcTemplate.update("UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = ?", id);
    }

    /** Trạng thái xử lý của mọi phiên thủ công theo Admin, kể cả phiên dang_chay/that_bai. */
    private List<String> trangThaiXuLyCuaAdmin(UUID adminId) {
        return jdbcTemplate.queryForList(
                "SELECT trang_thai_xu_ly FROM se214.phien_doi_soat WHERE nguoi_chay_id = ?", String.class, adminId);
    }

    /** Số phiên đã công bố (da_xong) của Admin. */
    private int soPhienCuaAdmin(UUID adminId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.phien_doi_soat WHERE nguoi_chay_id = ? AND trang_thai_xu_ly = 'da_xong'",
                Integer.class, adminId);
    }

    private void xoaLease() {
        jdbcTemplate.update("DELETE FROM se214.job_lease WHERE job_name = 'JOB_DOI_SOAT_02H'");
    }

    private int soAudit(UUID phienId) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE hanh_dong = 'chay_doi_soat'"
                        + " AND du_lieu_truoc_sau->>'phienDoiSoatId' = ?", Integer.class, phienId.toString());
    }

    private int soPhienTuDong(Instant tuLuc) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM se214.phien_doi_soat WHERE loai_chay = 'tu_dong_02h' AND tu_luc = ?",
                Integer.class, java.sql.Timestamp.from(tuLuc));
    }

    private static Instant vn(String localDateTime) {
        return OffsetDateTime.parse(localDateTime + "+07:00").toInstant();
    }

    private static String ma(String tienTo) {
        return tienTo + "-" + UUID.randomUUID();
    }

    private static KhoanThuDoiSoatDocLap khoan(String maThu, long soTien, Instant luc) {
        return new KhoanThuDoiSoatDocLap(maThu, "NAP-" + maThu, "PC-" + maThu, BigDecimal.valueOf(soTien), "VND",
                TrangThaiKetQuaCong.THANH_CONG, luc, true, true, NHAN + " MO_PHONG", null);
    }

    private static NguonDoiSoatDocLap nguonSanSang(Instant tu, Instant den, Instant moc, KhoanThuDoiSoatDocLap... ds) {
        BigDecimal tong = BigDecimal.ZERO;
        for (KhoanThuDoiSoatDocLap k : ds) {
            tong = tong.add(k.soTienVnd());
        }
        return new NguonDoiSoatDocLap("SRC-" + tu.getEpochSecond(), "Nguồn " + NHAN, "MO_PHONG", CheDoCongThanhToan.MO_PHONG,
                true, NHAN, tu, den, moc, TrangThaiNguonDoiSoat.SAN_SANG, null, List.of(ds), ds.length, tong,
                "checksum-" + UUID.randomUUID());
    }

    private static List<DongSaiLechDoiSoatDto> theoMa(ChiTietPhienDoiSoatResponse p, String maThu) {
        return p.danhSachSaiLech().stream().filter(s -> maThu.equals(s.maThuTienCong())).toList();
    }

    private static List<DongSaiLechDoiSoatDto> cuaTaiKhoan(ChiTietPhienDoiSoatResponse p, UUID taiKhoanId) {
        return p.danhSachSaiLech().stream().filter(s -> taiKhoanId.equals(s.taiKhoanId())).toList();
    }

    private UUID taoVi(UUID taiKhoanId) {
        UUID vi = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 0)", vi, taiKhoanId);
        return vi;
    }

    /** Ghi bút toán với số dư trước/sau theo thứ tự ghi; số dư ví đồng bộ sau bằng dongBoSoDu. */
    private UUID ghiButToan(UUID vi, String loai, String chieu, long soTien, Instant luc, String maThu) {
        UUID id = UUID.randomUUID();
        long truoc = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien ELSE -so_tien END), 0)
                FROM se214.giao_dich_vi WHERE vi_id = ?""", Long.class, vi);
        return ghiButToanTho(vi, loai, chieu, soTien, truoc, "cong".equals(chieu) ? truoc + soTien : truoc - soTien, luc, maThu);
    }

    private UUID ghiButToanTho(UUID vi, String loai, String chieu, long soTien, long truoc, long sau, Instant luc, String maThu) {
        return ghiButToanTho(UUID.randomUUID(), vi, loai, chieu, soTien, truoc, sau, luc, maThu);
    }

    private UUID ghiButToanTho(UUID id, UUID vi, String loai, String chieu, long soTien, long truoc, long sau, Instant luc,
                               String maThu) {
        boolean muaGoi = "mua_goi".equals(loai);
        jdbcTemplate.update("""
                INSERT INTO se214.giao_dich_vi(id, vi_id, loai, chieu_bien_dong, so_tien, so_du_truoc, so_du_sau,
                    ma_thu_tien_cong, thoi_diem_ghi_nhan, ma_y_dinh, du_lieu_bam, ket_qua_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, id, vi, loai, chieu, soTien, truoc, sau, maThu, java.sql.Timestamp.from(luc),
                muaGoi ? "mg-" + id : null, muaGoi ? "bam" : null, muaGoi ? "{}" : null);
        return id;
    }

    private void dongBoSoDu(UUID vi) {
        jdbcTemplate.update("""
                UPDATE se214.vi_dien_tu SET so_du_vnd = (SELECT COALESCE(SUM(CASE chieu_bien_dong WHEN 'cong' THEN so_tien
                    ELSE -so_tien END), 0) FROM se214.giao_dich_vi WHERE vi_id = ?) WHERE id = ?""", vi, vi);
    }

    /** Lần mua gói 49.000 nhưng cấp 30 ngày (LECH_THOI_LUONG_GOI). */
    private void ghiLanMuaGoiSaiThoiLuong(UUID chuId, UUID giaoDichMuaGoi) {
        ghiLanMuaGoi(chuId, giaoDichMuaGoi, "30 days", 2592000);
    }

    /** Lần mua gói giá 49.000 cấp {@code thoiLuong} ({@code giay} giây). */
    private void ghiLanMuaGoi(UUID chuId, UUID giaoDichMuaGoi, String thoiLuong, long giay) {
        UUID tin = UUID.randomUUID(), phienBan = UUID.randomUUID(), goi = UUID.randomUUID();
        new TransactionTemplate(new DataSourceTransactionManager(jdbcTemplate.getDataSource())).executeWithoutResult(s -> {
            jdbcTemplate.update("INSERT INTO se214.tin_bat_dong_san(id, chu_id, phien_ban_hien_tai_id) VALUES (?, ?, ?)",
                    tin, chuId, phienBan);
            jdbcTemplate.update("""
                    INSERT INTO se214.phien_ban_tin(id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds,
                        gia_goc, don_vi_gia, dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo)
                    VALUES (?, ?, 1, 'Tin thử đối soát', 'Mô tả thử', 'ban', 'can_ho', 100, 'vnd_tong', 25, 'Địa chỉ thử',
                        'thu_duc', 10, 106, 'dat')""", phienBan, tin);
        });
        jdbcTemplate.update("""
                INSERT INTO se214.goi_day_tin(id, tin_id, trang_thai, thoi_luong_con_lai) VALUES (?, ?, 'het_han', interval '0 seconds')
                """, goi, tin);
        jdbcTemplate.update("""
                INSERT INTO se214.lan_mua_goi(id, goi_id, giao_dich_vi_id, gia_da_mua, thoi_luong_da_cap, thoi_luong_da_cap_giay)
                VALUES (?, ?, ?, 49000, CAST(? AS interval), ?)""", UUID.randomUUID(), goi, giaoDichMuaGoi, thoiLuong, giay);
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
                id, UUID.randomUUID(), "pg-ds-" + id + "@example.test", "Người thử PG", "0901234567",
                vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, t0, t0, t0));
        return new Phien(tk, phienMoi(tk));
    }

    /** Đăng nhập thêm một phiên cho tài khoản sẵn có. */
    private String phienMoi(TaiKhoan tk) {
        Instant t0 = Instant.now();
        String rawCookie = "pg-ds-sess-" + UUID.randomUUID();
        phienXacThucRepository.save(new PhienXacThuc(
                UUID.randomUUID(), tk.getId(), sessionLifecyclePort.hashSessionCookie(rawCookie), tk.getMocThuHoi(),
                t0, null, null, UUID.randomUUID(),
                "access".getBytes(StandardCharsets.UTF_8), "refresh".getBytes(StandardCharsets.UTF_8),
                t0.plusSeconds(3600), "v1", 0L, null, null, false));
        return rawCookie;
    }

    private record Phien(TaiKhoan taiKhoan, String cookie) {
        UUID id() {
            return taiKhoan.getId();
        }
    }

    /** Cổng giả chỉ trả nguồn đối soát theo kịch bản của ca kiểm thử. */
    private record CongGia(BiFunction<Instant, Instant, NguonDoiSoatDocLap> nguon, Instant now,
                           Map<String, KhoanThuDoiSoatDocLap> bangChung) implements CongThanhToanPort {
        @Override
        public ThongTinNhaCungCapCong thongTinNhaCungCap() {
            return new ThongTinNhaCungCapCong("MO_PHONG", "Cổng " + NHAN, CheDoCongThanhToan.MO_PHONG, true, NHAN, null);
        }

        @Override
        public KetQuaPhienThanhToan taoHoacTraCuuPhienThanhToan(YeuCauTaoPhienThanhToan yeuCau) {
            throw new UnsupportedOperationException();
        }

        @Override
        public KetQuaXacMinhCallback xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho callbackTho) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<BangChungThuTienCong> traCuuBangChungThuTien(String maYeuCauNap, String maThuTienCong) {
            return Optional.ofNullable(bangChung.get(maThuTienCong)).map(k -> new BangChungThuTienCong(k.maThuTienCong(),
                    k.maYeuCauNap(), k.maPhienCong(), k.soTienVnd(), "VND", TrangThaiKetQuaCong.THANH_CONG,
                    k.thoiDiemThanhToanTaiCong(), null, "MO_PHONG", CheDoCongThanhToan.MO_PHONG, true, NHAN));
        }

        @Override
        public NguonDoiSoatDocLap layNguonThuTienDocLapTheoKy(Instant tuLuc, Instant denLuc) {
            return nguon.apply(tuLuc, denLuc);
        }
    }
}
