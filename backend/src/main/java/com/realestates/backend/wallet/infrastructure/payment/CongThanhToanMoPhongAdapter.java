package com.realestates.backend.wallet.infrastructure.payment;

import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.KhoanThuDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import com.realestates.backend.wallet.domain.payment.QuyTacChuKyCallbackHmacSha256;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Adapter cổng thanh toán mô phỏng có nhãn {@code [MÔ PHỎNG]} và sổ thu tiền đối soát độc lập
 * cho giai đoạn OPEN-01 chưa chốt cổng thanh toán thực tế (S3-02, AC-11.2, AC-11.3, AC-13.1, AC-13.2).
 *
 * Nguyên tắc bắt buộc:
 * 1. Mọi phiên thanh toán, bằng chứng callback và nguồn đối soát xuất ra đều gắn rõ nhãn {@code [MÔ PHỎNG]}.
 * 2. Lưu trữ sổ thu tiền cổng độc lập hoàn toàn với {@code ViDienTuRepository}/{@code GiaoDichViRepository}
 *    để đối soát (S3-10) phát hiện được chênh lệch thật (ví dụ cổng đã thu nhưng mất callback).
 * 3. Tuyệt đối từ chối nguồn {@code REDIRECT_URL_CLIENT} và {@code DU_LIEU_CLIENT_TU_KHAI}.
 * 4. Hỗ trợ đầy đủ kịch bản giả lập callback: đúng hạn, trong hạn nhưng callback muộn, thanh toán quá hạn,
 *    trùng lặp, sai chữ ký, sai mã yêu cầu, sai số tiền, sai VND, thất bại, hủy và mất callback.
 */
@Component
@ConditionalOnProperty(prefix = "app.payment", name = "mode", havingValue = "mo_phong", matchIfMissing = true)
public class CongThanhToanMoPhongAdapter implements CongThanhToanPort {

    public static final String NHAN_MO_PHONG = "[MÔ PHỎNG]";
    public static final String TEN_NHA_CUNG_CAP_MO_PHONG =
            "[MÔ PHỎNG] Cổng thanh toán giả lập SE214 (OPEN-01 chưa chốt nhà cung cấp thật)";
    public static final String TEN_NGUON_DOI_SOAT_MO_PHONG =
            "[MÔ PHỎNG] Nguồn thu tiền độc lập cổng thanh toán giả lập SE214";
    public static final String GHI_CHU_OPEN_01 =
            "OPEN-01 đang mở: cổng mô phỏng phục vụ phát triển/kiểm thử, không đại diện cho giao dịch tiền thật.";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final ConcurrentHashMap<Path, ReentrantLock> KHOA_THEO_DUONG_DAN = new ConcurrentHashMap<>();

    private final CongThanhToanProperties properties;
    private final Clock clock;
    private final Path storePath;

    // Kho độc lập mô phỏng dữ liệu phía Cổng thanh toán (tách hoàn toàn khỏi DB ví nội bộ, lưu bền vững ra tệp riêng)
    private final ConcurrentHashMap<String, PhienCongNoiBo> phienTheoMaYeuCau = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> maYeuCauTheoMaYDinh = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, KhoanThuNoiBo> soThuTienDocLapTheoMaThu = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> maThuThanhCongTheoMaYeuCau = new ConcurrentHashMap<>();

    // Công tắc mô phỏng sự cố phục vụ kiểm thử NFR-04 / AC-13.2
    private final AtomicBoolean loiTaoPhienTamThoi = new AtomicBoolean(false);
    private final AtomicBoolean loiThayTepMotLan = new AtomicBoolean(false);
    private final AtomicBoolean soBiHong = new AtomicBoolean(false);
    private final AtomicReference<Instant> mocBatDauDuLieuDayDu = new AtomicReference<>(null);
    private final AtomicReference<TrangThaiNguonDoiSoat> trangThaiNguonDoiSoat =
            new AtomicReference<>(TrangThaiNguonDoiSoat.SAN_SANG);
    private final AtomicReference<String> lyDoThieuNguonDoiSoat = new AtomicReference<>(null);

    @Autowired
    public CongThanhToanMoPhongAdapter(CongThanhToanProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public CongThanhToanMoPhongAdapter(CongThanhToanProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.storePath = this.properties.resolveSimulatorStorePath();
        thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            return null;
        });
    }

    @Override
    public ThongTinNhaCungCapCong thongTinNhaCungCap() {
        return new ThongTinNhaCungCapCong(
                maNhaCungCap(),
                TEN_NHA_CUNG_CAP_MO_PHONG,
                CheDoCongThanhToan.MO_PHONG,
                true,
                NHAN_MO_PHONG,
                GHI_CHU_OPEN_01
        );
    }

    @Override
    public KetQuaPhienThanhToan taoHoacTraCuuPhienThanhToan(YeuCauTaoPhienThanhToan yeuCau) {
        Objects.requireNonNull(yeuCau, "yeuCau không được null");
        if (loiTaoPhienTamThoi.get()) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan(
                    NHAN_MO_PHONG + " Cổng thanh toán giả lập đang mô phỏng lỗi tạm thời khi tạo phiên."
            );
        }

        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            chanGhiKhiSoBiHong();

            String maYeuCauTheoIntent = maYeuCauTheoMaYDinh.get(yeuCau.maYDinh());
            if (maYeuCauTheoIntent != null && !maYeuCauTheoIntent.equals(yeuCau.maYeuCauNap())) {
                throw new IllegalStateException(
                        "Mã ý định " + yeuCau.maYDinh() + " đã gắn với yêu cầu nạp khác (" + maYeuCauTheoIntent + ")."
                );
            }

            PhienCongNoiBo phienHienCo = phienTheoMaYeuCau.get(yeuCau.maYeuCauNap());
            if (phienHienCo != null) {
                if (!phienHienCo.taiKhoanId().equals(yeuCau.taiKhoanId())
                        || phienHienCo.soTienVnd().compareTo(yeuCau.soTienVnd()) != 0
                        || !phienHienCo.maYDinh().equals(yeuCau.maYDinh())) {
                    throw new IllegalStateException(
                            "Xung đột thông tin khi tra cứu lại phiên thanh toán cho yêu cầu nạp " + yeuCau.maYeuCauNap()
                    );
                }
                return phienHienCo.toKetQua(true);
            }

            String maPhienCong = "SIM_SES_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            String urlThanhToan = properties.getNormalizedSimulatorBaseUrl()
                    + "/pay/" + maPhienCong
                    + "?maYeuCauNap=" + yeuCau.maYeuCauNap()
                    + "&moPhong=true";
            String nhanHienThi = NHAN_MO_PHONG + " Phiên nạp ví giả lập " + maPhienCong
                    + " (" + yeuCau.soTienVnd().toPlainString() + " VND)";

            PhienCongNoiBo phienMoi = new PhienCongNoiBo(
                    maPhienCong,
                    yeuCau.maYeuCauNap(),
                    yeuCau.maYDinh(),
                    yeuCau.taiKhoanId(),
                    yeuCau.soTienVnd(),
                    yeuCau.donViTienTe(),
                    yeuCau.taoLuc(),
                    yeuCau.hanThanhToan(),
                    urlThanhToan,
                    maNhaCungCap(),
                    nhanHienThi
            );

            List<PhienCongNoiBo> phienListMoi = new ArrayList<>(phienTheoMaYeuCau.values());
            phienListMoi.add(phienMoi);
            KhoLuuTruMoPhong snapshotMoi = new KhoLuuTruMoPhong(
                    mocBatDauDuLieuDayDu.get(),
                    trangThaiNguonDoiSoat.get(),
                    lyDoThieuNguonDoiSoat.get(),
                    phienListMoi,
                    List.copyOf(soThuTienDocLapTheoMaThu.values())
            );
            luuRaKhoDocLap(snapshotMoi);

            phienTheoMaYeuCau.put(yeuCau.maYeuCauNap(), phienMoi);
            maYeuCauTheoMaYDinh.put(yeuCau.maYDinh(), yeuCau.maYeuCauNap());
            return phienMoi.toKetQua(false);
        });
    }

    @Override
    public KetQuaXacMinhCallback xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho callbackTho) {
        if (callbackTho == null) {
            return KetQuaXacMinhCallback.tuChoi(
                    null,
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Thiếu thông báo callback từ cổng thanh toán.",
                    null
            );
        }

        // Lớp bảo vệ 1: Tuyệt đối từ chối redirect URL và dữ liệu client tự khai (S3-02, AC-11.2)
        if (callbackTho.nguonGui() == null || !callbackTho.nguonGui().laNguonDangTinCay()) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY,
                    "Từ chối nguồn không đáng tin cậy: tuyệt đối không dùng redirect URL hay dữ liệu client làm nguồn cộng tiền.",
                    callbackTho.maSuKienWebhook()
            );
        }

        // Lớp bảo vệ 2: Xác minh chữ ký HMAC-SHA256 hằng thời gian trên raw payload
        Instant now = callbackTho.thoiDiemTiepNhan() != null ? callbackTho.thoiDiemTiepNhan() : clock.instant();
        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy ketQuaChuKy = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                properties.getWebhookSecret(),
                properties.getPreviousWebhookSecret(),
                callbackTho.thoiDiemKyHeader(),
                callbackTho.chuKyHeader(),
                callbackTho.rawPayload(),
                now,
                properties.getSignatureMaxFutureSkewSeconds(),
                properties.getSignatureMaxAgeSeconds()
        );
        if (!ketQuaChuKy.hopLe()) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    ketQuaChuKy.maLoi(),
                    ketQuaChuKy.thongDiep(),
                    callbackTho.maSuKienWebhook()
            );
        }

        // Lớp bảo vệ 3: Phân tích JSON payload và kiểm tra chặt mã/tiền/VND/trạng thái
        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(callbackTho.rawPayload());
        } catch (Exception ex) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Nội dung JSON callback không hợp lệ.",
                    callbackTho.maSuKienWebhook()
            );
        }
        if (root == null || !root.isObject()) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Payload callback phải là đối tượng JSON.",
                    callbackTho.maSuKienWebhook()
            );
        }

        String maYeuCauNap = docChuoi(root, "maYeuCauNap");
        String maThuTienCong = docChuoi(root, "maThuTienCong");
        String donViTienTe = docChuoi(root, "donViTienTe");
        String trangThaiRaw = docChuoi(root, "trangThai");
        String thoiDiemThanhToanRaw = docChuoi(root, "thoiDiemThanhToanTaiCong");
        String maLoiCong = docChuoi(root, "maLoiCong");
        BigDecimal soTienVnd = docSoTien(root, "soTienVnd");

        if (maYeuCauNap == null) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP,
                    "Thiếu mã yêu cầu nạp (maYeuCauNap) trong thông báo callback.",
                    callbackTho.maSuKienWebhook()
            );
        }

        if (donViTienTe == null || !DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN.equals(donViTienTe)) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.SAI_DON_VI_TIEN_TE,
                    "Đơn vị tiền tệ trên callback không phải VND (nhận được: " + donViTienTe + ").",
                    callbackTho.maSuKienWebhook()
            );
        }

        if (soTienVnd == null
                || soTienVnd.compareTo(BigDecimal.ZERO) <= 0
                || soTienVnd.stripTrailingZeros().scale() > 0) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN,
                    "Số tiền trên callback phải là số nguyên dương VND.",
                    callbackTho.maSuKienWebhook()
            );
        }

        final TrangThaiKetQuaCong trangThai;
        try {
            trangThai = TrangThaiKetQuaCong.tuMa(trangThaiRaw);
        } catch (IllegalArgumentException ex) {
            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Trạng thái kết quả trên callback không hợp lệ: " + trangThaiRaw,
                    callbackTho.maSuKienWebhook()
            );
        }

        // Lớp bảo vệ 4: Tra cứu chéo với sổ phiên & sổ thu tiền độc lập tại cổng (server-to-server)
        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();

            PhienCongNoiBo phien = phienTheoMaYeuCau.get(maYeuCauNap);
            if (phien == null) {
                return KetQuaXacMinhCallback.tuChoi(
                        callbackTho.nguonGui(),
                        LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP,
                        "Không tìm thấy phiên thanh toán khớp mã yêu cầu nạp " + maYeuCauNap + " tại cổng.",
                        callbackTho.maSuKienWebhook()
                );
            }

            if (phien.soTienVnd().compareTo(soTienVnd) != 0) {
                return KetQuaXacMinhCallback.tuChoi(
                        callbackTho.nguonGui(),
                        LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN,
                        "Số tiền trên callback (" + soTienVnd.toPlainString()
                                + " VND) không khớp số tiền phiên gốc (" + phien.soTienVnd().toPlainString() + " VND).",
                        callbackTho.maSuKienWebhook()
                );
            }

            if (trangThai == TrangThaiKetQuaCong.THANH_CONG) {
                if (maThuTienCong == null) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.THIEU_MA_THU_TIEN_CONG,
                            "Thông báo thành công thiếu mã thu tiền cổng duy nhất (maThuTienCong).",
                            callbackTho.maSuKienWebhook()
                    );
                }
                Instant thoiDiemThanhToan = phanTichInstant(thoiDiemThanhToanRaw);
                if (thoiDiemThanhToan == null) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.THIEU_THOI_DIEM_THANH_TOAN,
                            "Thông báo thành công thiếu hoặc sai định dạng thời điểm thanh toán tại cổng.",
                            callbackTho.maSuKienWebhook()
                    );
                }

                KhoanThuNoiBo khoanThuGoc = soThuTienDocLapTheoMaThu.get(maThuTienCong);
                if (khoanThuGoc == null) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.KHONG_TIM_THAY_BANG_CHUNG_CONG,
                            "Không tìm thấy bản ghi thu tiền tương ứng mã " + maThuTienCong + " trên nguồn cổng.",
                            callbackTho.maSuKienWebhook()
                    );
                }
                if (!khoanThuGoc.maYeuCauNap().equals(maYeuCauNap)) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.SAI_MA_YEU_CAU_NAP,
                            "Mã thu tiền " + maThuTienCong + " không thuộc yêu cầu nạp " + maYeuCauNap + ".",
                            callbackTho.maSuKienWebhook()
                    );
                }
                if (khoanThuGoc.soTienVnd().compareTo(soTienVnd) != 0) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN,
                            "Số tiền trên callback không khớp khoản thu thực tế lưu tại cổng.",
                            callbackTho.maSuKienWebhook()
                    );
                }
                if (!DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN.equals(khoanThuGoc.donViTienTe())
                        || khoanThuGoc.trangThaiTaiCong() != TrangThaiKetQuaCong.THANH_CONG
                        || !khoanThuGoc.thoiDiemThanhToanTaiCong().equals(thoiDiemThanhToan)) {
                    return KetQuaXacMinhCallback.tuChoi(
                            callbackTho.nguonGui(),
                            LyDoTuChoiXacMinhCallback.KHOAN_THU_CONG_KHONG_KHOP,
                            "Trạng thái, đơn vị tiền tệ hoặc thời điểm thanh toán trên callback không khớp nguồn cổng.",
                            callbackTho.maSuKienWebhook()
                    );
                }

                if (!khoanThuGoc.daGuiCallback()) {
                    chanGhiKhiSoBiHong();
                    KhoanThuNoiBo capNhat = khoanThuGoc.voiDaGuiCallback(true);
                    Map<String, KhoanThuNoiBo> khoanThuMoi = new LinkedHashMap<>(soThuTienDocLapTheoMaThu);
                    khoanThuMoi.put(maThuTienCong, capNhat);
                    luuRaKhoDocLap(new KhoLuuTruMoPhong(
                            mocBatDauDuLieuDayDu.get(),
                            trangThaiNguonDoiSoat.get(),
                            lyDoThieuNguonDoiSoat.get(),
                            List.copyOf(phienTheoMaYeuCau.values()),
                            List.copyOf(khoanThuMoi.values())
                    ));
                    soThuTienDocLapTheoMaThu.put(maThuTienCong, capNhat);
                }

                BangChungThuTienCong bangChung = new BangChungThuTienCong(
                        khoanThuGoc.maThuTienCong(),
                        khoanThuGoc.maYeuCauNap(),
                        khoanThuGoc.maPhienCong(),
                        khoanThuGoc.soTienVnd(),
                        khoanThuGoc.donViTienTe(),
                        khoanThuGoc.trangThaiTaiCong(),
                        khoanThuGoc.thoiDiemThanhToanTaiCong(),
                        null,
                        maNhaCungCap(),
                        CheDoCongThanhToan.MO_PHONG,
                        true,
                        NHAN_MO_PHONG
                );
                return KetQuaXacMinhCallback.thanhCong(
                        callbackTho.nguonGui(),
                        callbackTho.maSuKienWebhook(),
                        bangChung,
                        NHAN_MO_PHONG + " Xác minh chữ ký và đối chiếu nguồn thu tiền cổng thành công."
                );
            }

            if (trangThai == TrangThaiKetQuaCong.THAT_BAI || trangThai == TrangThaiKetQuaCong.DA_HUY) {
                Instant thoiDiemSuKien = phanTichInstant(thoiDiemThanhToanRaw);
                BangChungThuTienCong bangChung = new BangChungThuTienCong(
                        maThuTienCong,
                        phien.maYeuCauNap(),
                        phien.maPhienCong(),
                        phien.soTienVnd(),
                        phien.donViTienTe(),
                        trangThai,
                        thoiDiemSuKien,
                        maLoiCong,
                        maNhaCungCap(),
                        CheDoCongThanhToan.MO_PHONG,
                        true,
                        NHAN_MO_PHONG
                );
                return KetQuaXacMinhCallback.thanhCong(
                        callbackTho.nguonGui(),
                        callbackTho.maSuKienWebhook(),
                        bangChung,
                        NHAN_MO_PHONG + " Xác minh thành công thông báo trạng thái " + trangThai.getMa() + " từ cổng."
                );
            }

            return KetQuaXacMinhCallback.tuChoi(
                    callbackTho.nguonGui(),
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Không chấp nhận callback với trạng thái chưa kết thúc: " + trangThai.getMa(),
                    callbackTho.maSuKienWebhook()
            );
        });
    }

    @Override
    public Optional<BangChungThuTienCong> traCuuBangChungThuTien(String maYeuCauNap, String maThuTienCong) {
        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            KhoanThuNoiBo found = null;
            if (maThuTienCong != null && !maThuTienCong.isBlank()) {
                found = soThuTienDocLapTheoMaThu.get(maThuTienCong.trim());
                if (found != null && maYeuCauNap != null && !maYeuCauNap.isBlank()
                        && !found.maYeuCauNap().equals(maYeuCauNap.trim())) {
                    return Optional.empty();
                }
            } else if (maYeuCauNap != null && !maYeuCauNap.isBlank()) {
                String maThu = maThuThanhCongTheoMaYeuCau.get(maYeuCauNap.trim());
                if (maThu != null) {
                    found = soThuTienDocLapTheoMaThu.get(maThu);
                }
            }
            if (found == null) {
                return Optional.empty();
            }
            return Optional.of(new BangChungThuTienCong(
                    found.maThuTienCong(),
                    found.maYeuCauNap(),
                    found.maPhienCong(),
                    found.soTienVnd(),
                    found.donViTienTe(),
                    found.trangThaiTaiCong(),
                    found.thoiDiemThanhToanTaiCong(),
                    null,
                    maNhaCungCap(),
                    CheDoCongThanhToan.MO_PHONG,
                    true,
                    NHAN_MO_PHONG
            ));
        });
    }

    @Override
    public NguonDoiSoatDocLap layNguonThuTienDocLapTheoKy(Instant tuLuc, Instant denLuc) {
        Objects.requireNonNull(tuLuc, "tuLuc không được null");
        Objects.requireNonNull(denLuc, "denLuc không được null");
        if (!denLuc.isAfter(tuLuc)) {
            throw new IllegalArgumentException("Kỳ đối soát không hợp lệ: denLuc phải lớn hơn tuLuc.");
        }

        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            Instant mocChot = clock.instant();
            String maNguon = "SIM_RECON_" + tuLuc.getEpochSecond() + "_" + denLuc.getEpochSecond();
            TrangThaiNguonDoiSoat trangThaiHienTai = trangThaiNguonDoiSoat.get();
            Instant mocDayDu = mocBatDauDuLieuDayDu.get();
            boolean kyDuocBaoPhu = mocDayDu != null && !tuLuc.isBefore(mocDayDu);

            if (!trangThaiHienTai.coDuLieuHopLeDeDoiSoat() || !kyDuocBaoPhu) {
                TrangThaiNguonDoiSoat trangThaiTraVe = !trangThaiHienTai.coDuLieuHopLeDeDoiSoat()
                        ? trangThaiHienTai
                        : TrangThaiNguonDoiSoat.THIEU_NGUON;
                String lyDo = lyDoThieuNguonDoiSoat.get();
                if (lyDo == null || lyDo.isBlank()) {
                    lyDo = mocDayDu == null
                            ? NHAN_MO_PHONG + " Chưa có dữ liệu hoặc xác nhận sẵn sàng từ sổ thu tiền độc lập của cổng cho kỳ đối soát."
                            : NHAN_MO_PHONG + " Sổ thu tiền độc lập của cổng chỉ có dữ liệu đầy đủ từ mốc " + mocDayDu
                            + ", không bao phủ đầu kỳ " + tuLuc + ".";
                }
                String checksumThieu = QuyTacChuKyCallbackHmacSha256.bamSha256Hex(
                        maNguon + "|" + trangThaiTraVe.getMa() + "|" + tuLuc + "|" + denLuc + "|" + mocChot
                );
                return new NguonDoiSoatDocLap(
                        maNguon,
                        TEN_NGUON_DOI_SOAT_MO_PHONG,
                        maNhaCungCap(),
                        CheDoCongThanhToan.MO_PHONG,
                        true,
                        NHAN_MO_PHONG,
                        tuLuc,
                        denLuc,
                        mocChot,
                        trangThaiTraVe,
                        lyDo,
                        List.of(),
                        0,
                        BigDecimal.ZERO,
                        checksumThieu
                );
            }

            // Lọc kỳ nửa mở [tuLuc, denLuc) và không vượt quá mốc chốt công bố (<= mocChot) dưới cùng khóa đồng bộ (UC-22, Q35)
            List<KhoanThuDoiSoatDocLap> danhSach = new ArrayList<>();
            BigDecimal tongTien = BigDecimal.ZERO;
            for (KhoanThuNoiBo item : soThuTienDocLapTheoMaThu.values()) {
                Instant thoiDiemThu = item.thoiDiemThanhToanTaiCong();
                if (item.trangThaiTaiCong() == TrangThaiKetQuaCong.THANH_CONG
                        && !thoiDiemThu.isBefore(tuLuc)
                        && thoiDiemThu.isBefore(denLuc)
                        && !thoiDiemThu.isAfter(mocChot)) {
                    danhSach.add(new KhoanThuDoiSoatDocLap(
                            item.maThuTienCong(),
                            item.maYeuCauNap(),
                            item.maPhienCong(),
                            item.soTienVnd(),
                            item.donViTienTe(),
                            item.trangThaiTaiCong(),
                            item.thoiDiemThanhToanTaiCong(),
                            item.daGuiCallback(),
                            true,
                            NHAN_MO_PHONG + " " + maNhaCungCap(),
                            item.ghiChu()
                    ));
                    tongTien = tongTien.add(item.soTienVnd());
                }
            }
            danhSach.sort(Comparator.comparing(KhoanThuDoiSoatDocLap::thoiDiemThanhToanTaiCong)
                    .thenComparing(KhoanThuDoiSoatDocLap::maThuTienCong));

            String checksum = tinhChecksumNguonDoiSoat(maNguon, tuLuc, denLuc, mocChot, danhSach);
            return new NguonDoiSoatDocLap(
                    maNguon,
                    TEN_NGUON_DOI_SOAT_MO_PHONG,
                    maNhaCungCap(),
                    CheDoCongThanhToan.MO_PHONG,
                    true,
                    NHAN_MO_PHONG,
                    tuLuc,
                    denLuc,
                    mocChot,
                    TrangThaiNguonDoiSoat.SAN_SANG,
                    null,
                    danhSach,
                    danhSach.size(),
                    tongTien,
                    checksum
            );
        });
    }

    // =========================================================================
    // API GIẢ LẬP CÓ NHÃN [MÔ PHỎNG] PHỤC VỤ KIỂM THỬ S3-02, S3-05, S3-06, S3-10, S3-12
    // =========================================================================

    /** Tra phiên thanh toán mô phỏng theo mã yêu cầu nạp, phục vụ trang thanh toán giả lập. */
    public Optional<KetQuaPhienThanhToan> timPhienTheoMaYeuCauNap(String maYeuCauNap) {
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            return Optional.empty();
        }
        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            return Optional.ofNullable(phienTheoMaYeuCau.get(maYeuCauNap.trim())).map(phien -> phien.toKetQua(true));
        });
    }

    /**
     * Tạo thông báo callback giả lập theo kịch bản chuẩn (đúng hạn, muộn, trùng, sai chữ ký,
     * sai mã, sai tiền, sai VND, thất bại, hủy, nguồn redirect/client).
     */
    public ThongBaoCallbackTho taoCallbackGiaLap(String maYeuCauNap, KichBanGiaLapCallback kichBan) {
        return taoCallbackGiaLap(maYeuCauNap, kichBan, TuyChonGiaLapCallback.macDinh());
    }

    public ThongBaoCallbackTho taoCallbackGiaLap(
            String maYeuCauNap,
            KichBanGiaLapCallback kichBan,
            TuyChonGiaLapCallback tuyChon
    ) {
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        Objects.requireNonNull(kichBan, "kichBan không được null");
        TuyChonGiaLapCallback opt = tuyChon != null ? tuyChon : TuyChonGiaLapCallback.macDinh();

        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();

            PhienCongNoiBo phien = phienTheoMaYeuCau.get(maYeuCauNap.trim());
            if (phien == null) {
                throw new IllegalArgumentException(
                        "Chưa tồn tại phiên thanh toán mô phỏng cho maYeuCauNap=" + maYeuCauNap
                );
            }

            String maSuKien = opt.maSuKienWebhookTuyChinh() != null && !opt.maSuKienWebhookTuyChinh().isBlank()
                    ? opt.maSuKienWebhookTuyChinh().trim()
                    : "SIM_EVT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

            return switch (kichBan) {
            case DUNG_HAN -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null
                        ? opt.thoiDiemKyCallback()
                        : thoiDiemThu.plusSeconds(2);
                KhoanThuNoiBo khoanThu = ghiHoacLayKhoanThuThanhCong(
                        phien, opt.maThuTienCongTuyChinh(), thoiDiemThu, true,
                        NHAN_MO_PHONG + " Thanh toán thành công trong hạn 5 phút"
                );
                yield dongGoiWebhookHopLe(khoanThu.maYeuCauNap(), khoanThu.maThuTienCong(), phien.maPhienCong(),
                        khoanThu.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, khoanThu.thoiDiemThanhToanTaiCong(), null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case THANH_TOAN_TRONG_HAN_CALLBACK_MUON -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.hanThanhToan().minusSeconds(30);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null
                        ? opt.thoiDiemKyCallback()
                        : phien.hanThanhToan().plusSeconds(600);
                KhoanThuNoiBo khoanThu = ghiHoacLayKhoanThuThanhCong(
                        phien, opt.maThuTienCongTuyChinh(), thoiDiemThu, true,
                        NHAN_MO_PHONG + " Thanh toán trong hạn nhưng callback gửi muộn"
                );
                yield dongGoiWebhookHopLe(khoanThu.maYeuCauNap(), khoanThu.maThuTienCong(), phien.maPhienCong(),
                        khoanThu.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, khoanThu.thoiDiemThanhToanTaiCong(), null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case THANH_TOAN_QUA_HAN -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.hanThanhToan().plusSeconds(120);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null
                        ? opt.thoiDiemKyCallback()
                        : thoiDiemThu.plusSeconds(3);
                KhoanThuNoiBo khoanThu = ghiHoacLayKhoanThuThanhCong(
                        phien, opt.maThuTienCongTuyChinh(), thoiDiemThu, true,
                        NHAN_MO_PHONG + " Thanh toán thực sự quá hạn 5 phút tại cổng"
                );
                yield dongGoiWebhookHopLe(khoanThu.maYeuCauNap(), khoanThu.maThuTienCong(), phien.maPhienCong(),
                        khoanThu.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, khoanThu.thoiDiemThanhToanTaiCong(), null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case TRUNG_LAP -> {
                String maThuDaCo = maThuThanhCongTheoMaYeuCau.get(phien.maYeuCauNap());
                KhoanThuNoiBo khoanThu = maThuDaCo != null
                        ? soThuTienDocLapTheoMaThu.get(maThuDaCo)
                        : ghiHoacLayKhoanThuThanhCong(
                                phien,
                                opt.maThuTienCongTuyChinh(),
                                opt.thoiDiemThanhToanTaiCong() != null
                                        ? opt.thoiDiemThanhToanTaiCong()
                                        : phien.taoLuc().plusSeconds(60),
                                true,
                                NHAN_MO_PHONG + " Thanh toán thành công (chuẩn bị gửi lặp callback)"
                        );
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : clock.instant();
                yield dongGoiWebhookHopLe(khoanThu.maYeuCauNap(), khoanThu.maThuTienCong(), phien.maPhienCong(),
                        khoanThu.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, khoanThu.thoiDiemThanhToanTaiCong(), null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case SAI_CHU_KY -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : clock.instant();
                String maThuGia = opt.maThuTienCongTuyChinh() != null
                        ? opt.maThuTienCongTuyChinh()
                        : "SIM_FORGED_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), maThuGia, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        thoiDiemKy, maSuKien, true, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case SAI_MA_YEU_CAU -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : clock.instant();
                String maYeuCauGia = opt.maYeuCauNapGia() != null && !opt.maYeuCauNapGia().isBlank()
                        ? opt.maYeuCauNapGia().trim()
                        : "SAI_MA_" + phien.maYeuCauNap();
                String maThu = "SIM_BAD_REF_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(maYeuCauGia, maThu, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case SAI_SO_TIEN -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : clock.instant();
                BigDecimal soTienSai = opt.soTienGia() != null
                        ? opt.soTienGia()
                        : phien.soTienVnd().add(new BigDecimal("10000"));
                String maThu = "SIM_BAD_AMT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), maThu, phien.maPhienCong(),
                        soTienSai, DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case SAI_DON_VI_TIEN_TE -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : clock.instant();
                String donViSai = opt.donViTienTeGia() != null && !opt.donViTienTeGia().isBlank()
                        ? opt.donViTienTeGia().trim()
                        : "USD";
                String maThu = "SIM_BAD_CCY_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), maThu, phien.maPhienCong(),
                        phien.soTienVnd(), donViSai,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case THAT_BAI -> {
                Instant thoiDiemSuKien = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(45);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : thoiDiemSuKien;
                String maLoi = opt.maLoiCong() != null && !opt.maLoiCong().isBlank()
                        ? opt.maLoiCong().trim()
                        : "SIM_NGAN_HANG_TU_CHOI";
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), null, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THAT_BAI, thoiDiemSuKien, maLoi,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case DA_HUY -> {
                Instant thoiDiemSuKien = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(45);
                Instant thoiDiemKy = opt.thoiDiemKyCallback() != null ? opt.thoiDiemKyCallback() : thoiDiemSuKien;
                String maLoi = opt.maLoiCong() != null && !opt.maLoiCong().isBlank()
                        ? opt.maLoiCong().trim()
                        : "NGUOI_DUNG_HUY_TAI_CONG";
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), null, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.DA_HUY, thoiDiemSuKien, maLoi,
                        thoiDiemKy, maSuKien, false, NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN);
            }
            case NGUON_REDIRECT_URL -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                String maThu = "SIM_REDIR_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), maThu, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        clock.instant(), maSuKien, false, NguonXacNhanThanhToan.REDIRECT_URL_CLIENT);
            }
            case NGUON_CLIENT_TU_KHAI -> {
                Instant thoiDiemThu = opt.thoiDiemThanhToanTaiCong() != null
                        ? opt.thoiDiemThanhToanTaiCong()
                        : phien.taoLuc().plusSeconds(60);
                String maThu = "SIM_CLIENT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                yield dongGoiWebhookHopLe(phien.maYeuCauNap(), maThu, phien.maPhienCong(),
                        phien.soTienVnd(), DoiChieuKhoanThuNapVi.DON_VI_TIEN_TE_CHUAN,
                        TrangThaiKetQuaCong.THANH_CONG, thoiDiemThu, null,
                        clock.instant(), maSuKien, false, NguonXacNhanThanhToan.DU_LIEU_CLIENT_TU_KHAI);
            }
        };
        });
    }

    /**
     * Ghi nhận khoản thu thành công trực tiếp vào sổ thu tiền độc lập của cổng NHƯNG KHÔNG gửi callback
     * (mô phỏng sự cố mất webhook — phục vụ tra cứu khôi phục UC-10 và phát hiện lệch đối soát AC-13.2).
     */
    public BangChungThuTienCong ghiNhanThuTienDocLapKhongGuiCallback(
            String maYeuCauNap,
            Instant thoiDiemThanhToanTaiCong,
            String ghiChu
    ) {
        if (maYeuCauNap == null || maYeuCauNap.isBlank()) {
            throw new IllegalArgumentException("maYeuCauNap không được để trống.");
        }
        return thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            chanGhiKhiSoBiHong();
            PhienCongNoiBo phien = phienTheoMaYeuCau.get(maYeuCauNap.trim());
            if (phien == null) {
                throw new IllegalArgumentException("Chưa tồn tại phiên thanh toán mô phỏng cho maYeuCauNap=" + maYeuCauNap);
            }
            Instant thoiDiem = thoiDiemThanhToanTaiCong != null ? thoiDiemThanhToanTaiCong : clock.instant();
            String note = (ghiChu != null && !ghiChu.isBlank())
                    ? NHAN_MO_PHONG + " " + ghiChu.trim()
                    : NHAN_MO_PHONG + " Cổng đã thu tiền nhưng mất callback (chỉ có trên nguồn đối soát độc lập)";
            KhoanThuNoiBo khoanThu = ghiHoacLayKhoanThuThanhCong(phien, null, thoiDiem, false, note);
            return new BangChungThuTienCong(
                    khoanThu.maThuTienCong(),
                    khoanThu.maYeuCauNap(),
                    khoanThu.maPhienCong(),
                    khoanThu.soTienVnd(),
                    khoanThu.donViTienTe(),
                    khoanThu.trangThaiTaiCong(),
                    khoanThu.thoiDiemThanhToanTaiCong(),
                    null,
                    maNhaCungCap(),
                    CheDoCongThanhToan.MO_PHONG,
                    true,
                    NHAN_MO_PHONG
            );
        });
    }

    public void datLoiTaoPhienTamThoi(boolean batLoi) {
        this.loiTaoPhienTamThoi.set(batLoi);
    }

    void datLoiThayTepMotLanChoTest(boolean batLoi) {
        this.loiThayTepMotLan.set(batLoi);
    }

    public void datTrangThaiNguonDoiSoat(TrangThaiNguonDoiSoat trangThai, String lyDo) {
        Objects.requireNonNull(trangThai, "trangThai không được null");
        thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            chanGhiKhiSoBiHong();
            Instant mocMoi = trangThai == TrangThaiNguonDoiSoat.SAN_SANG
                    ? Instant.EPOCH
                    : mocBatDauDuLieuDayDu.get();
            luuRaKhoDocLap(new KhoLuuTruMoPhong(
                    mocMoi,
                    trangThai,
                    lyDo,
                    List.copyOf(phienTheoMaYeuCau.values()),
                    List.copyOf(soThuTienDocLapTheoMaThu.values())
            ));
            this.trangThaiNguonDoiSoat.set(trangThai);
            this.lyDoThieuNguonDoiSoat.set(lyDo);
            this.mocBatDauDuLieuDayDu.set(mocMoi);
            return null;
        });
    }

    /**
     * Xác nhận mốc thời điểm bắt đầu có dữ liệu đầy đủ trong sổ thu tiền độc lập của cổng mô phỏng
     * (chỉ dùng khi khôi phục hoặc xác nhận kỳ đối soát đã đủ dữ liệu).
     */
    public void xacNhanDuLieuDayDuTuMoc(Instant mocBatDau) {
        Objects.requireNonNull(mocBatDau, "mocBatDau không được null");
        thucThiTrongKhoaKho(() -> {
            napTuKhoDocLap();
            chanGhiKhiSoBiHong();
            luuRaKhoDocLap(new KhoLuuTruMoPhong(
                    mocBatDau,
                    TrangThaiNguonDoiSoat.SAN_SANG,
                    null,
                    List.copyOf(phienTheoMaYeuCau.values()),
                    List.copyOf(soThuTienDocLapTheoMaThu.values())
            ));
            this.mocBatDauDuLieuDayDu.set(mocBatDau);
            this.trangThaiNguonDoiSoat.set(TrangThaiNguonDoiSoat.SAN_SANG);
            this.lyDoThieuNguonDoiSoat.set(null);
            return null;
        });
    }

    public void xoaDuLieuMoPhong() {
        thucThiTrongKhoaKho(() -> {
            xoaTepKhoDocLap();
            phienTheoMaYeuCau.clear();
            maYeuCauTheoMaYDinh.clear();
            soThuTienDocLapTheoMaThu.clear();
            maThuThanhCongTheoMaYeuCau.clear();
            loiTaoPhienTamThoi.set(false);
            loiThayTepMotLan.set(false);
            soBiHong.set(false);
            mocBatDauDuLieuDayDu.set(null);
            trangThaiNguonDoiSoat.set(TrangThaiNguonDoiSoat.SAN_SANG);
            lyDoThieuNguonDoiSoat.set(null);
            return null;
        });
    }

    private KhoanThuNoiBo ghiHoacLayKhoanThuThanhCong(
            PhienCongNoiBo phien,
            String maThuTuyChinh,
            Instant thoiDiemThanhToan,
            boolean daGuiCallback,
            String ghiChu
    ) {
        String maThuHienCo = maThuThanhCongTheoMaYeuCau.get(phien.maYeuCauNap());
        if (maThuHienCo != null) {
            KhoanThuNoiBo existing = soThuTienDocLapTheoMaThu.get(maThuHienCo);
            if (existing != null) {
                if (maThuTuyChinh != null && !maThuTuyChinh.isBlank()
                        && !existing.maThuTienCong().equals(maThuTuyChinh.trim())) {
                    throw new IllegalStateException(
                            "Xung đột mã thu tiền cổng: yêu cầu nạp " + phien.maYeuCauNap()
                                    + " đã gắn với mã thu tiền " + existing.maThuTienCong()
                    );
                }
                return existing;
            }
        }
        String maThuMoi = (maThuTuyChinh != null && !maThuTuyChinh.isBlank())
                ? maThuTuyChinh.trim()
                : "SIM_COL_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);

        KhoanThuNoiBo chuSoHuuHienTai = soThuTienDocLapTheoMaThu.get(maThuMoi);
        if (chuSoHuuHienTai != null && !chuSoHuuHienTai.maYeuCauNap().equals(phien.maYeuCauNap())) {
            throw new IllegalStateException(
                    "Xung đột mã thu tiền cổng: mã " + maThuMoi
                            + " đã thuộc về yêu cầu nạp " + chuSoHuuHienTai.maYeuCauNap()
            );
        }

        KhoanThuNoiBo moi = new KhoanThuNoiBo(
                maThuMoi,
                phien.maYeuCauNap(),
                phien.maPhienCong(),
                phien.soTienVnd(),
                phien.donViTienTe(),
                TrangThaiKetQuaCong.THANH_CONG,
                thoiDiemThanhToan,
                daGuiCallback,
                ghiChu
        );

        Instant clockNow = clock.instant();
        Instant mocHienTai = mocBatDauDuLieuDayDu.get();
        Instant mocMoi = mocHienTai != null
                ? mocHienTai
                : (thoiDiemThanhToan.isAfter(clockNow) ? thoiDiemThanhToan : clockNow);

        List<KhoanThuNoiBo> khoanThuListMoi = new ArrayList<>(soThuTienDocLapTheoMaThu.values());
        khoanThuListMoi.add(moi);
        KhoLuuTruMoPhong snapshotMoi = new KhoLuuTruMoPhong(
                mocMoi,
                trangThaiNguonDoiSoat.get(),
                lyDoThieuNguonDoiSoat.get(),
                List.copyOf(phienTheoMaYeuCau.values()),
                khoanThuListMoi
        );
        // Ghi tệp thành công trước rồi mới cập nhật trạng thái dùng chung trong RAM (chống mất dữ liệu khi retry sau lỗi I/O)
        luuRaKhoDocLap(snapshotMoi);

        soThuTienDocLapTheoMaThu.put(maThuMoi, moi);
        maThuThanhCongTheoMaYeuCau.put(phien.maYeuCauNap(), maThuMoi);
        mocBatDauDuLieuDayDu.set(mocMoi);
        return moi;
    }

    private ThongBaoCallbackTho dongGoiWebhookHopLe(
            String maYeuCauNap,
            String maThuTienCong,
            String maPhienCong,
            BigDecimal soTienVnd,
            String donViTienTe,
            TrangThaiKetQuaCong trangThai,
            Instant thoiDiemThanhToanTaiCong,
            String maLoiCong,
            Instant thoiDiemKy,
            String maSuKien,
            boolean lamHongChuKy,
            NguonXacNhanThanhToan nguonGui
    ) {
        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("nhanMoPhong", NHAN_MO_PHONG);
        payloadMap.put("laMoPhong", true);
        payloadMap.put("maNhaCungCap", maNhaCungCap());
        payloadMap.put("maSuKien", maSuKien);
        payloadMap.put("maYeuCauNap", maYeuCauNap);
        payloadMap.put("maPhienCong", maPhienCong);
        if (maThuTienCong != null) {
            payloadMap.put("maThuTienCong", maThuTienCong);
        }
        payloadMap.put("soTienVnd", soTienVnd.toPlainString());
        payloadMap.put("donViTienTe", donViTienTe);
        payloadMap.put("trangThai", trangThai.getMa());
        if (thoiDiemThanhToanTaiCong != null) {
            payloadMap.put("thoiDiemThanhToanTaiCong", thoiDiemThanhToanTaiCong.toString());
        }
        if (maLoiCong != null) {
            payloadMap.put("maLoiCong", maLoiCong);
        }

        String rawPayload = OBJECT_MAPPER.writeValueAsString(payloadMap);
        long epochSec = thoiDiemKy.getEpochSecond();
        String chuKy = QuyTacChuKyCallbackHmacSha256.kyDuLieu(properties.getWebhookSecret(), epochSec, rawPayload);
        if (lamHongChuKy) {
            char cuoi = chuKy.charAt(chuKy.length() - 1);
            char doi = (cuoi == '0') ? '1' : '0';
            chuKy = chuKy.substring(0, chuKy.length() - 1) + doi;
        }

        Instant clockNow = clock.instant();
        Instant thoiDiemTiepNhan = thoiDiemKy.isAfter(clockNow) ? thoiDiemKy : clockNow;
        return new ThongBaoCallbackTho(
                nguonGui,
                rawPayload,
                chuKy,
                String.valueOf(epochSec),
                maSuKien,
                maNhaCungCap(),
                thoiDiemTiepNhan
        );
    }

    private String maNhaCungCap() {
        String configured = properties.getProviderCode();
        return configured == null || configured.isBlank()
                ? CongThanhToanProperties.DEFAULT_PROVIDER_CODE
                : configured.trim();
    }

    private static String tinhChecksumNguonDoiSoat(
            String maNguon,
            Instant tuLuc,
            Instant denLuc,
            Instant mocChot,
            List<KhoanThuDoiSoatDocLap> danhSach
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(maNguon).append('|')
                .append(tuLuc).append('|')
                .append(denLuc).append('|')
                .append(mocChot).append('|')
                .append(danhSach.size());
        for (KhoanThuDoiSoatDocLap row : danhSach) {
            sb.append('\n')
                    .append(row.maThuTienCong()).append('|')
                    .append(row.maYeuCauNap()).append('|')
                    .append(row.soTienVnd().toPlainString()).append('|')
                    .append(row.donViTienTe()).append('|')
                    .append(row.trangThaiTaiCong().getMa()).append('|')
                    .append(row.thoiDiemThanhToanTaiCong());
        }
        return QuyTacChuKyCallbackHmacSha256.bamSha256Hex(sb.toString());
    }

    private static String docChuoi(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asString();
        return text != null && !text.isBlank() ? text.trim() : null;
    }

    private static BigDecimal docSoTien(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            if (node.isNumber()) {
                return node.decimalValue();
            }
            if (node.isString()) {
                String text = node.stringValue().trim();
                if (text.isEmpty()) {
                    return null;
                }
                return new BigDecimal(text);
            }
            return null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Instant phanTichInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private <T> T thucThiTrongKhoaKho(Supplier<T> action) {
        if (storePath == null) {
            synchronized (this) {
                return action.get();
            }
        }
        Path normalized = storePath.toAbsolutePath().normalize();
        ReentrantLock jvmLock = KHOA_THEO_DUONG_DAN.computeIfAbsent(normalized, p -> new ReentrantLock());
        jvmLock.lock();
        try {
            Path parent = normalized.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path lockPath = normalized.resolveSibling(normalized.getFileName() + ".lock");
            try (FileChannel channel = FileChannel.open(
                    lockPath,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE
            ); FileLock ignored = acquireProcessLock(channel)) {
                return action.get();
            } catch (IOException ex) {
                throw new IllegalStateException("Không thể khóa tệp sổ thu tiền độc lập tại " + lockPath, ex);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Không thể chuẩn bị thư mục khóa sổ thu tiền tại " + normalized, ex);
        } finally {
            jvmLock.unlock();
        }
    }

    private static FileLock acquireProcessLock(FileChannel channel) throws IOException {
        try {
            return channel.lock();
        } catch (OverlappingFileLockException ex) {
            return null;
        }
    }

    private void napTuKhoDocLap() {
        if (storePath == null || !Files.exists(storePath)) {
            phienTheoMaYeuCau.clear();
            maYeuCauTheoMaYDinh.clear();
            soThuTienDocLapTheoMaThu.clear();
            maThuThanhCongTheoMaYeuCau.clear();
            soBiHong.set(false);
            mocBatDauDuLieuDayDu.set(null);
            trangThaiNguonDoiSoat.set(TrangThaiNguonDoiSoat.SAN_SANG);
            lyDoThieuNguonDoiSoat.set(null);
            return;
        }
        try {
            String raw = Files.readString(storePath, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                danhDauSoBiHong(
                        NHAN_MO_PHONG + " Tệp sổ thu tiền độc lập của cổng mô phỏng bị rỗng; chặn ghi đè để bảo toàn điều tra/khôi phục."
                );
                return;
            }
            KhoLuuTruMoPhong snapshot = OBJECT_MAPPER.readValue(raw, KhoLuuTruMoPhong.class);
            if (snapshot == null || snapshot.phienList() == null || snapshot.khoanThuList() == null) {
                danhDauSoBiHong(
                        NHAN_MO_PHONG + " Tệp sổ thu tiền độc lập thiếu cấu trúc phienList/khoanThuList hoặc chứa JSON null; chặn ghi đè để bảo toàn điều tra/khôi phục."
                );
                return;
            }
            phienTheoMaYeuCau.clear();
            maYeuCauTheoMaYDinh.clear();
            soThuTienDocLapTheoMaThu.clear();
            maThuThanhCongTheoMaYeuCau.clear();

            for (PhienCongNoiBo phien : snapshot.phienList()) {
                phienTheoMaYeuCau.put(phien.maYeuCauNap(), phien);
                maYeuCauTheoMaYDinh.put(phien.maYDinh(), phien.maYeuCauNap());
            }
            for (KhoanThuNoiBo khoanThu : snapshot.khoanThuList()) {
                soThuTienDocLapTheoMaThu.put(khoanThu.maThuTienCong(), khoanThu);
                if (khoanThu.trangThaiTaiCong() == TrangThaiKetQuaCong.THANH_CONG) {
                    maThuThanhCongTheoMaYeuCau.put(khoanThu.maYeuCauNap(), khoanThu.maThuTienCong());
                }
            }
            soBiHong.set(false);
            mocBatDauDuLieuDayDu.set(snapshot.mocBatDauDuLieuDayDu());
            trangThaiNguonDoiSoat.set(
                    snapshot.trangThaiNguonDoiSoat() != null
                            ? snapshot.trangThaiNguonDoiSoat()
                            : TrangThaiNguonDoiSoat.SAN_SANG
            );
            lyDoThieuNguonDoiSoat.set(snapshot.lyDoThieuNguonDoiSoat());
        } catch (Exception ex) {
            danhDauSoBiHong(
                    NHAN_MO_PHONG + " Không đọc được tệp sổ thu tiền độc lập của cổng mô phỏng; chặn ghi đè để bảo toàn khôi phục."
            );
        }
    }

    private void danhDauSoBiHong(String lyDo) {
        phienTheoMaYeuCau.clear();
        maYeuCauTheoMaYDinh.clear();
        soThuTienDocLapTheoMaThu.clear();
        maThuThanhCongTheoMaYeuCau.clear();
        soBiHong.set(true);
        mocBatDauDuLieuDayDu.set(null);
        trangThaiNguonDoiSoat.set(TrangThaiNguonDoiSoat.THIEU_NGUON);
        lyDoThieuNguonDoiSoat.set(lyDo);
    }

    private void chanGhiKhiSoBiHong() {
        if (soBiHong.get()) {
            throw new IllegalStateException(
                    NHAN_MO_PHONG + " Sổ thu tiền độc lập tại " + storePath
                            + " đang bị hỏng hoặc rỗng; chặn ghi đè để bảo toàn dữ liệu khôi phục."
            );
        }
    }

    private void luuRaKhoDocLap(KhoLuuTruMoPhong snapshot) {
        if (storePath == null) {
            return;
        }
        chanGhiKhiSoBiHong();
        Path tmpFile = null;
        try {
            Path parent = storePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String json = OBJECT_MAPPER.writeValueAsString(snapshot);
            tmpFile = storePath.resolveSibling(storePath.getFileName() + ".tmp." + UUID.randomUUID());
            Files.writeString(tmpFile, json, StandardCharsets.UTF_8);
            if (loiThayTepMotLan.compareAndSet(true, false)) {
                throw new IOException("Mô phỏng lỗi I/O đúng một lần ở bước thay tệp sổ độc lập.");
            }
            try {
                Files.move(tmpFile, storePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmpFile, storePath, StandardCopyOption.REPLACE_EXISTING);
            }
            tmpFile = null;
        } catch (IOException ex) {
            throw new IllegalStateException("Không thể lưu sổ thu tiền độc lập của cổng mô phỏng xuống " + storePath, ex);
        } finally {
            if (tmpFile != null) {
                try {
                    Files.deleteIfExists(tmpFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void xoaTepKhoDocLap() {
        if (storePath == null) {
            return;
        }
        try {
            Files.deleteIfExists(storePath);
        } catch (IOException ex) {
            throw new IllegalStateException("Không thể xóa tệp sổ thu tiền độc lập tại " + storePath, ex);
        }
    }

    private record KhoLuuTruMoPhong(
            Instant mocBatDauDuLieuDayDu,
            TrangThaiNguonDoiSoat trangThaiNguonDoiSoat,
            String lyDoThieuNguonDoiSoat,
            List<PhienCongNoiBo> phienList,
            List<KhoanThuNoiBo> khoanThuList
    ) {
    }

    private record PhienCongNoiBo(
            String maPhienCong,
            String maYeuCauNap,
            String maYDinh,
            UUID taiKhoanId,
            BigDecimal soTienVnd,
            String donViTienTe,
            Instant taoLuc,
            Instant hanThanhToan,
            String urlThanhToan,
            String maNhaCungCap,
            String nhanHienThi
    ) {
        KetQuaPhienThanhToan toKetQua(boolean phatLai) {
            return new KetQuaPhienThanhToan(
                    maPhienCong,
                    maYeuCauNap,
                    maYDinh,
                    soTienVnd,
                    donViTienTe,
                    hanThanhToan,
                    urlThanhToan,
                    maNhaCungCap,
                    CheDoCongThanhToan.MO_PHONG,
                    true,
                    nhanHienThi,
                    phatLai
            );
        }
    }

    private record KhoanThuNoiBo(
            String maThuTienCong,
            String maYeuCauNap,
            String maPhienCong,
            BigDecimal soTienVnd,
            String donViTienTe,
            TrangThaiKetQuaCong trangThaiTaiCong,
            Instant thoiDiemThanhToanTaiCong,
            boolean daGuiCallback,
            String ghiChu
    ) {
        KhoanThuNoiBo voiDaGuiCallback(boolean giaTri) {
            return new KhoanThuNoiBo(
                    maThuTienCong,
                    maYeuCauNap,
                    maPhienCong,
                    soTienVnd,
                    donViTienTe,
                    trangThaiTaiCong,
                    thoiDiemThanhToanTaiCong,
                    giaTri,
                    ghiChu
            );
        }
    }
}
