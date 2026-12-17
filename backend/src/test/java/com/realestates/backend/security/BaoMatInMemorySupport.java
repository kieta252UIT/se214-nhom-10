package com.realestates.backend.security;

import static com.realestates.backend.auth.domain.VaiTroTaiKhoan.NGUOI_DUNG;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.SuKienViPhamRow;
import com.realestates.backend.admin.infrastructure.InMemoryQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.dto.AnhTamKetQua;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(properties = {
        "app.repository.type=in-memory",
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "spring.flyway.enabled=false"
})
abstract class BaoMatInMemorySupport extends BaoMatApiSupport {

    // AuthRegistrationService nhận bean này qua constructor kể cả khi không có DataSource.
    @MockitoBean PlatformTransactionManager transactionManager;
    @Autowired InMemoryTinDangRepository tinDang;
    @Autowired InMemoryQuanTriTaiKhoanRepository quanTri;

    record Phien(UUID id, String raw) {}
    record BaoCao(UUID id, TinGhiKetQua tin, AnhTamKetQua anhTin) {
        String urlAnhTin() {
            return "/api/moderation/reports/" + id + "/images/" + anhTin.id() + "/content";
        }

        Map<String, Object> quyetDinh(String ketLuan) {
            return Map.of("phienBanDaDuyetDaXemId", tin.phienBanHienTaiId().toString(),
                    "ketLuan", ketLuan, "lyDo", "Đã kiểm tra nội dung tin");
        }
    }

    Phien taoPhien(VaiTroTaiKhoan vaiTro) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        var tk = taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(id, UUID.randomUUID(), id + "@example.test",
                "Tài khoản thử", "0901234567", vaiTro, TrangThaiTaiKhoan.HOAT_DONG,
                true, 0L, "san_sang", now, now, now));
        return moPhien(tk);
    }

    Phien moPhien(TaiKhoan tk) {
        Instant now = Instant.now();
        String raw = phien.generateRawSessionCookie();
        khoPhien.save(PhienXacThuc.taoPhienMoi(UUID.randomUUID(), tk.getId(), phien.hashSessionCookie(raw),
                tk.getMocThuHoi(), now, UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1"));
        return new Phien(tk.getId(), raw);
    }

    AnhTamKetQua taiAnh(String endpoint, Phien chu) throws Exception {
        var tep = new MockMultipartFile("tep", "anh.png", "image/png", png());
        var response = mvc.perform(ghi(multipart(endpoint).file(tep), chu.raw()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readValue(response.getContentAsByteArray(), AnhTamKetQua.class);
    }

    TinGhiKetQua dangTinChoDuyet(Phien chu, AnhTamKetQua anh) {
        return dangTin.dangTin(chu.raw(), UUID.randomUUID().toString(),
                KiemDuyetPgTestSupport.duLieuTin("Nhà riêng gần trung tâm", List.of(anh.id().toString())));
    }

    BaoCao taoBaoCao(Phien chu, Phien gui, List<String> anhIds) throws Exception {
        var anh = taiAnh("/api/images", chu);
        var tin = dangTinChoDuyet(chu, anh);
        tinDang.datTrangThaiTinChoTest(tin.tinId(), "da_duyet", tin.phienBanHienTaiId());
        var baoCao = guiBaoCao.guiBaoCao(gui.raw(), tin.tinId(), UUID.randomUUID().toString(),
                Map.of("lyDo", "Giá đăng không đúng", "anhIds", anhIds));
        return new BaoCao(baoCao.baoCaoId(), tin, anh);
    }

    BaoCao taoBaoCao() throws Exception {
        return taoBaoCao(taoPhien(NGUOI_DUNG), taoPhien(NGUOI_DUNG), List.of());
    }

    Map<String, Object> deXuatKhoa(Phien chu, int soViPhamBoSung) {
        for (int i = 0; i < soViPhamBoSung; i++) {
            quanTri.themSuKienViPham(chu.id(), new SuKienViPhamRow(UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), Instant.now().minusSeconds(10 + i), List.of(UUID.randomUUID())));
        }
        return Map.of("taiKhoanBiDeXuatId", chu.id().toString(), "lyDo", "Đủ ba tin vi phạm");
    }
}
