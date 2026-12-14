package com.realestates.backend.notification.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.notification.application.ThongBaoService;
import com.realestates.backend.notification.dto.TrangThongBao;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me/notifications")
public class ThongBaoController {

    private final ThongBaoService service;
    private final AuthSessionCookieConfig cookies;

    public ThongBaoController(ThongBaoService service, AuthSessionCookieConfig cookies) {
        this.service = service;
        this.cookies = cookies;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangThongBao> danhSach(
            HttpServletRequest request,
            @RequestParam(value = "trang", required = false) String trang,
            @RequestParam(value = "kichThuoc", required = false) String kichThuoc
    ) {
        String cookie = AuthCsrfAndMeController.docGiaTriCookie(request, cookies.getSessionCookieName());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .varyBy(HttpHeaders.COOKIE)
                .body(service.danhSach(cookie, trang, kichThuoc));
    }
}
