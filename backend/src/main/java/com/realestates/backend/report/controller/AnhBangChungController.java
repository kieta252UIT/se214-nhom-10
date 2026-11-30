package com.realestates.backend.report.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.application.AnhDoc;
import com.realestates.backend.listing.domain.KiemTraAnh;
import com.realestates.backend.listing.dto.AnhTamKetQua;
import com.realestates.backend.report.application.AnhBangChungService;
import com.realestates.backend.report.application.AnhBangChungService.TepTaiLen;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api/report-images")
public class AnhBangChungController {

    private final AnhBangChungService service;
    private final AuthSessionCookieConfig cookies;

    public AnhBangChungController(AnhBangChungService service, AuthSessionCookieConfig cookies) {
        this.service = service;
        this.cookies = cookies;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AnhTamKetQua> taiAnh(MultipartHttpServletRequest request) {
        AnhTamKetQua ketQua = service.taiAnh(docCookie(request), () -> docTep(request));
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .varyBy(HttpHeaders.COOKIE)
                .body(ketQua);
    }

    @GetMapping("/{imageId}/content")
    public ResponseEntity<?> docAnh(@PathVariable("imageId") String imageId, HttpServletRequest request) {
        UUID id;
        try {
            id = UUID.fromString(imageId);
        } catch (IllegalArgumentException ex) {
            return khongTimThay(request);
        }
        if (!id.toString().equalsIgnoreCase(imageId)) {
            return khongTimThay(request);
        }
        Optional<AnhDoc> anh = service.docAnh(id, docCookie(request));
        if (anh.isEmpty()) {
            return khongTimThay(request);
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(anh.get().mimeType()))
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .varyBy(HttpHeaders.COOKIE)
                .body(anh.get().noiDung());
    }

    private String docCookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookies.getSessionCookieName());
    }

    private static ResponseEntity<?> khongTimThay(HttpServletRequest request) {
        return AuthExceptionHandler.buildErrorResponse(HttpStatus.NOT_FOUND, "KHONG_TIM_THAY",
                "Không tìm thấy ảnh.", List.of(), request);
    }

    private static TepTaiLen docTep(MultipartHttpServletRequest request) {
        var files = request.getMultiFileMap();
        List<MultipartFile> tep = files.get(AnhBangChungService.TRUONG_TEP);
        if (files.size() != 1 || tep == null || tep.size() != 1 || !request.getParameterMap().isEmpty()) {
            throw AnhBangChungService.loiTep("Yêu cầu phải chứa đúng một tệp ảnh trong trường tep.");
        }
        MultipartFile file = tep.get(0);
        if (!KiemTraAnh.kichThuocHopLe(file.getSize())) {
            throw AnhBangChungService.loiTep("Tệp ảnh phải có kích thước từ 1 đến 10.000.000 byte.");
        }
        try {
            return new TepTaiLen(file.getBytes(), file.getContentType());
        } catch (IOException ex) {
            throw AnhBangChungService.loiTep("Không đọc được tệp tải lên.");
        }
    }
}
