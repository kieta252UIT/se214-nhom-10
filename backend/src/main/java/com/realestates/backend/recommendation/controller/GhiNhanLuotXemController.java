package com.realestates.backend.recommendation.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.recommendation.application.TuongTacApplicationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/listings")
public class GhiNhanLuotXemController {

    private final TuongTacApplicationService tuongTacApplicationService;
    private final AuthSessionCookieConfig authSessionCookieConfig;

    public GhiNhanLuotXemController(TuongTacApplicationService tuongTacApplicationService,
            AuthSessionCookieConfig authSessionCookieConfig) {
        this.tuongTacApplicationService = tuongTacApplicationService;
        this.authSessionCookieConfig = authSessionCookieConfig;
    }

    @PostMapping("/{listingId}/views")
    public ResponseEntity<Map<String, Object>> ghiNhanLuotXem(HttpServletRequest request,
            @PathVariable UUID listingId) {
        String cookie = AuthCsrfAndMeController.docGiaTriCookie(request, authSessionCookieConfig.getSessionCookieName());
        tuongTacApplicationService.ghiNhanTuongTac(cookie, listingId);
        return ResponseEntity.ok(Map.of("thanhCong", true, "thongDiep", "Đã ghi nhận lượt xem"));
    }
}
