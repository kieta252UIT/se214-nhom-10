package com.realestates.backend.report.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.report.application.GuiBaoCaoViPhamService;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

@RestController
@RequestMapping("/api/listings")
public class BaoCaoViPhamController {

    private final GuiBaoCaoViPhamService guiBaoCaoViPhamService;
    private final AuthSessionCookieConfig authSessionCookieConfig;
    private final ObjectReader payloadReader;

    public BaoCaoViPhamController(
            GuiBaoCaoViPhamService guiBaoCaoViPhamService,
            AuthSessionCookieConfig authSessionCookieConfig,
            ObjectMapper objectMapper
    ) {
        this.guiBaoCaoViPhamService = Objects.requireNonNull(
                guiBaoCaoViPhamService, "guiBaoCaoViPhamService không được null"
        );
        this.authSessionCookieConfig = Objects.requireNonNull(
                authSessionCookieConfig, "authSessionCookieConfig không được null"
        );
        this.payloadReader = objectMapper.readerFor(new TypeReference<Map<String, Object>>() {});
    }

    @PostMapping(
            value = "/{listingId}/reports",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<BaoCaoGhiKetQua> guiBaoCao(
            HttpServletRequest request,
            @PathVariable("listingId") UUID listingId,
            @RequestHeader(value = GuiBaoCaoViPhamService.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        String rawSessionCookie = AuthCsrfAndMeController.docGiaTriCookie(
                request,
                authSessionCookieConfig.getSessionCookieName()
        );
        BaoCaoGhiKetQua ketQua = guiBaoCaoViPhamService.guiBaoCaoVoiPayload(
                rawSessionCookie,
                listingId,
                idempotencyKey,
                () -> docPayload(request, rawPayload)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(ketQua);
    }

    private Map<String, Object> docPayload(HttpServletRequest request, byte[] rawPayload) {
        if (rawPayload == null || rawPayload.length == 0) {
            return null;
        }
        try {
            return payloadReader.readValue(rawPayload);
        } catch (JacksonException ex) {
            throw new HttpMessageNotReadableException(
                    "Nội dung báo cáo phải là một JSON object.", ex, new ServletServerHttpRequest(request)
            );
        }
    }
}
