package com.realestates.backend.wallet.infrastructure.payment.payos;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cấu hình kênh thanh toán payOS ({@code app.payment.payos.*}). Ba khóa chỉ nhận qua biến môi trường,
 * không có giá trị mặc định và không bao giờ được ghi vào log.
 */
@Component
@ConfigurationProperties(prefix = "app.payment.payos")
public class PayosProperties {

    public static final String MODE_PAYOS = "payos";
    public static final String MA_NHA_CUNG_CAP = "payos";

    private String clientId = "";
    private String apiKey = "";
    private String checksumKey = "";
    private String baseUrl = "https://api-merchant.payos.vn";
    private String checkoutBaseUrl = "https://pay.payos.vn/web/";
    private String returnUrl = "http://localhost:5173/vi-tien";
    private String cancelUrl = "http://localhost:5173/vi-tien";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 10000;

    /** Đủ ba khóa thì mới được gọi payOS; thiếu một khóa là fail-closed. */
    public boolean duKhoa() {
        return coGiaTri(clientId) && coGiaTri(apiKey) && coGiaTri(checksumKey);
    }

    private static boolean coGiaTri(String s) {
        return s != null && !s.isBlank();
    }

    public String getClientId() {
        return clientId == null ? "" : clientId.trim();
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getApiKey() {
        return apiKey == null ? "" : apiKey.trim();
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getChecksumKey() {
        return checksumKey == null ? "" : checksumKey.trim();
    }

    public void setChecksumKey(String checksumKey) {
        this.checksumKey = checksumKey;
    }

    public String getBaseUrl() {
        String b = baseUrl == null ? "" : baseUrl.trim();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getCheckoutBaseUrl() {
        String b = checkoutBaseUrl == null ? "" : checkoutBaseUrl.trim();
        return b.endsWith("/") ? b : b + "/";
    }

    public void setCheckoutBaseUrl(String checkoutBaseUrl) {
        this.checkoutBaseUrl = checkoutBaseUrl;
    }

    public String getReturnUrl() {
        return returnUrl == null ? "" : returnUrl.trim();
    }

    public void setReturnUrl(String returnUrl) {
        this.returnUrl = returnUrl;
    }

    public String getCancelUrl() {
        return cancelUrl == null ? "" : cancelUrl.trim();
    }

    public void setCancelUrl(String cancelUrl) {
        this.cancelUrl = cancelUrl;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }
}
