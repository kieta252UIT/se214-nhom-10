package com.realestates.backend.wallet.infrastructure.payment.payos;

import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Gọi API payment-requests của payOS. Không ghi khóa hay nội dung phản hồi vào log. */
class PayosApiClient {

    static final String MA_THANH_CONG = "00";

    /** Phản hồi chuẩn của payOS: {@code code == "00"} là thành công, {@code data} có thể rỗng khi lỗi. */
    record PhanHoi(String code, String desc, JsonNode data) {
        boolean thanhCong() {
            return MA_THANH_CONG.equals(code) && data != null && data.isObject();
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final PayosProperties props;
    private final HttpClient http;

    PayosApiClient(PayosProperties props) {
        this.props = props;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(500, props.getConnectTimeoutMs())))
                .build();
    }

    PhanHoi taoLink(long orderCode, long amount, String description, String returnUrl, String cancelUrl,
                    long expiredAtEpochSeconds) {
        ObjectNode body = JSON.createObjectNode();
        body.put("orderCode", orderCode);
        body.put("amount", amount);
        body.put("description", description);
        body.put("cancelUrl", cancelUrl);
        body.put("returnUrl", returnUrl);
        body.put("expiredAt", expiredAtEpochSeconds);
        body.put("signature", ChuKyPayos.kyYeuCauTaoLink(props.getChecksumKey(), amount, cancelUrl, description,
                orderCode, returnUrl));
        return goi(yeuCau("/v2/payment-requests")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build());
    }

    /** {@code id} là orderCode hoặc paymentLinkId. */
    PhanHoi traCuu(String id) {
        return goi(yeuCau("/v2/payment-requests/" + id).GET().build());
    }

    private HttpRequest.Builder yeuCau(String duongDan) {
        return HttpRequest.newBuilder(URI.create(props.getBaseUrl() + duongDan))
                .timeout(Duration.ofMillis(Math.max(1000, props.getReadTimeoutMs())))
                .header("Content-Type", "application/json")
                .header("x-client-id", props.getClientId())
                .header("x-api-key", props.getApiKey());
    }

    private PhanHoi goi(HttpRequest request) {
        HttpResponse<String> res;
        try {
            res = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("Không kết nối được payOS. Vui lòng thử lại.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw CongThanhToanKhongKhaDungException.tamGianDoan("Lời gọi payOS bị ngắt. Vui lòng thử lại.");
        }
        int status = res.statusCode();
        if (status == 401 || status == 403) {
            throw CongThanhToanKhongKhaDungException.chuaCauHinh("payOS từ chối khóa truy cập (HTTP " + status + ").");
        }
        if (status == 429 || status >= 500) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS đang tạm gián đoạn (HTTP " + status + ").");
        }
        try {
            JsonNode goc = JSON.readTree(res.body());
            if (goc == null || !goc.isObject()) {
                throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS trả dữ liệu không đọc được.");
            }
            return new PhanHoi(chuoi(goc.get("code")), chuoi(goc.get("desc")), goc.get("data"));
        } catch (JacksonException ex) {
            throw CongThanhToanKhongKhaDungException.tamGianDoan("payOS trả dữ liệu không đọc được.");
        }
    }

    static String chuoi(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) {
            return null;
        }
        return n.isContainer() ? n.toString() : n.isNumber() ? n.numberValue().toString() : n.asString();
    }
}
