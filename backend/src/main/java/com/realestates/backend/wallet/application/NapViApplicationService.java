package com.realestates.backend.wallet.application;

import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN;
import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_CHO_THANH_TOAN;
import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_DA_HUY;
import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_THANH_CONG;
import static com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.TRANG_THAI_THAT_BAI;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.domain.YeuCauNapVi;
import com.realestates.backend.wallet.domain.YeuCauNapViRepository;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.HanhDongXuLyKhoanThu;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.KetQuaDoiChieuKhoanThu;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi.ThongTinYeuCauNapCanDoiChieu;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import com.realestates.backend.wallet.domain.payment.QuyTacChuKyCallbackHmacSha256;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import com.realestates.backend.wallet.dto.KetQuaWebhookThanhToanResponse;
import com.realestates.backend.wallet.dto.TaoYeuCauNapViRequest;
import com.realestates.backend.wallet.dto.TrangYeuCauNapViResponse;
import com.realestates.backend.wallet.dto.YeuCauNapViResponse;
import com.realestates.backend.wallet.exception.NapViException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NapViApplicationService {
    private static final Logger LOG = LoggerFactory.getLogger(NapViApplicationService.class);
    private static final Duration HAN_THANH_TOAN = Duration.ofMinutes(5);
    private static final Duration HAN_GIU_CHO_TAO_PHIEN = Duration.ofMinutes(1);
    private static final Duration CHO_THU_LAI_HET_HAN = Duration.ofMinutes(1);
    private static final Set<String> TRANG_THAI = Set.of(
            TRANG_THAI_CHO_THANH_TOAN, TRANG_THAI_THANH_CONG, TRANG_THAI_THAT_BAI, TRANG_THAI_DA_HUY);
    private static final String TRUONG_SO_TIEN = "soTienVnd";
    private static final String TRUONG_URL_QUAY_LAI = "urlQuayLaiHienThi";
    private static final Set<String> TRUONG_TAO_NAP = Set.of(TRUONG_SO_TIEN, TRUONG_URL_QUAY_LAI);

    private final CurrentPermissionAndCsrfService quyen;
    private final TaiKhoanRepository taiKhoan;
    private final ViDienTuRepository vi;
    private final GiaoDichViRepository soGiaoDich;
    private final YeuCauNapViRepository yeuCau;
    private final CongThanhToanPort cong;
    private final TransactionOperations giaoDich;
    private final Clock clock;

    @Autowired
    public NapViApplicationService(
            CurrentPermissionAndCsrfService quyen, TaiKhoanRepository taiKhoan, ViDienTuRepository vi,
            GiaoDichViRepository soGiaoDich, YeuCauNapViRepository yeuCau, CongThanhToanPort cong,
            ObjectProvider<DataSource> dataSources
    ) {
        this(quyen, taiKhoan, vi, soGiaoDich, yeuCau, cong, dataSources.getIfAvailable(), Clock.systemUTC());
    }

    public NapViApplicationService(
            CurrentPermissionAndCsrfService quyen, TaiKhoanRepository taiKhoan, ViDienTuRepository vi,
            GiaoDichViRepository soGiaoDich, YeuCauNapViRepository yeuCau, CongThanhToanPort cong,
            DataSource dataSource, Clock clock
    ) {
        this.quyen = quyen;
        this.taiKhoan = taiKhoan;
        this.vi = vi;
        this.soGiaoDich = soGiaoDich;
        this.yeuCau = yeuCau;
        this.cong = cong;
        this.giaoDich = dataSource == null ? TransactionOperations.withoutTransaction()
                : new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.clock = clock;
    }

    public record KetQuaTaoNap(YeuCauNapViResponse yeuCau, boolean taoMoi) {
    }

    private record DatYeuCau(YeuCauNapVi yeuCau, boolean taoMoi) {
    }

    public KetQuaTaoNap taoYeuCau(String cookie, String rawKey, TaoYeuCauNapViRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(TRUONG_SO_TIEN, request.soTienVnd());
        if (request.urlQuayLaiHienThi() != null) {
            payload.put(TRUONG_URL_QUAY_LAI, request.urlQuayLaiHienThi());
        }
        return taoYeuCau(cookie, rawKey, () -> payload);
    }

    /**
     * Kiểm phiên và quyền trước khi đọc body hay Idempotency-Key: khách, tài khoản bị khóa hoặc sai vai trò
     * nhận 401/403 chứ không nhận 400. {@code docPayload} trả JSON object của body, hoặc ném 400 nếu body không phải object.
     */
    public KetQuaTaoNap taoYeuCau(String cookie, String rawKey, Supplier<Map<String, Object>> docPayload) {
        quyen.kiemTraQuyenThaoTac(cookie, ThaoTacNghiepVu.TAO_YEU_CAU_NAP_VI, null, null);
        Map<String, Object> payload = docPayload.get();
        CurrentPermissionAndCsrfService.kiemTraKhongCoTruongTuKhaiBiCam(payload);
        for (String truong : payload.keySet()) {
            if (!TRUONG_TAO_NAP.contains(truong)) {
                throw NapViException.duLieuKhongHopLe("Trường " + truong + " không thuộc yêu cầu tạo nạp ví.");
            }
        }
        String key = chuanHoaMaYDinh(rawKey);
        long soTien = docSoTien(payload.get(TRUONG_SO_TIEN));
        String urlQuayLai = docUrlQuayLai(payload.get(TRUONG_URL_QUAY_LAI));
        String bam = QuyTacChuKyCallbackHmacSha256.bamSha256Hex(soTien + "\n"
                + (urlQuayLai == null ? "" : urlQuayLai.length() + ":" + urlQuayLai));

        ThongTinNhaCungCapCong nhaCungCap = cong.thongTinNhaCungCap();
        DatYeuCau dat = yeuCau.thucThiTrongKhoa(() -> quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(
                cookie, ThaoTacNghiepVu.TAO_YEU_CAU_NAP_VI, null, null, payload,
                principal -> datYeuCau(principal.getTaiKhoanId(), key, bam, soTien, urlQuayLai, nhaCungCap)));
        YeuCauNapVi hienTai = dat.yeuCau();
        if (hienTai.dangCho() && !coPhienDayDu(hienTai)) {
            taoPhienNeuCan(hienTai.id(), nhaCungCap);
        }
        return new KetQuaTaoNap(docChiTiet(hienTai.taiKhoanId(), hienTai.id()), dat.taoMoi());
    }

    private static String chuanHoaMaYDinh(String raw) {
        String key = boKhoangTrangHaiDau(raw == null ? "" : raw);
        int doDai = key.codePointCount(0, key.length());
        // NUL làm PostgreSQL từ chối chuỗi (22021); ký tự điều khiển khác (kể cả U+0085) cũng không hợp lệ trong khóa.
        if (doDai < 8 || doDai > 128 || key.codePoints().anyMatch(Character::isISOControl)) {
            throw NapViException.duLieuKhongHopLe(
                    "Idempotency-Key phải có từ 8 đến 128 ký tự và không chứa ký tự điều khiển.");
        }
        return key;
    }

    private static long docSoTien(Object raw) {
        Long soTien = raw instanceof Integer || raw instanceof Long ? ((Number) raw).longValue() : null;
        if (!DoiChieuKhoanThuNapVi.laSoTienNapHopLe(soTien == null ? null : BigDecimal.valueOf(soTien))) {
            throw NapViException.duLieuKhongHopLe("Số tiền nạp phải từ 10.000 đến 10.000.000 VND và chia hết cho 10.000.");
        }
        return soTien;
    }

    private static String docUrlQuayLai(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String url)) {
            throw NapViException.duLieuKhongHopLe("urlQuayLaiHienThi phải là chuỗi.");
        }
        if (url.length() > 500 || url.indexOf(0) >= 0) {
            throw NapViException.duLieuKhongHopLe("URL quay lại tối đa 500 ký tự và không chứa ký tự NUL.");
        }
        return url;
    }

    /** {@link String#trim()} giữ lại khoảng trắng Unicode (U+2003, U+00A0, U+0085). */
    private static String boKhoangTrangHaiDau(String s) {
        int dau = 0;
        int cuoi = s.length();
        while (dau < cuoi && laKhoangTrang(s.codePointAt(dau))) {
            dau += Character.charCount(s.codePointAt(dau));
        }
        while (cuoi > dau && laKhoangTrang(s.codePointBefore(cuoi))) {
            cuoi -= Character.charCount(s.codePointBefore(cuoi));
        }
        return s.substring(dau, cuoi);
    }

    private static boolean laKhoangTrang(int c) {
        return c == 0x0085 || Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private DatYeuCau datYeuCau(
            UUID taiKhoanId, String key, String bam, long soTien, String urlQuayLai, ThongTinNhaCungCapCong nhaCungCap
    ) {
        // Replay đọc yêu cầu đã lưu trước, nên cổng tắt vẫn trả lại được yêu cầu đã hoàn tất.
        var cu = vi.findByTaiKhoanId(taiKhoanId).flatMap(v -> yeuCau.findByViIdAndMaYDinh(v.id(), key));
        if (cu.isPresent()) {
            YeuCauNapVi y = cu.get();
            if (!y.duLieuBam().equals(bam)) {
                throw new NapViException(HttpStatus.CONFLICT, "XUNG_DOT_MA_Y_DINH",
                        "Idempotency-Key đã được dùng với dữ liệu nạp khác.");
            }
            return new DatYeuCau(y, false);
        }
        if (!cong.daCauHinh()) {
            // Fail-closed: không tạo ví hay yêu cầu nạp không bao giờ thanh toán được.
            throw chuaCauHinh(nhaCungCap);
        }

        UUID viId = vi.createIfAbsent(taiKhoanId).id();
        UUID id = UUID.randomUUID();
        Instant now = bayGio();
        String nhan = nhaCungCap.laMoPhong() ? nhaCungCap.nhanMoPhong() : nhaCungCap.tenHienThi();
        YeuCauNapVi moi = new YeuCauNapVi(id, viId, taiKhoanId, "NAP_" + id, key, bam, urlQuayLai,
                soTien, DON_VI_TIEN_TE_CHUAN, now, now.plus(HAN_THANH_TOAN),
                new YeuCauNapVi.Phien(nhaCungCap.maNhaCungCap(), null, null, nhaCungCap.laMoPhong(), nhan),
                YeuCauNapVi.KetQua.trangThai(TRANG_THAI_CHO_THANH_TOAN, null), null, null);
        yeuCau.them(moi);
        return new DatYeuCau(moi, true);
    }

    private static boolean coPhienDayDu(YeuCauNapVi y) {
        String url = y.phien().urlThanhToan();
        return y.phien().maPhienCong() != null && url != null && !url.isBlank();
    }

    private CongThanhToanKhongKhaDungException chuaCauHinh(ThongTinNhaCungCapCong nhaCungCap) {
        return CongThanhToanKhongKhaDungException.chuaCauHinh(nhaCungCap.ghiChuTrangThaiOpen01());
    }

    /** Tạo phiên, hoặc phục hồi liên kết thanh toán bị thiếu, cho yêu cầu còn chờ và còn hạn. */
    private void taoPhienNeuCan(UUID id, ThongTinNhaCungCapCong nhaCungCap) {
        YeuCauNapVi dat = trongGiaoDich(() -> {
            YeuCauNapVi y = yeuCau.findByIdForUpdate(id).orElseThrow(NapViException::khongTimThay);
            if (!y.dangCho() || coPhienDayDu(y)) {
                return null;
            }
            Instant now = bayGio();
            if (!y.hanThanhToan().isAfter(now)) {
                return null;
            }
            if (!cong.daCauHinh()) {
                throw chuaCauHinh(nhaCungCap);
            }
            if (!nhaCungCap.maNhaCungCap().equals(y.phien().maNhaCungCap())) {
                throw CongThanhToanKhongKhaDungException.tamGianDoan("Cổng thanh toán của yêu cầu nạp đang tạm gián đoạn.");
            }
            if (y.giuCho() != null && y.giuCho().denLuc().isAfter(now)) {
                throw CongThanhToanKhongKhaDungException.tamGianDoan("Phiên thanh toán đang được tạo. Vui lòng thử lại cùng mã ý định.");
            }
            YeuCauNapVi daDat = y.voiPhien(y.phien(),
                    new YeuCauNapVi.GiuChoTaoPhien(UUID.randomUUID(), now.plus(HAN_GIU_CHO_TAO_PHIEN)));
            yeuCau.capNhat(daDat);
            return daDat;
        });
        if (dat == null) {
            return;
        }

        YeuCauNapVi.Phien phien;
        try {
            phien = goiTaoPhien(dat);
        } catch (RuntimeException ex) {
            try {
                ketThucDatCho(dat, null);
            } catch (RuntimeException loiLuu) {
                ex.addSuppressed(loiLuu);
            }
            throw ex;
        }
        ketThucDatCho(dat, phien);
    }

    private YeuCauNapVi.Phien goiTaoPhien(YeuCauNapVi y) {
        var input = new YeuCauTaoPhienThanhToan(
                y.maYeuCauNap(), y.maYeuCauNap(), y.taiKhoanId(), BigDecimal.valueOf(y.soTienVnd()),
                y.donViTienTe(), y.taoLuc(), y.hanThanhToan(), "Nạp tiền vào ví", y.urlQuayLaiHienThi());
        KetQuaPhienThanhToan phien = goiCong(() -> cong.taoHoacTraCuuPhienThanhToan(input));
        if (!y.maYeuCauNap().equals(phien.maYeuCauNap()) || !y.maYeuCauNap().equals(phien.maYDinh())
                || !y.phien().maNhaCungCap().equals(phien.maNhaCungCap())
                || !y.donViTienTe().equals(phien.donViTienTe())
                || BigDecimal.valueOf(y.soTienVnd()).compareTo(phien.soTienVnd()) != 0
                || !y.hanThanhToan().equals(phien.hanThanhToan()) || phien.laMoPhong() != y.phien().laMoPhong()) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("Cổng trả về phiên thanh toán không khớp yêu cầu nạp.");
        }
        if (y.phien().maPhienCong() != null && !y.phien().maPhienCong().equals(phien.maPhienCong())) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("Cổng trả về mã phiên khác phiên đã lưu.");
        }
        if (phien.urlThanhToan() == null || phien.urlThanhToan().isBlank()) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan(
                    "Cổng chưa trả liên kết thanh toán. Vui lòng thử lại cùng mã ý định.");
        }
        String nhan = phien.nhanHienThi() == null || phien.nhanHienThi().isBlank()
                ? y.phien().nhanHienThi() : phien.nhanHienThi();
        return new YeuCauNapVi.Phien(phien.maNhaCungCap(), phien.maPhienCong(), phien.urlThanhToan(),
                phien.laMoPhong(), nhan);
    }

    private void ketThucDatCho(YeuCauNapVi dat, YeuCauNapVi.Phien phien) {
        trongGiaoDich(() -> {
            YeuCauNapVi y = yeuCau.findByIdForUpdate(dat.id()).orElseThrow(NapViException::khongTimThay);
            if (y.giuCho() != null && y.giuCho().id().equals(dat.giuCho().id())) {
                yeuCau.capNhat(y.voiPhien(phien == null ? y.phien() : phien, null));
            }
            return null;
        });
    }

    public YeuCauNapViResponse chiTiet(String cookie, UUID id) {
        return docChiTiet(docChuVi(cookie), id);
    }

    public TrangYeuCauNapViResponse danhSach(String cookie, String trangThai, int trang, int kichThuoc) {
        UUID taiKhoanId = docChuVi(cookie);
        if (trang < 0 || kichThuoc < 1 || kichThuoc > 100
                || trangThai != null && !TRANG_THAI.contains(trangThai)) {
            throw NapViException.duLieuKhongHopLe("Trạng thái hoặc tham số phân trang không hợp lệ.");
        }
        var ds = yeuCau.danhSach(taiKhoanId, trangThai, (long) trang * kichThuoc, kichThuoc);
        Long soDu = vi.findByTaiKhoanId(taiKhoanId).map(NapViApplicationService::soDuChoDto).orElse(null);
        return new TrangYeuCauNapViResponse(ds.noiDung().stream().map(y -> toResponse(y, soDu)).toList(),
                trang, kichThuoc, ds.tongSo());
    }

    private UUID docChuVi(String cookie) {
        return quyen.kiemTraQuyenThaoTac(cookie, ThaoTacNghiepVu.XEM_VI_VA_SO_GIAO_DICH, null, null).getTaiKhoanId();
    }

    private YeuCauNapViResponse docChiTiet(UUID taiKhoanId, UUID id) {
        YeuCauNapVi y = yeuCau.findByIdAndTaiKhoanId(id, taiKhoanId).orElseThrow(NapViException::khongTimThay);
        Long soDu = vi.findById(y.viId()).map(NapViApplicationService::soDuChoDto).orElse(null);
        return toResponse(y, soDu);
    }

    private static Long soDuChoDto(ViDienTu vi) {
        return vi.soDuVnd().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0 ? null : vi.soDuVnd().longValueExact();
    }

    private static YeuCauNapViResponse toResponse(YeuCauNapVi y, Long soDu) {
        var p = y.phien();
        var k = y.ketQua();
        return new YeuCauNapViResponse(y.id(), y.maYeuCauNap(), p.maPhienCong(), p.maNhaCungCap(),
                y.soTienVnd(), y.donViTienTe(), k.trangThai(), p.urlThanhToan(), k.maThuTienCong(),
                y.taoLuc(), y.hanThanhToan(), k.thoiDiemThanhToanTaiCong(), k.thoiDiemGhiNhan(),
                k.thanhToanQuaHan(), k.lyDoDongPhien(), p.laMoPhong(), p.nhanHienThi(), soDu);
    }

    @Scheduled(fixedDelayString = "${app.wallet.deposit-expiry-interval-ms:5000}")
    public void dongYeuCauHetHan() {
        for (YeuCauNapVi quaHan : yeuCau.findDangChoDaHetHan(bayGio(), 100)) {
            try {
                var bangChung = goiCong(() -> {
                    if (!quaHan.phien().maNhaCungCap().equals(cong.thongTinNhaCungCap().maNhaCungCap())) {
                        throw CongThanhToanKhongKhaDungException.tamGianDoan("Cổng của yêu cầu nạp chưa sẵn sàng.");
                    }
                    return cong.traCuuBangChungThuTien(quaHan.maYeuCauNap(), null);
                });
                Instant tiepNhanLuc = bayGio();
                trongGiaoDichTaiKhoan(quaHan.taiKhoanId(), () -> {
                    yeuCau.findByIdForUpdate(quaHan.id())
                            .filter(y -> y.dangCho() && !y.hanThanhToan().isAfter(bayGio()))
                            .ifPresent(y -> xuLyYeuCauHetHan(y, bangChung.orElse(null), tiepNhanLuc));
                    return null;
                });
            } catch (RuntimeException ex) {
                // Một yêu cầu lỗi không được chặn các yêu cầu còn lại trong lượt quét.
                LOG.warn("Chưa xử lý được yêu cầu nạp hết hạn {}", quaHan.maYeuCauNap(), ex);
                try {
                    yeuCau.capNhatThuLaiSau(quaHan.id(), bayGio().plus(CHO_THU_LAI_HET_HAN));
                } catch (DataAccessException | TransactionException loiThuLai) {
                    LOG.warn("Chưa cập nhật được thời điểm thử lại cho yêu cầu nạp {}", quaHan.maYeuCauNap(), loiThuLai);
                }
            }
        }
    }

    private void xuLyYeuCauHetHan(YeuCauNapVi y, BangChungThuTienCong bangChung, Instant tiepNhanLuc) {
        if (bangChung != null) {
            if (bangChung.trangThaiTaiCong() == TrangThaiKetQuaCong.THANH_CONG) {
                xuLyKhoanThu(y, bangChung, NguonXacNhanThanhToan.TRA_CUU_TRUC_TIEP_CONG, null, tiepNhanLuc);
                return;
            }
            kiemTraPhienCong(y, bangChung);
            if (!y.maYeuCauNap().equals(bangChung.maYeuCauNap().trim())) {
                throw loiWebhook(LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP);
            }
        }
        String lyDo = bangChung == null ? null : bangChung.maLoiCong();
        yeuCau.capNhat(y.voiKetQua(YeuCauNapVi.KetQua.trangThai(
                TRANG_THAI_DA_HUY, lyDo == null || lyDo.isBlank() ? "het_han" : lyDo)));
    }

    public KetQuaWebhookThanhToanResponse nhanWebhook(
            String providerCode, String rawPayload, String chuKy, String thoiDiemKy, String eventId, String providerHeader
    ) {
        Instant tiepNhanLuc = bayGio();
        if (!providerCode.equals(cong.thongTinNhaCungCap().maNhaCungCap())
                || providerHeader != null && !providerCode.equals(providerHeader)) {
            throw NapViException.chuKyKhongHopLe();
        }
        var callback = ThongBaoCallbackTho.tuWebhookHttp(
                rawPayload, chuKy, thoiDiemKy, eventId, providerHeader, tiepNhanLuc);
        KetQuaXacMinhCallback xacMinh = goiCong(() -> cong.xacMinhNguonVaTraCuuKhoanThu(callback));
        if (!xacMinh.hopLe()) {
            if (xacMinh.maLoi() == LyDoTuChoiXacMinhCallback.SU_KIEN_KHONG_LIEN_QUAN) {
                // Cổng đã ký nhưng không phải khoản thu của hệ thống (ví dụ dữ liệu mẫu khi xác nhận địa chỉ webhook).
                return new KetQuaWebhookThanhToanResponse(true, "BO_QUA_KHONG_LIEN_QUAN", null, null, null, false, false);
            }
            throw loiWebhook(xacMinh.maLoi());
        }
        BangChungThuTienCong bangChung = xacMinh.bangChung();
        if (!providerCode.equals(bangChung.maNhaCungCap())) {
            throw NapViException.chuKyKhongHopLe();
        }

        String maYeuCau = bangChung.maYeuCauNap().trim();
        UUID taiKhoanId = yeuCau.findTaiKhoanIdByMaYeuCauNap(maYeuCau)
                .orElseThrow(NapViApplicationService::maYeuCauKhongHopLe);
        try {
            return trongGiaoDichTaiKhoan(taiKhoanId, () -> {
                YeuCauNapVi y = yeuCau.findByMaYeuCauNapForUpdate(maYeuCau)
                        .filter(nap -> nap.taiKhoanId().equals(taiKhoanId))
                        .orElseThrow(NapViApplicationService::maYeuCauKhongHopLe);
                return xuLyKhoanThu(y, bangChung, xacMinh.nguonXacNhan(), eventId, tiepNhanLuc);
            });
        } catch (DuplicateKeyException ex) {
            throw NapViException.xungDotMaThuTien();
        }
    }

    private KetQuaWebhookThanhToanResponse xuLyKhoanThu(
            YeuCauNapVi y, BangChungThuTienCong b, NguonXacNhanThanhToan nguon, String eventId, Instant tiepNhanLuc
    ) {
        kiemTraPhienCong(y, b);
        KetQuaDoiChieuKhoanThu doiChieu = DoiChieuKhoanThuNapVi.doiChieu(new ThongTinYeuCauNapCanDoiChieu(
                y.maYeuCauNap(), BigDecimal.valueOf(y.soTienVnd()), y.hanThanhToan(),
                y.ketQua().trangThai(), y.ketQua().maThuTienCong()), b.toBangChungDoiChieu(nguon));
        if (doiChieu.biTuChoi()) {
            throw loiWebhook(doiChieu.lyDoTuChoi());
        }
        HanhDongXuLyKhoanThu hanhDong = doiChieu.hanhDong();
        YeuCauNapVi daXuLy = switch (hanhDong) {
            case CONG_VI_MOT_LAN -> vi.thucThiTrongKhoaTaiKhoan(y.taiKhoanId(), () -> congVi(y, b));
            case CAP_NHAT_THAT_BAI_HOAC_HUY -> dongTheoCong(y, b);
            default -> y;
        };
        yeuCau.ghiSuKien(new YeuCauNapViRepository.SuKienThanhToan(y.id(), b.maNhaCungCap(),
                eventId, b.maThuTienCong(), b.trangThaiTaiCong().getMa(), hanhDong.name(), tiepNhanLuc));
        return new KetQuaWebhookThanhToanResponse(true, hanhDong.name(), y.maYeuCauNap(),
                daXuLy.ketQua().maThuTienCong(), daXuLy.ketQua().trangThai(),
                hanhDong == HanhDongXuLyKhoanThu.DA_GHI_NHAN_BO_QUA_LAP, daXuLy.ketQua().thanhToanQuaHan());
    }

    private static void kiemTraPhienCong(YeuCauNapVi y, BangChungThuTienCong b) {
        if (!y.phien().maNhaCungCap().equals(b.maNhaCungCap()) || y.phien().laMoPhong() != b.laMoPhong()
                || y.phien().maPhienCong() != null && !Objects.equals(y.phien().maPhienCong(), b.maPhienCong())) {
            throw NapViException.duLieuKhongHopLe("Phiên cổng không khớp với yêu cầu nạp.");
        }
    }

    private YeuCauNapVi congVi(YeuCauNapVi y, BangChungThuTienCong b) {
        ViDienTu truoc = vi.findByIdForUpdate(y.viId()).filter(v -> v.taiKhoanId().equals(y.taiKhoanId()))
                .orElseThrow(NapViException::khongTimThay);
        Instant ghiNhanLuc = bayGio();
        Instant thuTienLuc = b.thoiDiemThanhToanTaiCong().truncatedTo(ChronoUnit.MICROS);
        boolean quaHan = DoiChieuKhoanThuNapVi.xetQuaHanTheoThoiDiemCong(thuTienLuc, y.hanThanhToan());
        String maThu = b.maThuTienCong().trim();
        BigDecimal soTien = BigDecimal.valueOf(y.soTienVnd());
        ViDienTu sau = truoc.congTien(soTien, ghiNhanLuc);
        GiaoDichVi butToan = soGiaoDich.save(new GiaoDichVi(UUID.randomUUID(), truoc.id(),
                "nap_tien", TRANG_THAI_THANH_CONG, "cong",
                soTien, truoc.soDuVnd(), sau.soDuVnd(), y.maYDinh(), y.duLieuBam(), null, null, maThu, ghiNhanLuc,
                b.laMoPhong() ? "[MÔ PHỎNG] Nạp tiền vào ví" : "Nạp tiền vào ví"));
        vi.save(sau);
        YeuCauNapVi thanhCong = y.voiKetQua(YeuCauNapVi.KetQua.thanhCong(
                maThu, thuTienLuc, ghiNhanLuc, quaHan, y.ketQua().lyDoDongPhien(), butToan.id()));
        yeuCau.capNhat(thanhCong);
        return thanhCong;
    }

    private YeuCauNapVi dongTheoCong(YeuCauNapVi y, BangChungThuTienCong b) {
        String trangThai = b.trangThaiTaiCong().getMa();
        if (trangThai.equals(y.ketQua().trangThai())) {
            return y;
        }
        String lyDo = b.maLoiCong() == null || b.maLoiCong().isBlank() ? "cong_" + trangThai : b.maLoiCong();
        YeuCauNapVi daDong = y.voiKetQua(YeuCauNapVi.KetQua.trangThai(trangThai, lyDo));
        yeuCau.capNhat(daDong);
        return daDong;
    }

    private static NapViException loiWebhook(LyDoTuChoiXacMinhCallback lyDo) {
        return switch (lyDo) {
            case NGUON_KHONG_DANG_TIN_CAY, CONG_CHUA_CAU_HINH_BI_MAT, THIEU_CHU_KY, CHU_KY_KHONG_HOP_LE,
                 THOI_DIEM_KY_KHONG_HOP_LE -> NapViException.chuKyKhongHopLe();
            case XUNG_DOT_MA_THU_TIEN -> NapViException.xungDotMaThuTien();
            default -> NapViException.duLieuKhongHopLe("Dữ liệu khoản thu không khớp với yêu cầu nạp.");
        };
    }

    private static NapViException maYeuCauKhongHopLe() {
        return NapViException.duLieuKhongHopLe("Mã yêu cầu nạp không hợp lệ.");
    }

    private <T> T trongGiaoDichTaiKhoan(UUID taiKhoanId, Supplier<T> action) {
        return trongGiaoDich(() -> quyen.giuKhoaTaiKhoanTrongGiaoDich(taiKhoanId, () -> {
            taiKhoan.findByIdForUpdate(taiKhoanId).orElseThrow(NapViException::khongTimThay);
            return action.get();
        }));
    }

    private <T> T trongGiaoDich(Supplier<T> action) {
        return yeuCau.thucThiTrongKhoa(() -> giaoDich.execute(status -> action.get()));
    }

    private static <T> T goiCong(Supplier<T> action) {
        try {
            return action.get();
        } catch (CongThanhToanKhongKhaDungException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            var loiCong = CongThanhToanKhongKhaDungException.tamGianDoan(
                    "Cổng thanh toán đang tạm gián đoạn. Vui lòng thử lại.");
            loiCong.initCause(ex);
            throw loiCong;
        }
    }

    private Instant bayGio() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
