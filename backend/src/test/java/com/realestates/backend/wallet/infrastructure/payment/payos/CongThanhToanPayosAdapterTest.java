package com.realestates.backend.wallet.infrastructure.payment.payos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class CongThanhToanPayosAdapterTest {

    private static final Instant T0 = Instant.parse("2026-12-20T03:00:00Z");
    private static final String MA = "NAP_" + UUID.fromString("00000000-0000-0000-0000-000000000001");

    private PayosGia payos;
    private PayosProperties props;
    private InMemoryKhoPhienPayos kho;
    private CongThanhToanPayosAdapter adapter;

    @BeforeEach
    void dung() {
        payos = new PayosGia();
        props = new PayosProperties();
        props.setClientId(PayosGia.CLIENT_ID);
        props.setApiKey(PayosGia.API_KEY);
        props.setChecksumKey(PayosGia.CHECKSUM_KEY);
        props.setBaseUrl(payos.baseUrl());
        kho = new InMemoryKhoPhienPayos();
        adapter = new CongThanhToanPayosAdapter(props, kho, Clock.fixed(T0.plusSeconds(1), ZoneOffset.UTC));
    }

    @AfterEach
    void don() {
        payos.close();
    }

    private YeuCauTaoPhienThanhToan yeuCau(String ma, long soTien) {
        return new YeuCauTaoPhienThanhToan(ma, ma, UUID.randomUUID(), BigDecimal.valueOf(soTien), "VND", T0,
                T0.plusSeconds(300), "Nạp tiền vào ví", null);
    }

    private static ThongBaoCallbackTho webhook(String raw) {
        return ThongBaoCallbackTho.tuWebhookHttp(raw, null, null, null, null, T0.plusSeconds(60));
    }

    @Test
    @DisplayName("Chữ ký webhook khớp véc-tơ mẫu trong tài liệu payOS")
    void chuKyKhopVecToMauCuaTaiLieu() throws Exception {
        var data = new ObjectMapper().readTree("""
                {"orderCode":123,"amount":3000,"description":"VQRIO123","accountNumber":"12345678",
                 "reference":"TF230204212323","transactionDateTime":"2023-02-04 18:25:00","currency":"VND",
                 "paymentLinkId":"124c33293c43417ab7879e14c8d9eb18","code":"00","desc":"Thành công",
                 "counterAccountBankId":"","counterAccountBankName":"","counterAccountName":"",
                 "counterAccountNumber":"","virtualAccountName":"","virtualAccountNumber":""}
                """);
        String key = "1a54716c8f0efb2744fb28b6e38b25da7f67a925d98bc1c18bd8faaecadd7675";
        assertThat(ChuKyPayos.hmacHex(key, ChuKyPayos.chuoiKyDuLieu(data)))
                .isEqualTo("412e915d2871504ed31be63c8f62a149a4410d34c4c42affc9006ef9917eaa03");
        assertThat(ChuKyPayos.khop(key, data, "412e915d2871504ed31be63c8f62a149a4410d34c4c42affc9006ef9917eaa03"))
                .isTrue();
    }

    @Test
    @DisplayName("Tạo link: ký đúng 5 trường, hết hạn theo yêu cầu nạp, gọi lại không tạo link thứ hai")
    void taoLinkVaGoiLaiLuyDang() {
        KetQuaPhienThanhToan lan1 = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        KetQuaPhienThanhToan lan2 = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));

        PayosGia.Link link = payos.linkDuyNhat();
        assertThat(payos.loi()).isEmpty();
        assertThat(payos.soLanTao()).isEqualTo(1);
        assertThat(link.amount()).isEqualTo(50_000);
        assertThat(link.expiredAt()).isEqualTo(T0.plusSeconds(300).getEpochSecond());
        assertThat(link.description()).hasSizeLessThanOrEqualTo(9);
        assertThat(lan1.maPhienCong()).isEqualTo(link.id());
        assertThat(lan1.urlThanhToan()).isEqualTo("https://pay.payos.vn/web/" + link.id());
        assertThat(lan1.maNhaCungCap()).isEqualTo("payos");
        assertThat(lan1.laMoPhong()).isFalse();
        assertThat(lan1.hanThanhToan()).isEqualTo(T0.plusSeconds(300));
        assertThat(lan2.maPhienCong()).isEqualTo(lan1.maPhienCong());
    }

    @Test
    @DisplayName("Link đã tạo ở payOS nhưng chưa kịp lưu: gọi lại nhận đúng link cũ, không tạo trùng")
    void phucHoiLinkDaTaoMaChuaLuu() {
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        PayosGia.Link link = payos.linkDuyNhat();
        kho.ganLienKet(MA, null, null);

        KetQuaPhienThanhToan lai = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));

        assertThat(payos.soLanTao()).isEqualTo(1);
        assertThat(lai.maPhienCong()).isEqualTo(link.id());
        assertThat(lai.urlThanhToan()).isEqualTo("https://pay.payos.vn/web/" + link.id());
    }

    @Test
    @DisplayName("Thiếu khóa: fail-closed, không gọi payOS, nguồn đối soát báo thiếu nguồn")
    void thieuKhoaThiFailClosed() {
        props.setChecksumKey(" ");

        assertThat(adapter.daCauHinh()).isFalse();
        assertThatThrownBy(() -> adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000)))
                .isInstanceOf(CongThanhToanKhongKhaDungException.class)
                .extracting(e -> ((CongThanhToanKhongKhaDungException) e).getMaLoi())
                .isEqualTo(CongThanhToanKhongKhaDungException.MA_LOI_CHUA_CAU_HINH);
        assertThat(payos.soLanTao() + payos.soLanTraCuu()).isZero();
        assertThat(adapter.xacMinhNguonVaTraCuuKhoanThu(webhook("{}")).maLoi())
                .isEqualTo(LyDoTuChoiXacMinhCallback.CONG_CHUA_CAU_HINH_BI_MAT);
        assertThat(adapter.layNguonThuTienDocLapTheoKy(T0, T0.plusSeconds(3600)).trangThaiNguon())
                .isEqualTo(TrangThaiNguonDoiSoat.THIEU_NGUON);
    }

    @Test
    @DisplayName("Webhook ký đúng: trả bằng chứng thành công với mã thu, số tiền và giờ Việt Nam đổi sang UTC")
    void webhookHopLe() {
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        PayosGia.Link link = payos.linkDuyNhat();

        KetQuaXacMinhCallback kq = adapter.xacMinhNguonVaTraCuuKhoanThu(
                webhook(payos.webhookDaThu(link, 50_000, "2026-12-20 10:02:00")));

        assertThat(kq.hopLe()).isTrue();
        BangChungThuTienCong b = kq.bangChung();
        assertThat(b.maYeuCauNap()).isEqualTo(MA);
        assertThat(b.maThuTienCong()).isEqualTo("PAYOS_" + link.id());
        assertThat(b.maPhienCong()).isEqualTo(link.id());
        assertThat(b.soTienVnd()).isEqualByComparingTo("50000");
        assertThat(b.trangThaiTaiCong()).isEqualTo(TrangThaiKetQuaCong.THANH_CONG);
        assertThat(b.thoiDiemThanhToanTaiCong()).isEqualTo(Instant.parse("2026-12-20T03:02:00Z"));
        assertThat(b.laMoPhong()).isFalse();
        assertThat(kho.timTheoMaYeuCau(MA).orElseThrow().daNhanWebhook()).isTrue();
    }

    @Test
    @DisplayName("Webhook bị từ chối: sai chữ ký, sửa số tiền sau khi ký, thiếu chữ ký, nguồn không phải webhook")
    void webhookKhongHopLe() {
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        PayosGia.Link link = payos.linkDuyNhat();
        String dung = payos.webhookDaThu(link, 50_000, "2026-12-20 10:02:00");

        assertThat(adapter.xacMinhNguonVaTraCuuKhoanThu(webhook(dung.replace("\"amount\":50000", "\"amount\":90000")))
                .maLoi()).isEqualTo(LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE);
        assertThat(adapter.xacMinhNguonVaTraCuuKhoanThu(webhook(dung.replaceAll("\"signature\":\"[0-9a-f]+\"",
                "\"signature\":\"\""))).maLoi()).isEqualTo(LyDoTuChoiXacMinhCallback.THIEU_CHU_KY);
        assertThat(adapter.xacMinhNguonVaTraCuuKhoanThu(webhook("khong phai json")).maLoi())
                .isEqualTo(LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE);
        assertThat(adapter.xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho.tuRedirectUrlClient(dung, T0)).maLoi())
                .isEqualTo(LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY);
        assertThat(kho.timTheoMaYeuCau(MA).orElseThrow().daKetThuc()).isFalse();
    }

    @Test
    @DisplayName("Webhook ký đúng nhưng orderCode lạ (dữ liệu mẫu khi xác nhận địa chỉ): bỏ qua, không báo lỗi")
    void webhookKyDungNhungKhongThuocHeThong() {
        var data = new ObjectMapper().createObjectNode();
        data.put("orderCode", 123);
        data.put("amount", 3000);
        data.put("paymentLinkId", "124c33293c43417ab7879e14c8d9eb18");
        data.put("code", "00");
        data.put("transactionDateTime", "2023-02-04 18:25:00");

        KetQuaXacMinhCallback kq = adapter.xacMinhNguonVaTraCuuKhoanThu(
                webhook(PayosGia.webhook(data, PayosGia.CHECKSUM_KEY)));

        assertThat(kq.hopLe()).isFalse();
        assertThat(kq.maLoi()).isEqualTo(LyDoTuChoiXacMinhCallback.SU_KIEN_KHONG_LIEN_QUAN);
    }

    @Test
    @DisplayName("Tra cứu trực tiếp: PENDING chưa có bằng chứng, PAID trả thành công, EXPIRED trả đã hủy")
    void traCuuTrucTiep() {
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        PayosGia.Link link = payos.linkDuyNhat();
        assertThat(adapter.traCuuBangChungThuTien(MA, null)).isEmpty();

        payos.datTrangThai(link.id(), "PAID", "2026-12-20T10:03:00+07:00");
        BangChungThuTienCong daThu = adapter.traCuuBangChungThuTien(MA, null).orElseThrow();
        assertThat(daThu.trangThaiTaiCong()).isEqualTo(TrangThaiKetQuaCong.THANH_CONG);
        assertThat(daThu.maThuTienCong()).isEqualTo("PAYOS_" + link.id());
        assertThat(daThu.thoiDiemThanhToanTaiCong()).isEqualTo(Instant.parse("2026-12-20T03:03:00Z"));
        int soLan = payos.soLanTraCuu();
        assertThat(adapter.traCuuBangChungThuTien(null, "PAYOS_" + link.id()).orElseThrow().soTienVnd())
                .isEqualByComparingTo("50000");
        assertThat(payos.soLanTraCuu()).as("kết quả cuối đã lưu thì không hỏi lại payOS").isEqualTo(soLan);

        String ma2 = "NAP_" + UUID.fromString("00000000-0000-0000-0000-000000000002");
        KetQuaPhienThanhToan p2 = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(ma2, 20_000));
        payos.datTrangThai(p2.maPhienCong(), "EXPIRED", null);
        assertThat(adapter.traCuuBangChungThuTien(ma2, null).orElseThrow().trangThaiTaiCong())
                .isEqualTo(TrangThaiKetQuaCong.DA_HUY);
        assertThat(adapter.traCuuBangChungThuTien("NAP_khong_co", null)).isEmpty();
    }

    @Test
    @DisplayName("Nguồn đối soát: hỏi payOS các link còn treo, chỉ liệt kê khoản thu trong kỳ, đánh dấu thiếu webhook")
    void nguonDoiSoat() {
        String ma2 = "NAP_" + UUID.fromString("00000000-0000-0000-0000-000000000002");
        String ma3 = "NAP_" + UUID.fromString("00000000-0000-0000-0000-000000000003");
        KetQuaPhienThanhToan p1 = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        KetQuaPhienThanhToan p2 = adapter.taoHoacTraCuuPhienThanhToan(yeuCau(ma2, 20_000));
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(ma3, 30_000));
        // p1 thu qua webhook trong kỳ; p2 đã thu ở payOS nhưng mất webhook; p3 vẫn chờ.
        adapter.xacMinhNguonVaTraCuuKhoanThu(webhook(payos.webhookDaThu(
                payos.linkTheoOrderCode(kho.timTheoMaYeuCau(MA).orElseThrow().orderCode()), 50_000,
                "2026-12-20 10:02:00")));
        payos.datTrangThai(p2.maPhienCong(), "PAID", "2026-12-20T10:04:00+07:00");

        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(T0, T0.plusSeconds(3600));

        assertThat(nguon.trangThaiNguon()).isEqualTo(TrangThaiNguonDoiSoat.SAN_SANG);
        assertThat(nguon.laMoPhong()).isFalse();
        assertThat(nguon.maNhaCungCap()).isEqualTo("payos");
        assertThat(nguon.tongSoKhoanThuThanhCong()).isEqualTo(2);
        assertThat(nguon.tongSoTienVnd()).isEqualByComparingTo("70000");
        assertThat(nguon.danhSachKhoanThu()).extracting(k -> k.maThuTienCong(), k -> k.daGuiCallback())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("PAYOS_" + p1.maPhienCong(), true),
                        org.assertj.core.groups.Tuple.tuple("PAYOS_" + p2.maPhienCong(), false));
        assertThat(adapter.layNguonThuTienDocLapTheoKy(T0.plusSeconds(3600), T0.plusSeconds(7200))
                .danhSachKhoanThu()).isEmpty();
    }

    @Test
    @DisplayName("payOS lỗi khi đối soát: nguồn báo lỗi kết nối, không kết luận; tạo link báo tạm gián đoạn")
    void payosLoi() {
        adapter.taoHoacTraCuuPhienThanhToan(yeuCau(MA, 50_000));
        payos.datHttpLoi(503);

        assertThat(adapter.layNguonThuTienDocLapTheoKy(T0, T0.plusSeconds(3600)).trangThaiNguon())
                .isEqualTo(TrangThaiNguonDoiSoat.LOI_KET_NOI_CONG);
        String ma2 = "NAP_" + UUID.fromString("00000000-0000-0000-0000-000000000002");
        assertThatThrownBy(() -> adapter.taoHoacTraCuuPhienThanhToan(yeuCau(ma2, 20_000)))
                .isInstanceOf(CongThanhToanKhongKhaDungException.class)
                .extracting(e -> ((CongThanhToanKhongKhaDungException) e).getMaLoi())
                .isEqualTo(CongThanhToanKhongKhaDungException.MA_LOI_TAM_GIAN_DOAN);
    }
}
