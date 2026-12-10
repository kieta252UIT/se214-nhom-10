package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.YeuCauKhoaService;
import com.realestates.backend.admin.dto.KetQuaQuyetDinhYeuCauKhoa;
import com.realestates.backend.admin.dto.TrangYeuCauKhoa;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.UUID;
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

/** UC-17 — Admin xem và quyết định phiếu đề xuất khóa tài khoản. */
@RestController
@RequestMapping("/api/admin/lock-requests")
public class QuanTriYeuCauKhoaController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private final YeuCauKhoaService service;
    private final AuthSessionCookieConfig cookieConfig;
    private final QuanTriPayloadReader payloadReader;

    public QuanTriYeuCauKhoaController(
            YeuCauKhoaService service,
            AuthSessionCookieConfig cookieConfig,
            QuanTriPayloadReader payloadReader
    ) {
        this.service = Objects.requireNonNull(service);
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
        this.payloadReader = Objects.requireNonNull(payloadReader);
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangYeuCauKhoa> layDanhSach(
            HttpServletRequest request,
            @RequestParam(value = "trangThai", required = false) String trangThai,
            @RequestParam(value = "trang", required = false) String trang,
            @RequestParam(value = "kichThuoc", required = false) String kichThuoc
    ) {
        return QuanTriTaiKhoanController.ok(
                service.layDanhSachYeuCauKhoa(cookie(request), trangThai, trang, kichThuoc)
        );
    }

    @PostMapping(
            value = "/{requestId}/decision",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<KetQuaQuyetDinhYeuCauKhoa> quyetDinh(
            HttpServletRequest request,
            @PathVariable("requestId") UUID requestId,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        return QuanTriTaiKhoanController.ok(service.quyetDinhYeuCauKhoa(
                cookie(request), requestId, idempotencyKey, () -> payloadReader.doc(request, rawPayload)
        ));
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }
}
