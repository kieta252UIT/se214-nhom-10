package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.QuanTriTaiKhoanService;
import com.realestates.backend.admin.application.TaoTaiKhoanService;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.dto.TrangTaiKhoanQuanTri;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC-15/16, UC-18 — Quản trị tài khoản (chỉ quan_tri_vien). */
@RestController
@RequestMapping("/api/admin/accounts")
public class QuanTriTaiKhoanController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final QuanTriTaiKhoanService service;
    private final TaoTaiKhoanService taoTaiKhoanService;
    private final AuthSessionCookieConfig cookieConfig;
    private final QuanTriPayloadReader payloadReader;

    public QuanTriTaiKhoanController(
            QuanTriTaiKhoanService service,
            TaoTaiKhoanService taoTaiKhoanService,
            AuthSessionCookieConfig cookieConfig,
            QuanTriPayloadReader payloadReader
    ) {
        this.service = Objects.requireNonNull(service);
        this.taoTaiKhoanService = taoTaiKhoanService;
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
        this.payloadReader = Objects.requireNonNull(payloadReader);
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangTaiKhoanQuanTri> layDanhSach(
            HttpServletRequest request,
            @RequestParam(value = "tuKhoa", required = false) String tuKhoa,
            @RequestParam(value = "vaiTro", required = false) String vaiTro,
            @RequestParam(value = "trangThai", required = false) String trangThai,
            @RequestParam(value = "trang", required = false) String trang,
            @RequestParam(value = "kichThuoc", required = false) String kichThuoc
    ) {
        TrangTaiKhoanQuanTri ketQua = service.layDanhSachTaiKhoan(
                cookie(request), tuKhoa, vaiTro, trangThai, trang, kichThuoc
        );
        return ok(ketQua);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaiKhoanQuanTri> tao(
            HttpServletRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        var ketQua = taoTaiKhoanService.tao(cookie(request), idempotencyKey, () -> payloadReader.doc(request, rawPayload));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .header("X-Verification-Resend-Needed", Boolean.toString(ketQua.canGuiLaiEmail()))
                .body(ketQua.taiKhoan());
    }

    @PatchMapping(
            value = "/{accountId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<TaiKhoanQuanTri> capNhat(
            HttpServletRequest request,
            @PathVariable("accountId") UUID accountId,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        TaiKhoanQuanTri ketQua = service.capNhatTaiKhoan(
                cookie(request), accountId, idempotencyKey, () -> payloadReader.doc(request, rawPayload)
        );
        return ok(ketQua);
    }

    @PostMapping(
            value = "/{accountId}/unlock",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<TaiKhoanQuanTri> moKhoa(
            HttpServletRequest request,
            @PathVariable("accountId") UUID accountId,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        TaiKhoanQuanTri ketQua = service.moKhoaTaiKhoan(
                cookie(request), accountId, idempotencyKey, () -> payloadReader.doc(request, rawPayload)
        );
        return ok(ketQua);
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }

    static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(body);
    }
}
