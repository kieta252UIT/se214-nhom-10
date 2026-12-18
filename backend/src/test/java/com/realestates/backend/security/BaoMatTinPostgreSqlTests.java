package com.realestates.backend.security;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.KIEM_DUYET_VIEN;
import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.NGUOI_DUNG;
import static com.realestates.backend.security.PhanQuyenApiTests.Api.CHI_TIET_TIN;
import static com.realestates.backend.security.PhanQuyenApiTests.Api.DUYET_TIN;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TaiKhoanSession;
import com.realestates.backend.moderation.application.KiemDuyetService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;

/** Duyệt tin và đọc trạng thái hiện tại của tin/chủ ảnh cần hai repository PostgreSQL. */
@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class BaoMatTinPostgreSqlTests extends BaoMatApiSupport {

    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AnhTinRepository anhTin;
    @Autowired private QuanLyTinService quanLyTin;
    @Autowired private KiemDuyetService kiemDuyet;
    @MockitoBean private AnhStoragePort storage;

    private KiemDuyetPgTestSupport ht;
    private TaiKhoanSession chu;

    @BeforeEach
    void chuanBi() {
        ht = new KiemDuyetPgTestSupport(db, transactionManager, taiKhoan, khoPhien, anhTin,
                dangTin, quanLyTin, kiemDuyet, phien);
        chu = ht.taoTaiKhoan(NGUOI_DUNG);
    }

    @AfterEach
    void donDuLieuCuaCa() {
        ht.donDep();
    }

    private String cookieCua(NguoiGoi nguoi) {
        return nguoi == NguoiGoi.KHACH ? null : ht.taoTaiKhoan(nguoi.vaiTro).rawCookie();
    }

    @ParameterizedTest
    @EnumSource(NguoiGoi.class)
    void chiKdvXemDuocBanChoDuyet(NguoiGoi nguoi) throws Exception {
        var tin = ht.taoTinMoiChoDuyet(chu);
        kiemTraQuyen(voiPhien(get(CHI_TIET_TIN.url, tin.tinId()), cookieCua(nguoi)), nguoi, CHI_TIET_TIN.choPhep, 200);
    }

    @ParameterizedTest
    @EnumSource(NguoiGoi.class)
    void chiKdvQuyetDinhDuocTin(NguoiGoi nguoi) throws Exception {
        var tin = ht.taoTinMoiChoDuyet(chu);
        var request = ghiJson(post(DUYET_TIN.url, tin.tinId()), cookieCua(nguoi),
                KiemDuyetPgTestSupport.thanPheDuyet(tin.phienBanId()))
                .header(HttpHeaders.IF_MATCH, ht.etag(tin.tinId()));
        kiemTraQuyen(request, nguoi, DUYET_TIN.choPhep, 200);
    }

    // Kho in-memory không đồng bộ trạng thái tin sang kho ảnh, nên ca này phải chạy trên PostgreSQL.
    @Test
    void kdvMatQuyenDocAnhNgayKhiChuXoaTinChoDuyet() throws Exception {
        var kdv = ht.taoTaiKhoan(KIEM_DUYET_VIEN);
        var tin = ht.taoTinMoiChoDuyet(chu);
        String url = "/api/images/" + tin.anhId() + "/content";
        when(storage.doc(anhTin.timAnhDeDoc(tin.anhId()).orElseThrow().khoaDoiTuongCanDoc())).thenReturn(png());
        docAnh(url, kdv.rawCookie(), true);
        ht.xoaTin(chu, tin.tinId(), ht.etag(tin.tinId()));
        docAnh(url, kdv.rawCookie(), false);
    }

    enum NguoiXem { KHACH, NGUOI_KHAC, CHU_TIN, KDV, ADMIN }

    @ParameterizedTest
    @EnumSource(NguoiXem.class)
    void urlCongKhaiSauKhiGoViPhamChiConChuDocDuoc(NguoiXem nguoi) throws Exception {
        var kdv = ht.taoTaiKhoan(KIEM_DUYET_VIEN);
        var gui = ht.taoTaiKhoan(NGUOI_DUNG);
        var tin = ht.taoTinDaDuyet(chu, kdv);
        String raw = switch (nguoi) {
            case KHACH -> null;
            case NGUOI_KHAC -> gui.rawCookie();
            case CHU_TIN -> chu.rawCookie();
            case KDV -> kdv.rawCookie();
            case ADMIN -> cookieCua(NguoiGoi.QUAN_TRI_VIEN);
        };
        String url = "/api/images/" + tin.anhId() + "/content";
        when(storage.doc(anhTin.timAnhDeDoc(tin.anhId()).orElseThrow().khoaDoiTuongCanDoc())).thenReturn(png());
        docAnh(url, raw, true);

        var bc = guiBaoCao.guiBaoCao(gui.rawCookie(), tin.tinId(), UUID.randomUUID().toString(),
                Map.of("lyDo", "Giá không đúng"));
        mvc.perform(ghiJson(post("/api/moderation/reports/{id}/decision", bc.baoCaoId()), kdv.rawCookie(),
                        Map.of("ketLuan", "xac_nhan_vi_pham", "lyDo", "Đã đối chiếu giá đăng",
                                "phienBanDaDuyetDaXemId", tin.phienBanId().toString()))
                        .header(HttpHeaders.IF_MATCH, ht.etag(tin.tinId())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"));
        docAnh(url, raw, nguoi == NguoiXem.CHU_TIN);
    }

    @ParameterizedTest
    @EnumSource(value = NguoiXem.class, names = {"KDV", "ADMIN"})
    void khoaChuTinLamMatQuyenCongKhaiKeCaVoiNhanVien(NguoiXem nguoi) throws Exception {
        var kdv = ht.taoTaiKhoan(KIEM_DUYET_VIEN);
        var tin = ht.taoTinDaDuyet(chu, kdv);
        String raw = nguoi == NguoiXem.KDV ? kdv.rawCookie() : cookieCua(NguoiGoi.QUAN_TRI_VIEN);
        String url = "/api/images/" + tin.anhId() + "/content";
        when(storage.doc(anhTin.timAnhDeDoc(tin.anhId()).orElseThrow().khoaDoiTuongCanDoc())).thenReturn(png());
        docAnh(url, raw, true);
        quyen.khoaTaiKhoanNguyenTu(chu.taiKhoan().getId(), Instant.now());
        docAnh(url, raw, false);
    }
}
