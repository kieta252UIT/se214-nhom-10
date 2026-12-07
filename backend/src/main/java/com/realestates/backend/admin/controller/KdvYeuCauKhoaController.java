package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.admin.dto.YeuCauKhoaTaiKhoan;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC-14b — KDV gửi phiếu đề xuất khóa tài khoản (AC-08.4). */
@RestController
@RequestMapping("/api/moderation/lock-requests")
public class KdvYeuCauKhoaController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final YeuCauKhoaService service;
    private final AuthSessionCookieConfig cookieConfig;
    private final QuanTriPayloadReader payloadReader;

    public KdvYeuCauKhoaController(
            YeuCauKhoaService service,
            AuthSessionCookieConfig cookieConfig,
            QuanTriPayloadReader payloadReader
    ) {
        this.service = Objects.requireNonNull(service);
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
        this.payloadReader = Objects.requireNonNull(payloadReader);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<YeuCauKhoaTaiKhoan> taoYeuCau(
            HttpServletRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        YeuCauKhoaTaiKhoan ketQua = service.taoYeuCauKhoa(
                AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName()),
                idempotencyKey,
                () -> payloadReader.doc(request, rawPayload)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(ketQua);
    }
}
