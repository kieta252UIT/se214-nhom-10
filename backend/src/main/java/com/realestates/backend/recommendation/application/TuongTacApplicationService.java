package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.domain.LichSuXemRepository.ChuTinChuaDuocKhoaException;
import java.time.Clock;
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
    private final Clock clock;

    @Autowired
    public TuongTacApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            LichSuXemRepository lichSuXemRepository
    ) {
        this(permissionAndCsrfService, lichSuXemRepository, Clock.systemUTC());
    }

    public TuongTacApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            LichSuXemRepository lichSuXemRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService, "permissionAndCsrfService không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
    }

    /**
     * Ghi nhận tương tác của người dùng theo quyền (FR-03, UC-03, Q28).
     * Nếu là người dùng đã đăng nhập, lưu vào lịch sử tương tác để cập nhật điểm gợi ý nền trong 5 phút.
     */
    public boolean ghiNhanTuongTac(String rawSessionCookie, UUID tinId) {
        Objects.requireNonNull(tinId, "tinId không được null");
        List<UUID> taiKhoanLienQuanIds = lichSuXemRepository.findChuTinId(tinId)
                .map(List::of)
                .orElseGet(List::of);

        for (boolean daThuLai = false; ; daThuLai = true) {
            try {
                return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                        rawSessionCookie,
                        ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN,
                        taiKhoanLienQuanIds,
                        () -> null,
                        tinId,
                        null,
                        Map.of(),
                        (principal, lockedAccounts) -> {
                            LichSuXem lichSu = LichSuXem.taoMoi(principal.getTaiKhoanId(), tinId, clock.instant());
                            if (!lichSuXemRepository.saveIfTinCongKhai(lichSu, lockedAccounts)) {
                                throw new ListingNotFoundException();
                            }
                            return true;
                        }
                );
            } catch (ChuTinChuaDuocKhoaException ex) {
                if (daThuLai) {
                    throw new ListingNotFoundException();
                }
                taiKhoanLienQuanIds = List.of(ex.getChuTinId());
            }
        }
    }
}
