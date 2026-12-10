package com.realestates.backend.report.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AccountLockedException;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.EmailNotVerifiedException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.auth.exception.InvalidCsrfException;
import com.realestates.backend.auth.exception.UnauthenticatedSessionException;
import com.realestates.backend.listing.application.AnhDoc;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.domain.QuyenDocAnh;
import com.realestates.backend.listing.exception.ListingPreconditionException;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository.AnhTinTrongBaoCao;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository.DuLieuQuyetDinhBaoCao;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository.KetQuaYeuCauXuLyBaoCao;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository.LoiNghiepVuXuLyBaoCaoException;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository.ThongTinKhoaSoBo;
import com.realestates.backend.report.domain.KiemTraQuyetDinhBaoCao;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TrangBaoCaoChoKdvResponse;
import com.realestates.backend.report.exception.ReportConflictException;
import com.realestates.backend.report.exception.ReportNotFoundException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class KiemDuyetBaoCaoService {

    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String HEADER_IF_MATCH = "If-Match";
    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    public static final String THAM_SO_TRANG = "trang";
    public static final String THAM_SO_KICH_THUOC = "kichThuoc";
    public static final int TRANG_TOI_DA = 100_000;
    public static final int KICH_THUOC_MAC_DINH = 20;
    public static final int KICH_THUOC_TOI_DA = 50;
    public static final String MA_LOI_DU_LIEU_KHONG_HOP_LE = "DU_LIEU_KHONG_HOP_LE";
    public static final String MA_LOI_KHONG_TIM_THAY = "KHONG_TIM_THAY";
    private static final String THONG_DIEP_GIAN_DOAN =
            "Hệ thống xử lý báo cáo đang tạm gián đoạn. Vui lòng thử lại sau.";
    private static final Pattern SO_NGUYEN_KHONG_AM = Pattern.compile("^[0-9]{1,9}$");

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final KiemDuyetBaoCaoRepository kiemDuyetBaoCaoRepository;
    private final AnhStoragePort anhStoragePort;
    private final Clock clock;

    @Autowired
    public KiemDuyetBaoCaoService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemDuyetBaoCaoRepository kiemDuyetBaoCaoRepository,
            AnhStoragePort anhStoragePort
    ) {
        this(permissionAndCsrfService, kiemDuyetBaoCaoRepository, anhStoragePort, Clock.systemUTC());
    }

    public KiemDuyetBaoCaoService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemDuyetBaoCaoRepository kiemDuyetBaoCaoRepository,
            AnhStoragePort anhStoragePort,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService, "permissionAndCsrfService không được null");
        this.kiemDuyetBaoCaoRepository = Objects.requireNonNull(kiemDuyetBaoCaoRepository, "kiemDuyetBaoCaoRepository không được null");
        this.anhStoragePort = Objects.requireNonNull(anhStoragePort, "anhStoragePort không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
    }

    public TrangBaoCaoChoKdvResponse layHangChoBaoCao(String rawSessionCookie, String rawTrang, String rawKichThuoc) {
        kiemTraQuyenKdv(rawSessionCookie);
        List<FieldErrorItem> loi = new ArrayList<>();
        int trang = docSoTrongKhoang(rawTrang, THAM_SO_TRANG, 0, 0, TRANG_TOI_DA, loi);
        int kichThuoc = docSoTrongKhoang(rawKichThuoc, THAM_SO_KICH_THUOC, KICH_THUOC_MAC_DINH, 1, KICH_THUOC_TOI_DA, loi);
        if (!loi.isEmpty()) {
            throw new AuthValidationException(MA_LOI_DU_LIEU_KHONG_HOP_LE, "Dữ liệu gửi lên không hợp lệ.", loi);
        }
        try {
            long tongSo = kiemDuyetBaoCaoRepository.demHangChoBaoCao();
            long boQua = (long) trang * kichThuoc;
            List<BaoCaoChoKdvResponse> noiDung = boQua >= tongSo
                    ? List.of()
                    : kiemDuyetBaoCaoRepository.docHangChoBaoCao((int) boQua, kichThuoc);
            return new TrangBaoCaoChoKdvResponse(noiDung, trang, kichThuoc, tongSo);
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    public BaoCaoChoKdvResponse layChiTietBaoCao(String rawSessionCookie, UUID reportId) {
        Objects.requireNonNull(reportId, "reportId không được null");
        kiemTraQuyenKdv(rawSessionCookie);
        Optional<BaoCaoChoKdvResponse> ketQua;
        try {
            ketQua = kiemDuyetBaoCaoRepository.docChiTietBaoCao(reportId);
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
        return ketQua.orElseThrow(() -> new ReportNotFoundException(
                MA_LOI_KHONG_TIM_THAY,
                "Không tìm thấy báo cáo."
        ));
    }

    public Optional<AnhDoc> docAnhTinTrongNguCanhBaoCao(UUID reportId, UUID imageId, String rawSessionCookie) {
        PrincipalPhienHienTai nguoiDoc = permissionAndCsrfService
                .phanGiaiPrincipalTuyChonChoYeuCauCongKhai(rawSessionCookie)
                .orElse(null);
        if (nguoiDoc == null || reportId == null || imageId == null) {
            return Optional.empty();
        }
        Optional<AnhTinTrongBaoCao> thongTin = kiemDuyetBaoCaoRepository.docAnhTinTrongNguCanhBaoCao(reportId, imageId);
        if (thongTin.isEmpty()) {
            return Optional.empty();
        }
        AnhTinTrongBaoCao data = thongTin.get();
        if (!QuyenDocAnh.duocPhepDocTrongNguCanhBaoCao(
                data.anh(),
                data.tinIdCuaBaoCao(),
                data.tinIdCuaAnh(),
                nguoiDoc
        )) {
            return Optional.empty();
        }
        String khoaCanDoc = data.anh().khoaDoiTuongCanDoc();
        byte[] noiDung = anhStoragePort.doc(khoaCanDoc);
        String mimeType = data.anh().mimeType();
        if (mimeType == null || mimeType.isBlank()) {
            mimeType = "image/jpeg";
        }
        return Optional.of(new AnhDoc(mimeType, noiDung));
    }

    public KetQuaQuyetDinhBaoCaoResponse quyetDinh(
            String rawSessionCookie,
            UUID reportId,
            String rawIdempotencyKey,
            String rawIfMatch,
            Supplier<Map<String, Object>> docPayload
    ) {
        Objects.requireNonNull(reportId, "reportId không được null");
        PrincipalPhienHienTai kdvSoBo = kiemTraQuyenKdv(rawSessionCookie);

        Map<String, Object> rawPayload = docPayload.get();
        permissionAndCsrfService.kiemTraKhongCoTruongTuKhaiBiCam(rawPayload);

        String maYDinh = chuanHoaVaKiemTraMaYDinh(rawIdempotencyKey);
        long phienBanCapNhatDaXem = phanTichIfMatchBatBuoc(rawIfMatch);

        KiemTraQuyetDinhBaoCao.KetQua ketQuaDauVao = KiemTraQuyetDinhBaoCao.kiemTra(rawPayload);
        if (!ketQuaDauVao.hopLe()) {
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu quyết định báo cáo không hợp lệ.",
                    ketQuaDauVao.loi()
            );
        }

        KiemTraQuyetDinhBaoCao.DauVaoHopLe dauVao = ketQuaDauVao.dauVao();
        String duLieuBam = taoDuLieuBam(reportId, dauVao);

        Optional<ThongTinKhoaSoBo> thongTinSoBo = docThongTinKhoaSoBo(reportId);
        if (thongTinSoBo.isEmpty()) {
            Optional<KetQuaYeuCauXuLyBaoCao> replay = traCuuReplay(kdvSoBo.getTaiKhoanId(), maYDinh);
            if (replay.isPresent()) {
                return phatLai(replay.get(), duLieuBam);
            }
            throw new ReportNotFoundException(MA_LOI_KHONG_TIM_THAY, "Không tìm thấy báo cáo.");
        }

        ThongTinKhoaSoBo khoaSoBo = thongTinSoBo.get();
        List<UUID> taiKhoanLienQuanIds = List.of(khoaSoBo.chuTinId(), khoaSoBo.nguoiGuiId());

        try {
            return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                    rawSessionCookie,
                    ThaoTacNghiepVu.XEM_VA_XU_LY_BAO_CAO_VI_PHAM,
                    taiKhoanLienQuanIds,
                    null,
                    khoaSoBo.tinId(),
                    null,
                    rawPayload,
                    (freshPrincipal, lockedAccounts) -> kiemDuyetBaoCaoRepository.quyetDinhTrongTransaction(
                            new DuLieuQuyetDinhBaoCao(
                                    freshPrincipal,
                                    reportId,
                                    dauVao.phienBanDaDuyetDaXemId(),
                                    phienBanCapNhatDaXem,
                                    dauVao.ketLuan(),
                                    dauVao.lyDo(),
                                    maYDinh,
                                    duLieuBam
                            ),
                            clock
                    )
            );
        } catch (LoiNghiepVuXuLyBaoCaoException ex) {
            throw chuyenLoiNghiepVu(ex);
        } catch (DuplicateKeyException ex) {
            Optional<KetQuaYeuCauXuLyBaoCao> replay = traCuuReplay(kdvSoBo.getTaiKhoanId(), maYDinh);
            if (replay.isPresent()) {
                return phatLai(replay.get(), duLieuBam);
            }
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        } catch (AuthValidationException | UnauthenticatedSessionException | InsufficientPermissionException
                | AccountLockedException | EmailNotVerifiedException | InvalidCsrfException
                | AuthProviderUnavailableException | ReportNotFoundException
                | ReportConflictException | ListingPreconditionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private PrincipalPhienHienTai kiemTraQuyenKdv(String rawSessionCookie) {
        return permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie,
                ThaoTacNghiepVu.XEM_VA_XU_LY_BAO_CAO_VI_PHAM,
                null,
                null
        );
    }

    private static int docSoTrongKhoang(
            String rawValue,
            String field,
            int defaultValue,
            int min,
            int max,
            List<FieldErrorItem> loi
    ) {
        if (rawValue == null || rawValue.isBlank()) {
            return defaultValue;
        }
        String trimmed = rawValue.trim();
        if (!SO_NGUYEN_KHONG_AM.matcher(trimmed).matches()) {
            loi.add(new FieldErrorItem(field, MA_LOI_DU_LIEU_KHONG_HOP_LE, "Giá trị phân trang phải là số nguyên không âm."));
            return defaultValue;
        }
        int parsed = Integer.parseInt(trimmed);
        if (parsed < min || parsed > max) {
            loi.add(new FieldErrorItem(field, MA_LOI_DU_LIEU_KHONG_HOP_LE, "Giá trị phải nằm trong khoảng [" + min + ", " + max + "]."));
            return defaultValue;
        }
        return parsed;
    }

    private static String chuanHoaVaKiemTraMaYDinh(String rawIdempotencyKey) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu gửi lên không hợp lệ.",
                    List.of(new FieldErrorItem(
                            HEADER_IDEMPOTENCY_KEY,
                            MA_LOI_DU_LIEU_KHONG_HOP_LE,
                            "Thiếu header Idempotency-Key."
                    ))
            );
        }
        String trimmed = rawIdempotencyKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu gửi lên không hợp lệ.",
                    List.of(new FieldErrorItem(
                            HEADER_IDEMPOTENCY_KEY,
                            MA_LOI_DU_LIEU_KHONG_HOP_LE,
                            "Idempotency-Key vượt quá " + MAX_IDEMPOTENCY_KEY_LENGTH + " ký tự."
                    ))
            );
        }
        return trimmed;
    }

    private static long phanTichIfMatchBatBuoc(String rawIfMatch) {
        if (rawIfMatch == null || rawIfMatch.isBlank()) {
            throw new ListingPreconditionException(
                    ListingPreconditionException.MA_LOI_THIEU_IF_MATCH,
                    "Thiếu header If-Match."
            );
        }
        try {
            return KiemTraQuyetDinhBaoCao.phanTichIfMatch(rawIfMatch);
        } catch (IllegalArgumentException ex) {
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu gửi lên không hợp lệ.",
                    List.of(new FieldErrorItem(HEADER_IF_MATCH, MA_LOI_DU_LIEU_KHONG_HOP_LE, ex.getMessage()))
            );
        }
    }

    private static String taoDuLieuBam(UUID reportId, KiemTraQuyetDinhBaoCao.DauVaoHopLe dauVao) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("reportId", reportId.toString().toLowerCase(Locale.ROOT));
        canonical.put("phienBanDaDuyetDaXemId", dauVao.phienBanDaDuyetDaXemId().toString().toLowerCase(Locale.ROOT));
        canonical.put("ketLuan", dauVao.ketLuan());
        canonical.put("lyDo", dauVao.lyDo());
        String path = "/api/moderation/reports/" + reportId.toString().toLowerCase(Locale.ROOT) + "/decision";
        return ChuanHoaJson.bamYeuCau("POST", path, canonical);
    }

    private Optional<ThongTinKhoaSoBo> docThongTinKhoaSoBo(UUID reportId) {
        try {
            return kiemDuyetBaoCaoRepository.docThongTinKhoaSoBo(reportId);
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private Optional<KetQuaYeuCauXuLyBaoCao> traCuuReplay(UUID kdvId, String maYDinh) {
        try {
            return kiemDuyetBaoCaoRepository.timYeuCauXuLyBaoCao(kdvId, maYDinh);
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private static KetQuaQuyetDinhBaoCaoResponse phatLai(KetQuaYeuCauXuLyBaoCao replay, String duLieuBam) {
        if (!replay.duLieuBam().equals(duLieuBam)) {
            throw new ReportConflictException(
                    "XUNG_DOT_MA_Y_DINH",
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung quyết định khác."
            );
        }
        return replay.ketQua();
    }

    private static RuntimeException chuyenLoiNghiepVu(LoiNghiepVuXuLyBaoCaoException ex) {
        return switch (ex.getLoaiLoi()) {
            case BAO_CAO_KHONG_TON_TAI -> new ReportNotFoundException(MA_LOI_KHONG_TIM_THAY, ex.getMessage());
            case BAO_CAO_DA_XU_LY -> new ReportConflictException("BAO_CAO_DA_XU_LY", ex.getMessage());
            case PHIEN_BAN_CU -> new ListingPreconditionException(ListingPreconditionException.MA_LOI_PHIEN_BAN_CU, ex.getMessage());
            case XUNG_DOT_MA_Y_DINH -> new ReportConflictException("XUNG_DOT_MA_Y_DINH", ex.getMessage());
        };
    }
}

