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
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class CongThanhToanMoPhongAdapterTest {

    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant HAN_5_PHUT = T0.plusSeconds(300);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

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
        properties.setSimulatorStorePath(tempDir.resolve("sim-store.json").toString());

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
        Instant mocChot = dauNgaySauVn.plusSeconds(7200);
        CongThanhToanMoPhongAdapter reconAdapter = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(mocChot, ZoneOffset.UTC));
        reconAdapter.xoaDuLieuMoPhong();
        reconAdapter.xacNhanDuLieuDayDuTuMoc(dauNgayVn);

        reconAdapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R1", "INT-R1", UUID.randomUUID(), new BigDecimal("100000"), "VND",
                dauNgayVn.minusSeconds(60), dauNgayVn.plusSeconds(240), "R1", null
        ));
        ThongBaoCallbackTho cb1 = reconAdapter.taoCallbackGiaLap("NAP-R1", KichBanGiaLapCallback.DUNG_HAN,
                new TuyChonGiaLapCallback(dauNgayVn, dauNgayVn.plusSeconds(1), "COL-R1", null, null, null, null, null));
        assertTrue(reconAdapter.xacMinhNguonVaTraCuuKhoanThu(cb1).hopLe());

        // Giao dịch 2: cổng đã thu nhưng MẤT CALLBACK (AC-13.2: có trên nguồn cổng với daGuiCallback=false)
        reconAdapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R2", "INT-R2", UUID.randomUUID(), new BigDecimal("250000"), "VND",
                dauNgayVn.plusSeconds(3600), dauNgayVn.plusSeconds(3900), "R2", null
        ));
        BangChungThuTienCong matCallback = reconAdapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-R2", dauNgayVn.plusSeconds(3650), "Sự cố mạng, không gửi được webhook"
        );
        Optional<BangChungThuTienCong> traCuu = reconAdapter.traCuuBangChungThuTien("NAP-R2", null);
        assertTrue(traCuu.isPresent());
        assertEquals(matCallback.maThuTienCong(), traCuu.get().maThuTienCong());

        // Giao dịch 3: đúng biên kết thúc kỳ (dauNgaySauVn -> KHÔNG tính vì nửa mở [tuLuc, denLuc))
        reconAdapter.taoHoacTraCuuPhienThanhToan(new YeuCauTaoPhienThanhToan(
                "NAP-R3", "INT-R3", UUID.randomUUID(), new BigDecimal("500000"), "VND",
                dauNgaySauVn.minusSeconds(60), dauNgaySauVn.plusSeconds(240), "R3", null
        ));
        reconAdapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-R3", dauNgaySauVn, "Thu đúng 00:00 ngày hôm sau");

        NguonDoiSoatDocLap nguon = reconAdapter.layNguonThuTienDocLapTheoKy(dauNgayVn, dauNgaySauVn);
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

        // Kiểm tra xuất JSON & CSV (RFC-4180) độc lập
        String json = exporter.xuatJson(nguon);
        JsonNode jsonNode = OBJECT_MAPPER.readTree(json);
        assertTrue(jsonNode.get("laMoPhong").asBoolean());
        assertEquals("[MÔ PHỎNG]", jsonNode.get("nhanMoPhong").asString());
        assertEquals("san_sang", jsonNode.get("trangThaiNguon").asString());
        assertEquals("350000", jsonNode.get("tongSoTienVnd").asString());
        assertEquals(2, jsonNode.get("danhSachKhoanThu").size());

        String csv = exporter.xuatCsv(nguon);
        assertTrue(csv.startsWith("ma_thu_tien_cong,ma_yeu_cau_nap,"));
        assertTrue(csv.contains("\r\n"));
        assertTrue(csv.contains("[MÔ PHỎNG]"));
        assertTrue(csv.contains("NAP-R1"));
        assertTrue(csv.contains("NAP-R2"));
        assertFalse(csv.contains("NAP-R3"));

        // Kiểm tra kịch bản thiếu nguồn cổng (AC-13.2: không được báo khớp)
        reconAdapter.datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat.THIEU_NGUON, "Cổng tạm mất bảng kê ngày 01/12");
        NguonDoiSoatDocLap nguonThieu = reconAdapter.layNguonThuTienDocLapTheoKy(dauNgayVn, dauNgaySauVn);
        assertTrue(nguonThieu.laThieuNguonHoacLoi());
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, nguonThieu.trangThaiNguon());
        assertTrue(nguonThieu.danhSachKhoanThu().isEmpty());
        assertEquals("thieu_nguon", OBJECT_MAPPER.readTree(exporter.xuatJson(nguonThieu)).get("trangThaiNguon").asString());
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

        adapter.xacNhanDuLieuDayDuTuMoc(T0.minusSeconds(60));
        CongThanhToanMoPhongAdapter adapterSauThanhToan = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(T0.plusSeconds(120), ZoneOffset.UTC));
        NguonDoiSoatDocLap nguon = adapterSauThanhToan.layNguonThuTienDocLapTheoKy(T0.minusSeconds(60), T0.plusSeconds(3600));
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

    @Test
    @DisplayName("Review #1 (Major): Khôi phục sổ thu độc lập sau khi khởi tạo lại adapter và trả THIEU_NGUON khi chưa có dữ liệu xác nhận")
    void khoiPhucSoThuDocLapQuaRestartVaTraThieuNguonKhiChuaXacNhan() throws IOException {
        CongThanhToanProperties freshProps = new CongThanhToanProperties();
        freshProps.setMode("mo_phong");
        freshProps.setProviderCode("cong_mo_phong_se214");
        freshProps.setWebhookSecret(properties.getWebhookSecret());
        freshProps.setSimulatorStorePath(tempDir.resolve("restart-store.json").toString());

        Instant tuLuc = T0.minusSeconds(3600);
        Instant denLuc = T0.plusSeconds(3600);

        // Chưa từng ghi hoặc xác nhận dữ liệu -> bắt buộc trả THIEU_NGUON (không báo khớp rỗng)
        CongThanhToanMoPhongAdapter freshAdapter = new CongThanhToanMoPhongAdapter(
                freshProps, Clock.fixed(T0, ZoneOffset.UTC));
        NguonDoiSoatDocLap chuaXacNhan = freshAdapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, chuaXacNhan.trangThaiNguon());
        assertTrue(chuaXacNhan.laThieuNguonHoacLoi());

        // Ghi một khoản thu chưa gửi callback rồi tạo instance adapter mới với cùng cấu hình
        freshAdapter.xacNhanDuLieuDayDuTuMoc(tuLuc);
        freshAdapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-PERSIST-1", "INT-PERSIST-1", "300000"));
        BangChungThuTienCong expected = freshAdapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-PERSIST-1", T0.minusSeconds(60), "Mất webhook trước restart");

        CongThanhToanMoPhongAdapter restartedAdapter = new CongThanhToanMoPhongAdapter(
                freshProps, Clock.fixed(T0, ZoneOffset.UTC));
        Optional<BangChungThuTienCong> traCuuSauRestart = restartedAdapter.traCuuBangChungThuTien("NAP-PERSIST-1", null);
        assertTrue(traCuuSauRestart.isPresent(), "Phải khôi phục được khoản thu sau khi khởi tạo lại adapter");
        assertEquals(expected.maThuTienCong(), traCuuSauRestart.get().maThuTienCong());
        assertEquals(0, new BigDecimal("300000").compareTo(traCuuSauRestart.get().soTienVnd()));

        NguonDoiSoatDocLap sauRestart = restartedAdapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, sauRestart.trangThaiNguon());
        assertEquals(1, sauRestart.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("300000").compareTo(sauRestart.tongSoTienVnd()));
        assertEquals("NAP-PERSIST-1", sauRestart.danhSachKhoanThu().getFirst().maYeuCauNap());

        // Nếu tệp sổ bị hỏng -> trả THIEU_NGUON thay vì báo khớp rỗng
        Files.writeString(freshProps.resolveSimulatorStorePath(), "{invalid-json", StandardCharsets.UTF_8);
        CongThanhToanMoPhongAdapter corruptedAdapter = new CongThanhToanMoPhongAdapter(
                freshProps, Clock.fixed(T0, ZoneOffset.UTC));
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON,
                corruptedAdapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());
    }

    @Test
    @DisplayName("Review #2 (Minor): Chặn trùng mã thu tùy chỉnh giữa hai yêu cầu khác nhau nhưng giữ lũy đẳng khi phát lại cùng yêu cầu")
    void chanTrungMaThuTuyChinhKhacYeuCauVaGiuLuyDangCungYeuCau() {
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-OWN-1", "INT-OWN-1", "100000"));
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-OWN-2", "INT-OWN-2", "200000"));

        TuyChonGiaLapCallback tuyChonTrungMa = new TuyChonGiaLapCallback(
                T0.minusSeconds(30), T0.minusSeconds(25), "COL-CUSTOM-DUP", null, null, null, null, null);
        ThongBaoCallbackTho cb1 = adapter.taoCallbackGiaLap("NAP-OWN-1", KichBanGiaLapCallback.DUNG_HAN, tuyChonTrungMa);
        assertTrue(adapter.xacMinhNguonVaTraCuuKhoanThu(cb1).hopLe());

        // Phát lại cùng yêu cầu NAP-OWN-1 (lũy đẳng) -> giữ nguyên bản ghi cũ
        ThongBaoCallbackTho cb1Replay = adapter.taoCallbackGiaLap("NAP-OWN-1", KichBanGiaLapCallback.TRUNG_LAP, tuyChonTrungMa);
        KetQuaXacMinhCallback kqReplay = adapter.xacMinhNguonVaTraCuuKhoanThu(cb1Replay);
        assertTrue(kqReplay.hopLe());
        assertEquals("COL-CUSTOM-DUP", kqReplay.bangChung().maThuTienCong());

        // Yêu cầu khác NAP-OWN-2 dùng cùng mã thu COL-CUSTOM-DUP -> bị chặn xung đột, không ghi đè NAP-OWN-1
        assertThrows(IllegalStateException.class, () ->
                adapter.taoCallbackGiaLap("NAP-OWN-2", KichBanGiaLapCallback.DUNG_HAN, tuyChonTrungMa));

        Optional<BangChungThuTienCong> traCuu1 = adapter.traCuuBangChungThuTien("NAP-OWN-1", "COL-CUSTOM-DUP");
        assertTrue(traCuu1.isPresent());
        assertEquals("NAP-OWN-1", traCuu1.get().maYeuCauNap());
        assertTrue(adapter.traCuuBangChungThuTien("NAP-OWN-2", null).isEmpty());

        adapter.xacNhanDuLieuDayDuTuMoc(T0.minusSeconds(300));
        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(T0.minusSeconds(300), T0.plusSeconds(300));
        assertEquals(1, nguon.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("100000").compareTo(nguon.tongSoTienVnd()));
        assertEquals("NAP-OWN-1", nguon.danhSachKhoanThu().getFirst().maYeuCauNap());
    }

    @Test
    @DisplayName("Review #4 (Minor): Ảnh chụp đối soát tại mocChot loại trừ khoản thu phát sinh sau mocChot trong cùng kỳ")
    void anhChupDoiSoatLoaiTruKhoanThuSauMocChot() {
        Instant tuLuc = T0.minusSeconds(1800);
        Instant denLuc = T0.plusSeconds(1800);
        Instant mocChot = T0; // Đồng hồ cố định tại T0
        adapter.xacNhanDuLieuDayDuTuMoc(tuLuc);

        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-MC-TRUOC", "INT-MC-1", "120000"));
        adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-MC-TRUOC", mocChot.minusSeconds(10), "Thu trước mốc chốt");

        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-MC-SAU", "INT-MC-2", "300000"));
        adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-MC-SAU", mocChot.plusSeconds(30), "Thu sau mốc chốt 30s");

        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(mocChot, nguon.mocChot());
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, nguon.trangThaiNguon());
        assertEquals(1, nguon.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("120000").compareTo(nguon.tongSoTienVnd()));
        assertEquals("NAP-MC-TRUOC", nguon.danhSachKhoanThu().getFirst().maYeuCauNap());
    }

    @Test
    @DisplayName("Review #5 (Minor): CSV tuân thủ RFC-4180 (bắt đầu bằng header 11 cột, dùng CRLF và escape dấu phẩy/ngoặc kép/xuống dòng)")
    void xuatCsvTuanThuRfc4180VaDocLaiDungCauTruc() {
        adapter.xacNhanDuLieuDayDuTuMoc(T0.minusSeconds(300));
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-CSV-1", "INT-CSV-1", "150000"));
        String ghiChuDacBiet = "Ghi chú có dấu phẩy, \"ngoặc kép\" và\nxuống dòng\r\nnhiều dòng";
        adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-CSV-1", T0.minusSeconds(10), ghiChuDacBiet);

        adapter.xacNhanDuLieuDayDuTuMoc(T0.minusSeconds(300));
        NguonDoiSoatDocLap nguon = adapter.layNguonThuTienDocLapTheoKy(T0.minusSeconds(300), T0.plusSeconds(300));
        String csv = exporter.xuatCsv(nguon);

        assertFalse(csv.startsWith("#"), "CSV không được bắt đầu bằng dòng metadata #");
        List<List<String>> rows = parseRfc4180Csv(csv);
        assertEquals(2, rows.size(), "Phải có đúng 1 dòng tiêu đề và 1 dòng dữ liệu");

        List<String> expectedHeaders = List.of(
                "ma_thu_tien_cong", "ma_yeu_cau_nap", "ma_phien_cong", "so_tien_vnd", "don_vi_tien_te",
                "trang_thai_tai_cong", "thoi_diem_thanh_toan_utc", "da_gui_callback", "la_mo_phong",
                "nhan_nguon", "ghi_chu"
        );
        assertEquals(expectedHeaders, rows.get(0));
        assertEquals(11, rows.get(1).size());
        assertEquals("NAP-CSV-1", rows.get(1).get(1));
        assertEquals("150000", rows.get(1).get(3));
        assertEquals("true", rows.get(1).get(8));
        assertTrue(rows.get(1).get(9).contains("[MÔ PHỎNG]"));
        assertTrue(rows.get(1).get(10).endsWith(ghiChuDacBiet));
    }

    private static List<List<String>> parseRfc4180Csv(String csv) {
        List<List<String>> records = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int i = 0;

        while (i < csv.length()) {
            char c = csv.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                        field.append('"');
                        i += 2;
                        continue;
                    }
                    inQuotes = false;
                    i++;
                    continue;
                }
                field.append(c);
                i++;
            } else {
                if (c == '"' && field.isEmpty()) {
                    inQuotes = true;
                    i++;
                } else if (c == ',') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                    i++;
                } else if (c == '\r') {
                    assertTrue(i + 1 < csv.length() && csv.charAt(i + 1) == '\n',
                            "RFC-4180 yêu cầu CRLF giữa các bản ghi");
                    currentRow.add(field.toString());
                    field.setLength(0);
                    records.add(List.copyOf(currentRow));
                    currentRow.clear();
                    i += 2;
                } else if (c == '\n') {
                    fail("Phát hiện LF đơn lẻ ngoài trường được trích dẫn; RFC-4180 yêu cầu CRLF");
                } else {
                    field.append(c);
                    i++;
                }
            }
        }
        assertFalse(inQuotes, "CSV kết thúc với dấu ngoặc kép chưa đóng");
        if (!field.isEmpty() || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            records.add(List.copyOf(currentRow));
        }
        return records;
    }

    @Test
    @DisplayName("Review3 #3 (Minor): Lỗi I/O ở bước thay tệp (độc lập hệ điều hành) không làm nhiễm RAM; retry và restart giữ đúng 1 khoản thu")
    void loiGhiTepKhongLamNhiemRamVaRetrySauKhoiPhucVanTraCuuDuocSauRestart() {
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-IO-1", "INT-IO-1", "200000"));

        // Chủ động gây IOException đúng một lần ở bước thay tệp sau khi đã đọc phiên thành công
        adapter.datLoiThayTepMotLanChoTest(true);
        assertThrows(IllegalStateException.class, () ->
                adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-IO-1", T0.plusSeconds(10), "Lần thử lỗi I/O"));

        // Retry cùng yêu cầu -> tự động hết lỗi một lần, lưu xuống tệp thành công
        BangChungThuTienCong retryResult = adapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-IO-1", T0.plusSeconds(10), "Lần retry thành công");
        assertNotNull(retryResult.maThuTienCong());

        // Khởi tạo lại adapter -> vẫn tra được đúng một khoản thu với mã đã trả
        CongThanhToanMoPhongAdapter restarted = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(T0.plusSeconds(20), ZoneOffset.UTC));
        Optional<BangChungThuTienCong> afterRestart = restarted.traCuuBangChungThuTien("NAP-IO-1", null);
        assertTrue(afterRestart.isPresent(), "Khoản thu phải còn sau khi restart");
        assertEquals(retryResult.maThuTienCong(), afterRestart.get().maThuTienCong());
    }

    @Test
    @DisplayName("Review2 #2 (Major): Mất sổ chứa A rồi phát sinh B trong cùng kỳ vẫn giữ THIEU_NGUON đến khi khôi phục hoặc xác nhận")
    void matSoVaPhatSinhKhoanBMoiVanGiuThieuNguonChoKyChuaADenKhiKhoiPhuc() throws IOException {
        CongThanhToanProperties props = new CongThanhToanProperties();
        props.setMode("mo_phong");
        props.setProviderCode("cong_mo_phong_se214");
        props.setWebhookSecret(properties.getWebhookSecret());
        Path storePath = tempDir.resolve("loss-history-store.json");
        props.setSimulatorStorePath(storePath.toString());

        Instant tuLuc = T0.minusSeconds(3600);
        Instant denLuc = T0.plusSeconds(3600);

        // Ghi khoản A trong kỳ [tuLuc, denLuc)
        CongThanhToanMoPhongAdapter adapter1 = new CongThanhToanMoPhongAdapter(
                props, Clock.fixed(T0.minusSeconds(1800), ZoneOffset.UTC));
        adapter1.xacNhanDuLieuDayDuTuMoc(tuLuc);
        adapter1.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-HIST-A", "INT-HIST-A", "100000"));
        adapter1.ghiNhanThuTienDocLapKhongGuiCallback("NAP-HIST-A", T0.minusSeconds(600), "Khoản A");

        // Chuyển tệp sổ ra ngoài (mô phỏng mất sổ) rồi khởi tạo lại adapter2
        Path backupPath = tempDir.resolve("loss-history-backup.json");
        Files.move(storePath, backupPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        CongThanhToanMoPhongAdapter adapter2 = new CongThanhToanMoPhongAdapter(
                props, Clock.fixed(T0, ZoneOffset.UTC));
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON,
                adapter2.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());

        // Phát sinh khoản B mới trong cùng kỳ -> kỳ chứa A và B VẪN phải giữ THIEU_NGUON
        adapter2.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-HIST-B", "INT-HIST-B", "200000"));
        adapter2.ghiNhanThuTienDocLapKhongGuiCallback("NAP-HIST-B", T0.plusSeconds(60), "Khoản B sau khi mất sổ");

        NguonDoiSoatDocLap sauKhiPhatSinhB = adapter2.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, sauKhiPhatSinhB.trangThaiNguon());
        assertTrue(sauKhiPhatSinhB.laThieuNguonHoacLoi());

        // Chỉ khi khôi phục tệp gốc hoặc xác nhận đủ dữ liệu từ đầu kỳ mới trở lại SAN_SANG
        adapter2.xacNhanDuLieuDayDuTuMoc(tuLuc);
        CongThanhToanMoPhongAdapter adapterSauMoc = new CongThanhToanMoPhongAdapter(
                props, Clock.fixed(T0.plusSeconds(120), ZoneOffset.UTC));
        NguonDoiSoatDocLap sauXacNhan = adapterSauMoc.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, sauXacNhan.trangThaiNguon());
        assertEquals(1, sauXacNhan.tongSoKhoanThuThanhCong());
    }

    @Test
    @DisplayName("Review2 #3 (Minor): Hai adapter mở cùng tệp trước khi có giao dịch không ghi đè khoản thu của nhau")
    void haiInstanceMoCungTepKhongGhiDeKhoanThuCuaNhau() {
        CongThanhToanProperties sharedProps = new CongThanhToanProperties();
        sharedProps.setMode("mo_phong");
        sharedProps.setProviderCode("cong_mo_phong_se214");
        sharedProps.setWebhookSecret(properties.getWebhookSecret());
        sharedProps.setSimulatorStorePath(tempDir.resolve("shared-multi-instance.json").toString());

        CongThanhToanMoPhongAdapter instance1 = new CongThanhToanMoPhongAdapter(
                sharedProps, Clock.fixed(T0, ZoneOffset.UTC));
        CongThanhToanMoPhongAdapter instance2 = new CongThanhToanMoPhongAdapter(
                sharedProps, Clock.fixed(T0, ZoneOffset.UTC));

        // Instance 1 ghi A, Instance 2 ghi B
        instance1.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-SH-A", "INT-SH-A", "100000"));
        BangChungThuTienCong chungA = instance1.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-SH-A", T0.plusSeconds(10), "Giao dịch A từ instance 1");

        instance2.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-SH-B", "INT-SH-B", "250000"));
        BangChungThuTienCong chungB = instance2.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-SH-B", T0.plusSeconds(20), "Giao dịch B từ instance 2");

        // Mở lại instance thứ 3 -> cả A và B đều phải còn nguyên vẹn
        CongThanhToanMoPhongAdapter instance3 = new CongThanhToanMoPhongAdapter(
                sharedProps, Clock.fixed(T0.plusSeconds(30), ZoneOffset.UTC));
        Optional<BangChungThuTienCong> traCuuA = instance3.traCuuBangChungThuTien("NAP-SH-A", null);
        Optional<BangChungThuTienCong> traCuuB = instance3.traCuuBangChungThuTien("NAP-SH-B", null);
        assertTrue(traCuuA.isPresent(), "Khoản thu A phải còn sau khi instance 2 ghi B");
        assertTrue(traCuuB.isPresent(), "Khoản thu B phải còn");
        assertEquals(chungA.maThuTienCong(), traCuuA.get().maThuTienCong());
        assertEquals(chungB.maThuTienCong(), traCuuB.get().maThuTienCong());

        instance3.xacNhanDuLieuDayDuTuMoc(T0.minusSeconds(60));
        NguonDoiSoatDocLap nguon = instance3.layNguonThuTienDocLapTheoKy(T0.minusSeconds(60), T0.plusSeconds(600));
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, nguon.trangThaiNguon());
        assertEquals(2, nguon.tongSoKhoanThuThanhCong());
        assertEquals(0, new BigDecimal("350000").compareTo(nguon.tongSoTienVnd()));
    }

    @Test
    @DisplayName("Review3 #1 (Major): Sổ JSON bị cắt dấu } vẫn giữ nguyên từng byte, chặn tạo phiên B mới và khôi phục được A sau khi sửa tệp")
    void taoPhienMoiKhiSoBiCatJsonKhongGhiDeTepVaGiuNguyenKhoanThuAKhiKhoiPhuc() throws IOException {
        Path storePath = properties.resolveSimulatorStorePath();
        Instant tuLuc = T0.minusSeconds(300);
        Instant denLuc = T0.plusSeconds(300);

        adapter.xacNhanDuLieuDayDuTuMoc(tuLuc);
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-TRUNC-A", "INT-TRUNC-A", "150000"));
        BangChungThuTienCong chungA = adapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-TRUNC-A", T0.minusSeconds(30), "Khoản A trước khi tệp bị cắt");

        // Bỏ dấu '}' cuối tệp JSON để mô phỏng tệp bị cắt dở
        String originalJson = Files.readString(storePath, StandardCharsets.UTF_8);
        assertTrue(originalJson.endsWith("}"));
        String truncatedJson = originalJson.substring(0, originalJson.length() - 1);
        Files.writeString(storePath, truncatedJson, StandardCharsets.UTF_8);
        byte[] truncatedBytes = Files.readAllBytes(storePath);

        // Adapter mới đọc sổ bị cắt -> trả THIEU_NGUON và chặn tạo phiên B (không được ghi đè tệp)
        CongThanhToanMoPhongAdapter brokenAdapter = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(T0, ZoneOffset.UTC));
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON,
                brokenAdapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());

        assertThrows(IllegalStateException.class, () ->
                brokenAdapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-TRUNC-B", "INT-TRUNC-B", "200000")));

        assertArrayEquals(truncatedBytes, Files.readAllBytes(storePath),
                "Tệp sổ bị hỏng phải được giữ nguyên từng byte khi chặn thao tác ghi mới");

        // Khôi phục lại dấu '}' bị thiếu -> tra cứu được A và đối soát trả SAN_SANG với A
        Files.writeString(storePath, truncatedJson + "}", StandardCharsets.UTF_8);
        Optional<BangChungThuTienCong> traCuuA = brokenAdapter.traCuuBangChungThuTien("NAP-TRUNC-A", null);
        assertTrue(traCuuA.isPresent(), "Khoản A phải tra cứu lại được sau khi sửa tệp");
        assertEquals(chungA.maThuTienCong(), traCuuA.get().maThuTienCong());

        NguonDoiSoatDocLap sauKhoiPhuc = brokenAdapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, sauKhoiPhuc.trangThaiNguon());
        assertEquals(1, sauKhoiPhuc.tongSoKhoanThuThanhCong());
        assertEquals("NAP-TRUNC-A", sauKhoiPhuc.danhSachKhoanThu().getFirst().maYeuCauNap());
    }

    @Test
    @DisplayName("Review3 #2 (Major): Tệp rỗng hoặc JSON null vô hiệu hóa dữ liệu cũ trong RAM, trả THIEU_NGUON và chặn ghi đè trên cả adapter đang chạy lẫn khởi tạo lại")
    void tepRongHoacJsonNullVoHieuHoaDuLieuCuVaChanGhiDeTrenCaAdapterDangChayLanKhoiTaoLai() throws IOException {
        Path storePath = properties.resolveSimulatorStorePath();
        Instant tuLuc = T0.minusSeconds(300);
        Instant denLuc = T0.plusSeconds(300);

        adapter.xacNhanDuLieuDayDuTuMoc(tuLuc);
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-EMPTY-A", "INT-EMPTY-A", "100000"));
        adapter.ghiNhanThuTienDocLapKhongGuiCallback("NAP-EMPTY-A", T0.minusSeconds(10), "Khoản A");
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG,
                adapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());

        // Trường hợp 1: Tệp bị làm rỗng -> cả adapter đang chạy và adapter khởi tạo lại phải trả THIEU_NGUON (0 khoản) và chặn ghi đè
        Files.writeString(storePath, "", StandardCharsets.UTF_8);

        NguonDoiSoatDocLap dangChayKhiRong = adapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, dangChayKhiRong.trangThaiNguon());
        assertEquals(0, dangChayKhiRong.tongSoKhoanThuThanhCong());
        assertTrue(adapter.traCuuBangChungThuTien("NAP-EMPTY-A", null).isEmpty());
        assertThrows(IllegalStateException.class, () ->
                adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-EMPTY-B", "INT-EMPTY-B", "200000")));
        assertEquals("", Files.readString(storePath, StandardCharsets.UTF_8));

        CongThanhToanMoPhongAdapter restartedEmpty = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(T0, ZoneOffset.UTC));
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON,
                restartedEmpty.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());
        assertThrows(IllegalStateException.class, () ->
                restartedEmpty.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-EMPTY-B", "INT-EMPTY-B", "200000")));

        // Trường hợp 2: Tệp chứa JSON "null" -> cũng trả THIEU_NGUON và chặn ghi đè
        Files.writeString(storePath, "null", StandardCharsets.UTF_8);
        NguonDoiSoatDocLap dangChayKhiNull = adapter.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, dangChayKhiNull.trangThaiNguon());
        assertEquals(0, dangChayKhiNull.tongSoKhoanThuThanhCong());
        assertThrows(IllegalStateException.class, () ->
                adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-EMPTY-B", "INT-EMPTY-B", "200000")));
        assertEquals("null", Files.readString(storePath, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Review4 #1 (Minor): Sổ thiếu hoặc null phienList/khoanThuList trả THIEU_NGUON, chặn ghi đè từng byte và khôi phục được A")
    void soThieuDanhSachKhoanThuTraThieuNguonChanGhiDeVaKhoiPhucDuocA() throws IOException {
        Path storePath = properties.resolveSimulatorStorePath();
        Instant tuLuc = T0.minusSeconds(300);
        Instant denLuc = T0.plusSeconds(300);

        adapter.xacNhanDuLieuDayDuTuMoc(tuLuc);
        adapter.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-MISS-A", "INT-MISS-A", "180000"));
        BangChungThuTienCong chungA = adapter.ghiNhanThuTienDocLapKhongGuiCallback(
                "NAP-MISS-A", T0.minusSeconds(20), "Khoản A đầy đủ");

        // Sao lưu JSON đầy đủ, sau đó tạo bản JSON bị thiếu trường khoanThuList nhưng vẫn giữ nguyên mocBatDauDuLieuDayDu
        String validJson = Files.readString(storePath, StandardCharsets.UTF_8);
        tools.jackson.databind.node.ObjectNode obj =
                (tools.jackson.databind.node.ObjectNode) OBJECT_MAPPER.readTree(validJson);
        obj.remove("khoanThuList");
        String missingFieldJson = OBJECT_MAPPER.writeValueAsString(obj);
        Files.writeString(storePath, missingFieldJson, StandardCharsets.UTF_8);
        byte[] missingFieldBytes = Files.readAllBytes(storePath);

        // Mở lại sổ -> phải trả THIEU_NGUON và chặn tạo phiên B mới (giữ nguyên từng byte tệp)
        CongThanhToanMoPhongAdapter reopened = new CongThanhToanMoPhongAdapter(
                properties, Clock.fixed(T0, ZoneOffset.UTC));
        NguonDoiSoatDocLap thieuNguon = reopened.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON, thieuNguon.trangThaiNguon());
        assertEquals(0, thieuNguon.tongSoKhoanThuThanhCong());

        assertThrows(IllegalStateException.class, () ->
                reopened.taoHoacTraCuuPhienThanhToan(taoYeuCauMau("NAP-MISS-B", "INT-MISS-B", "200000")));
        assertArrayEquals(missingFieldBytes, Files.readAllBytes(storePath),
                "Tệp thiếu khoanThuList phải được giữ nguyên từng byte để phục hồi");

        // Kiểm tra thêm trường hợp phienList = null
        obj.putNull("phienList");
        obj.putArray("khoanThuList");
        Files.writeString(storePath, OBJECT_MAPPER.writeValueAsString(obj), StandardCharsets.UTF_8);
        assertEquals(TrangThaiNguonDoiSoat.THIEU_NGUON,
                reopened.layNguonThuTienDocLapTheoKy(tuLuc, denLuc).trangThaiNguon());

        // Phục hồi lại JSON gốc -> tra cứu được A và đối soát trả SAN_SANG
        Files.writeString(storePath, validJson, StandardCharsets.UTF_8);
        Optional<BangChungThuTienCong> traCuuA = reopened.traCuuBangChungThuTien("NAP-MISS-A", null);
        assertTrue(traCuuA.isPresent());
        assertEquals(chungA.maThuTienCong(), traCuuA.get().maThuTienCong());

        NguonDoiSoatDocLap sauPhucHoi = reopened.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        assertEquals(TrangThaiNguonDoiSoat.SAN_SANG, sauPhucHoi.trangThaiNguon());
        assertEquals(1, sauPhucHoi.tongSoKhoanThuThanhCong());
        assertEquals("NAP-MISS-A", sauPhucHoi.danhSachKhoanThu().getFirst().maYeuCauNap());
    }
}
