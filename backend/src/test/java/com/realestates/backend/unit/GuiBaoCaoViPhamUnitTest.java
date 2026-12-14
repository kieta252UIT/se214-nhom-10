package com.realestates.backend.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.KiemTraAnh;
import com.realestates.backend.report.domain.KiemTraDauVaoBaoCao;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham.KetQuaKiemTraMucTieu;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GuiBaoCaoViPhamUnitTest {

    private static final Instant T0 = Instant.parse("2026-11-09T03:00:00Z");

    @Test
    @DisplayName("KV-BC-04 & KV-BC-05: Kiểm tra lý do bắt buộc, số lượng ảnh 0..5 và từ chối trường lạ")
    void kiemTraDauVaoBaoCao() {
        // Lý do thiếu / rỗng / toàn khoảng trắng bị chặn
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of()).hopLe()).isFalse();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "")).hopLe()).isFalse();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "   ")).hopLe()).isFalse();

        // Trường có khoảng trắng bọc ngoài (không trim key) bị chặn
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of(" lyDo ", "Tin giả")).hopLe()).isFalse();

        // 0 ảnh và mô tả rỗng -> hợp lệ, moTa chuẩn hóa thành null
        Map<String, Object> payload0 = new LinkedHashMap<>();
        payload0.put("lyDo", "  Nội dung không đúng sự thật  ");
        payload0.put("moTa", "   ");
        KiemTraDauVaoBaoCao.KetQua kq0 = KiemTraDauVaoBaoCao.kiemTra(payload0);
        assertThat(kq0.hopLe()).isTrue();
        assertThat(kq0.dauVao().lyDo()).isEqualTo("Nội dung không đúng sự thật");
        assertThat(kq0.dauVao().moTa()).isNull();
        assertThat(kq0.dauVao().anhIds()).isEmpty();

        // Đúng 5 ảnh -> hợp lệ; 6 ảnh -> bị chặn
        List<String> namAnh = List.of(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString()
        );
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "Tin giả", "anhIds", namAnh)).hopLe()).isTrue();

        List<String> sauAnh = List.of(
                namAnh.get(0), namAnh.get(1), namAnh.get(2), namAnh.get(3), namAnh.get(4), UUID.randomUUID().toString()
        );
        KiemTraDauVaoBaoCao.KetQua kq6 = KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "Tin giả", "anhIds", sauAnh));
        assertThat(kq6.hopLe()).isFalse();
        assertThat(KiemTraDauVaoBaoCao.trichXuatAnhIdsHopLe(Map.of("lyDo", "Tin giả", "anhIds", sauAnh))).hasSize(6);

        // Trùng UUID -> bị chặn
        String trung = UUID.randomUUID().toString();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "Tin giả", "anhIds", List.of(trung, trung))).hopLe())
                .isFalse();
    }

    @Test
    @DisplayName("TS2-03: lý do tối đa 200 ký tự và mô tả tối đa 1.000 ký tự, tính sau khi trim")
    void kiemTraBienDoDaiLyDoVaMoTa() {
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", " " + "a".repeat(200) + " ")).hopLe()).isTrue();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(Map.of("lyDo", "a".repeat(201))).hopLe()).isFalse();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(
                Map.of("lyDo", "Tin giả", "moTa", " " + "b".repeat(1000) + " ")).hopLe()).isTrue();
        assertThat(KiemTraDauVaoBaoCao.kiemTra(
                Map.of("lyDo", "Tin giả", "moTa", "b".repeat(1001))).hopLe()).isFalse();
    }

    @Test
    @DisplayName("KV-BC-01 & KV-BC-02: Biên 5 báo cáo và cửa sổ 24 giờ trượt đóng [t0 - 24h, t0]")
    void kiemTraBien24GioVaHanMuc5() {
        assertThat(QuyTacGuiBaoCaoViPham.daDatGioiHan24Gio(4)).isFalse();
        assertThat(QuyTacGuiBaoCaoViPham.daDatGioiHan24Gio(5)).isTrue();
        assertThat(QuyTacGuiBaoCaoViPham.daDatGioiHan24Gio(6)).isTrue();

        // t0 - 23h59m59s -> trong cửa sổ
        assertThat(QuyTacGuiBaoCaoViPham.namTrongCuaSo24Gio(T0.minusSeconds(24 * 3600 - 1), T0)).isTrue();
        // t0 - 24h00m00s -> biên đóng, vẫn tính trong cửa sổ (S2-02 Bảng 4.3)
        assertThat(QuyTacGuiBaoCaoViPham.namTrongCuaSo24Gio(T0.minusSeconds(24 * 3600), T0)).isTrue();
        // t0 - 24h00m01s -> ngoài cửa sổ
        assertThat(QuyTacGuiBaoCaoViPham.namTrongCuaSo24Gio(T0.minusSeconds(24 * 3600 + 1), T0)).isFalse();
    }

    @Test
    @DisplayName("AC-06.3 & QD-S2-01: Đánh giá tin mục tiêu theo đúng thứ tự chống lộ thông tin riêng tư")
    void danhGiaTinMucTieu() {
        UUID chuId = UUID.randomUUID();
        UUID nguoiGuiId = UUID.randomUUID();
        UUID phienBanV1 = UUID.randomUUID();

        PrincipalPhienHienTai nguoiGui = taoPrincipal(nguoiGuiId, VaiTroTaiKhoan.NGUOI_DUNG);
        PrincipalPhienHienTai chinhChu = taoPrincipal(chuId, VaiTroTaiKhoan.NGUOI_DUNG);

        // L-PUB hợp lệ
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "da_duyet", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.HOP_LE);

        // QD-S2-01: Chủ tin tự báo cáo -> 403
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                chinhChu, chuId, TrangThaiTaiKhoan.HOAT_DONG, "da_duyet", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.CHU_TIN_TU_BAO_CAO);

        // L-SUA-CHO (đã có bản duyệt V1, chủ hoạt động, vừa sửa sang cho_kiem_duyet) -> 409
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "cho_kiem_duyet", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.TIN_DANG_CHO_KIEM_DUYET);

        // Tin mới đăng chưa từng duyệt (phienBanDaDuyetId == null) -> 404
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "cho_kiem_duyet", null
        )).isEqualTo(KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU);

        // L-SUA-TUCHOI / L-XOA / L-GO / L-PUB-K -> đều 404
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "bi_tu_choi", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU);
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "da_xoa", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU);
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.HOAT_DONG, "bi_go_vi_pham", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU);
        assertThat(QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                nguoiGui, chuId, TrangThaiTaiKhoan.BI_KHOA, "da_duyet", phienBanV1
        )).isEqualTo(KetQuaKiemTraMucTieu.KHONG_TIM_THAY_HOAC_RIENG_TU);
    }

    @Test
    @DisplayName("KV-BC-06: Kiểm tra định dạng byte thật (E-JPG, E-PNG, E-WEBP, E-PDF, E-GIA) và biên dung lượng 10MB (E-10M-OK vs E-10M-OVER)")
    void kiemTraDinhDangVaKichThuocAnhBangChung() throws Exception {
        BufferedImage canvas = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        canvas.setRGB(0, 0, Color.GREEN.getRGB());

        // 1. E-JPG-1..5: Ảnh JPEG thật <= 10MB
        ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
        ImageIO.write(canvas, "jpg", jpgOut);
        byte[] eJpg = jpgOut.toByteArray();
        assertThat(KiemTraAnh.nhanDang(eJpg)).contains(DinhDangAnh.JPEG);
        assertThat(KiemTraAnh.giaiMaCoGioiHan(eJpg)).isPresent();

        // 2. E-PNG: Ảnh PNG thật <= 10MB
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        ImageIO.write(canvas, "png", pngOut);
        byte[] ePng = pngOut.toByteArray();
        assertThat(KiemTraAnh.nhanDang(ePng)).contains(DinhDangAnh.PNG);
        assertThat(KiemTraAnh.giaiMaCoGioiHan(ePng)).isPresent();

        // 3. E-WEBP: Ảnh WebP VP8L thật <= 10MB
        byte[] eWebp = new byte[]{
                'R', 'I', 'F', 'F',
                17, 0, 0, 0,
                'W', 'E', 'B', 'P',
                'V', 'P', '8', 'L',
                5, 0, 0, 0,
                0x2F, 0x00, 0x00, 0x00, 0x00
        };
        assertThat(KiemTraAnh.nhanDang(eWebp)).contains(DinhDangAnh.WEBP);

        // 4. E-PDF: Tệp PDF (%PDF-1.7) gắn tên giả hoặc gửi trực tiếp -> bị từ chối
        byte[] ePdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
        assertThat(KiemTraAnh.nhanDang(ePdf)).isEmpty();
        assertThat(KiemTraAnh.giaiMaCoGioiHan(ePdf)).isEmpty();

        // 5. E-GIA: Tệp đặt đuôi .jpg nhưng nội dung byte không phải ảnh thật -> bị từ chối
        byte[] eGia = "FAKE_JPEG_CONTENT_NOT_AN_IMAGE_1234567890".getBytes(StandardCharsets.UTF_8);
        assertThat(KiemTraAnh.nhanDang(eGia)).isEmpty();
        assertThat(KiemTraAnh.giaiMaCoGioiHan(eGia)).isEmpty();

        // 6. E-10M-OK: Đúng 10.000.000 byte (trần tối đa hợp lệ) vs E-10M-OVER: 10.000.001 byte (vượt đúng 1 byte)
        assertThat(KiemTraAnh.kichThuocHopLe(10_000_000L)).isTrue();
        assertThat(KiemTraAnh.kichThuocHopLe(10_000_001L)).isFalse();
        assertThat(KiemTraAnh.kichThuocHopLe(0L)).isFalse();

        // Kiểm tra mảng 10.000.001 byte bị nhanDang từ chối ngay cả khi có header PNG
        byte[] e10mOver = Arrays.copyOf(ePng, (int) KiemTraAnh.KICH_THUOC_TOI_DA_BYTE + 1);
        assertThat(KiemTraAnh.nhanDang(e10mOver)).isEmpty();
    }

    private static PrincipalPhienHienTai taoPrincipal(UUID taiKhoanId, VaiTroTaiKhoan vaiTro) {
        return new PrincipalPhienHienTai(
                UUID.randomUUID(),
                taiKhoanId,
                "cookie-hash",
                "user@example.test",
                "Người dùng",
                null,
                vaiTro,
                TrangThaiTaiKhoan.HOAT_DONG,
                true,
                0L
        );
    }
}
