package com.realestates.backend.security;

import static com.realestates.backend.security.BaoMatApiSupport.NguoiGoi.KIEM_DUYET_VIEN;
import static com.realestates.backend.security.BaoMatApiSupport.NguoiGoi.QUAN_TRI_VIEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Phieu;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.context.TestPropertySource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@TestPropertySource(properties = "ADMIN_ACCOUNT_REPLAY_KEY=uc18-test-only")
class PhanQuyenApiTests extends BaoMatInMemorySupport {

    @Autowired private RequestMappingHandlerMapping requestMappingHandlerMapping;
    @Autowired private YeuCauKhoaService yeuCauKhoa;
    @Autowired private KhieuNaiRepository khieuNai;
    @Autowired private ViDienTuRepository viDienTu;
    @Autowired private GiaoDichViRepository giaoDichVi;

    enum Api {
        HANG_CHO_TIN("GET /api/moderation/listings", KIEM_DUYET_VIEN),
        CHI_TIET_TIN("GET /api/moderation/listings/{listingId}", KIEM_DUYET_VIEN),
        DUYET_TIN("POST /api/moderation/listings/{listingId}/decision", KIEM_DUYET_VIEN),
        HANG_CHO_BAO_CAO("GET /api/moderation/reports", KIEM_DUYET_VIEN),
        CHI_TIET_BAO_CAO("GET /api/moderation/reports/{reportId}", KIEM_DUYET_VIEN),
        ANH_TRONG_BAO_CAO("GET /api/moderation/reports/{reportId}/images/{imageId}/content", KIEM_DUYET_VIEN),
        DUYET_BAO_CAO("POST /api/moderation/reports/{reportId}/decision", KIEM_DUYET_VIEN),
        DE_XUAT_KHOA("POST /api/moderation/lock-requests", KIEM_DUYET_VIEN),
        TAI_KHOAN("GET /api/admin/accounts", QUAN_TRI_VIEN),
        TAO_TAI_KHOAN("POST /api/admin/accounts", QUAN_TRI_VIEN),
        SUA_TAI_KHOAN("PATCH /api/admin/accounts/{accountId}", QUAN_TRI_VIEN),
        MO_KHOA("POST /api/admin/accounts/{accountId}/unlock", QUAN_TRI_VIEN),
        PHIEU_KHOA("GET /api/admin/lock-requests", QUAN_TRI_VIEN),
        DUYET_PHIEU("POST /api/admin/lock-requests/{requestId}/decision", QUAN_TRI_VIEN),
        LICH_SU_VI("GET /api/admin/wallets/{accountId}/adjustments", QUAN_TRI_VIEN),
        DIEU_CHINH_VI("POST /api/admin/wallets/{accountId}/adjustments", QUAN_TRI_VIEN),
        DS_KHIEU_NAI("GET /api/admin/complaints", QUAN_TRI_VIEN),
        CHI_TIET_KHIEU_NAI("GET /api/admin/complaints/{complaintId}", QUAN_TRI_VIEN),
        DUYET_KHIEU_NAI("POST /api/admin/complaints/{complaintId}/decision", QUAN_TRI_VIEN),
        DS_DOI_SOAT("GET /api/admin/reconciliations", QUAN_TRI_VIEN),
        CHAY_DOI_SOAT("POST /api/admin/reconciliations/run", QUAN_TRI_VIEN),
        CHI_TIET_DOI_SOAT("GET /api/admin/reconciliations/{reconciliationId}", QUAN_TRI_VIEN),
        XUAT_DOI_SOAT("GET /api/admin/reconciliations/{reconciliationId}/export", QUAN_TRI_VIEN),
        THONG_KE_DOANH_THU("GET /api/admin/statistics/revenue", QUAN_TRI_VIEN),
        THONG_KE_TIN("GET /api/admin/statistics/listings", QUAN_TRI_VIEN),
        GIAM_SAT("GET /api/admin/monitoring/overview", QUAN_TRI_VIEN);

        final String mapping;
        final String url;
        final NguoiGoi choPhep;

        Api(String mapping, NguoiGoi choPhep) {
            this.mapping = mapping;
            this.url = mapping.substring(mapping.indexOf(' ') + 1);
            this.choPhep = choPhep;
        }

        @Override public String toString() {
            return mapping;
        }
    }

    @Test
    void maTranKhopTatCaMappingKiemDuyetVaQuanTri() {
        var thucTe = requestMappingHandlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream()
                        .filter(url -> url.startsWith("/api/moderation/") || url.startsWith("/api/admin/"))
                        .flatMap(url -> info.getMethodsCondition().getMethods().stream().map(m -> m + " " + url)))
                .toList();
        assertThat(thucTe).containsExactlyInAnyOrderElementsOf(Arrays.stream(Api.values()).map(a -> a.mapping).toList());
    }

    static Stream<Arguments> maTran() {
        // InMemoryKiemDuyetRepository chỉ trả rỗng. Hai hàng này dùng tin thật ở BaoMatTinPostgreSqlTests.
        // Chi tiết/xuất đối soát cần phiên có sẵn: phân quyền đã kiểm ở PostgreSqlDoiSoatTests/DoiSoatApiTests.
        return Arrays.stream(Api.values())
                .filter(api -> api != Api.CHI_TIET_TIN && api != Api.DUYET_TIN
                        && api != Api.CHI_TIET_DOI_SOAT && api != Api.XUAT_DOI_SOAT)
                .flatMap(api -> Arrays.stream(NguoiGoi.values()).map(nguoi -> Arguments.of(api, nguoi)));
    }

    @ParameterizedTest(name = "{0} — {1}")
    @MethodSource("maTran")
    void chiDungVaiTroMoiThucHienDuoc(Api api, NguoiGoi nguoi) throws Exception {
        String raw = nguoi == NguoiGoi.KHACH ? null : taoPhien(nguoi.vaiTro).raw();
        if (api == Api.ANH_TRONG_BAO_CAO) {
            // Q37 che sự tồn tại của ảnh bằng 404 kể cả với khách.
            docAnh(taoBaoCao().urlAnhTin(), raw, nguoi == api.choPhep);
            return;
        }
        MockHttpServletRequestBuilder request = switch (api) {
            case HANG_CHO_TIN, HANG_CHO_BAO_CAO, TAI_KHOAN, PHIEU_KHOA, DS_KHIEU_NAI, DS_DOI_SOAT, GIAM_SAT ->
                    voiPhien(get(api.url), raw);
            case THONG_KE_DOANH_THU, THONG_KE_TIN ->
                    voiPhien(get(api.url).param("tuNgay", "2026-12-01").param("denNgay", "2026-12-19"), raw);
            case CHAY_DOI_SOAT -> {
                String homQua = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1).toString();
                yield ghiJson(post(api.url), raw, Map.of("tuNgay", homQua, "denNgay", homQua));
            }
            case CHI_TIET_BAO_CAO -> voiPhien(get(api.url, taoBaoCao().id()), raw);
            case DUYET_BAO_CAO -> {
                var bc = taoBaoCao();
                yield ghiJson(post(api.url, bc.id()), raw, bc.quyetDinh("bac_bo")).header(HttpHeaders.IF_MATCH, "\"0\"");
            }
            case DE_XUAT_KHOA -> ghiJson(post(api.url), raw, deXuatKhoa(taoPhien(VaiTroTaiKhoan.NGUOI_DUNG), 3));
            case TAO_TAI_KHOAN -> {
                Mockito.when(supabase.createManagedUser(Mockito.any(), Mockito.anyString(),
                        Mockito.anyString(), Mockito.any())).thenReturn(UUID.randomUUID());
                yield ghiJson(post(api.url), raw, Map.of("email", UUID.randomUUID() + "@example.test",
                        "hoTen", "Thử quyền", "vaiTro", "kiem_duyet_vien", "matKhau", UUID.randomUUID().toString()));
            }
            case SUA_TAI_KHOAN -> ghiJson(patch(api.url, nguoiDungMoi()), raw, Map.of("hoTen", "Tên mới"));
            case MO_KHOA -> {
                UUID id = nguoiDungMoi();
                quyen.khoaTaiKhoanNguyenTu(id, Instant.now());
                yield ghiJson(post(api.url, id), raw, Map.of("lyDo", "Chấp thuận kháng cáo", "canCuEmail", "Thư xác minh"));
            }
            case DUYET_PHIEU -> {
                var kdv = taoPhien(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
                var phieu = yeuCauKhoa.taoYeuCauKhoa(kdv.raw(), UUID.randomUUID().toString(),
                        deXuatKhoa(taoPhien(VaiTroTaiKhoan.NGUOI_DUNG), 3));
                yield ghiJson(post(api.url, phieu.id()), raw, Map.of("quyetDinh", "tu_choi", "lyDo", "Chưa đủ căn cứ"));
            }
            case LICH_SU_VI -> voiPhien(get(api.url, nguoiDungMoi()), raw);
            case DIEU_CHINH_VI -> ghiJson(post(api.url, nguoiDungMoi()), raw,
                    Map.of("chieuBienDong", "cong", "soTienVnd", 150000, "lyDo", "Hoàn tiền thủ công"));
            case CHI_TIET_KHIEU_NAI -> voiPhien(get(api.url, taoKhieuNai()), raw);
            case DUYET_KHIEU_NAI -> ghiJson(post(api.url, taoKhieuNai()), raw,
                    Map.of("quyetDinh", "da_tu_choi", "lyDo", "Chưa đủ căn cứ"));
            case CHI_TIET_TIN, DUYET_TIN, ANH_TRONG_BAO_CAO, CHI_TIET_DOI_SOAT, XUAT_DOI_SOAT -> throw new AssertionError(api);
        };
        int thanhCong = switch (api) {
            case TAO_TAI_KHOAN, DE_XUAT_KHOA, DIEU_CHINH_VI, CHAY_DOI_SOAT -> 201;
            default -> 200;
        };
        kiemTraQuyen(request, nguoi, api.choPhep, thanhCong);
    }

    private UUID nguoiDungMoi() {
        return taoPhien(VaiTroTaiKhoan.NGUOI_DUNG).id();
    }

    private UUID taoKhieuNai() {
        UUID chu = nguoiDungMoi();
        var goc = giaoDichVi.save(GiaoDichVi.taoButToanTruTien(viDienTu.createIfAbsent(chu).id(), "mua_goi",
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, "mua-" + chu, "Mua gói", Instant.now()));
        UUID id = UUID.randomUUID();
        khieuNai.taoVaGanAnh(new Phieu(id, chu, khieuNai.giaoDichCua(chu, goc.id()).orElseThrow(), null, "Thiếu ngày",
                null, "gui-" + id, "bam", Instant.now(), "cho_giai_quyet", null, null, null, 0, 0),
                List.of(), Clock.systemUTC());
        return id;
    }
}
