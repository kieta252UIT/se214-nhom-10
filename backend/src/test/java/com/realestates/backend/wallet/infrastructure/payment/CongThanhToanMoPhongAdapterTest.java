package com.realestates.backend.wallet.infrastructure.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.QuyTacChuKyCallbackHmacSha256;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class CongThanhToanMoPhongAdapterTest {

    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant HAN_5_PHUT = T0.plusSeconds(300);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private CongThanhToanProperties properties;
    private CongThanhToanMoPhongAdapter adapter;
    private XuatNguonDoiSoatDocLapAdapter exporter;

    @BeforeEach
    void setUp() {
        properties = new CongThanhToanProperties();
        properties.setMode("mo_phong");
        properties.setProviderCode("cong_mo_phong_se214");
        properties.setWebhookSecret(String.join("-", "mo", "phong", "kiem", "thu", "local"));
        properties.setSimulatorBaseUrl("https://localhost/mo-phong-cong-thanh-toan");

        adapter = new CongThanhToanMoPhongAdapter(properties, Clock.fixed(T0, ZoneOffset.UTC));
        exporter = new XuatNguonDoiSoatDocLapAdapter();
    }

    private YeuCauTaoPhienThanhToan taoYeuCauMau(String maYeuCau, String maYDinh, String soTien) {
        return new YeuCauTaoPhienThanhToan(
                maYeuCau,
                maYDinh,
                UUID.randomUUID(),
                new BigDecimal(soTien),
                "VND",
                T0,
                HAN_5_PHUT,
                "Nạp ví thử nghiệm S3-02",
                "https://localhost/vi-tien/ket-qua"
        );
    }

    @Test
    @DisplayName("S3-02 / OPEN-01: Cổng mô phỏng gắn rõ nhãn [MÔ PHỎNG] và tạo phiên lũy đẳng theo mã ý định")
    void ganNhanMoPhongVaTaoPhienLuyDang() {
        ThongTinNhaCungCapCong info = adapter.thongTinNhaCungCap();
        assertTrue(info.laMoPhong());
        assertEquals(CheDoCongThanhToan.MO_PHONG, info.cheDo());
        assertEquals("[MÔ PHỎNG]", info.nhanMoPhong());
        assertTrue(info.tenHienThi().contains("[MÔ PHỎNG]"));
        assertTrue(info.ghiChuTrangThaiOpen01().contains("OPEN-01"));

        YeuCauTaoPhienThanhToan req = taoYeuCauMau("NAP-001", "INTENT-001", "200000");
        KetQuaPhienThanhToan lan1 = adapter.taoHoacTraCuuPhienThanhToan(req);
        KetQuaPhienThanhToan lan2 = adapter.taoHoacTraCuuPhienThanhToan(req);

        assertTrue(lan1.laMoPhong());
        assertTrue(lan1.nhanHienThi().contains("[MÔ PHỎNG]"));
        assertTrue(lan1.urlThanhToan().contains("moPhong=true"));
        assertFalse(lan1.phatLaiPhienCu());

        assertTrue(lan2.phatLaiPhienCu());
        assertEquals(lan1.maPhienCong(), lan2.maPhienCong());
    }

    @Test
    @DisplayName("S3-02 / UC-10: Mô phỏng lỗi tạo phiên tạm thời không làm hỏng trạng thái thử lại cùng mã ý định")
    void moPhongLoiTaoPhienTamThoi() {
        YeuCauTaoPhienThanhToan req = taoYeuCauMau("NAP-ERR-01", "INTENT-ERR-01", "100000");
        adapter.datLoiTaoPhienTamThoi(true);

        CongThanhToanKhongKhaDungException ex = assertThrows(
                CongThanhToanKhongKhaDungException.class,
                () -> adapter.taoHoacTraCuuPhienThanhToan(req)
        );
        assertEquals(CongThanhToanKhongKhaDungException.MA_LOI_TAM_GIAN_DOAN, ex.getMaLoi());
        assertTrue(ex.getMessage().contains("[MÔ PHỎNG]"));

        adapter.datLoiTaoPhienTamThoi(false);
        KetQuaPhienThanhToan phien = adapter.taoHoacTraCuuPhienThanhToan(req);
        assertFalse(phien.phatLaiPhienCu());
    }

    @Test
    @DisplayName("S3-02 / AC-11.2 / AC-11.3: Kiểm chứng đầy đủ 12 kịch bản callback giả lập (đúng hạn, muộn, quá hạn, trùng, sai chữ ký/mã/tiền/VND, thất bại, hủy, redirect/client)")
    void kiemChungDayDu12KichBanCallbackGiaLap() {
        // 1. Đúng hạn
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-DUNG-HAN", "INT-1", "100000"));
        ThongBaoCallbackTho cbDungHan = adapter.taoCallbackGiaLap("NAP-DUNG-HAN", KichBanGiaLapCallback.DUNG_HAN);
        KetQuaXacMinhCallback kqDungHan = adapter.xacMinhNguonVaTraCuuKhoanThu(cbDungHan);
        assertTrue(kqDungHan.hopLe());
        assertTrue(kqDungHan.bangChung().laMoPhong());
        assertEquals("[MÔ PHỎNG]", kqDungHan.bangChung().nhanMoPhong());
        assertFalse(DoiChieuKhoanThuNapVi.xetQuaHanTheoThoiDiemCong(
                kqDungHan.bangChung().thoiDiemThanhToanTaiCong(), HAN_5_PHUT));

        // 2. Thanh toán trong hạn nhưng callback đến muộn (AC-11.3 -> KHÔNG đánh dấu quá hạn)
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-CB-MUON", "INT-2", "150000"));
        ThongBaoCallbackTho cbMuon = adapter.taoCallbackGiaLap(
                "NAP-CB-MUON", KichBanGiaLapCallback.THANH_TOAN_TRONG_HAN_CALLBACK_MUON);
        KetQuaXacMinhCallback kqCbMuon = adapter.xacMinhNguonVaTraCuuKhoanThu(cbMuon);
        assertTrue(kqCbMuon.hopLe());
        assertTrue(cbMuon.thoiDiemTiepNhan().isAfter(HAN_5_PHUT));
        assertFalse(DoiChieuKhoanThuNapVi.xetQuaHanTheoThoiDiemCong(
                kqCbMuon.bangChung().thoiDiemThanhToanTaiCong(), HAN_5_PHUT));

        // 3. Thanh toán thực sự quá hạn 5 phút tại cổng (AC-11.3 -> CÓ đánh dấu quá hạn nhưng vẫn xác minh hợp lệ)
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-QUA-HAN", "INT-3", "200000"));
        ThongBaoCallbackTho cbQuaHan = adapter.taoCallbackGiaLap("NAP-QUA-HAN", KichBanGiaLapCallback.THANH_TOAN_QUA_HAN);
        KetQuaXacMinhCallback kqQuaHan = adapter.xacMinhNguonVaTraCuuKhoanThu(cbQuaHan);
        assertTrue(kqQuaHan.hopLe());
        assertTrue(DoiChieuKhoanThuNapVi.xetQuaHanTheoThoiDiemCong(
                kqQuaHan.bangChung().thoiDiemThanhToanTaiCong(), HAN_5_PHUT));

        // 4. Trùng lặp cùng mã thu tiền (AC-11.2)
        ThongBaoCallbackTho cbTrung = adapter.taoCallbackGiaLap("NAP-DUNG-HAN", KichBanGiaLapCallback.TRUNG_LAP);
        KetQuaXacMinhCallback kqTrung = adapter.xacMinhNguonVaTraCuuKhoanThu(cbTrung);
        assertTrue(kqTrung.hopLe());
        assertEquals(kqDungHan.bangChung().maThuTienCong(), kqTrung.bangChung().maThuTienCong());

        DoiChieuKhoanThuNapVi.KetQuaDoiChieuKhoanThu doiChieuLap = DoiChieuKhoanThuNapVi.doiChieu(
                new DoiChieuKhoanThuNapVi.ThongTinYeuCauNapCanDoiChieu(
                        "NAP-DUNG-HAN", new BigDecimal("100000"), HAN_5_PHUT,
                        "thanh_cong", kqDungHan.bangChung().maThuTienCong()
                ),
                kqTrung.toBangChungDoiChieu()
        );
        assertEquals(DoiChieuKhoanThuNapVi.HanhDongXuLyKhoanThu.DA_GHI_NHAN_BO_QUA_LAP, doiChieuLap.hanhDong());

        // 5. Sai chữ ký (AC-11.2)
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-BAD", "INT-4", "300000"));
        KetQuaXacMinhCallback kqSaiChuKy = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.SAI_CHU_KY));
        assertFalse(kqSaiChuKy.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE, kqSaiChuKy.maLoi());

        // 6. Sai mã yêu cầu nạp (AC-11.2)
        KetQuaXacMinhCallback kqSaiMa = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.SAI_MA_YEU_CAU));
        assertFalse(kqSaiMa.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP, kqSaiMa.maLoi());

        // 7. Sai số tiền (AC-11.2)
        KetQuaXacMinhCallback kqSaiTien = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.SAI_SO_TIEN));
        assertFalse(kqSaiTien.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN, kqSaiTien.maLoi());

        // 8. Sai đơn vị tiền tệ != VND (AC-11.2)
        KetQuaXacMinhCallback kqSaiVnd = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.SAI_DON_VI_TIEN_TE));
        assertFalse(kqSaiVnd.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.SAI_DON_VI_TIEN_TE, kqSaiVnd.maLoi());

        // 9. Thất bại & 10. Đã hủy (hợp lệ chữ ký, KHÔNG ghi khoản thu thành công vào sổ đối soát)
        KetQuaXacMinhCallback kqThatBai = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.THAT_BAI));
        assertTrue(kqThatBai.hopLe());
        assertEquals(TrangThaiKetQuaCong.THAT_BAI, kqThatBai.bangChung().trangThaiTaiCong());

        KetQuaXacMinhCallback kqDaHuy = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.DA_HUY));
        assertTrue(kqDaHuy.hopLe());
        assertEquals(TrangThaiKetQuaCong.DA_HUY, kqDaHuy.bangChung().trangThaiTaiCong());
        assertTrue(adapter.traCuuBangChungThuTien("NAP-BAD", null).isEmpty());

        // 11. Nguồn Redirect URL & 12. Nguồn Client tự khai -> BẮT BUỘC từ chối ngay kể cả khi có chữ ký đúng!
        KetQuaXacMinhCallback kqRedirect = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.NGUON_REDIRECT_URL));
        assertFalse(kqRedirect.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY, kqRedirect.maLoi());

        KetQuaXacMinhCallback kqClient = adapter.xacMinhNguonVaTraCuuKhoanThu(
                adapter.taoCallbackGiaLap("NAP-BAD", KichBanGiaLapCallback.NGUON_CLIENT_TU_KHAI));
        assertFalse(kqClient.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY, kqClient.maLoi());
    }

    @Test
    @DisplayName("AC-11.2: Từ chối webhook có chữ ký đúng nhưng mã thu tiền không tồn tại trên sổ cổng (chống webhook ma)")
    void tuChoiWebhookMaKhongTonTaiTrenSoCong() {
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-GHOST", "INT-GHOST", "100000"));
        String rawPayload = """
                {
                  "maYeuCauNap": "NAP-GHOST",
                  "maThuTienCong": "MA_THU_KHONG_TON_TAI",
                  "soTienVnd": "100000",
                  "donViTienTe": "VND",
                  "trangThai": "thanh_cong",
                  "thoiDiemThanhToanTaiCong": "2026-12-01T10:01:00Z"
                }
                """;
        long ts = T0.plusSeconds(65).getEpochSecond();
        String sig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(properties.getWebhookSecret(), ts, rawPayload);

        KetQuaXacMinhCallback res = adapter.xacMinhNguonVaTraCuuKhoanThu(
                ThongBaoCallbackTho.tuWebhookHttp(rawPayload, sig, String.valueOf(ts), "EVT-GHOST", "cong_mo_phong_se214", T0.plusSeconds(70))
        );
        assertFalse(res.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.KHONG_TIM_THAY_BANG_CHUNG_CONG, res.maLoi());
    }

    @Test
    @DisplayName("S3-02 / AC-13.1 / AC-13.2: Xuất nguồn đối soát độc lập theo kỳ [tuLuc, denLuc) Asia/Ho_Chi_Minh, phát hiện mất callback, xuất JSON/CSV có [MÔ PHỎNG] và hỗ trợ thiếu nguồn")
    void xuatNguonDoiSoatDocLapJsonCsvVaThieuNguon() throws Exception {
        ZoneId vnZone = ZoneId.of("Asia/Ho_Chi_Minh");
        Instant dauNgayVn = LocalDate.of(2026, 12, 1).atStartOfDay(vnZone).toInstant();
        Instant dauNgaySauVn = LocalDate.of(2026, 12, 2).atStartOfDay(vnZone).toInstant();

        // Giao dịch 1: đúng biên bắt đầu kỳ [dauNgayVn -> ĐƯỢC tính]
        adapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R1", "INT-R1", UUID.randomUUID(), new BigDecimal("100000"), "VND",
                dauNgayVn.minusSeconds(60), dauNgayVn.plusSeconds(240), "R1", null
        ));
        ThongBaoCallbackTho cb1 = adapter.taoCallbackGiaLap("NAP-R1", KichBanGiaLapCallback.DUNG_HAN,
                new TuyChonGiaLapCallback(dauNgayVn, dauNgayVn.plusSeconds(1), "COL-R1", null, null, null, null, null));
        assertTrue(adapter.xacMinhNguonVaTraCuuKhoanThu(cb1).hopLe());

        // Giao dịch 2: cổng đã thu nhưng MẤT CALLBACK (AC-13.2: có trên nguồn cổng với daGuiCallback=false)
        adapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R2", "INT-R2", UUID.randomUUID(), new BigDecimal("250000"), "VND",
                dauNgayVn.plusSeconds(3600), dauNgayVn.plusSeconds(3900), "R2", null
        ));
        BangChungThuTienCong matCallback = adapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-R2", dauNgayVn.plusSeconds(3650), "Sự cố mạng, không gửi được webhook"
        );
        Optional<BangChungThuTienCong> traCuu = adapter.traCuuBangChungThuTien("NAP-R2", null);
        assertTrue(traCuu.isPresent());
        assertEquals(matCallback.maThuTienCong(), traCuu.get().maThuTienCong());

        // Giao dịch 3: đúng biên kết thúc kỳ (dauNgaySauVn -> KHÔNG tính vì nửa mở [tuLuc, denLuc))
        adapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R3", "INT-R3", UUID.randomUUID(), new BigDecimal("500000"), "VND",
                dauNgaySauVn.minusSeconds(60), dauNgaySauVn.plusSeconds(240), "R3", null
        ));
        adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-R3", dauNgaySauVn, "Thu đúng 00:00 ngày hôm sau");

        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(dauNgayVn, dauNgaySauVn);
        assertFalse(nguon.laThieuNguonHoacLoi());
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, nguon.trangThaiNguon());
        assertTrue(nguon.laMoPhong());
        assertTrue(nguon.tenNguon().contains("[MÔ PHỎNG]"));
        assertEquals(2, nguon.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("350000").compareTo(nguon.tongSoTienVnd()));
        assertEquals(64, nguon.checksumSha256().length());
        assertEquals("NAP-R1", nguon.danhSachKhoanThu().get(0).maYeuCauNap());
        assertTrue(nguon.danhSachKhoanThu().get(0).daGuiCallback());
        assertEquals("NAP-R2", nguon.danhSachKhoanThu().get(1).maYeuCauNap());
        assertFalse(nguon.danhSachKhoanThu().get(1).daGuiCallback());

        // Kiểm tra xuất JSON & CSV độc lập
        String json = exporter.xuatJson(nguon);
        JsonNode jsonNode = OBJECT_MAPPER.readTree(json);
        assertTrue(jsonNode.get("laMoPhong").asBoolean());
        assertEquals("[MÔ PHỎNG]", jsonNode.get("nhanMoPhong").asString());
        assertEquals("san_sang", jsonNode.get("trangThaiNguon").asString());
        assertEquals("350000", jsonNode.get("tongSoTienVnd").asString());
        assertEquals(2, jsonNode.get("danhSachKhoanThu").size());

        String csv = exporter.xuatCsv(nguon);
        assertTrue(csv.contains("# nhan_mo_phong: [MÔ PHỎNG]"));
        assertTrue(csv.contains("# checksum_sha256: " + nguon.checksumSha256()));
        assertTrue(csv.contains("NAP-R1"));
        assertTrue(csv.contains("NAP-R2"));
        assertFalse(csv.contains("NAP-R3"));

        // Kiểm tra kịch bản thiếu nguồn cổng (AC-13.2: không được báo khớp)
        adapter.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.THIEU_NGUON, "Cổng tạm mất bảng kê ngày 01/12");
        NguonDoiSoatDocLap nguonThieu = adapter.layNguonThuTienDocLapTheoKy(dauNgayVn, dauNgaySauVn);
        assertTrue(nguonThieu.laThieuNguonHoacLoi());
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, nguonThieu.trangThaiNguon());
        assertTrue(nguonThieu.danhSachKhoanThu().isEmpty());
        assertTrue(exporter.xuatCsv(nguonThieu).contains("# trang_thai_nguon: thieu_nguon"));
    }

    @Test
    @DisplayName("OPEN-01 Fail-closed: Khi tắt mô phỏng mà chưa có cổng thật, hệ thống nạp CongThanhToanChuaCauHinhAdapter")
    void kiemTraSpringWiringVaFailClosedOpen01() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(
                        CongThanhToanProperties.class,
                        CongThanhToanMoPhongAdapter.class,
                        CongThanhToanFallbackConfig.class,
                        XuatNguonDoiSoatDocLapAdapter.class
                );

        // Mặc định (mode=mo_phong) -> nạp CongThanhToanMoPhongAdapter
        runner.run(ctx -> {
            assertTrue(ctx.containsBean("congThanhToanMoPhongAdapter"));
            CongThanhToanPort port = ctx.getBean(CongThanhToanPort.class);
            assertInstanceOf(CongThanhToanMoPhongAdapter.class, port);
            assertTrue(port.thongTinNhaCungCap().laMoPhong());
        });

        // Khi app.payment.mode=unconfigured -> fail-closed với CongThanhToanChuaCauHinhAdapter
        runner.withPropertyValues("app.payment.mode=unconfigured").run(ctx -> {
            CongThanhToanPort port = ctx.getBean(CongThanhToanPort.class);
            assertInstanceOf(CongThanhToanChuaCauHinhAdapter.class, port);
            assertFalse(port.thongTinNhaCungCap().laMoPhong());

            assertThrows(CongThanhToanKhongKhaDungException.class,
                    () -> port.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-U1", "INT-U1", "100000")));

            NguonDoiSoatDocLap recon = port.layNguonThuTienDocLapTheoKy(T0, T0.plusSeconds(86400));
            assertTrue(recon.laThieuNguonHoacLoi());
            assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, recon.trangThaiNguon());
        });
    }

    @Test
    @DisplayName("Đa luồng: 8 luồng gọi tạo phiên & xác minh callback trùng lặp cùng lúc giữ đúng 1 phiên và 1 bản ghi đối soát")
    void daLuongTaoPhienVaCallbackTrungLapNhatQuan() throws Exception {
        YeuCauTaoPhienThanhToan req = taoYeuCauMau("NAP-CONC-1", "INT-CONC-1", "500000");
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<KetQuaPhienThanhToan>> sessionFutures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                sessionFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return adapter.taoHoacTraCuuPhienThanhToan(req);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            String firstSessionId = sessionFutures.getFirst().get(5, TimeUnit.SECONDS).maPhienCong();
            for (Future<KetQuaPhienThanhToan> f : sessionFutures) {
                assertEquals(firstSessionId, f.get(5, TimeUnit.SECONDS).maPhienCong());
            }

            // Phát 8 callback lặp đồng thời
            ThongBaoCallbackTho cbFirst = adapter.taoCallbackGiaLap("NAP-CONC-1", KichBanGiaLapCallback.DUNG_HAN);
            CountDownLatch cbReady = new CountDownLatch(threads);
            CountDownLatch cbStart = new CountDownLatch(1);
            List<Future<KetQuaXacMinhCallback>> cbFutures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                cbFutures.add(pool.submit(() -> {
                    cbReady.countDown();
                    cbStart.await(5, TimeUnit.SECONDS);
                    return adapter.xacMinhNguonVaTraCuuKhoanThu(cbFirst);
                }));
            }
            assertTrue(cbReady.await(5, TimeUnit.SECONDS));
            cbStart.countDown();

            String maThu = cbFutures.getFirst().get(5, TimeUnit.SECONDS).bangChung().maThuTienCong();
            for (Future<KetQuaXacMinhCallback> f : cbFutures) {
                KetQuaXacMinhCallback kq = f.get(5, TimeUnit.SECONDS);
                assertTrue(kq.hopLe());
                assertEquals(maThu, kq.bangChung().maThuTienCong());
            }
        }

        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(T0.minusSeconds(60), T0.plusSeconds(3600));
        assertEquals(1, nguon.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("500000").compareTo(nguon.tongSoTienVnd()));
    }

    @Test
    @DisplayName("ADR-0005 / ADR-0015 / SDD-30: Tầng Domain thanh toán (wallet.domain.payment) thuần Java, không phụ thuộc Spring/JPA/Jackson/Servlet")
    void kiemTraDoThuanTangDomainPayment() throws IOException {
        Path domainPaymentDir = Path.of(
                "src", "main", "java", "com", "realestates", "backend", "wallet", "domain", "payment"
        );
        assertTrue(Files.isDirectory(domainPaymentDir), "Thư mục wallet/domain/payment phải tồn tại");

        List<String> forbiddenImports = List.of(
                "org.springframework.",
                "jakarta.persistence.",
                "jakarta.servlet.",
                "org.hibernate.",
                "tools.jackson.",
                "com.fasterxml.jackson."
        );

        try (Stream<Path> files = Files.list(domainPaymentDir)) {
            List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty(), "Phải có các lớp thuần miền trong wallet.domain.payment");
            for (Path file : javaFiles) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String forbidden : forbiddenImports) {
                    assertFalse(
                            content.contains("import " + forbidden),
                            "Lớp thuần miền " + file.getFileName() + " không được import " + forbidden
                    );
                }
            }
        }
    }
}
