package com.realestates.backend.wallet.infrastructure.payment.payos;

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
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import com.realestates.backend.wallet.domain.payment.QuyTacChuKyCallbackHmacSha256;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Adapter cổng thanh toán payOS (tiền thật, payOS không có môi trường thử) cho {@link CongThanhToanPort}.
 *
 * <ul>
 *   <li>Mỗi yêu cầu nạp ứng với một link thanh toán; {@code orderCode} là số nguyên do adapter cấp và giữ trong
 *       {@link KhoPhienPayos}, vì payOS không nhận mã yêu cầu nạp dạng chuỗi.</li>
 *   <li>Webhook chỉ được tin khi chữ ký HMAC-SHA256 của {@code data} khớp checksum key.</li>
 *   <li>payOS không có API liệt kê giao dịch theo kỳ: nguồn đối soát được dựng bằng cách hỏi payOS trạng thái
 *       từng link còn treo rồi lấy các link đã thu trong kỳ.</li>
 * </ul>
 */
public class CongThanhToanPayosAdapter implements CongThanhToanPort {

    public static final String TEN_HIEN_THI = "payOS";
    public static final String TIEN_TO_MA_THU = "PAYOS_";
    static final String GHI_CHU = "Cổng payOS dùng tiền thật; cần đủ PAYOS_CLIENT_ID, PAYOS_API_KEY, PAYOS_CHECKSUM_KEY.";

    private static final Logger LOG = LoggerFactory.getLogger(CongThanhToanPayosAdapter.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ZoneId MUI_GIO_VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter GIO_WEBHOOK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String VND = "VND";

    private final PayosProperties props;
    private final KhoPhienPayos kho;
    private final PayosApiClient api;
    private final Clock clock;

    public CongThanhToanPayosAdapter(PayosProperties props, KhoPhienPayos kho, Clock clock) {
        this.props = Objects.requireNonNull(props, "props không được null");
        this.kho = Objects.requireNonNull(kho, "kho không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.api = new PayosApiClient(props);
    }

    @Override
    public ThongTinNhaCungCapCong thongTinNhaCungCap() {
        return new ThongTinNhaCungCapCong(PayosProperties.MA_NHA_CUNG_CAP, TEN_HIEN_THI,
                CheDoCongThanhToan.SAN_XUAT_THAT, false, "", GHI_CHU);
    }

    @Override
    public boolean daCauHinh() {
        return props.duKhoa();
    }

    // ------------------------------------------------------------------ Tạo hoặc tra cứu link thanh toán
    @Override
    public KetQuaPhienThanhToan taoHoacTraCuuPhienThanhToan(YeuCauTaoPhienThanhToan yc) {
        Objects.requireNonNull(yc, "yeuCau không được null");
        if (!daCauHinh()) {
            throw CongThanhToanKhongKhaDungException.chuaCauHinh(GHI_CHU);
        }
        long soTien = yc.soTienVnd().longValueExact();
        PhienPayos phien = kho.timTheoMaYeuCau(yc.maYeuCauNap()).orElseGet(() -> capOrderCode(yc, soTien));
        if (phien.soTienVnd() != soTien) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("Số tiền của link payOS đã lưu khác yêu cầu nạp.");
        }
        if (phien.paymentLinkId() == null || phien.urlThanhToan() == null) {
            phien = taoLinkTaiPayos(phien, yc);
        }
        return new KetQuaPhienThanhToan(phien.paymentLinkId(), yc.maYeuCauNap(), yc.maYDinh(), yc.soTienVnd(), VND,
                yc.hanThanhToan(), phien.urlThanhToan(), PayosProperties.MA_NHA_CUNG_CAP,
                CheDoCongThanhToan.SAN_XUAT_THAT, false, TEN_HIEN_THI, false);
    }

    private PhienPayos capOrderCode(YeuCauTaoPhienThanhToan yc, long soTien) {
        for (int lan = 0; lan < 5; lan++) {
            // Theo mili giây cộng 3 chữ số ngẫu nhiên: tránh trùng khi nhiều CSDL dùng chung một kênh payOS.
            long orderCode = clock.millis() * 1000 + ThreadLocalRandom.current().nextInt(1000);
            PhienPayos moi = new PhienPayos(yc.maYeuCauNap(), orderCode, null, null, soTien, yc.taoLuc(),
                    yc.hanThanhToan(), PhienPayos.CHO_THANH_TOAN, null, null, false);
            if (kho.themNeuChuaCo(moi)) {
                return moi;
            }
            Optional<PhienPayos> daCo = kho.timTheoMaYeuCau(yc.maYeuCauNap());
            if (daCo.isPresent()) {
                return daCo.get();
            }
        }
        throw CongThanhToanKhongKhaDungException.tamGianDoan("Không cấp được mã đơn payOS. Vui lòng thử lại.");
    }

    private PhienPayos taoLinkTaiPayos(PhienPayos phien, YeuCauTaoPhienThanhToan yc) {
        // Lần gọi trước có thể đã tạo link nhưng chưa kịp lưu: hỏi payOS theo orderCode trước khi tạo mới.
        PayosApiClient.PhanHoi daCo = api.traCuu(Long.toString(phien.orderCode()));
        String linkId;
        String url;
        if (daCo.thanhCong()) {
            if (soNguyen(daCo.data().get("amount")) != phien.soTienVnd()) {
                throw CongThanhToanKhongKhaDungException.tamGianDoan("Link payOS có số tiền khác yêu cầu nạp.");
            }
            linkId = PayosApiClient.chuoi(daCo.data().get("id"));
            url = linkId == null ? null : props.getCheckoutBaseUrl() + linkId;
        } else {
            String moTa = "NAP" + String.format(Locale.ROOT, "%06d", phien.orderCode() % 1_000_000);
            PayosApiClient.PhanHoi tao = api.taoLink(phien.orderCode(), phien.soTienVnd(), moTa,
                    urlTuyetDoi(yc.urlQuayLaiHienThi(), props.getReturnUrl()),
                    urlTuyetDoi(null, props.getCancelUrl()), yc.hanThanhToan().getEpochSecond());
            if (!tao.thanhCong()) {
                LOG.warn("payOS từ chối tạo link cho {}: code={} desc={}", yc.maYeuCauNap(), tao.code(), tao.desc());
                throw CongThanhToanKhongKhaDungException.tamGianDoan(
                        "payOS chưa tạo được link thanh toán" + (tao.desc() == null ? "." : ": " + tao.desc()));
            }
            if (soNguyen(tao.data().get("amount")) != phien.soTienVnd()
                    || soNguyen(tao.data().get("orderCode")) != phien.orderCode()) {
                throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS trả link không khớp yêu cầu nạp.");
            }
            linkId = PayosApiClient.chuoi(tao.data().get("paymentLinkId"));
            url = PayosApiClient.chuoi(tao.data().get("checkoutUrl"));
        }
        if (linkId == null || linkId.isBlank() || url == null || !url.startsWith("https://")) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS chưa trả liên kết thanh toán hợp lệ.");
        }
        kho.ganLienKet(phien.maYeuCauNap(), linkId, url);
        return kho.timTheoMaYeuCau(phien.maYeuCauNap()).orElseThrow();
    }

    private static String urlTuyetDoi(String uuTien, String macDinh) {
        if (uuTien != null && (uuTien.startsWith("https://") || uuTien.startsWith("http://"))) {
            return uuTien;
        }
        return macDinh;
    }

    // ------------------------------------------------------------------ Webhook
    @Override
    public KetQuaXacMinhCallback xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho cb) {
        Objects.requireNonNull(cb, "callbackTho không được null");
        NguonXacNhanThanhToan nguon = cb.nguonGui();
        if (nguon != NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.NGUON_KHONG_DANG_TIN_CAY, "Chỉ nhận xác nhận qua webhook payOS.");
        }
        if (!daCauHinh()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.CONG_CHUA_CAU_HINH_BI_MAT, "Chưa cấu hình khóa payOS.");
        }
        JsonNode goc;
        try {
            goc = JSON.readTree(cb.rawPayload() == null ? "" : cb.rawPayload());
        } catch (JacksonException ex) {
            goc = null;
        }
        JsonNode data = goc == null ? null : goc.get("data");
        if (goc == null || !goc.isObject() || data == null || !data.isObject()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE, "Webhook payOS sai định dạng.");
        }
        String chuKy = PayosApiClient.chuoi(goc.get("signature"));
        if (chuKy == null || chuKy.isBlank()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.THIEU_CHU_KY, "Webhook payOS thiếu chữ ký.");
        }
        if (!ChuKyPayos.khop(props.getChecksumKey(), data, chuKy)) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE, "Chữ ký webhook payOS không khớp.");
        }

        // Từ đây dữ liệu đã được payOS ký. Sự kiện không phải khoản thu thành công của hệ thống này thì bỏ qua,
        // gồm cả dữ liệu mẫu payOS gửi khi xác nhận địa chỉ webhook.
        JsonNode thanhCongNode = goc.get("success");
        boolean thatBai = thanhCongNode != null && thanhCongNode.isBoolean() && !thanhCongNode.booleanValue();
        if (thatBai || !PayosApiClient.MA_THANH_CONG.equals(PayosApiClient.chuoi(data.get("code")))) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.SU_KIEN_KHONG_LIEN_QUAN, "Sự kiện payOS không phải khoản thu.");
        }
        JsonNode orderCodeNode = data.get("orderCode");
        if (orderCodeNode == null || !orderCodeNode.isIntegralNumber()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE, "Webhook payOS thiếu orderCode.");
        }
        Optional<PhienPayos> tim = kho.timTheoOrderCode(orderCodeNode.longValue());
        if (tim.isEmpty()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.SU_KIEN_KHONG_LIEN_QUAN, "orderCode không thuộc hệ thống này.");
        }
        PhienPayos phien = tim.get();
        String linkId = PayosApiClient.chuoi(data.get("paymentLinkId"));
        if (linkId == null || linkId.isBlank()
                || phien.paymentLinkId() != null && !phien.paymentLinkId().equals(linkId)) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.KHOAN_THU_CONG_KHONG_KHOP, "paymentLinkId không khớp link đã tạo.");
        }
        JsonNode amountNode = data.get("amount");
        if (amountNode == null || !amountNode.isIntegralNumber()) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.SAI_SO_TIEN_THANH_TOAN, "Webhook payOS thiếu số tiền.");
        }
        String donVi = PayosApiClient.chuoi(data.get("currency"));
        if (donVi != null && !donVi.isBlank() && !VND.equals(donVi.trim())) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.SAI_DON_VI_TIEN_TE, "Webhook payOS không phải VND.");
        }
        Instant thuLuc = docThoiDiem(PayosApiClient.chuoi(data.get("transactionDateTime")));
        if (thuLuc == null) {
            return tuChoi(cb, LyDoTuChoiXacMinhCallback.THIEU_THOI_DIEM_THANH_TOAN, "Webhook payOS thiếu thời điểm thu.");
        }
        long soTien = amountNode.longValue();
        kho.ghiKetQua(phien.maYeuCauNap(), PhienPayos.THANH_CONG, soTien, thuLuc, true);
        PhienPayos sau = kho.timTheoMaYeuCau(phien.maYeuCauNap()).orElse(phien);
        // Phiên đã có kết quả thành công từ trước thì dùng lại đúng số liệu đã lưu để mọi nguồn nhất quán.
        long soTienGhi = sau.thanhCong() && sau.soTienDaThuVnd() != null ? sau.soTienDaThuVnd() : soTien;
        Instant thuLucGhi = sau.thanhCong() && sau.thuTienLuc() != null ? sau.thuTienLuc() : thuLuc;
        return KetQuaXacMinhCallback.thanhCong(nguon, cb.maSuKienWebhook(),
                bangChung(phien.maYeuCauNap(), linkId, soTienGhi, TrangThaiKetQuaCong.THANH_CONG, thuLucGhi),
                "Webhook payOS hợp lệ.");
    }

    private static KetQuaXacMinhCallback tuChoi(ThongBaoCallbackTho cb, LyDoTuChoiXacMinhCallback lyDo, String thongDiep) {
        return KetQuaXacMinhCallback.tuChoi(cb.nguonGui(), lyDo, thongDiep, cb.maSuKienWebhook());
    }

    // ------------------------------------------------------------------ Tra cứu trực tiếp
    @Override
    public Optional<BangChungThuTienCong> traCuuBangChungThuTien(String maYeuCauNap, String maThuTienCong) {
        if (!daCauHinh()) {
            return Optional.empty();
        }
        Optional<PhienPayos> tim = Optional.empty();
        if (maYeuCauNap != null && !maYeuCauNap.isBlank()) {
            tim = kho.timTheoMaYeuCau(maYeuCauNap.trim());
        }
        if (tim.isEmpty() && maThuTienCong != null && maThuTienCong.trim().startsWith(TIEN_TO_MA_THU)) {
            tim = kho.timTheoPaymentLinkId(maThuTienCong.trim().substring(TIEN_TO_MA_THU.length()));
        }
        if (tim.isEmpty() || tim.get().paymentLinkId() == null) {
            return Optional.empty();
        }
        PhienPayos phien = tim.get().daKetThuc() ? tim.get() : lamMoiTuPayos(tim.get());
        if (phien.thanhCong()) {
            return Optional.of(bangChung(phien.maYeuCauNap(), phien.paymentLinkId(), phien.soTienDaThuVnd(),
                    TrangThaiKetQuaCong.THANH_CONG, phien.thuTienLuc()));
        }
        if (phien.daKetThuc()) {
            return Optional.of(bangChung(phien.maYeuCauNap(), phien.paymentLinkId(), phien.soTienVnd(),
                    TrangThaiKetQuaCong.DA_HUY, null));
        }
        return Optional.empty();
    }

    /** Hỏi payOS trạng thái hiện tại của link còn treo và lưu lại nếu đã có kết quả cuối. */
    private PhienPayos lamMoiTuPayos(PhienPayos phien) {
        PayosApiClient.PhanHoi res = api.traCuu(phien.paymentLinkId());
        if (!res.thanhCong()) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS không trả được trạng thái link thanh toán.");
        }
        JsonNode data = res.data();
        String trangThai = PayosApiClient.chuoi(data.get("status"));
        trangThai = trangThai == null ? "" : trangThai.trim().toUpperCase(Locale.ROOT);
        switch (trangThai) {
            case "PAID" -> {
                JsonNode daThu = data.get("amountPaid");
                long soTien = daThu != null && daThu.isIntegralNumber() ? daThu.longValue() : phien.soTienVnd();
                Instant thuLuc = thoiDiemGiaoDichMoiNhat(data.get("transactions"));
                if (thuLuc == null) {
                    // payOS không ghi rõ cấu trúc transactions: thiếu thì lấy thời điểm tra cứu, có ghi log.
                    LOG.warn("payOS báo PAID nhưng không đọc được thời điểm thu của {}", phien.maYeuCauNap());
                    thuLuc = clock.instant();
                }
                kho.ghiKetQua(phien.maYeuCauNap(), PhienPayos.THANH_CONG, soTien, thuLuc, false);
            }
            case "CANCELLED", "EXPIRED", "FAILED" ->
                    kho.ghiKetQua(phien.maYeuCauNap(), PhienPayos.DA_HUY, null, null, false);
            default -> {
                return phien;
            }
        }
        return kho.timTheoMaYeuCau(phien.maYeuCauNap()).orElse(phien);
    }

    private static Instant thoiDiemGiaoDichMoiNhat(JsonNode transactions) {
        Instant moiNhat = null;
        if (transactions != null && transactions.isArray()) {
            for (JsonNode t : transactions) {
                Instant luc = docThoiDiem(PayosApiClient.chuoi(t.get("transactionDateTime")));
                if (luc != null && (moiNhat == null || luc.isAfter(moiNhat))) {
                    moiNhat = luc;
                }
            }
        }
        return moiNhat;
    }

    /** Nhận dạng ISO-8601 có múi giờ, hoặc {@code yyyy-MM-dd HH:mm:ss} theo giờ Việt Nam như webhook payOS. */
    static Instant docThoiDiem(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException ignored) {
            // thử dạng tiếp theo
        }
        try {
            return LocalDateTime.parse(s, GIO_WEBHOOK).atZone(MUI_GIO_VN).toInstant();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static BangChungThuTienCong bangChung(String maYeuCauNap, String linkId, long soTien,
                                                  TrangThaiKetQuaCong trangThai, Instant thuLuc) {
        return new BangChungThuTienCong(TIEN_TO_MA_THU + linkId, maYeuCauNap, linkId, BigDecimal.valueOf(soTien), VND,
                trangThai, thuLuc, null, PayosProperties.MA_NHA_CUNG_CAP, CheDoCongThanhToan.SAN_XUAT_THAT, false, "");
    }

    // ------------------------------------------------------------------ Nguồn đối soát
    @Override
    public NguonDoiSoatDocLap layNguonThuTienDocLapTheoKy(Instant tuLuc, Instant denLuc) {
        Objects.requireNonNull(tuLuc, "tuLuc không được null");
        Objects.requireNonNull(denLuc, "denLuc không được null");
        if (!denLuc.isAfter(tuLuc)) {
            throw new IllegalArgumentException("Kỳ đối soát không hợp lệ: denLuc phải lớn hơn tuLuc.");
        }
        Instant mocChot = clock.instant();
        if (!daCauHinh()) {
            return nguon(tuLuc, denLuc, mocChot, TrangThaiNguonDoiSoat.THIEU_NGUON,
                    "Chưa cấu hình khóa payOS; không được kết luận khớp hoàn toàn.", List.of());
        }
        try {
            // Link tạo trước cuối kỳ mà chưa có kết quả cuối có thể đã được thanh toán trong kỳ.
            for (PhienPayos treo : kho.chuaKetThucTaoTruoc(denLuc)) {
                lamMoiTuPayos(treo);
            }
        } catch (RuntimeException ex) {
            return nguon(tuLuc, denLuc, mocChot, TrangThaiNguonDoiSoat.LOI_KET_NOI_CONG,
                    "Không hỏi được payOS trạng thái các link còn treo: " + ex.getMessage(), List.of());
        }
        List<KhoanThuDoiSoatDocLap> khoanThu = new ArrayList<>();
        for (PhienPayos p : kho.thanhCongTrongKy(tuLuc, denLuc)) {
            khoanThu.add(new KhoanThuDoiSoatDocLap(TIEN_TO_MA_THU + p.paymentLinkId(), p.maYeuCauNap(),
                    p.paymentLinkId(), BigDecimal.valueOf(p.soTienDaThuVnd()), VND, TrangThaiKetQuaCong.THANH_CONG,
                    p.thuTienLuc(), p.daNhanWebhook(), false, TEN_HIEN_THI,
                    p.daNhanWebhook() ? null : "Ghi nhận qua tra cứu payOS, chưa nhận webhook."));
        }
        return nguon(tuLuc, denLuc, mocChot, TrangThaiNguonDoiSoat.SAN_SANG, null, khoanThu);
    }

    private static NguonDoiSoatDocLap nguon(Instant tuLuc, Instant denLuc, Instant mocChot,
                                            TrangThaiNguonDoiSoat trangThai, String lyDoThieu,
                                            List<KhoanThuDoiSoatDocLap> khoanThu) {
        String maNguon = "PAYOS_RECON_" + tuLuc.getEpochSecond() + "_" + denLuc.getEpochSecond();
        BigDecimal tong = BigDecimal.ZERO;
        StringBuilder sb = new StringBuilder(maNguon).append('|').append(trangThai.getMa()).append('|').append(mocChot);
        for (KhoanThuDoiSoatDocLap k : khoanThu) {
            tong = tong.add(k.soTienVnd());
            sb.append('|').append(k.maThuTienCong()).append(':').append(k.soTienVnd().toPlainString())
                    .append(':').append(k.thoiDiemThanhToanTaiCong());
        }
        return new NguonDoiSoatDocLap(maNguon, "Nguồn thu tiền payOS (tra cứu trạng thái từng link)",
                PayosProperties.MA_NHA_CUNG_CAP, CheDoCongThanhToan.SAN_XUAT_THAT, false, "", tuLuc, denLuc, mocChot,
                trangThai, lyDoThieu, khoanThu, khoanThu.size(), tong,
                QuyTacChuKyCallbackHmacSha256.bamSha256Hex(sb.toString()));
    }

    private static long soNguyen(JsonNode n) {
        return n != null && n.isIntegralNumber() ? n.longValue() : Long.MIN_VALUE;
    }
}
