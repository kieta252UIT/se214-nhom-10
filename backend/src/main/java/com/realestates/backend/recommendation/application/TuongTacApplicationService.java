package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.domain.LichSuXemRepository.ChuTinChuaDuocKhoaException;
import com.realestates.backend.recommendation.dto.GhiNhanTuongTacRequest;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TuongTacApplicationService {

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final LichSuXemRepository lichSuXemRepository;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final Clock clock;

    @Autowired
    public TuongTacApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            LichSuXemRepository lichSuXemRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort
    ) {
        this(permissionAndCsrfService, lichSuXemRepository, kiemTraTinPort, Clock.systemUTC());
    }

    public TuongTacApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            LichSuXemRepository lichSuXemRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService, "permissionAndCsrfService không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
    }

    /**
     * Ghi nhận lượt xem tin đăng theo Ma trận quyền Sprint 2 (#24, UC-03, AC-03.2, S2-10, TS2-09).
     * Kiểm lại quyền phiên, vai trò và điều kiện BR-01 dưới khóa trong cùng giao dịch ghi.
     */
    public boolean ghiNhanLuotXem(String rawSessionCookie, UUID listingId) {
        Objects.requireNonNull(listingId, "listingId không được null");
        List<UUID> taiKhoanLienQuanIds = lichSuXemRepository.findChuTinId(listingId)
                .map(List::of)
                .orElseGet(List::of);

        for (boolean daThuLai = false; ; daThuLai = true) {
            try {
                return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                        rawSessionCookie,
                        ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN,
                        taiKhoanLienQuanIds,
                        () -> null,
                        listingId,
                        ignored -> {},
                        Map.of(),
                        (principal, lockedAccounts) -> {
                            Instant now = clock.instant();
                            if (!kiemTraTinPort.kiemTraTinHopLeCongKhai(listingId, now)) {
                                throw new ListingNotFoundException();
                            }
                            LichSuXem lichSu = LichSuXem.taoMoi(principal.getTaiKhoanId(), listingId, now);
                            if (!lichSuXemRepository.saveIfTinCongKhai(lichSu, lockedAccounts)) {
                                throw new ListingNotFoundException();
                            }
                            return true;
                        }
                );
            } catch (ChuTinChuaDuocKhoaException ex) {
                if (daThuLai) {
                    throw ex;
                }
                taiKhoanLienQuanIds = List.of(ex.getChuTinId());
            }
        }
    }

    /**
     * Ghi nhận tương tác tương thích với DTO GhiNhanTuongTacRequest.
     */
    public boolean ghiNhanTuongTac(String rawSessionCookie, GhiNhanTuongTacRequest request) {
        Objects.requireNonNull(request, "request không được null");
        Objects.requireNonNull(request.tinId(), "tinId không được null");
        return ghiNhanLuotXem(rawSessionCookie, request.tinId());
    }
}
