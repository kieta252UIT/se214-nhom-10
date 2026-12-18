package com.realestates.backend.security;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.KIEM_DUYET_VIEN;
import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.NGUOI_DUNG;
import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.QUAN_TRI_VIEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

class QuyenDocAnhApiTests extends BaoMatInMemorySupport {

    enum NguoiDoc { KHACH, CHU_ANH, NGUOI_KHAC, KDV, ADMIN, CHU_TIN_BI_BAO_CAO }

    private String cookieCua(NguoiDoc nguoi, Phien chuAnh, Phien chuTin) {
        return switch (nguoi) {
            case KHACH -> null;
            case CHU_ANH -> chuAnh.raw();
            case NGUOI_KHAC -> taoPhien(NGUOI_DUNG).raw();
            case KDV -> taoPhien(KIEM_DUYET_VIEN).raw();
            case ADMIN -> taoPhien(QUAN_TRI_VIEN).raw();
            case CHU_TIN_BI_BAO_CAO -> chuTin.raw();
        };
    }

    @ParameterizedTest
    @EnumSource(value = NguoiDoc.class, mode = EnumSource.Mode.EXCLUDE, names = "CHU_TIN_BI_BAO_CAO")
    void cungUrlAnhTinTuTamSangChoDuyet(NguoiDoc nguoi) throws Exception {
        var chu = taoPhien(NGUOI_DUNG);
        var anh = taiAnh("/api/images", chu);
        String raw = cookieCua(nguoi, chu, chu);
        docAnh(anh.duongDanDoc(), raw, nguoi == NguoiDoc.CHU_ANH);
        dangTinChoDuyet(chu, anh);
        docAnh(anh.duongDanDoc(), raw, nguoi == NguoiDoc.CHU_ANH || nguoi == NguoiDoc.KDV);
    }

    @ParameterizedTest
    @EnumSource(NguoiDoc.class)
    void cungUrlBangChungTuTamSangDaGan(NguoiDoc nguoi) throws Exception {
        var chu = taoPhien(NGUOI_DUNG);
        var gui = taoPhien(NGUOI_DUNG);
        var anh = taiAnh("/api/report-images", gui);
        String raw = cookieCua(nguoi, gui, chu);
        docAnh(anh.duongDanDoc(), raw, nguoi == NguoiDoc.CHU_ANH);
        taoBaoCao(chu, gui, List.of(anh.id().toString()));
        docAnh(anh.duongDanDoc(), raw, nguoi == NguoiDoc.CHU_ANH || nguoi == NguoiDoc.KDV);
    }

    @Test
    void adminChiDocDuocSauKhiCoCanCuVaMatQuyenNgayKhiHaVaiTro() throws Exception {
        var chu = taoPhien(NGUOI_DUNG);
        var gui = taoPhien(NGUOI_DUNG);
        var kdv = taoPhien(KIEM_DUYET_VIEN);
        var admin = taoPhien(QUAN_TRI_VIEN);
        var anh = taiAnh("/api/report-images", gui);
        var bc = taoBaoCao(chu, gui, List.of(anh.id().toString()));
        mvc.perform(ghiJson(post("/api/moderation/reports/{id}/decision", bc.id()), kdv.raw(),
                        bc.quyetDinh("xac_nhan_vi_pham")).header(HttpHeaders.IF_MATCH, "\"0\""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.trangThaiBaoCao").value("da_xac_nhan"));
        String url = anh.duongDanDoc();
        docAnh(url, admin.raw(), false);
        mvc.perform(ghiJson(post("/api/moderation/lock-requests"), kdv.raw(), deXuatKhoa(chu, 2)))
                .andExpect(status().isCreated());
        docAnh(url, admin.raw(), true);
        doiVaiTroGiuNguyenPhien(admin, NGUOI_DUNG);
        docAnh(url, admin.raw(), false);

        // QD-S2-02 cấm chủ tin đọc bằng chứng ngay cả khi sau đó được giao vai trò nhân viên.
        doiVaiTroGiuNguyenPhien(chu, KIEM_DUYET_VIEN);
        docAnh(url, chu.raw(), false);
        doiVaiTroGiuNguyenPhien(chu, QUAN_TRI_VIEN);
        docAnh(url, chu.raw(), false);
    }

    @Test
    void haVaiTroKdvChanCaBaUrlCuTrenCungPhien() throws Exception {
        var chu = taoPhien(NGUOI_DUNG);
        var gui = taoPhien(NGUOI_DUNG);
        var kdv = taoPhien(KIEM_DUYET_VIEN);
        var choDuyet = taiAnh("/api/images", chu);
        dangTinChoDuyet(chu, choDuyet);
        var bangChung = taiAnh("/api/report-images", gui);
        var bc = taoBaoCao(chu, gui, List.of(bangChung.id().toString()));
        var urls = List.of(choDuyet.duongDanDoc(), bangChung.duongDanDoc(), bc.urlAnhTin());
        for (String url : urls) {
            docAnh(url, kdv.raw(), true);
        }
        doiVaiTroGiuNguyenPhien(kdv, NGUOI_DUNG);
        for (String url : urls) {
            docAnh(url, kdv.raw(), false);
        }
    }

    private void doiVaiTroGiuNguyenPhien(Phien nguoi, VaiTroTaiKhoan vaiTro) throws Exception {
        quyen.capNhatVaiTroTaiKhoanNguyenTu(nguoi.id(), vaiTro, Instant.now());
        mvc.perform(voiPhien(get("/api/me"), nguoi.raw()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nguoi.id().toString()))
                .andExpect(jsonPath("$.vaiTro").value(vaiTro.getGiaTri()));
    }

    @Test
    void kdvKhongTheGhepMaBaoCaoVoiAnhTinKhacDuCaHaiUrlDeuDocDuoc() throws Exception {
        var kdv = taoPhien(KIEM_DUYET_VIEN);
        var a = taoBaoCao();
        var b = taoBaoCao();
        docAnh(a.urlAnhTin(), kdv.raw(), true);
        docAnh(b.urlAnhTin(), kdv.raw(), true);
        docAnh("/api/moderation/reports/" + a.id() + "/images/" + b.anhTin().id() + "/content", kdv.raw(), false);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void khongDungLaiUrlRiengSauKhiKhoaTaiKhoanHoacThuHoiPhien(boolean khoaTaiKhoan) throws Exception {
        var chuAnh = taoPhien(NGUOI_DUNG);
        var anhTin = taiAnh("/api/images", chuAnh);
        dangTinChoDuyet(chuAnh, anhTin);
        var bangChung = taiAnh("/api/report-images", chuAnh);
        taoBaoCao(taoPhien(NGUOI_DUNG), chuAnh, List.of(bangChung.id().toString()));
        docAnh(anhTin.duongDanDoc(), chuAnh.raw(), true);
        docAnh(bangChung.duongDanDoc(), chuAnh.raw(), true);
        if (khoaTaiKhoan) {
            quyen.khoaTaiKhoanNguyenTu(chuAnh.id(), Instant.now());
        } else {
            assertThat(khoPhien.revokeByMaCookieBam(phien.hashSessionCookie(chuAnh.raw()),
                    PhienXacThuc.LY_DO_THU_HOI_BAO_MAT, Instant.now(), false)).isPresent();
        }
        docAnh(anhTin.duongDanDoc(), chuAnh.raw(), false);
        docAnh(bangChung.duongDanDoc(), chuAnh.raw(), false);
    }

}
