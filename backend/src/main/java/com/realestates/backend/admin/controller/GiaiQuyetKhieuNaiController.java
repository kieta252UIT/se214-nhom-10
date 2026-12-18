package com.realestates.backend.admin.controller;

import static com.realestates.backend.admin.controller.QuanTriTaiKhoanController.ok;

import com.realestates.backend.admin.dto.KetQuaQuyetDinhKhieuNaiResponse;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.complaint.application.GiaiQuyetKhieuNaiService;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.complaint.dto.ChiTietKhieuNaiResponse;
import com.realestates.backend.complaint.dto.TrangKhieuNaiResponse;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/complaints")
public class GiaiQuyetKhieuNaiController {
    private final GiaiQuyetKhieuNaiService service;
    private final AuthSessionCookieConfig cookies;
    private final QuanTriPayloadReader reader;

    public GiaiQuyetKhieuNaiController(GiaiQuyetKhieuNaiService service, AuthSessionCookieConfig cookies,
            QuanTriPayloadReader reader) {
        this.service = service;
        this.cookies = cookies;
        this.reader = reader;
    }

    @GetMapping
    public ResponseEntity<TrangKhieuNaiResponse> danhSach(HttpServletRequest request,
            @RequestParam(defaultValue = "0") int trang, @RequestParam(defaultValue = "20") int kichThuoc,
            @RequestParam(required = false) String trangThai, @RequestParam(required = false) String tuKhoa) {
        return ok(service.danhSach(cookie(request), trang, kichThuoc, trangThai, tuKhoa));
    }

    @GetMapping("/{complaintId}")
    public ResponseEntity<ChiTietKhieuNaiResponse> chiTiet(@PathVariable UUID complaintId, HttpServletRequest request) {
        return ok(service.chiTiet(cookie(request), complaintId));
    }

    @PostMapping(value = "/{complaintId}/decision", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<KetQuaQuyetDinhKhieuNaiResponse> quyetDinh(@PathVariable UUID complaintId,
            HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        return ok(service.quyetDinh(cookie(request), complaintId, request.getHeader("Idempotency-Key"),
                () -> reader.doc(request, body)));
    }

    @ExceptionHandler(LoiKhieuNai.class)
    public ResponseEntity<?> loi(LoiKhieuNai ex, HttpServletRequest request) {
        return AuthExceptionHandler.buildErrorResponse(HttpStatus.valueOf(ex.trangThai()), ex.maLoi(),
                ex.getMessage(), List.of(), request);
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookies.getSessionCookieName());
    }
}
