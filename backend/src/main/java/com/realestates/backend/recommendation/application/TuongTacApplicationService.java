package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.listing.exception.ListingNotFoundException;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.domain.LichSuXemRepository.ChuTinChuaDuocKhoaException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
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
        PrincipalPhienHienTai initialPrincipal = permissionAndCsrfService.kiemTraPhienVaQuyenHienTai(rawSessionCookie);
        UUID viewerId = initialPrincipal.getTaiKhoanId();
        Optional<UUID> chuTinIdOpt = lichSuXemRepository.findChuTinId(tinId);

        for (boolean daThuLai = false; ; daThuLai = true) {
            List<UUID> accountIds = new ArrayList<>();
            accountIds.add(viewerId);
            chuTinIdOpt.ifPresent(accountIds::add);
            List<UUID> orderedAccountIds = accountIds.stream()
                    .distinct()
                    .sorted(Comparator.comparing(UUID::toString))
                    .toList();

            List<ReentrantLock> acquiredLocks = new ArrayList<>(orderedAccountIds.size());
            for (UUID accountId : orderedAccountIds) {
                ReentrantLock lock = CurrentPermissionAndCsrfService.sharedAccountLock(accountId);
                lock.lock();
                acquiredLocks.add(lock);
            }
            try {
                return lichSuXemRepository.thucThiTrongGiaoDichKhoaTaiKhoanTheoThuTuUuid(
                        orderedAccountIds,
                        lockedAccountStates -> permissionAndCsrfService.thucThiGhiCoKiemLaiQuyenTrongTransaction(
                                rawSessionCookie,
                                ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN,
                                () -> null,
                                tinId,
                                Map.of(),
                                principal -> {
                                    LichSuXem lichSu = LichSuXem.taoMoi(principal.getTaiKhoanId(), tinId, clock.instant());
                                    if (!lichSuXemRepository.saveIfTinCongKhai(lichSu, lockedAccountStates)) {
                                        throw new ListingNotFoundException();
                                    }
                                    return true;
                                }
                        )
                );
            } catch (ChuTinChuaDuocKhoaException ex) {
                if (daThuLai) {
                    throw new ListingNotFoundException();
                }
                chuTinIdOpt = Optional.ofNullable(ex.getChuTinId());
            } finally {
                for (int i = acquiredLocks.size() - 1; i >= 0; i--) {
                    acquiredLocks.get(i).unlock();
                }
            }
        }
    }
}
