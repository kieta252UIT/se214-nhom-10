package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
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
        return permissionAndCsrfService.thucThiGhiCoKiemLaiQuyenTrongTransaction(
                rawSessionCookie,
                ThaoTacNghiepVu.GHI_NHAN_LUOT_XEM_TIN,
                () -> null,
                tinId,
                Map.of(),
                principal -> {
                    LichSuXem lichSu = LichSuXem.taoMoi(principal.getTaiKhoanId(), tinId, clock.instant());
                    if (!lichSuXemRepository.saveIfTinCongKhai(lichSu)) {
                        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                    }
                    return true;
                }
        );
    }
}
