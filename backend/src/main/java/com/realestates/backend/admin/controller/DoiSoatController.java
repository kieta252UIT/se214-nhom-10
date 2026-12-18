package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.DoiSoatService;
import com.realestates.backend.admin.dto.ChiTietPhienDoiSoatResponse;
import com.realestates.backend.admin.dto.TrangPhienDoiSoatResponse;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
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

/** UC-22 (S3-10) — Admin chạy, xem và xuất phiên đối soát (chỉ quan_tri_vien). */
@RestController
@RequestMapping("/api/admin/reconciliations")
public class DoiSoatController {

    private final DoiSoatService service;
    private final AuthSessionCookieConfig cookieConfig;
    private final QuanTriPayloadReader payloadReader;

    public DoiSoatController(DoiSoatService service, AuthSessionCookieConfig cookieConfig, QuanTriPayloadReader payloadReader) {
        this.service = Objects.requireNonNull(service);
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
        this.payloadReader = Objects.requireNonNull(payloadReader);
    }

    @PostMapping(value = "/run", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChiTietPhienDoiSoatResponse> chay(
            HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        DoiSoatService.KetQuaChayDoiSoat kq = service.chayThuCong(
                cookie(request), idempotencyKey, () -> payloadReader.doc(request, rawPayload));
        return ResponseEntity.status(kq.phatLai() ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(kq.body());
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangPhienDoiSoatResponse> danhSach(
            HttpServletRequest request,
            @RequestParam(value = "trangThai", required = false) String trangThai,
            @RequestParam(value = "trang", required = false) String trang,
            @RequestParam(value = "kichThuoc", required = false) String kichThuoc
    ) {
        return QuanTriTaiKhoanController.ok(service.layDanhSach(cookie(request), trangThai, trang, kichThuoc));
    }

    @GetMapping(value = "/{reconciliationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChiTietPhienDoiSoatResponse> chiTiet(
            HttpServletRequest request, @PathVariable("reconciliationId") UUID id) {
        return QuanTriTaiKhoanController.ok(service.layChiTiet(cookie(request), id));
    }

    @GetMapping("/{reconciliationId}/export")
    public ResponseEntity<byte[]> xuat(
            HttpServletRequest request,
            @PathVariable("reconciliationId") UUID id,
            @RequestParam(value = "format", required = false) String format
    ) {
        DoiSoatService.TepXuat tep = service.xuatNguon(cookie(request), id, format);
        String tenTep = "doi-soat-" + tep.phienId() + (tep.laCsv() ? ".csv" : ".json");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(tenTep).build().toString())
                .contentType(tep.laCsv() ? new MediaType("text", "csv", StandardCharsets.UTF_8) : MediaType.APPLICATION_JSON)
                .body(tep.noiDung().getBytes(StandardCharsets.UTF_8));
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }
}
