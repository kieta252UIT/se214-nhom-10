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
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.ChuTinChuaDuocKhoaException;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.DuLieuGhiBaoCao;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.KetQuaGhiBaoCao;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.KetQuaYeuCauGuiBaoCao;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.LoaiLoiBaoCao;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository.LoiNghiepVuBaoCaoException;
import com.realestates.backend.report.domain.KiemTraDauVaoBaoCao;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import com.realestates.backend.report.exception.ReportConflictException;
import com.realestates.backend.report.exception.ReportRateLimitExceededException;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Dịch vụ ứng dụng cho UC-09 — Gửi báo cáo vi phạm (S2-06 dòng 64: AC-06.1, AC-06.3, AC-06.4, BR-01, BR-04).
 * Tuân thủ đủ 6 bước chuẩn Replay và thứ tự khóa đa tài khoản Bậc [1] -> [2] -> [6] -> [7] -> [9] của S2-02.
 */
@Service
public class GuiBaoCaoViPhamService {

    private static final Logger log = LoggerFactory.getLogger(GuiBaoCaoViPhamService.class);

    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    public static final String MA_LOI_DU_LIEU_KHONG_HOP_LE = "DU_LIEU_KHONG_HOP_LE";
    private static final String THONG_DIEP_GIAN_DOAN =
            "Hệ thống tiếp nhận báo cáo đang tạm gián đoạn. Vui lòng thử lại sau.";

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final BaoCaoViPhamRepository baoCaoViPhamRepository;
    private final Clock clock;

    @Autowired
    public GuiBaoCaoViPhamService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            BaoCaoViPhamRepository baoCaoViPhamRepository
    ) {
        this(permissionAndCsrfService, baoCaoViPhamRepository, Clock.systemUTC());
    }

    public GuiBaoCaoViPhamService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            BaoCaoViPhamRepository baoCaoViPhamRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(
                permissionAndCsrfService, "permissionAndCsrfService không được null"
        );
        this.baoCaoViPhamRepository = Objects.requireNonNull(
                baoCaoViPhamRepository, "baoCaoViPhamRepository không được null"
        );
        this.clock = Objects.requireNonNull(clock, "clock không được null");
    }

    public BaoCaoGhiKetQua guiBaoCao(
            String rawSessionCookie,
            UUID listingId,
            String rawIdempotencyKey,
            Map<String, Object> rawPayload
    ) {
        return guiBaoCaoVoiPayload(rawSessionCookie, listingId, rawIdempotencyKey, () -> rawPayload);
    }

    public BaoCaoGhiKetQua guiBaoCaoVoiPayload(
            String rawSessionCookie,
            UUID listingId,
            String rawIdempotencyKey,
            Supplier<Map<String, Object>> docPayload
    ) {
        Objects.requireNonNull(listingId, "listingId không được null");

        // Bước 2a: Xác thực phiên & vai trò RBAC vòng ngoài trước khi kiểm tra cấu trúc DTO
        PrincipalPhienHienTai nguoiGuiSoBo = permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie,
                ThaoTacNghiepVu.GUI_BAO_CAO_VI_PHAM,
                null,
                null
        );
        Map<String, Object> rawPayload = docPayload.get();

        // Bước 2b: Kiểm tra trường tự khai bị cấm, header Idempotency-Key và cú pháp đầu vào
        try {
            permissionAndCsrfService.kiemTraKhongCoTruongTuKhaiBiCam(rawPayload);
        } catch (AuthValidationException ex) {
            donAnhTamAnToan(nguoiGuiSoBo.getTaiKhoanId(), KiemTraDauVaoBaoCao.trichXuatAnhIdsHopLe(rawPayload));
            throw ex;
        }

        String maYDinh;
        try {
            maYDinh = chuanHoaVaKiemTraMaYDinh(rawIdempotencyKey);
        } catch (AuthValidationException ex) {
            donAnhTamAnToan(nguoiGuiSoBo.getTaiKhoanId(), KiemTraDauVaoBaoCao.trichXuatAnhIdsHopLe(rawPayload));
            throw ex;
        }

        KiemTraDauVaoBaoCao.KetQua ketQuaDauVao = KiemTraDauVaoBaoCao.kiemTra(rawPayload);
        if (!ketQuaDauVao.hopLe()) {
            donAnhTamAnToan(nguoiGuiSoBo.getTaiKhoanId(), KiemTraDauVaoBaoCao.trichXuatAnhIdsHopLe(rawPayload));
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu báo cáo gửi lên không hợp lệ.",
                    chuyenLoiTruong(ketQuaDauVao.loi())
            );
        }

        KiemTraDauVaoBaoCao.DauVaoHopLe dauVao = ketQuaDauVao.dauVao();
        String duLieuBam = taoDuLieuBam(listingId, dauVao);

        // Đọc sơ bộ không khóa chu_id của tin để truyền vào bộ điều phối khóa đa tài khoản Bậc [1]
        List<UUID> taiKhoanLienQuanIds = docChuTinKhongKhoa(listingId)
                .map(List::of)
                .orElseGet(List::of);

        // Bước 3..6: Mở Transaction, khóa Bậc [1] tai_khoan ({nguoi_gui_id, chu_id} ORDER BY id ASC) ->
        // Bậc [2] phien_xac_thuc -> Bậc [6] tin_bat_dong_san -> Replay -> Kiểm công khai & biên 24h ->
        // Bậc [7] anh_bang_chung -> Bậc [9] bao_cao_vi_pham + yeu_cau_ghi + nhat_ky_kiem_toan
        try {
            for (boolean daThuLai = false; ; daThuLai = true) {
                try {
                    KetQuaGhiBaoCao ketQua = ghiTrongTransaction(
                            rawSessionCookie, listingId, rawPayload, dauVao, maYDinh, duLieuBam, taiKhoanLienQuanIds
                    );
                    return ketQua.ketQua();
                } catch (ChuTinChuaDuocKhoaException ex) {
                    if (daThuLai) {
                        throw ex;
                    }
                    // Bộ điều phối đã rollback và nhả khóa. Khóa lại cả chủ tin ngay từ Bậc [1].
                    taiKhoanLienQuanIds = List.of(ex.getChuTinId());
                }
            }
        } catch (LoiNghiepVuBaoCaoException ex) {
            // Giao dịch đã rollback; với ý định mới bị từ chối (không phải xung đột Replay), dọn ảnh tạm của người gửi
            if (ex.getLoaiLoi() != LoaiLoiBaoCao.XUNG_DOT_MA_Y_DINH && !dauVao.anhIds().isEmpty()) {
                donAnhTamAnToan(nguoiGuiSoBo.getTaiKhoanId(), dauVao.anhIds());
            }
            throw chuyenLoiNghiepVu(ex);
        } catch (DuplicateKeyException ex) {
            Optional<KetQuaYeuCauGuiBaoCao> replay = traCuuReplay(nguoiGuiSoBo.getTaiKhoanId(), maYDinh);
            if (replay.isPresent()) {
                return phatLai(replay.get(), duLieuBam);
            }
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        } catch (AuthValidationException | UnauthenticatedSessionException | InsufficientPermissionException
                | AccountLockedException | EmailNotVerifiedException | InvalidCsrfException
                | AuthProviderUnavailableException | ListingNotFoundException
                | ReportConflictException | ReportRateLimitExceededException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private KetQuaGhiBaoCao ghiTrongTransaction(
            String rawSessionCookie,
            UUID listingId,
            Map<String, Object> rawPayload,
            KiemTraDauVaoBaoCao.DauVaoHopLe dauVao,
            String maYDinh,
            String duLieuBam,
            List<UUID> taiKhoanLienQuanIds
    ) {
        return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                rawSessionCookie,
                ThaoTacNghiepVu.GUI_BAO_CAO_VI_PHAM,
                taiKhoanLienQuanIds,
                null,
                listingId,
                null,
                rawPayload,
                (freshPrincipal, lockedAccounts) -> baoCaoViPhamRepository.ghiBaoCaoTrongTransaction(
                        new DuLieuGhiBaoCao(freshPrincipal, lockedAccounts, listingId,
                                dauVao.lyDo(), dauVao.moTa(), dauVao.anhIds(), maYDinh, duLieuBam),
                        clock
                )
        );
    }

    static String chuanHoaVaKiemTraMaYDinh(String rawIdempotencyKey) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            throw new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu báo cáo gửi lên không hợp lệ.",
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
                    "Dữ liệu báo cáo gửi lên không hợp lệ.",
                    List.of(new FieldErrorItem(
                            HEADER_IDEMPOTENCY_KEY,
                            MA_LOI_DU_LIEU_KHONG_HOP_LE,
                            "Idempotency-Key vượt quá " + MAX_IDEMPOTENCY_KEY_LENGTH + " ký tự."
                    ))
            );
        }
        return trimmed;
    }

    static String taoDuLieuBam(UUID listingId, KiemTraDauVaoBaoCao.DauVaoHopLe dauVao) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("listingId", listingId.toString().toLowerCase(Locale.ROOT));
        canonical.put("lyDo", dauVao.lyDo());
        canonical.put("moTa", dauVao.moTa());
        canonical.put("anhIds", dauVao.anhIds().stream().map(id -> id.toString().toLowerCase(Locale.ROOT)).toList());
        String path = "/api/listings/" + listingId.toString().toLowerCase(Locale.ROOT) + "/reports";
        return ChuanHoaJson.bamYeuCau("POST", path, canonical);
    }

    private Optional<UUID> docChuTinKhongKhoa(UUID listingId) {
        try {
            return baoCaoViPhamRepository.docChuTinKhongKhoa(listingId);
        } catch (AuthProviderUnavailableException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private Optional<KetQuaYeuCauGuiBaoCao> traCuuReplay(UUID nguoiGuiId, String maYDinh) {
        try {
            return baoCaoViPhamRepository.timYeuCauGuiBaoCao(nguoiGuiId, maYDinh);
        } catch (AuthProviderUnavailableException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private void donAnhTamAnToan(UUID nguoiTaiId, List<UUID> anhIds) {
        if (nguoiTaiId == null || anhIds == null || anhIds.isEmpty()) {
            return;
        }
        try {
            baoCaoViPhamRepository.danhDauAnhBangChungTamChoDon(nguoiTaiId, anhIds);
        } catch (Exception ex) {
            log.warn("Không thể đánh dấu dọn ảnh bằng chứng tạm cho tài khoản {}: {}", nguoiTaiId, ex.getMessage());
        }
    }

    private static BaoCaoGhiKetQua phatLai(KetQuaYeuCauGuiBaoCao daLuu, String duLieuBamMoi) {
        if (!daLuu.duLieuBam().equals(duLieuBamMoi)) {
            throw new ReportConflictException(
                    ReportConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung báo cáo khác."
            );
        }
        return daLuu.ketQua();
    }

    private static List<FieldErrorItem> chuyenLoiTruong(List<KiemTraDauVaoBaoCao.LoiTruong> loi) {
        List<FieldErrorItem> items = new ArrayList<>(loi.size());
        for (KiemTraDauVaoBaoCao.LoiTruong item : loi) {
            items.add(new FieldErrorItem(item.truong(), MA_LOI_DU_LIEU_KHONG_HOP_LE, item.thongDiep()));
        }
        return List.copyOf(items);
    }

    private static RuntimeException chuyenLoiNghiepVu(LoiNghiepVuBaoCaoException ex) {
        return switch (ex.getLoaiLoi()) {
            case XUNG_DOT_MA_Y_DINH -> new ReportConflictException(
                    ReportConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    ex.getMessage()
            );
            case TIN_KHONG_TON_TAI_HOAC_RIENG_TU -> new ListingNotFoundException();
            case CHU_TIN_TU_BAO_CAO -> new InsufficientPermissionException(ex.getMessage());
            case TIN_DANG_CHO_KIEM_DUYET -> new ReportConflictException(
                    ReportConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE,
                    ex.getMessage()
            );
            case VUOT_HAN_MUC_24_GIO -> new ReportRateLimitExceededException(ex.getMessage());
            case ANH_BANG_CHUNG_KHONG_HOP_LE -> new AuthValidationException(
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Dữ liệu báo cáo gửi lên không hợp lệ.",
                    List.of(new FieldErrorItem(
                            KiemTraDauVaoBaoCao.TRUONG_ANH_IDS,
                            MA_LOI_DU_LIEU_KHONG_HOP_LE,
                            ex.getMessage()
                    ))
            );
        };
    }
}
