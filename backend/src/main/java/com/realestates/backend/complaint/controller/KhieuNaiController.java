package com.realestates.backend.complaint.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.complaint.application.AnhKhieuNaiService;
import com.realestates.backend.complaint.application.KhieuNaiService;
import com.realestates.backend.complaint.application.KhieuNaiService.KetQua;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.complaint.dto.AnhBangChungKhieuNaiResponse;
import com.realestates.backend.complaint.dto.ChiTietKhieuNaiResponse;
import com.realestates.backend.complaint.dto.TrangKhieuNaiResponse;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.domain.KiemTraAnh;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api")
public class KhieuNaiController {
    private final KhieuNaiService phieu;
    private final AnhKhieuNaiService anh;
    private final AuthSessionCookieConfig cookies;

    public KhieuNaiController(KhieuNaiService phieu, AnhKhieuNaiService anh, AuthSessionCookieConfig cookies) {
        this.phieu = phieu;
        this.anh = anh;
        this.cookies = cookies;
    }

    @PostMapping(value = "/complaint-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AnhBangChungKhieuNaiResponse> taiAnh(MultipartHttpServletRequest request) {
        return ghi(anh.tai(cookie(request), request.getHeader("Idempotency-Key"), () -> {
            var files = request.getFiles("file");
            if (files.size() != 1 || request.getMultiFileMap().size() != 1) {
                throw LoiKhieuNai.khongHopLe("Cần đúng một ảnh trong trường file.");
            }
            var file = files.getFirst();
            if (file.getSize() > KiemTraAnh.KICH_THUOC_TOI_DA_BYTE) {
                throw LoiKhieuNai.quaLon();
            }
            try {
                return new AnhKhieuNaiService.Tep(file.getOriginalFilename(), file.getBytes());
            } catch (IOException ex) {
                throw LoiKhieuNai.anhKhongHopLe();
            }
        }));
    }

    @GetMapping("/complaint-images/{imageId}/content")
    public ResponseEntity<byte[]> docAnh(@PathVariable String imageId, HttpServletRequest request) {
        var tep = anh.doc(cookie(request), idDuongDan(imageId));
        return riengTu(200).contentType(MediaType.parseMediaType(tep.mimeType()))
                .header("X-Content-Type-Options", "nosniff").body(tep.noiDung());
    }

    @PostMapping(value = "/me/complaints", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChiTietKhieuNaiResponse> gui(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        return ghi(phieu.gui(cookie(request), request.getHeader("Idempotency-Key"), body));
    }

    @GetMapping("/me/complaints")
    public ResponseEntity<TrangKhieuNaiResponse> danhSach(HttpServletRequest request,
            @RequestParam(defaultValue = "0") int trang, @RequestParam(defaultValue = "20") int kichThuoc,
            @RequestParam(required = false) String trangThai, @RequestParam(required = false) UUID giaoDichGocId) {
        return riengTu(200).body(phieu.danhSach(cookie(request), trang, kichThuoc, trangThai, giaoDichGocId));
    }

    @GetMapping("/me/complaints/{complaintId}")
    public ResponseEntity<ChiTietKhieuNaiResponse> chiTiet(@PathVariable String complaintId, HttpServletRequest request) {
        return riengTu(200).body(phieu.doc(cookie(request), idDuongDan(complaintId)));
    }

    @ExceptionHandler(LoiKhieuNai.class)
    public ResponseEntity<?> loi(LoiKhieuNai ex, HttpServletRequest request) {
        return AuthExceptionHandler.buildErrorResponse(HttpStatus.valueOf(ex.trangThai()), ex.maLoi(),
                ex.getMessage(), List.of(), request);
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookies.getSessionCookieName());
    }

    private static UUID idDuongDan(String s) {
        try {
            UUID id = UUID.fromString(s);
            if (id.toString().equalsIgnoreCase(s)) {
                return id;
            }
        } catch (IllegalArgumentException ex) {
            throw LoiKhieuNai.khongTimThay();
        }
        throw LoiKhieuNai.khongTimThay();
    }

    private static ResponseEntity.BodyBuilder riengTu(int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
    }

    private static <T> ResponseEntity<T> ghi(KetQua<T> kq) {
        return riengTu(kq.phatLai() ? 200 : 201).body(kq.body());
    }
}
