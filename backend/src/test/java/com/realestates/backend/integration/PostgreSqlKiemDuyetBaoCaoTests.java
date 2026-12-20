package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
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
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.realestates.backend.contract.P5HttpEvidence;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.repository.type=postgres")
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlKiemDuyetBaoCaoTests {

    private static final String REPORTS = "/api/moderation/reports";
    private static final String XAC_NHAN = "xac_nhan_vi_pham";
    private static final String BAC_BO = "bac_bo";
    private static final String LY_DO = "Kết quả đối chiếu nội dung tin";
    private static final byte[] ANH = {1, 2, 3};

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper json;
    @Autowired private AuthSessionCookieConfig cookieConfig;
    @Autowired private AuthBrowserSessionLifecyclePort phien;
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
    private TaiKhoanSession chu;
    private TaiKhoanSession nguoiGui;

    @BeforeEach
    void taoTaiKhoan() {
        ht = new KiemDuyetPgTestSupport(db, transactionManager, taiKhoanRepository, phienXacThucRepository,
                anhTinRepository, tinDangService, quanLyTinService, kiemDuyetService, phien);
        kdv = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        chu = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        nguoiGui = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
    }

    private ResultActions perform(RequestBuilder request) throws Exception {
        return mvc.perform(request).andDo(P5HttpEvidence::record);
    }

    private String tieuDe(UUID version) {
        return db.queryForObject("SELECT tieu_de FROM se214.phien_ban_tin WHERE id = ?", String.class, version);
    }

    @AfterEach
    void donDep() {
        ht.donDep();
    }

    @Test
    void danhSachTomTatLocTrangThaiVaChiTietLuonTroDenBanDaDuyet() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        // Hàng chờ xếp mới nhất trước và bảng có thể còn báo cáo của lớp test khác:
        // đặt thời điểm gửi muộn hơn mọi dữ liệu khác để báo cáo này chắc chắn đứng đầu.
        db.update("UPDATE se214.bao_cao_vi_pham SET gui_luc = TIMESTAMPTZ '2099-01-01 00:00:00Z' WHERE id = ?", baoCao);
        UUID banSua = ht.suaTin(chu, tin.tinId(), "Bản sửa chưa công bố").phienBanHienTaiId();

        perform(get(REPORTS)).andExpect(status().isUnauthorized());
        perform(get(REPORTS).cookie(cookie(nguoiGui))).andExpect(status().isForbidden());
        perform(get(REPORTS + "/{id}", baoCao).cookie(cookie(nguoiGui))).andExpect(status().isForbidden());
        perform(get(REPORTS).cookie(cookie(kdv)).param("trangThai", "khong_hop_le"))
                .andExpect(status().isBadRequest());
        perform(get(REPORTS).cookie(cookie(kdv)).param("kichThuoc", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noiDung[0].id").value(baoCao.toString()))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("cho_xu_ly"))
                .andExpect(jsonPath("$.noiDung[0].phienBanDaDuyetId").value(tin.phienBanId().toString()))
                .andExpect(jsonPath("$.noiDung[0].phienBanDaDuyetGanNhat").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.noiDung[0].anhBangChung").doesNotHaveJsonPath());

        kiemTraChiTiet(tin, baoCao, "cho_kiem_duyet");
        ht.tuChoi(kdv, tin.tinId(), banSua, UUID.randomUUID().toString(), ht.etag(tin.tinId()), "Thiếu thông tin");
        kiemTraChiTiet(tin, baoCao, "bi_tu_choi");

        quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, ht.etag(tin.tinId()), "loc-bac-bo")
                .andExpect(status().isOk());
        perform(get(REPORTS).cookie(cookie(kdv)).param("trangThai", "da_bac_bo").param("kichThuoc", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.noiDung[0].id").value(baoCao.toString()))
                .andExpect(jsonPath("$.noiDung[0].trangThai").value("da_bac_bo"));
    }

    @Test
    void anhChiDocDuocTuBanDaDuyetCuaTinBiBaoCao() throws Exception {
        TinCho tinCu = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tinCu);
        UUID banDaDuyet = ht.suaTin(chu, tinCu.tinId(), "Phiên bản duyệt mới").phienBanHienTaiId();
        ht.pheDuyet(kdv, tinCu.tinId(), banDaDuyet, "duyet-ban-sua", ht.etag(tinCu.tinId()));
        UUID anhDaDuyet = anhCuaBan(banDaDuyet);
        UUID banCho = ht.suaTin(chu, tinCu.tinId(), "Phiên bản chờ duyệt").phienBanHienTaiId();
        UUID anhCho = anhCuaBan(banCho);
        UUID anhKhacTin = ht.taoTinDaDuyet(chu, kdv).anhId();
        String khoaLuuTru = db.queryForObject("SELECT khoa_anh_hien_thi FROM se214.anh_tin WHERE id = ?",
                String.class, anhDaDuyet);
        when(storage.doc(khoaLuuTru)).thenReturn(ANH);

        docAnh(kdv, baoCao, anhDaDuyet).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(kq -> assertThat(kq.getResponse().getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.COOKIE))
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(ANH));
        ht.tuChoi(kdv, tinCu.tinId(), banCho, "tu-choi-ban-sua", ht.etag(tinCu.tinId()), "Thiếu thông tin");
        docAnh(kdv, baoCao, anhDaDuyet).andExpect(status().isOk());

        for (UUID anh : List.of(tinCu.anhId(), anhCho, anhKhacTin)) {
            docAnh(kdv, baoCao, anh).andExpect(status().isNotFound());
        }
        docAnh(nguoiGui, baoCao, anhDaDuyet).andExpect(status().isNotFound());
        docAnh(ht.taoTaiKhoan(VaiTroTaiKhoan.QUAN_TRI_VIEN), baoCao, anhDaDuyet).andExpect(status().isNotFound());
        perform(get(REPORTS + "/{id}/images/{anh}/content", baoCao, anhDaDuyet))
                .andExpect(status().isNotFound());
        docAnh(kdv, "sai-uuid", anhDaDuyet).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        docAnh(kdv, baoCao, "1-2-3-4-5").andExpect(status().isNotFound());

        when(storage.doc(khoaLuuTru)).thenThrow(new IllegalStateException("Lỗi thử nghiệm kho ảnh"));
        docAnh(kdv, baoCao, anhDaDuyet).andExpect(status().isServiceUnavailable());
        ht.xoaTin(chu, tinCu.tinId());
        docAnh(kdv, baoCao, anhDaDuyet).andExpect(status().isNotFound());
        perform(get(REPORTS + "/{id}", baoCao).cookie(cookie(kdv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phienBanDaDuyetId").value(banDaDuyet.toString()))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat").value(nullValue()));
    }

    @Test
    void xacNhanKetThucGoiGhiAuditVaChiDemMoiTinMotLan() throws Exception {
        TinCho tin1 = ht.taoTinDaDuyet(chu, kdv);
        TinCho tin2 = ht.taoTinDaDuyet(chu, kdv);
        TinCho tin3 = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao1 = baoCao(tin1);
        UUID baoCaoTrung = baoCao(tin1);
        UUID baoCao2 = baoCao(tin2);
        UUID baoCao3 = baoCao(tin3);
        Instant hetHan = Instant.now().plus(Duration.ofHours(2));
        UUID goi1 = ht.taoGoi(tin1.tinId(), "dang_hoat_dong", hetHan, "1 day");
        ht.suaTin(chu, tin2.tinId(), "Bản sửa đang chờ duyệt");
        UUID goi2 = ht.taoGoi(tin2.tinId(), "tam_dung_cho_duyet", null, "1234 seconds");
        long phienBanTruoc = ht.phienBanCapNhat(tin1.tinId());

        xacNhan(tin1, baoCao1, "go-tin-1", false);
        xacNhan(tin2, baoCao2, "go-tin-2", false);
        quyetDinh(kdv, baoCaoTrung, tin1.phienBanId(), XAC_NHAN, "Một lý do khác",
                ht.etag(tin1.tinId()), "go-tin-trung")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coTheDeXuatKhoa").value(false));
        xacNhan(tin3, baoCao3, "go-tin-3", true);

        assertThat(ht.phienBanCapNhat(tin1.tinId())).isEqualTo(phienBanTruoc + 1);
        assertThat(db.queryForObject("SELECT ly_do_ngung_hien_thi FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class, tin1.tinId())).isEqualTo(LY_DO);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE chu_tin_id = ?", chu.taiKhoan().getId()))
                .isEqualTo(3);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.thong_bao WHERE nguoi_nhan_id = ? AND loai_thong_bao = 'bao_cao_xac_nhan'",
                nguoiGui.taiKhoan().getId())).isEqualTo(4);
        kiemTraGoiDaKetThuc(goi1, hetHan);
        kiemTraGoiDaKetThuc(goi2, null);
        assertThat(ht.dem("""
                SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan
                WHERE tin_id = ? AND hanh_dong = 'xac_nhan_vi_pham'
                  AND du_lieu_truoc_sau->'truoc'->>'baoCaoId' = ?
                  AND du_lieu_truoc_sau->'truoc'->>'trangThaiBaoCao' = 'cho_xu_ly'
                  AND du_lieu_truoc_sau->'truoc'->>'trangThaiTin' = 'da_duyet'
                  AND (du_lieu_truoc_sau->'truoc'->>'phienBanCapNhat')::bigint = ?
                  AND du_lieu_truoc_sau->'sau'->>'trangThaiTin' = 'bi_go_vi_pham'
                """, tin1.tinId(), baoCao1.toString(), phienBanTruoc)).isEqualTo(1);
    }

    @Test
    void bacBoKiemTraTienDieuKienVaPhatLaiKetQuaCu() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        UUID goi = ht.taoGoi(tin.tinId(), "dang_hoat_dong", Instant.now().plusSeconds(3600), "1 day");
        String etag = ht.etag(tin.tinId());

        quyetDinh(nguoiGui, baoCao, tin.phienBanId(), BAC_BO, LY_DO, etag, "bo")
                .andExpect(status().isForbidden());
        quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, null, "bo")
                .andExpect(status().is(428)).andExpect(jsonPath("$.maLoi").value("THIEU_IF_MATCH"));
        quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, "\"0\"", "bo")
                .andExpect(status().is(412)).andExpect(jsonPath("$.maLoi").value("PHIEN_BAN_CU"));
        quyetDinh(kdv, baoCao, UUID.randomUUID(), BAC_BO, LY_DO, etag, "bo")
                .andExpect(status().is(412)).andExpect(jsonPath("$.maLoi").value("PHIEN_BAN_CU"));
        String banDau = quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, etag, "bo")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(jsonPath("$.ketLuan").value(BAC_BO))
                .andExpect(jsonPath("$.trangThaiTin").value("da_duyet"))
                .andReturn().getResponse().getContentAsString();

        assertThat(ht.etag(tin.tinId())).isEqualTo(etag);
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.goi_day_tin WHERE id = ?", String.class, goi))
                .isEqualTo("dang_hoat_dong");
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_goi WHERE goi_id = ?", goi)).isZero();
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId())).isZero();
        ht.suaTin(chu, tin.tinId(), "Bản sửa sau khi bác bỏ");
        assertThat(ht.etag(tin.tinId())).isNotEqualTo(etag);
        quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, etag, "bo")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, etag))
                .andExpect(content().json(banDau));
        quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, etag, "bo")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        quyetDinh(kdv, UUID.randomUUID(), tin.phienBanId(), BAC_BO, LY_DO, etag, "bo")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        quyetDinh(kdv, UUID.randomUUID(), tin.phienBanId(), BAC_BO, LY_DO, etag, "moi")
                .andExpect(status().isNotFound());
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.thong_bao WHERE bao_cao_id = ?", baoCao)).isEqualTo(1);
    }

    @Test
    void chuXoaTruocPhatLaiMocDongVaLuuYeuCauGhi() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        String etagCu = ht.etag(tin.tinId());
        ht.xoaTin(chu, tin.tinId());
        Instant dongLuc = db.queryForObject("SELECT dong_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                Timestamp.class, baoCao).toInstant();
        assertThat(db.queryForObject("SELECT xu_ly_luc FROM se214.bao_cao_vi_pham WHERE id = ?",
                Timestamp.class, baoCao)).isNull();

        for (String key : List.of("da-dong", "da-dong", "da-dong-khac")) {
            quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, etagCu, key)
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ETAG, ht.etag(tin.tinId())))
                    .andExpect(jsonPath("$.trangThaiBaoCao").value("da_dong"))
                    .andExpect(jsonPath("$.lyDoDong").value("tin_da_xoa"))
                    .andExpect(jsonPath("$.ketLuan").value(nullValue()))
                    .andExpect(jsonPath("$.coTheDeXuatKhoa").value(false))
                    .andExpect(jsonPath("$.xuLyLuc").value(dongLuc.toString()));
        }
        quyetDinh(kdv, baoCao, tin.phienBanId(), BAC_BO, LY_DO, etagCu, "da-dong")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.maLoi").value("XUNG_DOT_MA_Y_DINH"));
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId())).isZero();
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.thong_bao WHERE bao_cao_id = ?", baoCao)).isEqualTo(1);
        assertThat(ht.dem("""
                SELECT COUNT(*) FROM se214.yeu_cau_ghi
                WHERE tai_khoan_id = ? AND loai_thao_tac = 'xu_ly_bao_cao' AND ket_qua_json->'body'->>'baoCaoId' = ?
                """, kdv.taiKhoan().getId(), baoCao.toString())).isEqualTo(2);
    }

    @Test
    void tinDaXoaConBaoCaoChoThiDongBaoCaoVaGhiAudit() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        String etagCu = ht.etag(tin.tinId());
        db.update("""
                UPDATE se214.tin_bat_dong_san
                SET trang_thai = 'da_xoa', phien_ban_cap_nhat = phien_ban_cap_nhat + 1
                WHERE id = ?
                """, tin.tinId());

        quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, etagCu, "dong-bao-cao")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThaiBaoCao").value("da_dong"))
                .andExpect(jsonPath("$.lyDoDong").value("tin_da_xoa"));
        assertThat(ht.dem("""
                SELECT COUNT(*) FROM se214.nhat_ky_kiem_toan
                WHERE tin_id = ? AND hanh_dong = 'dong_bao_cao_tin_xoa'
                  AND du_lieu_truoc_sau->'truoc'->>'trangThaiBaoCao' = 'cho_xu_ly'
                  AND du_lieu_truoc_sau->'truoc'->>'trangThaiTin' = 'da_xoa'
                  AND du_lieu_truoc_sau->'sau'->>'trangThaiBaoCao' = 'da_dong'
                """, tin.tinId())).isEqualTo(1);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId())).isZero();
    }

    @Test
    void haiKiemDuyetVienCungXuLyChiMotNguoiThanhCong() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        TaiKhoanSession kdvKhac = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        String etag = ht.etag(tin.tinId());
        List<MvcResult> ketQua = ht.chayDongThoi(List.of(
                () -> quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, etag, "kdv-1").andReturn(),
                () -> quyetDinh(kdvKhac, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, etag, "kdv-2").andReturn()
        ));
        assertThat(ketQua).extracting(kq -> kq.getResponse().getStatus()).containsExactlyInAnyOrder(200, 409);
        for (var kq : ketQua) {
            if (kq.getResponse().getStatus() == 409) {
                assertThat(json.readTree(kq.getResponse().getContentAsByteArray()).get("maLoi").asString())
                        .isEqualTo("BAO_CAO_DA_XU_LY");
            }
        }
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId())).isEqualTo(1);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.thong_bao WHERE bao_cao_id = ?", baoCao)).isEqualTo(1);
    }

    @Test
    void chuTinBiKhoaHoacQuanTriVienTraCoTheDeXuatKhoaFalse() throws Exception {
        TinCho tin1 = ht.taoTinDaDuyet(chu, kdv);
        TinCho tin2 = ht.taoTinDaDuyet(chu, kdv);
        TinCho tin3 = ht.taoTinDaDuyet(chu, kdv);
        UUID bc1 = baoCao(tin1);
        UUID bc2 = baoCao(tin2);
        UUID bc3 = baoCao(tin3);

        xacNhan(tin1, bc1, "locked-1", false);
        xacNhan(tin2, bc2, "locked-2", false);
        db.update("UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = ?", chu.taiKhoan().getId());
        xacNhan(tin3, bc3, "locked-3", false);

        assertThat(ht.dem("SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE id = ? AND trang_thai = 'da_xac_nhan'",
                bc3)).isEqualTo(1);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE chu_tin_id = ?",
                chu.taiKhoan().getId())).isEqualTo(3);

        TaiKhoanSession chuAdmin = ht.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        TinCho adminTin1 = ht.taoTinDaDuyet(chuAdmin, kdv);
        TinCho adminTin2 = ht.taoTinDaDuyet(chuAdmin, kdv);
        TinCho adminTin3 = ht.taoTinDaDuyet(chuAdmin, kdv);
        UUID adminBc1 = baoCao(adminTin1);
        UUID adminBc2 = baoCao(adminTin2);
        UUID adminBc3 = baoCao(adminTin3);

        xacNhan(adminTin1, adminBc1, "admin-1", false);
        xacNhan(adminTin2, adminBc2, "admin-2", false);
        db.update("UPDATE se214.tai_khoan SET vai_tro = 'quan_tri_vien' WHERE id = ?", chuAdmin.taiKhoan().getId());
        xacNhan(adminTin3, adminBc3, "admin-3", false);

        assertThat(ht.dem("SELECT COUNT(*) FROM se214.bao_cao_vi_pham WHERE id = ? AND trang_thai = 'da_xac_nhan'",
                adminBc3)).isEqualTo(1);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_vi_pham WHERE chu_tin_id = ?",
                chuAdmin.taiKhoan().getId())).isEqualTo(3);
    }

    private UUID baoCao(TinCho tin) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.bao_cao_vi_pham (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, gui_luc)
                VALUES (?, ?, ?, ?, 'Nội dung cần kiểm tra', TIMESTAMPTZ '2024-01-01 00:00:00Z')
                """, id, tin.tinId(), nguoiGui.taiKhoan().getId(), tin.phienBanId());
        return id;
    }

    private UUID anhCuaBan(UUID phienBanId) {
        return db.queryForObject("SELECT id FROM se214.anh_tin WHERE phien_ban_tin_id = ?", UUID.class, phienBanId);
    }

    @Test
    void chinhChuXemLyDoGoViPhamVaChanNguoiKhac() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID baoCao = baoCao(tin);
        String lyDoGo = "Tin rao sai gia thuc te sau khi doi chieu";

        quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, lyDoGo, ht.etag(tin.tinId()), "go-xem-ly-do")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"));

        perform(get("/api/me/listings").cookie(cookie(chu)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(tin.tinId().toString()))
                .andExpect(jsonPath("$[0].trangThai").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$[0].lyDoNgungHienThi").value(lyDoGo));

        perform(get("/api/me/listings/{id}", tin.tinId()).cookie(cookie(chu)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(kq -> assertThat(kq.getResponse().getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.COOKIE))
                .andExpect(jsonPath("$.id").value(tin.tinId().toString()))
                .andExpect(jsonPath("$.trangThai").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$.lyDoNgungHienThi").value(lyDoGo));

        perform(get("/api/me/listings/{id}", tin.tinId()).cookie(cookie(nguoiGui)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        perform(get("/api/me/listings/{id}", tin.tinId()).cookie(cookie(kdv)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.maLoi").value("KHONG_DU_QUYEN"));

        perform(get("/api/me/listings/{id}", tin.tinId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));

        perform(get("/api/me/listings/{id}", UUID.randomUUID()).cookie(cookie(chu)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));

        TinCho tinDaXoa = ht.taoTinDaDuyet(chu, kdv);
        ht.xoaTin(chu, tinDaXoa.tinId());
        perform(get("/api/me/listings/{id}", tinDaXoa.tinId()).cookie(cookie(chu)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(tinDaXoa.tinId().toString()))
                .andExpect(jsonPath("$.trangThai").value("da_xoa"));
        // N08: danh sách của chủ tin giữ cả tin đã xóa (chỉ đọc) bên cạnh tin bị gỡ.
        perform(get("/api/me/listings").cookie(cookie(chu)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.id == '" + tin.tinId() + "')].trangThai").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$[?(@.id == '" + tinDaXoa.tinId() + "')].trangThai").value("da_xoa"));
    }

    private void kiemTraChiTiet(TinCho tin, UUID baoCao, String trangThaiTin) throws Exception {
        perform(get(REPORTS + "/{id}", baoCao).cookie(cookie(kdv)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, ht.etag(tin.tinId())))
                .andExpect(jsonPath("$.trangThaiTin").value(trangThaiTin))
                .andExpect(jsonPath("$.phienBanDaDuyetId").value(tin.phienBanId().toString()))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.tieuDe").value(tieuDe(tin.phienBanId())))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.id").value(tin.phienBanId().toString()))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.anh[0].id").value(tin.anhId().toString()));
    }

    private void xacNhan(TinCho tin, UUID baoCao, String key, boolean coTheDeXuatKhoa) throws Exception {
        quyetDinh(kdv, baoCao, tin.phienBanId(), XAC_NHAN, LY_DO, ht.etag(tin.tinId()), key)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ketLuan").value(XAC_NHAN))
                .andExpect(jsonPath("$.phienBanKetLuanId").value(tin.phienBanId().toString()))
                .andExpect(jsonPath("$.trangThaiTin").value("bi_go_vi_pham"))
                .andExpect(jsonPath("$.coTheDeXuatKhoa").value(coTheDeXuatKhoa));
    }

    private void kiemTraGoiDaKetThuc(UUID goi, Instant hetHan) {
        assertThat(ht.dem("""
                SELECT COUNT(*) FROM se214.goi_day_tin
                WHERE id = ? AND trang_thai = 'ket_thuc_do_go_tin'
                  AND thoi_luong_con_lai = interval '0 seconds' AND het_han_luc IS NULL
                """, goi)).isEqualTo(1);
        assertThat(ht.dem("""
                SELECT COUNT(*) FROM se214.su_kien_goi
                WHERE goi_id = ? AND nguoi_thuc_hien_id = ? AND loai = 'ket_thuc_do_go_vi_pham'
                  AND thoi_luong_sau = interval '0 seconds'
                  AND thoi_luong_truoc = CASE WHEN CAST(? AS timestamptz) IS NULL THEN interval '1234 seconds'
                          ELSE CAST(? AS timestamptz) - thoi_diem END
                """, goi, kdv.taiKhoan().getId(),
                hetHan == null ? null : Timestamp.from(hetHan),
                hetHan == null ? null : Timestamp.from(hetHan))).isEqualTo(1);
        assertThat(ht.dem("SELECT COUNT(*) FROM se214.su_kien_goi WHERE goi_id = ?", goi)).isEqualTo(1);
    }

    private ResultActions docAnh(TaiKhoanSession tk, Object baoCao, Object anh) throws Exception {
        return perform(get(REPORTS + "/{id}/images/{anh}/content", baoCao, anh).cookie(cookie(tk)));
    }

    private ResultActions quyetDinh(TaiKhoanSession tk, UUID baoCao, UUID ban, String ketLuan, String lyDo,
            String etag, String key) throws Exception {
        String csrf = phien.issueSessionCsrfToken(tk.rawCookie());
        MockHttpServletRequestBuilder req = post(REPORTS + "/{id}/decision", baoCao)
                .cookie(cookie(tk), new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .header(HttpHeaders.ORIGIN, "https://localhost")
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("phienBanDaDuyetDaXemId", ban, "ketLuan", ketLuan, "lyDo", lyDo)));
        if (etag != null) {
            req.header(HttpHeaders.IF_MATCH, etag);
        }
        return perform(req);
    }

    @Test
    void p5QuyenVaDuLieuQuyetDinh() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID id = baoCao(tin);
        perform(get(REPORTS + "/{id}", id)).andExpect(status().isUnauthorized());
        perform(get(REPORTS + "/{id}", UUID.randomUUID()).cookie(cookie(kdv)))
                .andExpect(status().isNotFound());
        String csrf = phien.issueAnonymousCsrfToken();
        perform(post(REPORTS + "/{id}/decision", id)
                .cookie(new Cookie(cookieConfig.getCsrfCookieName(), csrf))
                .header(HttpHeaders.ORIGIN, "https://localhost")
                .header(AuthSessionCookieConfig.CSRF_HEADER_NAME, csrf)
                .header("Idempotency-Key", "p5-guest")
                .header(HttpHeaders.IF_MATCH, ht.etag(tin.tinId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("phienBanDaDuyetDaXemId", tin.phienBanId(),
                        "ketLuan", BAC_BO, "lyDo", LY_DO))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.maLoi").value("CHUA_DANG_NHAP"));
        quyetDinh(kdv, id, tin.phienBanId(), "sai", LY_DO, ht.etag(tin.tinId()), "p5-invalid")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.maLoi").value("DU_LIEU_KHONG_HOP_LE"));
    }

    private Cookie cookie(TaiKhoanSession tk) {
        return new Cookie(cookieConfig.getSessionCookieName(), tk.rawCookie());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "KV-VP-05 {0}")
    @org.junit.jupiter.params.provider.CsvSource({
            "a, cho_kiem_duyet, true",
            "b, cho_kiem_duyet, false",
            "c, da_duyet, false",
            "d, da_duyet, true",
            "e, bi_tu_choi, true"
    })
    void p5DungBanVaGoiKhiKetLuan(String ca, String trangThai, boolean viPham) throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID id = baoCao(tin);
        UUID v2 = ht.suaTin(chu, tin.tinId(), "Nội dung bản sửa " + ca).phienBanHienTaiId();
        UUID banXet = tin.phienBanId();
        UUID goi = null;
        if ("da_duyet".equals(trangThai)) {
            var kdvKhac = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
            ht.pheDuyet(kdvKhac, tin.tinId(), v2, "p5-duyet-" + ca, ht.etag(tin.tinId()));
            banXet = v2;
        } else {
            goi = ht.taoGoi(tin.tinId(), "tam_dung_cho_duyet", null, "5 days");
            if ("bi_tu_choi".equals(trangThai)) {
                ht.tuChoi(kdv, tin.tinId(), v2, "p5-tu-choi", ht.etag(tin.tinId()), "Thiếu thông tin");
                assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_vi_pham WHERE chu_tin_id = ?",
                        chu.taiKhoan().getId())).isZero();
            }
        }
        perform(get(REPORTS + "/{id}", id).cookie(cookie(kdv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.tieuDe").value(tieuDe(banXet)))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.id").value(banXet.toString()));
        quyetDinh(kdv, id, banXet, viPham ? XAC_NHAN : BAC_BO, LY_DO, ht.etag(tin.tinId()), "p5-" + ca)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phienBanKetLuanId").value(banXet.toString()))
                .andExpect(jsonPath("$.trangThaiTin").value(viPham ? "bi_go_vi_pham" : trangThai));
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.bao_cao_vi_pham WHERE id = ?", String.class, id))
                .isEqualTo(viPham ? "da_xac_nhan" : "da_bac_bo");
        assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId()))
                .isEqualTo(viPham ? 1 : 0);
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.tin_bat_dong_san WHERE id = ?",
                String.class, tin.tinId())).isEqualTo(viPham ? "bi_go_vi_pham" : trangThai);
        assertThat(ht.dem("""
                SELECT count(*) FROM se214.thong_bao WHERE bao_cao_id = ? AND nguoi_nhan_id = ?
                AND loai_thong_bao = ?
                """, id, nguoiGui.taiKhoan().getId(), viPham ? "bao_cao_xac_nhan" : "bao_cao_bac_bo")).isOne();
        assertThat(ht.dem("""
                SELECT count(*) FROM se214.nhat_ky_kiem_toan WHERE tin_id = ? AND hanh_dong = ?
                AND du_lieu_truoc_sau->'truoc'->>'baoCaoId' = ?
                """, tin.tinId(), viPham ? "xac_nhan_vi_pham" : "bac_bo_bao_cao", id.toString())).isOne();
        assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_vi_pham WHERE chu_tin_id = ?",
                chu.taiKhoan().getId())).isEqualTo(viPham ? 1 : 0);
        if (goi != null) {
            assertThat(ht.dem("""
                    SELECT count(*) FROM se214.goi_day_tin
                    WHERE id = ? AND trang_thai = ? AND thoi_luong_con_lai = CAST(? AS interval)
                    """, goi, viPham ? "ket_thuc_do_go_tin" : "tam_dung_cho_duyet", viPham ? "0 days" : "5 days"))
                    .isEqualTo(1);
        }
    }

    @Test
    void p5BanSuaChoVaBanMoiDuocDuyet() throws Exception {
        TinCho tin = ht.taoTinDaDuyet(chu, kdv);
        UUID id = baoCao(tin);
        UUID v2 = ht.suaTin(chu, tin.tinId(), "Bản sửa mới đang chờ duyệt").phienBanHienTaiId();
        String cu = ht.etag(tin.tinId());
        kiemTraChiTiet(tin, id, "cho_kiem_duyet");
        assertThat(anhCuaBan(v2)).isNotEqualTo(tin.anhId());
        var kdvKhac = ht.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        ht.pheDuyet(kdvKhac, tin.tinId(), v2, "p5-duyet", cu);
        String moi = ht.etag(tin.tinId());
        assertThat(moi).isNotEqualTo(cu);
        for (String etag : java.util.List.of(cu, moi)) {
            quyetDinh(kdv, id, tin.phienBanId(), XAC_NHAN, LY_DO, etag, "p5-cu")
                    .andExpect(status().is(412)).andExpect(jsonPath("$.maLoi").value("PHIEN_BAN_CU"));
        }
        assertThat(ht.dem("SELECT count(*) FROM se214.su_kien_vi_pham WHERE tin_id = ?", tin.tinId())).isZero();
        perform(get(REPORTS + "/{id}", id).cookie(cookie(kdv)))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, moi))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.tieuDe").value(tieuDe(v2)))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.id").value(v2.toString()))
                .andExpect(jsonPath("$.phienBanDaDuyetGanNhat.anh[0].id").value(anhCuaBan(v2).toString()));
        quyetDinh(kdv, id, v2, BAC_BO, LY_DO, moi, "p5-moi")
                .andExpect(status().isOk()).andExpect(jsonPath("$.phienBanKetLuanId").value(v2.toString()));
    }
}
