package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.DieuChinhViResponse;
import com.realestates.backend.admin.dto.TrangDieuChinhViResponse;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import com.realestates.backend.wallet.domain.DieuChinhViRepository.DongDieuChinh;
import com.realestates.backend.wallet.domain.DieuChinhViRepository.LienKetDieuChinh;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * UC-24 (S3-08, FR-14, AC-14.1..14.3): Admin điều chỉnh cộng/trừ số dư ví và xem lịch sử điều chỉnh.
 * Thứ tự khóa (S3-03): tài khoản (theo id) -> ví; giao dịch gốc chỉ đọc thường. Ví, sổ dieu_chinh_admin/thanh_cong,
 * liên kết bù và audit trước/sau ghi trong cùng transaction. Idempotency-Key theo phạm vi Admin gọi.
 */
@Service
public class DieuChinhViService {

    static final String LOAI_GIAO_DICH = "dieu_chinh_admin";
    static final String HANH_DONG_AUDIT = "dieu_chinh_vi";
    static final String MA_LOI_SO_DU_KHONG_DU = "SO_DU_KHONG_DU";
    static final String MA_LOI_VUOT_THIET_HAI_CHUA_BU = "VUOT_THIET_HAI_CHUA_BU";
    private static final List<String> TRUONG_CHO_PHEP =
            List.of("chieuBienDong", "soTienVnd", "lyDo", "laBuThietHai", "giaoDichGocId");
    // Đúng miền int64 của hợp đồng OpenAPI; số dư sau khi cộng được kiểm tràn riêng.
    static final BigInteger SO_TIEN_TOI_DA = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigDecimal SO_DU_TOI_DA = BigDecimal.valueOf(Long.MAX_VALUE);
    private static final int LY_DO_TOI_THIEU = 5;
    private static final int LY_DO_TOI_DA = 2000;

    /** Kết quả ghi: {@code phatLai} = true khi trả lại snapshot cùng Idempotency-Key (200 thay vì 201). */
    public record KetQuaDieuChinh(DieuChinhViResponse body, boolean phatLai) {
    }

    private record YeuCau(String chieu, BigDecimal soTien, String lyDo, boolean laBu, UUID gocId) {
    }

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final QuanTriTaiKhoanRepository quanTriRepository;
    private final ViDienTuRepository viDienTuRepository;
    private final GiaoDichViRepository giaoDichViRepository;
    private final DieuChinhViRepository dieuChinhViRepository;
    private final Clock clock;

    @Autowired
    public DieuChinhViService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository,
            DieuChinhViRepository dieuChinhViRepository
    ) {
        this(permissionAndCsrfService, quanTriRepository, viDienTuRepository, giaoDichViRepository,
                dieuChinhViRepository, Clock.systemUTC());
    }

    public DieuChinhViService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository,
            DieuChinhViRepository dieuChinhViRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.quanTriRepository = Objects.requireNonNull(quanTriRepository);
        this.viDienTuRepository = Objects.requireNonNull(viDienTuRepository);
        this.giaoDichViRepository = Objects.requireNonNull(giaoDichViRepository);
        this.dieuChinhViRepository = Objects.requireNonNull(dieuChinhViRepository);
        this.clock = Objects.requireNonNull(clock);
    }

    // =================================================================== POST /api/admin/wallets/{accountId}/adjustments
    public KetQuaDieuChinh dieuChinhVi(
            String rawSessionCookie,
            UUID accountId,
            String rawIdempotencyKey,
            Supplier<Map<String, Object>> docPayload
    ) {
        Objects.requireNonNull(accountId, "accountId không được null");
        // Phiên + RBAC trước khi đọc body: sai vai trò nhận 403 kể cả khi JSON hỏng.
        permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, ThaoTacNghiepVu.DIEU_CHINH_VI_QUAN_TRI, null, null);
        Map<String, Object> payload = docPayload.get();
        YeuCau yc = docYeuCau(payload);
        String khoa = QuanTriDauVao.chuanHoaMaYDinh(rawIdempotencyKey, 8);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("accountId", QuanTriDauVao.uuidChuThuong(accountId));
        canonical.put("chieuBienDong", yc.chieu());
        canonical.put("soTienVnd", yc.soTien().longValueExact());
        canonical.put("lyDo", yc.lyDo());
        canonical.put("laBuThietHai", yc.laBu());
        canonical.put("giaoDichGocId", yc.gocId() == null ? null : QuanTriDauVao.uuidChuThuong(yc.gocId()));
        String duLieuBam = ChuanHoaJson.bamYeuCau(
                "POST", "/api/admin/wallets/" + QuanTriDauVao.uuidChuThuong(accountId) + "/adjustments", canonical);

        return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                rawSessionCookie,
                ThaoTacNghiepVu.DIEU_CHINH_VI_QUAN_TRI,
                List.of(accountId),
                null,
                null,
                CurrentPermissionAndCsrfService::kiemTraKhongCoTruongTuKhaiBiCam,
                payload,
                (admin, taiKhoanDaKhoa) -> {
                    TaiKhoan mucTieu = taiKhoanDaKhoa.get(accountId);
                    if (mucTieu == null || mucTieu.getVaiTro() != VaiTroTaiKhoan.NGUOI_DUNG) {
                        throw new AdminNotFoundException("Không tìm thấy ví của tài khoản.");
                    }
                    // Idempotency-Key thuộc phạm vi Admin gọi, không đụng khóa của Admin khác trên cùng ví.
                    String maYDinh = QuanTriDauVao.uuidChuThuong(admin.getTaiKhoanId()) + ":" + khoa;
                    return viDienTuRepository.thucThiTrongKhoaTaiKhoan(accountId, () ->
                            ghiDieuChinh(admin.getTaiKhoanId(), accountId, yc, maYDinh, duLieuBam));
                }
        );
    }

    private KetQuaDieuChinh ghiDieuChinh(UUID adminId, UUID accountId, YeuCau yc, String maYDinh, String duLieuBam) {
        // Replay tra theo khóa của Admin trên mọi ví: cùng khóa gọi cho tài khoản khác phải 409 (du_lieu_bam có accountId).
        // Khóa dòng tai_khoan của Admin gọi (Bậc 1) đã tuần tự hóa các yêu cầu cùng khóa.
        Optional<GiaoDichVi> daGhi = dieuChinhViRepository.timTheoMaYDinh(maYDinh);
        if (daGhi.isPresent()) {
            return phatLai(daGhi.get(), duLieuBam);
        }
        UUID viId = viDienTuRepository.createIfAbsent(accountId).id();

        // Tính phần thiệt hại chưa bù khi đang giữ khóa tài khoản chủ ví (AC-14.3, TS3-018/026).
        if (yc.laBu()) {
            DieuChinhViRepository.GiaoDichGoc goc = dieuChinhViRepository.docGiaoDichGoc(viId, yc.gocId())
                    .orElseThrow(() -> new AdminNotFoundException("Không tìm thấy giao dịch gốc thuộc ví này."));
            // Chỉ giao dịch đã trừ ví mới có thiệt hại để bù; giao dịch cộng (nạp, điều chỉnh cộng) thì không.
            if (!"tru".equals(goc.chieuBienDong())) {
                throw new AdminConflictException(AdminConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE,
                        "Chỉ được bù thiệt hại cho giao dịch đã trừ tiền ví.");
            }
            BigDecimal conLai = goc.soTien().subtract(dieuChinhViRepository.tongDaBuThietHai(goc.id()));
            if (yc.soTien().compareTo(conLai) > 0) {
                throw new AdminConflictException(MA_LOI_VUOT_THIET_HAI_CHUA_BU,
                        "Số tiền bù vượt phần thiệt hại chưa bù (còn " + conLai.max(BigDecimal.ZERO).toPlainString() + " VND).");
            }
        }

        // Khóa ví; trừ không được làm âm ví (AC-14.1).
        ViDienTu vi = viDienTuRepository.findByIdForUpdate(viId)
                .orElseThrow(() -> new IllegalStateException("Không thể khóa ví."));
        Instant moc = clock.instant();
        boolean cong = "cong".equals(yc.chieu());
        if (!cong && vi.soDuVnd().compareTo(yc.soTien()) < 0) {
            throw new AdminConflictException(MA_LOI_SO_DU_KHONG_DU, "Số dư ví không đủ để trừ.");
        }
        if (cong && vi.soDuVnd().add(yc.soTien()).compareTo(SO_DU_TOI_DA) > 0) {
            throw new AdminConflictException(AdminConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE,
                    "Số dư ví sau điều chỉnh vượt giới hạn cho phép.");
        }
        ViDienTu sau = cong ? vi.congTien(yc.soTien(), moc) : vi.truTien(yc.soTien(), moc);
        viDienTuRepository.save(sau);

        UUID giaoDichId = UUID.randomUUID();
        DieuChinhViResponse body = new DieuChinhViResponse(
                giaoDichId, viId, accountId, yc.chieu(), yc.soTien().longValueExact(),
                vi.soDuVnd().longValueExact(), sau.soDuVnd().longValueExact(), yc.lyDo(), yc.laBu(), yc.gocId(),
                adminId, moc);
        giaoDichViRepository.save(new GiaoDichVi(
                giaoDichId, viId, LOAI_GIAO_DICH, "thanh_cong", yc.chieu(), yc.soTien(), vi.soDuVnd(), sau.soDuVnd(),
                maYDinh, duLieuBam, QuanTriJson.taoSnapshot(201, sangMap(body)), yc.gocId(), null, moc, yc.lyDo()));
        dieuChinhViRepository.luuLienKet(new LienKetDieuChinh(
                giaoDichId, viId, adminId, yc.laBu(), yc.gocId(), yc.lyDo(), moc));

        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("soDuVnd", body.soDuTruocVnd());
        Map<String, Object> sauMap = sangMap(body);
        quanTriRepository.ghiNhatKyTaiKhoanTrongGiaoDich(
                adminId, accountId, HANH_DONG_AUDIT, QuanTriTaiKhoanService.taoTruocSau(truoc, sauMap), yc.lyDo(), moc);
        return new KetQuaDieuChinh(body, false);
    }

    // =================================================================== GET /api/admin/wallets/{accountId}/adjustments
    public TrangDieuChinhViResponse layLichSu(String rawSessionCookie, UUID accountId, String rawTrang, String rawKichThuoc) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, ThaoTacNghiepVu.DIEU_CHINH_VI_QUAN_TRI, null, null);
        QuanTriDauVao.PhanTrang pt = QuanTriDauVao.docPhanTrang(rawTrang, rawKichThuoc, 100);
        if (quanTriRepository.docTaiKhoanKhongKhoa(accountId).isEmpty()) {
            throw new AdminNotFoundException("Không tìm thấy tài khoản.");
        }
        Optional<ViDienTu> vi = viDienTuRepository.findByTaiKhoanId(accountId);
        if (vi.isEmpty()) {
            return new TrangDieuChinhViResponse(List.of(), pt.trang(), pt.kichThuoc(), 0);
        }
        UUID viId = vi.get().id();
        List<DieuChinhViResponse> noiDung = dieuChinhViRepository.timTheoVi(viId, pt.trang(), pt.kichThuoc()).stream()
                .map(d -> tuDong(d, accountId))
                .toList();
        return new TrangDieuChinhViResponse(noiDung, pt.trang(), pt.kichThuoc(), dieuChinhViRepository.demTheoVi(viId));
    }

    // =================================================================== Đầu vào (AC-14.1, TS3-023/024)
    private static YeuCau docYeuCau(Map<String, Object> payload) {
        if (payload == null) {
            throw QuanTriDauVao.loi("body", "Thiếu nội dung yêu cầu.");
        }
        QuanTriDauVao.kiemTraChiCoTruong(payload, TRUONG_CHO_PHEP);

        Object rawChieu = payload.get("chieuBienDong");
        if (!"cong".equals(rawChieu) && !"tru".equals(rawChieu)) {
            throw QuanTriDauVao.loi("chieuBienDong", "chieuBienDong phải là cong hoặc tru.");
        }
        String chieu = (String) rawChieu;

        Object rawSoTien = payload.get("soTienVnd");
        BigInteger soTien = rawSoTien instanceof Integer || rawSoTien instanceof Long
                ? BigInteger.valueOf(((Number) rawSoTien).longValue())
                : rawSoTien instanceof BigInteger b ? b : null;
        if (soTien == null || soTien.signum() <= 0 || soTien.compareTo(SO_TIEN_TOI_DA) > 0) {
            throw QuanTriDauVao.loi("soTienVnd", "soTienVnd phải là số nguyên VND từ 1 đến " + SO_TIEN_TOI_DA + ".");
        }

        Object rawLyDo = payload.get("lyDo");
        if (rawLyDo instanceof String s && s.indexOf(0) >= 0) {
            throw QuanTriDauVao.loi("lyDo", "lyDo không được chứa ký tự NUL.");
        }
        String lyDo = rawLyDo instanceof String s ? boKhoangTrangHaiDau(s) : "";
        int doDai = lyDo.codePointCount(0, lyDo.length());
        if (doDai < LY_DO_TOI_THIEU || doDai > LY_DO_TOI_DA) {
            throw QuanTriDauVao.loi("lyDo", "lyDo bắt buộc, từ " + LY_DO_TOI_THIEU + " đến " + LY_DO_TOI_DA + " ký tự.");
        }

        // Vắng mặt = điều chỉnh thường; null tường minh hoặc khác boolean bị từ chối (TS3-024).
        Object rawLaBu = payload.containsKey("laBuThietHai") ? payload.get("laBuThietHai") : Boolean.FALSE;
        if (!(rawLaBu instanceof Boolean laBu)) {
            throw QuanTriDauVao.loi("laBuThietHai", "laBuThietHai phải là true hoặc false.");
        }

        Object rawGoc = payload.get("giaoDichGocId");
        UUID gocId = rawGoc == null ? null : QuanTriDauVao.docUuidBatBuoc(payload, "giaoDichGocId");
        if (laBu) {
            if (!"cong".equals(chieu)) {
                throw QuanTriDauVao.loi("chieuBienDong", "Bù thiệt hại chỉ được cộng ví (cong).");
            }
            if (gocId == null) {
                throw QuanTriDauVao.loi("giaoDichGocId", "Bù thiệt hại bắt buộc có giaoDichGocId.");
            }
        } else if (gocId != null) {
            throw QuanTriDauVao.loi("giaoDichGocId", "giaoDichGocId chỉ dùng khi laBuThietHai=true.");
        }
        return new YeuCau(chieu, new BigDecimal(soTien), lyDo, laBu, gocId);
    }

    /** {@link String#trim()} giữ lại khoảng trắng Unicode (U+2003...), còn {@link String#strip()} giữ U+00A0. */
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
        return c <= ' ' || c == 0x0085 || Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    // =================================================================== Replay & ánh xạ
    private static KetQuaDieuChinh phatLai(GiaoDichVi daGhi, String duLieuBamMoi) {
        if (!duLieuBamMoi.equals(daGhi.duLieuBam())) {
            throw new AdminConflictException(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung yêu cầu khác.");
        }
        JsonNode n = QuanTriJson.docBodySnapshot(daGhi.ketQuaJson());
        JsonNode goc = n.get("giaoDichGocId");
        return new KetQuaDieuChinh(new DieuChinhViResponse(
                UUID.fromString(n.get("giaoDichId").asString()),
                UUID.fromString(n.get("viId").asString()),
                UUID.fromString(n.get("taiKhoanId").asString()),
                n.get("chieuBienDong").asString(),
                n.get("soTienVnd").asLong(),
                n.get("soDuTruocVnd").asLong(),
                n.get("soDuSauVnd").asLong(),
                n.get("lyDo").asString(),
                n.get("laBuThietHai").asBoolean(),
                goc == null || goc.isNull() ? null : UUID.fromString(goc.asString()),
                UUID.fromString(n.get("nguoiThucHienId").asString()),
                Instant.parse(n.get("thoiDiemGhiNhan").asString())
        ), true);
    }

    private static DieuChinhViResponse tuDong(DongDieuChinh d, UUID accountId) {
        GiaoDichVi g = d.giaoDich();
        return new DieuChinhViResponse(
                g.id(), g.viId(), accountId, g.chieuBienDong(), g.soTien().longValueExact(),
                g.soDuTruoc().longValueExact(), g.soDuSau().longValueExact(), d.lyDo(), d.laBuThietHai(),
                g.giaoDichGocId(), d.nguoiThucHienId(), g.thoiDiemGhiNhan());
    }

    private static Map<String, Object> sangMap(DieuChinhViResponse r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("giaoDichId", r.giaoDichId().toString());
        m.put("viId", r.viId().toString());
        m.put("taiKhoanId", r.taiKhoanId().toString());
        m.put("chieuBienDong", r.chieuBienDong());
        m.put("soTienVnd", r.soTienVnd());
        m.put("soDuTruocVnd", r.soDuTruocVnd());
        m.put("soDuSauVnd", r.soDuSauVnd());
        m.put("lyDo", r.lyDo());
        m.put("laBuThietHai", r.laBuThietHai());
        m.put("giaoDichGocId", r.giaoDichGocId() == null ? null : r.giaoDichGocId().toString());
        m.put("nguoiThucHienId", r.nguoiThucHienId().toString());
        m.put("thoiDiemGhiNhan", r.thoiDiemGhiNhan().toString());
        return m;
    }
}
