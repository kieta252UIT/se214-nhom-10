package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.DieuChinhViService;
import com.realestates.backend.admin.dto.DieuChinhViResponse;
import com.realestates.backend.admin.dto.TrangDieuChinhViResponse;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC-24 (S3-08) — Admin điều chỉnh số dư ví và xem lịch sử điều chỉnh (chỉ quan_tri_vien). */
@RestController
@RequestMapping("/api/admin/wallets/{accountId}/adjustments")
public class DieuChinhViController {

    private final DieuChinhViService service;
    private final AuthSessionCookieConfig cookieConfig;
    private final QuanTriPayloadReader payloadReader;

    public DieuChinhViController(
            DieuChinhViService service,
            AuthSessionCookieConfig cookieConfig,
            QuanTriPayloadReader payloadReader
    ) {
        this.service = Objects.requireNonNull(service);
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
        this.payloadReader = Objects.requireNonNull(payloadReader);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DieuChinhViResponse> dieuChinh(
            HttpServletRequest request,
            @PathVariable("accountId") UUID accountId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        DieuChinhViService.KetQuaDieuChinh ketQua = service.dieuChinhVi(
                cookie(request), accountId, idempotencyKey, () -> payloadReader.doc(request, rawPayload)
        );
        return ResponseEntity.status(ketQua.phatLai() ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(ketQua.body());
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangDieuChinhViResponse> lichSu(
            HttpServletRequest request,
            @PathVariable("accountId") UUID accountId,
            @RequestParam(value = "trang", required = false) String trang,
            @RequestParam(value = "kichThuoc", required = false) String kichThuoc
    ) {
        return QuanTriTaiKhoanController.ok(service.layLichSu(cookie(request), accountId, trang, kichThuoc));
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }
}
