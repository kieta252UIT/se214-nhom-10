package com.realestates.backend.wallet.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.dto.KetQuaMuaGoiResponse;
import com.realestates.backend.wallet.dto.ThongTinMuaGoiResponse;
import com.realestates.backend.wallet.dto.YeuCauMuaGoiRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/listings/{listingId}")
public class QuanLyGoiDayTinController {

    private final QuanLyGoiDayTinApplicationService quanLyGoiDayTinApplicationService;
    private final AuthSessionCookieConfig authSessionCookieConfig;

    public QuanLyGoiDayTinController(
            QuanLyGoiDayTinApplicationService quanLyGoiDayTinApplicationService,
            AuthSessionCookieConfig authSessionCookieConfig
    ) {
        this.quanLyGoiDayTinApplicationService = Objects.requireNonNull(quanLyGoiDayTinApplicationService, "quanLyGoiDayTinApplicationService không được null");
        this.authSessionCookieConfig = Objects.requireNonNull(authSessionCookieConfig, "authSessionCookieConfig không được null");
    }

    @GetMapping(
            value = {"/boost-quote", "/packages/current"},
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ThongTinMuaGoiResponse> layThongTinGoiVaSoDu(
            HttpServletRequest request,
            @PathVariable("listingId") UUID tinId
    ) {
        String rawSessionCookie = AuthCsrfAndMeController.docGiaTriCookie(
                request,
                authSessionCookieConfig.getSessionCookieName()
        );
        ThongTinMuaGoiResponse response = quanLyGoiDayTinApplicationService.layThongTinGoiVaSoDu(
                rawSessionCookie,
                tinId
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(response);
    }

    @PostMapping(
            value = "/boost-purchases",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<KetQuaMuaGoiResponse> muaGoi(
            HttpServletRequest request,
            @PathVariable("listingId") UUID tinId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestBody YeuCauMuaGoiRequest yeuCau
    ) {
        if (idempotencyKeyHeader == null || idempotencyKeyHeader.isBlank()) {
            throw new AuthValidationException(
                    "DU_LIEU_KHONG_HOP_LE",
                    "Header Idempotency-Key là bắt buộc.",
                    List.of(new FieldErrorItem(
                            "Idempotency-Key",
                            "DU_LIEU_KHONG_HOP_LE",
                            "Header Idempotency-Key không được để trống."
                    ))
            );
        }
        return thucThiMuaGoi(request, tinId, idempotencyKeyHeader, yeuCau);
    }

    @PostMapping(
            value = "/packages/purchase",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<KetQuaMuaGoiResponse> muaGoiTuongThich(
            HttpServletRequest request,
            @PathVariable("listingId") UUID tinId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestBody YeuCauMuaGoiRequest yeuCau
    ) {
        return thucThiMuaGoi(request, tinId, idempotencyKeyHeader, yeuCau);
    }

    private ResponseEntity<KetQuaMuaGoiResponse> thucThiMuaGoi(
            HttpServletRequest request,
            UUID tinId,
            String idempotencyKeyHeader,
            YeuCauMuaGoiRequest yeuCau
    ) {
        String rawSessionCookie = AuthCsrfAndMeController.docGiaTriCookie(
                request,
                authSessionCookieConfig.getSessionCookieName()
        );
        KetQuaMuaGoiResponse response = quanLyGoiDayTinApplicationService.muaGoi(
                rawSessionCookie,
                tinId,
                idempotencyKeyHeader,
                yeuCau
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(response);
    }
}
