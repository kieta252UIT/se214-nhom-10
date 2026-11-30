package com.realestates.backend.recommendation.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.recommendation.application.TuongTacApplicationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller ghi nhận lượt xem tin đăng theo chuẩn ma trận phân quyền Sprint 2 (#24)
 * và yêu cầu nghiệp vụ UC-03 / AC-03.2 / TS2-09:
 * POST /api/listings/{listingId}/views
 */
@RestController
@RequestMapping("/api/listings")
public class LuotXemTinController {

    private final TuongTacApplicationService tuongTacApplicationService;
    private final AuthSessionCookieConfig authSessionCookieConfig;

    @Autowired
    public LuotXemTinController(
            TuongTacApplicationService tuongTacApplicationService,
            AuthSessionCookieConfig authSessionCookieConfig
    ) {
        this.tuongTacApplicationService = Objects.requireNonNull(tuongTacApplicationService, "tuongTacApplicationService không được null");
        this.authSessionCookieConfig = Objects.requireNonNull(authSessionCookieConfig, "authSessionCookieConfig không được null");
    }

    @PostMapping("/{listingId}/views")
    public ResponseEntity<Map<String, Object>> ghiNhanLuotXem(
            HttpServletRequest httpRequest,
            @PathVariable UUID listingId
    ) {
        String sessionCookie = AuthCsrfAndMeController.docGiaTriCookie(
                httpRequest,
                authSessionCookieConfig.getSessionCookieName()
        );

        boolean daGhiNhan = tuongTacApplicationService.ghiNhanTuongTac(sessionCookie, listingId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(Map.of(
                        "thanhCong", daGhiNhan,
                        "thongDiep", daGhiNhan ? "Đã ghi nhận tương tác" : "Khách hoặc vai trò không ghi nhận lịch sử"
                ));
    }
}
