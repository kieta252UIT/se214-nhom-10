package com.realestates.backend.wallet.controller;

import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.auth.dto.LoiApiResponse;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.wallet.application.NapViApplicationService;
import com.realestates.backend.wallet.dto.KetQuaWebhookThanhToanResponse;
import com.realestates.backend.wallet.dto.TrangYeuCauNapViResponse;
import com.realestates.backend.wallet.dto.YeuCauNapViResponse;
import com.realestates.backend.wallet.exception.NapViException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class NapViController {
    private static final Logger LOGGER = LoggerFactory.getLogger(NapViController.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> KIEU_DOI_TUONG = new TypeReference<>() {
    };

    private final NapViApplicationService napVi;
    private final AuthSessionCookieConfig cookieConfig;

    public NapViController(NapViApplicationService napVi, AuthSessionCookieConfig cookieConfig) {
        this.napVi = napVi;
        this.cookieConfig = cookieConfig;
    }

    @PostMapping(value = "/me/wallet/deposits", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<YeuCauNapViResponse> taoYeuCau(
            HttpServletRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String maYDinh,
            @RequestBody(required = false) byte[] body
    ) {
        // Nhận byte thô để Spring không parse JSON trước: service kiểm phiên và quyền rồi mới đọc body,
        // nên khách hoặc sai vai trò nhận 401/403 kể cả khi body rỗng hay hỏng.
        var kq = napVi.taoYeuCau(docCookie(request), maYDinh, () -> docDoiTuong(body));
        return phanHoi(kq.taoMoi() ? HttpStatus.CREATED : HttpStatus.OK, kq.yeuCau());
    }

    private static Map<String, Object> docDoiTuong(byte[] body) {
        JsonNode goc;
        try {
            goc = body == null || body.length == 0 ? null : JSON.readTree(body);
        } catch (JacksonException ex) {
            goc = null;
        }
        if (goc == null || !goc.isObject()) {
            throw NapViException.duLieuKhongHopLe("Nội dung yêu cầu phải là một đối tượng JSON hợp lệ.");
        }
        return JSON.convertValue(goc, KIEU_DOI_TUONG);
    }

    @GetMapping("/me/wallet/deposits")
    public ResponseEntity<TrangYeuCauNapViResponse> danhSach(
            HttpServletRequest request,
            @RequestParam(required = false) String trangThai,
            @RequestParam(defaultValue = "0") int trang,
            @RequestParam(defaultValue = "20") int kichThuoc
    ) {
        return phanHoi(HttpStatus.OK, napVi.danhSach(docCookie(request), trangThai, trang, kichThuoc));
    }

    @GetMapping("/me/wallet/deposits/{depositId}")
    public ResponseEntity<YeuCauNapViResponse> chiTiet(HttpServletRequest request, @PathVariable UUID depositId) {
        return phanHoi(HttpStatus.OK, napVi.chiTiet(docCookie(request), depositId));
    }

    @PostMapping(value = "/payments/webhook/{providerCode}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public KetQuaWebhookThanhToanResponse nhanWebhook(
            @PathVariable String providerCode,
            @RequestHeader(value = "X-Payment-Signature", required = false) String chuKy,
            @RequestHeader(value = "X-Payment-Timestamp", required = false) String thoiDiemKy,
            @RequestHeader(value = "X-Payment-Event-Id", required = false) String eventId,
            @RequestHeader(value = "X-Payment-Provider", required = false) String providerHeader,
            @RequestBody(required = false) byte[] body
    ) {
        String rawPayload;
        try {
            rawPayload = body == null ? "" : StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString();
        } catch (CharacterCodingException ex) {
            throw NapViException.chuKyKhongHopLe();
        }
        return napVi.nhanWebhook(providerCode, rawPayload, chuKy, thoiDiemKy, eventId, providerHeader);
    }

    private String docCookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<LoiApiResponse> loiLuuTru(RuntimeException ex, HttpServletRequest request) {
        LOGGER.error("Không thể hoàn tất thao tác nạp ví", ex);
        return AuthExceptionHandler.buildErrorResponse(HttpStatus.SERVICE_UNAVAILABLE, "TAM_GIAN_DOAN",
                "Kho lưu trữ nạp ví đang tạm gián đoạn. Vui lòng thử lại.", List.of(), request);
    }

    private static <T> ResponseEntity<T> phanHoi(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.COOKIE).body(body);
    }
}
