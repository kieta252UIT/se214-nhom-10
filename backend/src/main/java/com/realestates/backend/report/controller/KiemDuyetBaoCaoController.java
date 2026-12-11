package com.realestates.backend.report.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.application.AnhDoc;
import com.realestates.backend.report.application.KiemDuyetBaoCaoService;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TrangBaoCaoChoKdvResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

@RestController
@RequestMapping("/api/moderation/reports")
public class KiemDuyetBaoCaoController {

    private final KiemDuyetBaoCaoService kiemDuyetBaoCaoService;
    private final AuthSessionCookieConfig authSessionCookieConfig;
    private final ObjectReader payloadReader;

    public KiemDuyetBaoCaoController(
            KiemDuyetBaoCaoService kiemDuyetBaoCaoService,
            AuthSessionCookieConfig authSessionCookieConfig,
            ObjectMapper objectMapper
    ) {
        this.kiemDuyetBaoCaoService = Objects.requireNonNull(kiemDuyetBaoCaoService, "kiemDuyetBaoCaoService không được null");
        this.authSessionCookieConfig = Objects.requireNonNull(authSessionCookieConfig, "authSessionCookieConfig không được null");
        this.payloadReader = objectMapper.readerFor(new TypeReference<Map<String, Object>>() {});
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TrangBaoCaoChoKdvResponse> layHangChoBaoCao(
            HttpServletRequest request,
            @RequestParam(value = KiemDuyetBaoCaoService.THAM_SO_TRANG, required = false) String trang,
            @RequestParam(value = KiemDuyetBaoCaoService.THAM_SO_KICH_THUOC, required = false) String kichThuoc,
            @RequestParam(value = KiemDuyetBaoCaoService.THAM_SO_TRANG_THAI, required = false) String trangThai
    ) {
        TrangBaoCaoChoKdvResponse ketQua = kiemDuyetBaoCaoService.layHangChoBaoCao(
                docCookiePhien(request),
                trang,
                kichThuoc,
                trangThai
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .body(ketQua);
    }

    @GetMapping(value = "/{reportId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BaoCaoChoKdvResponse> layChiTietBaoCao(
            HttpServletRequest request,
            @PathVariable("reportId") UUID reportId
    ) {
        BaoCaoChoKdvResponse ketQua = kiemDuyetBaoCaoService.layChiTietBaoCao(docCookiePhien(request), reportId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .header(HttpHeaders.ETAG, "\"" + ketQua.phienBanCapNhatTin() + "\"")
                .body(ketQua);
    }

    @GetMapping("/{reportId}/images/{imageId}/content")
    public ResponseEntity<?> docAnhTinTrongNguCanhBaoCao(
            HttpServletRequest request,
            @PathVariable("reportId") String reportId,
            @PathVariable("imageId") String imageId
    ) {
        UUID baoCaoId = docUuid(reportId);
        UUID anhId = docUuid(imageId);
        Optional<AnhDoc> anh = baoCaoId == null || anhId == null
                ? Optional.empty()
                : kiemDuyetBaoCaoService.docAnhTinTrongNguCanhBaoCao(baoCaoId, anhId, docCookiePhien(request));
        if (anh.isEmpty()) {
            return AuthExceptionHandler.buildErrorResponse(
                    HttpStatus.NOT_FOUND,
                    "KHONG_TIM_THAY",
                    "Không tìm thấy ảnh.",
                    List.of(),
                    request
            );
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(anh.get().mimeType()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .header("X-Content-Type-Options", "nosniff")
                .body(anh.get().noiDung());
    }

    private static UUID docUuid(String rawId) {
        try {
            UUID id = UUID.fromString(rawId);
            return id.toString().equalsIgnoreCase(rawId) ? id : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    @PostMapping(
            value = "/{reportId}/decision",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<KetQuaQuyetDinhBaoCaoResponse> quyetDinhBaoCao(
            HttpServletRequest request,
            @PathVariable("reportId") UUID reportId,
            @RequestHeader(value = KiemDuyetBaoCaoService.HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = KiemDuyetBaoCaoService.HEADER_IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) byte[] rawPayload
    ) {
        KetQuaQuyetDinhBaoCaoResponse ketQua = kiemDuyetBaoCaoService.quyetDinh(
                docCookiePhien(request),
                reportId,
                idempotencyKey,
                ifMatch,
                () -> docPayload(request, rawPayload)
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE)
                .header(HttpHeaders.ETAG, "\"" + ketQua.phienBanCapNhat() + "\"")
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
                    "Nội dung quyết định phải là một JSON object.",
                    ex,
                    new ServletServerHttpRequest(request)
            );
        }
    }

    private String docCookiePhien(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, authSessionCookieConfig.getSessionCookieName());
    }
}

