package com.realestates.backend.admin.application;

import com.realestates.backend.admin.dto.ChiTietPhienDoiSoatResponse;
import com.realestates.backend.admin.dto.DongSaiLechDoiSoatDto;
import com.realestates.backend.admin.dto.PhienDoiSoatTomTatResponse;
import com.realestates.backend.admin.dto.TrangPhienDoiSoatResponse;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KhoanThuDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.XuatNguonDoiSoatDocLapPort;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository.ButToanNap;
import com.realestates.backend.wallet.domain.DoiSoatRepository.LanMuaLech;
import com.realestates.backend.wallet.domain.DoiSoatRepository.PhienDoiSoat;
import com.realestates.backend.wallet.domain.DoiSoatRepository.SaiLech;
import com.realestates.backend.wallet.domain.DoiSoatRepository.SoCaiKy;
import com.realestates.backend.wallet.domain.DoiSoatRepository.SoLieuVi;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * UC-22 (S3-10, FR-13, AC-13.1..13.2): đối soát giao dịch tự động 02:00 Asia/Ho_Chi_Minh và thủ công theo kỳ.
 * Gọi cổng lấy nguồn độc lập trước (không giữ khóa DB), rồi đọc sổ ví trong một snapshot và ghi phiên + sai lệch.
 * Chỉ đọc sổ ví, không bao giờ sửa tiền. Thiếu nguồn cổng luôn ghi co_sai_lech, không bao giờ khop_hoan_toan.
 */
@Service
public class DoiSoatService {

    private static final Logger log = LoggerFactory.getLogger(DoiSoatService.class);

    public static final ZoneId MUI_GIO = ZoneId.of("Asia/Ho_Chi_Minh");
    static final String JOB_NAME = "JOB_DOI_SOAT_02H";
    static final String KHOP = "khop_hoan_toan";
    static final String CO_SAI_LECH = "co_sai_lech";
    private static final List<String> TRUONG_CHO_PHEP = List.of("tuNgay", "denNgay", "ghiChu");
    private static final int SO_NGAY_TOI_DA = 366;
    private static final int GHI_CHU_TOI_DA = 500;
    private static final Duration THOI_HAN_DAT_CHO = Duration.ofMinutes(15);

    /** {@code phatLai} = true khi trả lại phiên đã chạy với cùng Idempotency-Key (200 thay vì 201). */
    public record KetQuaChayDoiSoat(ChiTietPhienDoiSoatResponse body, boolean phatLai) {
    }

    /** Nội dung tệp xuất nguồn đối soát. */
    public record TepXuat(String noiDung, boolean laCsv, UUID phienId) {
    }

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final DoiSoatRepository doiSoatRepository;
    private final CongThanhToanPort congThanhToanPort;
    private final XuatNguonDoiSoatDocLapPort xuatNguonPort;
    private final JobLeaseRepository jobLeaseRepository;
    private final Clock clock;
    private final String instanceId = "doi-soat-" + UUID.randomUUID();

    @Autowired
    public DoiSoatService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            DoiSoatRepository doiSoatRepository,
            CongThanhToanPort congThanhToanPort,
            XuatNguonDoiSoatDocLapPort xuatNguonPort,
            JobLeaseRepository jobLeaseRepository
    ) {
        this(permissionAndCsrfService, doiSoatRepository, congThanhToanPort, xuatNguonPort, jobLeaseRepository,
                Clock.systemUTC());
    }

    public DoiSoatService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            DoiSoatRepository doiSoatRepository,
            CongThanhToanPort congThanhToanPort,
            XuatNguonDoiSoatDocLapPort xuatNguonPort,
            JobLeaseRepository jobLeaseRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.doiSoatRepository = Objects.requireNonNull(doiSoatRepository);
        this.congThanhToanPort = Objects.requireNonNull(congThanhToanPort);
        this.xuatNguonPort = Objects.requireNonNull(xuatNguonPort);
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository);
        this.clock = Objects.requireNonNull(clock);
    }

    // =================================================================== Job 02:00 Asia/Ho_Chi_Minh (TS3-027)
    @Scheduled(cron = "0 0 2 * * *", zone = "Asia/Ho_Chi_Minh")
    public void chayTheoLich() {
        try {
            chayTuDong();
        } catch (RuntimeException ex) {
            log.warn("Job đối soát 02:00 lỗi: {}", ex.getMessage());
        }
    }

    /** Đối soát ngày hôm trước theo giờ Việt Nam [00:00, 00:00). Trả phiên đã tạo, rỗng nếu kỳ đã có phiên/không giữ lease. */
    public Optional<ChiTietPhienDoiSoatResponse> chayTuDong() {
        Instant now = clock.instant();
        LocalDate homQua = LocalDate.ofInstant(now, MUI_GIO).minusDays(1);
        Instant tuLuc = homQua.atStartOfDay(MUI_GIO).toInstant();
        Instant denLuc = homQua.plusDays(1).atStartOfDay(MUI_GIO).toInstant();
        if (doiSoatRepository.coPhienTuDongHieuLuc(tuLuc, denLuc)) {
            return Optional.empty();
        }
        Optional<String> token = jobLeaseRepository.acquireLeaseToken(JOB_NAME, instanceId, Duration.ofMinutes(15), now);
        if (token.isEmpty()) {
            return Optional.empty();
        }
        try {
            KetQuaTinh kq = tinh(UUID.randomUUID(), null, DoiSoatRepository.TU_DONG, null, null, null, tuLuc, denLuc, null);
            // s3-03 §4.4: chỉ công bố khi lease (fencing token) còn hiệu lực; instance đã mất lease không ghi gì.
            boolean conLease = jobLeaseRepository.executeWithValidLease(JOB_NAME, token.get(), clock.instant(),
                    () -> doiSoatRepository.luu(kq.phien(), kq.saiLech()));
            return conLease ? Optional.of(chiTiet(kq.phien())) : Optional.empty();
        } catch (DuplicateKeyException ex) {
            return Optional.empty();
        } catch (RuntimeException ex) {
            if (jobLeaseRepository.executeWithValidLease(JOB_NAME, token.get(), clock.instant(), () -> { })) {
                ghiPhienThatBai(tuLuc, denLuc, ex);
            }
            throw ex;
        } finally {
            jobLeaseRepository.releaseLeaseWithToken(JOB_NAME, token.get(), clock.instant());
        }
    }

    // =================================================================== POST /api/admin/reconciliations/run (TS3-028)
    public KetQuaChayDoiSoat chayThuCong(
            String rawSessionCookie, String rawIdempotencyKey, Supplier<Map<String, Object>> docPayload) {
        PrincipalPhienHienTai admin = permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.DOI_SOAT_GIAO_DICH_QUAN_TRI, null, null);
        Map<String, Object> payload = docPayload.get();
        if (payload == null) {
            throw QuanTriDauVao.loi("body", "Thiếu nội dung yêu cầu.");
        }
        QuanTriDauVao.kiemTraChiCoTruong(payload, TRUONG_CHO_PHEP);
        LocalDate tuNgay = docNgay(payload, "tuNgay");
        LocalDate denNgay = docNgay(payload, "denNgay");
        if (denNgay.isBefore(tuNgay)) {
            throw QuanTriDauVao.loi("denNgay", "denNgay phải từ tuNgay trở đi.");
        }
        if (denNgay.isAfter(LocalDate.ofInstant(clock.instant(), MUI_GIO))) {
            throw QuanTriDauVao.loi("denNgay", "Không đối soát kỳ trong tương lai.");
        }
        if (ChronoUnit.DAYS.between(tuNgay, denNgay) >= SO_NGAY_TOI_DA) {
            throw QuanTriDauVao.loi("denNgay", "Kỳ đối soát tối đa " + SO_NGAY_TOI_DA + " ngày.");
        }
        Object rawGhiChu = payload.get("ghiChu");
        if (rawGhiChu != null && !(rawGhiChu instanceof String)) {
            throw QuanTriDauVao.loi("ghiChu", "ghiChu phải là chuỗi.");
        }
        // PostgreSQL text không nhận NUL: chặn trên chuỗi gốc trước khi trim, băm hay gọi cổng.
        if (rawGhiChu instanceof String s && s.indexOf(0) >= 0) {
            throw QuanTriDauVao.loi("ghiChu", "ghiChu không được chứa ký tự NUL.");
        }
        String ghiChu = rawGhiChu == null || ((String) rawGhiChu).isBlank() ? null : ((String) rawGhiChu).trim();
        if (ghiChu != null && ghiChu.codePointCount(0, ghiChu.length()) > GHI_CHU_TOI_DA) {
            throw QuanTriDauVao.loi("ghiChu", "ghiChu tối đa " + GHI_CHU_TOI_DA + " ký tự.");
        }
        String maYDinh = QuanTriDauVao.chuanHoaMaYDinh(rawIdempotencyKey, 8);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("tuNgay", tuNgay.toString());
        canonical.put("denNgay", denNgay.toString());
        canonical.put("ghiChu", ghiChu);
        String duLieuBam = ChuanHoaJson.bamYeuCau("POST", "/api/admin/reconciliations/run", canonical);

        UUID adminId = admin.getTaiKhoanId();
        Instant tuLuc = tuNgay.atStartOfDay(MUI_GIO).toInstant();
        Instant denLuc = denNgay.plusDays(1).atStartOfDay(MUI_GIO).toInstant();
        // s3-03 §4.4: [1] Admin → [2] phiên → replay theo (Admin, khóa) → chèn phiên dang_chay → commit. Chỉ bên đặt
        // được chỗ mới gọi cổng, nên hai yêu cầu cùng khóa không cùng đọc nguồn và không tranh nhau ghi kết quả.
        ThongTinNhaCungCapCong ncc = thongTinCongAnToan();
        // tao_luc là dấu sở hữu lượt chạy (so khớp khi hoàn tất/đánh dấu lỗi) nên cắt về độ chính xác của PostgreSQL.
        Instant taoLuc = clock.instant().truncatedTo(ChronoUnit.MICROS);
        PhienDoiSoat moi = new PhienDoiSoat(UUID.randomUUID(), DoiSoatRepository.THU_CONG, adminId, maYDinh,
                duLieuBam, tuLuc, denLuc, ghiChu, ncc != null ? ncc.maNhaCungCap() : "KHONG_KHA_DUNG",
                ncc != null && ncc.laMoPhong(), "dang_chay", null, null, null, null, null,
                null, null, null, null, null, null, null, taoLuc, null, null, null, 0);
        DatCho datCho;
        try {
            datCho = trongTxKiemLaiQuyen(rawSessionCookie, payload, adminId, () -> {
                Optional<PhienDoiSoat> p = doiSoatRepository.timTheoYDinh(adminId, maYDinh);
                if (p.isEmpty()) {
                    doiSoatRepository.luu(moi, List.of());
                    return new DatCho(moi.id(), null);
                }
                // Lượt trước lỗi (that_bai) hoặc bỏ dở quá hạn: cùng nội dung thì nhận lại đúng phiên đó bằng UPDATE có
                // điều kiện; yêu cầu đồng thời thứ hai không khớp điều kiện nữa nên rơi vào phát lại (409 đang xử lý).
                if (duLieuBam.equals(p.get().duLieuBam())
                        && doiSoatRepository.nhanLaiDatCho(p.get().id(), taoLuc, taoLuc.minus(THOI_HAN_DAT_CHO))) {
                    return new DatCho(p.get().id(), null);
                }
                return new DatCho(null, phatLai(doiSoatRepository.timTheoYDinh(adminId, maYDinh).orElseThrow(), duLieuBam));
            });
        } catch (DuplicateKeyException ex) {
            // Yêu cầu cùng khóa khác vừa đặt chỗ trước: phát lại hoặc báo đang xử lý.
            return phatLai(doiSoatRepository.timTheoYDinh(adminId, maYDinh).orElseThrow(() -> ex), duLieuBam);
        }
        if (datCho.phatLai() != null) {
            return datCho.phatLai();
        }
        try {
            // Gọi cổng ngoài transaction (không giữ khóa DB).
            KetQuaTinh kq = tinh(datCho.phienId(), taoLuc, DoiSoatRepository.THU_CONG, adminId, maYDinh, duLieuBam,
                    tuLuc, denLuc, ghiChu);
            // Kiểm lại phiên/quyền trong transaction có khóa tai_khoan của Admin rồi cập nhật phiên FOR UPDATE:
            // Admin bị khóa/thu hồi phiên khi đang đọc nguồn thì không nhận kết quả.
            return trongTxKiemLaiQuyen(rawSessionCookie, payload, adminId, () -> {
                if (!doiSoatRepository.hoanTat(kq.phien(), kq.saiLech())) {
                    throw new IllegalStateException("Phiên đối soát đặt chỗ không còn thuộc lượt chạy này.");
                }
                return new KetQuaChayDoiSoat(chiTiet(kq.phien()), false);
            });
        } catch (RuntimeException ex) {
            // Không công bố được: chuyển phiên sang that_bai (runtime chỉ có UPDATE, không có DELETE) để Admin gửi lại
            // cùng khóa và nội dung thì chạy lại được.
            try {
                doiSoatRepository.danhDauThatBai(datCho.phienId(), taoLuc, clock.instant());
            } catch (RuntimeException loiDanhDau) {
                ex.addSuppressed(loiDanhDau);
            }
            throw ex;
        }
    }

    /** Kết quả bước đặt chỗ: {@code phienId} của lượt chạy này, hoặc {@code phatLai} khi không được chạy. */
    private record DatCho(UUID phienId, KetQuaChayDoiSoat phatLai) {
    }

    private <T> T trongTxKiemLaiQuyen(String rawSessionCookie, Map<String, Object> payload, UUID adminId,
                                      Supplier<T> viec) {
        return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                rawSessionCookie, ThaoTacNghiepVu.DOI_SOAT_GIAO_DICH_QUAN_TRI, List.of(), null, null,
                CurrentPermissionAndCsrfService::kiemTraKhongCoTruongTuKhaiBiCam, payload,
                (freshAdmin, ignored) -> {
                    if (!adminId.equals(freshAdmin.getTaiKhoanId())) {
                        throw new IllegalStateException("Phiên đổi chủ giữa lúc đối soát.");
                    }
                    return viec.get();
                });
    }

    // =================================================================== GET danh sách / chi tiết / export
    public TrangPhienDoiSoatResponse layDanhSach(String rawSessionCookie, String rawTrangThai, String rawTrang, String rawKichThuoc) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, ThaoTacNghiepVu.DOI_SOAT_GIAO_DICH_QUAN_TRI, null, null);
        QuanTriDauVao.PhanTrang pt = QuanTriDauVao.docPhanTrang(rawTrang, rawKichThuoc, 100);
        String trangThai = rawTrangThai == null || rawTrangThai.isBlank() ? null : rawTrangThai.trim();
        if (trangThai != null && !Set.of(KHOP, CO_SAI_LECH).contains(trangThai)) {
            throw QuanTriDauVao.loi("trangThai", "trangThai phải là khop_hoan_toan hoặc co_sai_lech.");
        }
        List<PhienDoiSoatTomTatResponse> noiDung = doiSoatRepository.timTrang(trangThai, pt.trang(), pt.kichThuoc())
                .stream()
                .map(p -> new PhienDoiSoatTomTatResponse(p.id(), p.loaiChay(), p.tuLuc(), p.denLuc(), p.mocChot(),
                        p.trangThai(), p.trangThaiNguonCong(), p.maNguonCong(), p.laMoPhong(), p.soDongSaiLech(),
                        p.nguoiChayId(), p.taoLuc()))
                .toList();
        return new TrangPhienDoiSoatResponse(noiDung, pt.trang(), pt.kichThuoc(), doiSoatRepository.dem(trangThai));
    }

    public ChiTietPhienDoiSoatResponse layChiTiet(String rawSessionCookie, UUID phienId) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, ThaoTacNghiepVu.DOI_SOAT_GIAO_DICH_QUAN_TRI, null, null);
        return chiTiet(timPhien(phienId));
    }

    public TepXuat xuatNguon(String rawSessionCookie, UUID phienId, String rawFormat) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, ThaoTacNghiepVu.DOI_SOAT_GIAO_DICH_QUAN_TRI, null, null);
        String format = rawFormat == null || rawFormat.isBlank() ? "json" : rawFormat.trim();
        if (!format.equals("json") && !format.equals("csv")) {
            throw QuanTriDauVao.loi("format", "format phải là json hoặc csv.");
        }
        PhienDoiSoat p = timPhien(phienId);
        String noiDung = format.equals("csv") ? p.nguonCongCsv() : p.nguonCongJson();
        if (noiDung == null) {
            throw new AdminNotFoundException("Phiên đối soát không có ảnh chụp nguồn cổng (cổng không phản hồi khi chạy).");
        }
        return new TepXuat(noiDung, format.equals("csv"), p.id());
    }

    // =================================================================== Lõi đối soát (TS3-029..031)
    private record KetQuaTinh(PhienDoiSoat phien, List<SaiLech> saiLech) {
    }

    /** {@code taoLuc} null thì lấy thời điểm hoàn tất (job tự động không đặt chỗ trước). */
    private KetQuaTinh tinh(UUID phienId, Instant taoLuc, String loaiChay, UUID nguoiChayId, String maYDinh, String duLieuBam,
                                 Instant tuLuc, Instant denLuc, String ghiChu) {
        NguonDoiSoatDocLap nguon = null;
        String loiCong = null;
        try {
            nguon = congThanhToanPort.layNguonThuTienDocLapTheoKy(tuLuc, denLuc);
        } catch (RuntimeException ex) {
            loiCong = "Không lấy được nguồn cổng: " + ex.getMessage();
        }
        Instant mocChot = nguon != null ? nguon.mocChot() : clock.instant();
        String trangThaiNguon = nguon != null ? nguon.trangThaiNguon().name() : "LOI_KET_NOI_CONG";
        boolean sanSang = nguon != null && !nguon.laThieuNguonHoacLoi();
        String lyDoThieu = sanSang ? null
                : nguon != null ? Objects.requireNonNullElse(nguon.lyDoThieuNguon(), "Nguồn cổng không sẵn sàng.") : loiCong;

        List<KhoanThuDoiSoatDocLap> khoanThu = sanSang ? nguon.danhSachKhoanThu() : List.of();
        SoCaiKy soCai = doiSoatRepository.docSoCai(tuLuc, denLuc, mocChot,
                khoanThu.stream().map(KhoanThuDoiSoatDocLap::maThuTienCong).collect(Collectors.toSet()));

        List<SaiLech> saiLech = new ArrayList<>();
        if (!sanSang) {
            saiLech.add(new SaiLech(UUID.randomUUID(), "THIEU_NGUON_CONG", null, null, null, null, null, null, 0,
                    lyDoThieu));
        } else {
            soSanhNguonCongVoiSoVi(khoanThu, soCai, saiLech, tuLuc);
        }
        for (SoLieuVi v : soCai.soLieuVi()) {
            // Số dư ghi trên bút toán cuối tới ranh giới kỳ phải bằng số dư cộng dồn theo sổ; kỳ là đoạn cuối của sổ
            // (không có bút toán sau kỳ) thì số dư ví hiện tại cũng phải bằng số dư cuối kỳ.
            Long ghiTrenSo = v.soDuSauButToanCuoi() != null && v.soDuSauButToanCuoi() != v.soDuCuoiKy()
                    ? v.soDuSauButToanCuoi()
                    : !v.coButToanSauKy() && v.soDuViHienTai() != v.soDuCuoiKy() ? Long.valueOf(v.soDuViHienTai()) : null;
            if (ghiTrenSo != null) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "LECH_SO_DU_KY", null, v.taiKhoanId(), null, null, null,
                        v.soDuCuoiKy(), ghiTrenSo - v.soDuCuoiKy(),
                        "Số dư ghi nhận " + ghiTrenSo + " khác số dư cuối kỳ cộng dồn theo sổ " + v.soDuCuoiKy() + "."));
            }
        }
        for (LanMuaLech l : soCai.lanMuaLech()) {
            boolean thieu = l.giaDaMuaVnd() == null;
            saiLech.add(new SaiLech(UUID.randomUUID(), "LECH_THOI_LUONG_GOI", l.giaoDichId(), l.taiKhoanId(), null, null,
                    null, l.soTienButToanVnd(), l.soTienButToanVnd() - (thieu ? 0 : l.giaDaMuaVnd()),
                    thieu ? "Ví đã trừ " + l.soTienButToanVnd() + " VND mua gói nhưng không có lần mua gói cấp thời lượng."
                            : "Lần mua gói giá " + l.giaDaMuaVnd() + " VND cấp " + l.thoiLuongDaCapGiay()
                            + " giây, bút toán " + l.soTienButToanVnd() + " VND không khớp bảng giá gói."));
        }

        long dau = 0, nap = 0, hoan = 0, dieuChinh = 0, mua = 0, cuoi = 0;
        for (SoLieuVi v : soCai.soLieuVi()) {
            dau += v.soDuDauKy();
            nap += v.napTrongKy();
            hoan += v.hoanTrongKy();
            dieuChinh += v.dieuChinhRongTrongKy();
            mua += v.muaGoiTrongKy();
            cuoi += v.soDuCuoiKy();
        }
        ThongTinNhaCungCapCong ncc = nguon == null ? thongTinCongAnToan() : null;
        Instant hoanTat = clock.instant();
        PhienDoiSoat p = new PhienDoiSoat(
                phienId, loaiChay, nguoiChayId, maYDinh, duLieuBam, tuLuc, denLuc, ghiChu,
                nguon != null ? nguon.maNguon() : ncc != null ? ncc.maNhaCungCap() : "KHONG_KHA_DUNG",
                nguon != null ? nguon.laMoPhong() : ncc != null && ncc.laMoPhong(),
                "da_xong", mocChot, saiLech.isEmpty() && sanSang ? KHOP : CO_SAI_LECH, trangThaiNguon, lyDoThieu,
                nguon != null ? nguon.checksumSha256() : null,
                dau, nap, hoan, dieuChinh, mua, cuoi,
                nguon != null ? nguon.tongSoTienVnd().longValueExact() : 0L,
                taoLuc != null ? taoLuc : hoanTat, hoanTat,
                nguon != null ? xuatNguonPort.xuatJson(nguon) : null,
                nguon != null ? xuatNguonPort.xuatCsv(nguon) : null,
                saiLech.size());
        return new KetQuaTinh(p, saiLech);
    }

    private void soSanhNguonCongVoiSoVi(List<KhoanThuDoiSoatDocLap> khoanThu, SoCaiKy soCai, List<SaiLech> saiLech,
                                        Instant tuLuc) {
        Map<String, List<KhoanThuDoiSoatDocLap>> theoMa = khoanThu.stream()
                .collect(Collectors.groupingBy(KhoanThuDoiSoatDocLap::maThuTienCong, LinkedHashMap::new, Collectors.toList()));
        for (Map.Entry<String, List<KhoanThuDoiSoatDocLap>> e : theoMa.entrySet()) {
            KhoanThuDoiSoatDocLap k = e.getValue().get(0);
            ButToanNap noiBo = soCai.napTheoMaThu().get(e.getKey());
            if (e.getValue().size() > 1) {
                // Một dòng duy nhất cho mã trùng: tổng mọi khoản cổng so với số thực ghi ví (không phụ thuộc thứ tự khoản).
                long tongCong = e.getValue().stream().mapToLong(x -> x.soTienVnd().longValueExact()).sum();
                long noiBoVnd = noiBo == null ? 0 : noiBo.soTienVnd();
                saiLech.add(new SaiLech(UUID.randomUUID(), "CONG_LAP_MA_THU_TIEN", noiBo == null ? null : noiBo.giaoDichId(),
                        noiBo == null ? null : noiBo.taiKhoanId(), k.maYeuCauNap(), e.getKey(),
                        tongCong, noiBo == null ? null : noiBo.soTienVnd(), tongCong - noiBoVnd,
                        "Cổng báo " + e.getValue().size() + " khoản thu cùng mã thu tiền."));
                continue;
            }
            long soTienCong = k.soTienVnd().longValueExact();
            if (noiBo == null) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "CONG_THU_CHUA_CONG_VI", null, null, k.maYeuCauNap(), e.getKey(),
                        soTienCong, null, soTienCong, "Cổng đã thu nhưng ví chưa có bút toán nạp tương ứng."));
            } else if (noiBo.soTienVnd() != soTienCong) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "LECH_SO_TIEN", noiBo.giaoDichId(), noiBo.taiKhoanId(),
                        k.maYeuCauNap(), e.getKey(), soTienCong, noiBo.soTienVnd(), soTienCong - noiBo.soTienVnd(),
                        "Số tiền cổng thu khác số tiền đã cộng ví."));
            }
        }
        Map<LocalDate, List<KhoanThuDoiSoatDocLap>> nguonTheoNgay = new LinkedHashMap<>();
        for (ButToanNap n : soCai.napTrongKy()) {
            if (n.maThuTienCong() != null && theoMa.containsKey(n.maThuTienCong())) {
                continue;
            }
            // Callback qua nửa đêm: cổng thu trước kỳ, ví cộng trong kỳ. Tra bằng chứng theo mã để biết ngày thu thật,
            // rồi so số tiền và mã trùng với nguồn cổng của đúng ngày đó; khớp mới bỏ qua.
            Optional<BangChungThuTienCong> bc = n.maThuTienCong() == null ? Optional.empty() : traBangChung(n.maThuTienCong());
            Instant thuLuc = bc.map(BangChungThuTienCong::thoiDiemThanhToanTaiCong).orElse(null);
            if (thuLuc == null || !thuLuc.isBefore(tuLuc)) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "VI_CONG_KHONG_CO_CONG", n.giaoDichId(), n.taiKhoanId(), null,
                        n.maThuTienCong(), null, n.soTienVnd(), -n.soTienVnd(),
                        "Ví đã cộng nạp nhưng nguồn cổng trong kỳ không có khoản thu tương ứng."));
                continue;
            }
            List<KhoanThuDoiSoatDocLap> cungMa = nguonTheoNgay
                    .computeIfAbsent(LocalDate.ofInstant(thuLuc, MUI_GIO), this::nguonCuaNgay).stream()
                    .filter(x -> n.maThuTienCong().equals(x.maThuTienCong())).toList();
            long tongCong = cungMa.isEmpty() ? bc.get().soTienVnd().longValueExact()
                    : cungMa.stream().mapToLong(x -> x.soTienVnd().longValueExact()).sum();
            String maYeuCau = bc.get().maYeuCauNap();
            if (cungMa.size() > 1) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "CONG_LAP_MA_THU_TIEN", n.giaoDichId(), n.taiKhoanId(), maYeuCau,
                        n.maThuTienCong(), tongCong, n.soTienVnd(), tongCong - n.soTienVnd(),
                        "Cổng báo " + cungMa.size() + " khoản thu cùng mã thu tiền (thu trước kỳ, ví cộng trong kỳ)."));
            } else if (tongCong != n.soTienVnd()) {
                saiLech.add(new SaiLech(UUID.randomUUID(), "LECH_SO_TIEN", n.giaoDichId(), n.taiKhoanId(), maYeuCau,
                        n.maThuTienCong(), tongCong, n.soTienVnd(), tongCong - n.soTienVnd(),
                        "Số tiền cổng thu trước kỳ khác số tiền ví cộng trong kỳ."));
            }
        }
    }

    private Optional<BangChungThuTienCong> traBangChung(String maThu) {
        try {
            return congThanhToanPort.traCuuBangChungThuTien(null, maThu);
        } catch (RuntimeException ex) {
            return Optional.empty(); // Không xác minh được thì giữ sai lệch.
        }
    }

    /** Khoản thu của cổng trong một ngày VN; nguồn thiếu/lỗi trả rỗng (khi đó dùng số tiền trên bằng chứng). */
    private List<KhoanThuDoiSoatDocLap> nguonCuaNgay(LocalDate ngay) {
        try {
            NguonDoiSoatDocLap n = congThanhToanPort.layNguonThuTienDocLapTheoKy(
                    ngay.atStartOfDay(MUI_GIO).toInstant(), ngay.plusDays(1).atStartOfDay(MUI_GIO).toInstant());
            return n.laThieuNguonHoacLoi() ? List.of() : n.danhSachKhoanThu();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private void ghiPhienThatBai(Instant tuLuc, Instant denLuc, RuntimeException loi) {
        try {
            Instant now = clock.instant();
            ThongTinNhaCungCapCong ncc = thongTinCongAnToan();
            doiSoatRepository.luu(new PhienDoiSoat(UUID.randomUUID(), DoiSoatRepository.TU_DONG, null, null, null, tuLuc,
                    denLuc, "Lỗi: " + loi.getMessage(), ncc != null ? ncc.maNhaCungCap() : "KHONG_KHA_DUNG",
                    ncc != null && ncc.laMoPhong(), "that_bai", null, null, null, null, null,
                    null, null, null, null, null, null, null, now, now, null, null, 0), List.of());
        } catch (RuntimeException ex) {
            log.warn("Không ghi được phiên đối soát thất bại: {}", ex.getMessage());
        }
    }

    private ThongTinNhaCungCapCong thongTinCongAnToan() {
        try {
            return congThanhToanPort.thongTinNhaCungCap();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // =================================================================== Tiện ích
    private PhienDoiSoat timPhien(UUID phienId) {
        return doiSoatRepository.timTheoId(phienId)
                .orElseThrow(() -> new AdminNotFoundException("Không tìm thấy phiên đối soát."));
    }

    private KetQuaChayDoiSoat phatLai(PhienDoiSoat p, String duLieuBamMoi) {
        if (!duLieuBamMoi.equals(p.duLieuBam())) {
            throw new AdminConflictException(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung yêu cầu khác.");
        }
        if (!"da_xong".equals(p.trangThaiXuLy())) {
            throw new AdminConflictException(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Yêu cầu đối soát với Idempotency-Key này đang được xử lý, vui lòng thử lại sau.");
        }
        return new KetQuaChayDoiSoat(chiTiet(p), true);
    }

    private ChiTietPhienDoiSoatResponse chiTiet(PhienDoiSoat p) {
        List<DongSaiLechDoiSoatDto> ds = doiSoatRepository.saiLechCuaPhien(p.id()).stream()
                .map(s -> new DongSaiLechDoiSoatDto(s.id(), s.loaiSaiLech(), s.giaoDichViId(), s.taiKhoanId(),
                        s.maYeuCauNap(), s.maThuTienCong(), s.soTienCongVnd(), s.soTienNoiBoVnd(), s.chenhLechVnd(), s.moTa()))
                .toList();
        return new ChiTietPhienDoiSoatResponse(p.id(), p.loaiChay(), p.tuLuc(), p.denLuc(), p.mocChot(), p.trangThai(),
                p.trangThaiNguonCong(), p.lyDoThieuNguon(), p.maNguonCong(), p.laMoPhong(), p.checksumNguonCong(),
                p.tongSoDuDauKyVnd(), p.tongNapTrongKyVnd(), p.tongHoanTrongKyVnd(), p.tongDieuChinhRongVnd(),
                p.tongMuaGoiTrongKyVnd(), p.tongSoDuCuoiKyVnd(), p.tongThuCongVnd(), ds, p.nguoiChayId(), p.taoLuc());
    }

    private static LocalDate docNgay(Map<String, Object> payload, String truong) {
        Object raw = payload.get(truong);
        if (!(raw instanceof String s) || s.isBlank()) {
            throw QuanTriDauVao.loi(truong, truong + " là bắt buộc (yyyy-MM-dd).");
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException ex) {
            throw QuanTriDauVao.loi(truong, truong + " phải theo định dạng yyyy-MM-dd.");
        }
    }
}
