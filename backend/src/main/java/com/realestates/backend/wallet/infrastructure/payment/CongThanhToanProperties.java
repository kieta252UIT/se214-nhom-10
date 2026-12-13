package com.realestates.backend.wallet.infrastructure.payment;

import java.nio.file.Path;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cấu hình cổng thanh toán nạp ví (S3-02, OPEN-01).
 *
 * Giá trị mặc định sử dụng chế độ {@code mo_phong} vì OPEN-01 chưa chốt nhà cung cấp thực tế.
 * Không ghi khóa bí mật {@code webhookSecret} hoặc {@code previousWebhookSecret} vào log hay phản hồi API.
 */
@Component
@ConfigurationProperties(prefix = "app.payment")
public class CongThanhToanProperties {

    public static final String MODE_MO_PHONG = "mo_phong";
    public static final String DEFAULT_PROVIDER_CODE = "cong_mo_phong_se214";
    public static final String DEFAULT_SIMULATOR_BASE_URL = "https://localhost/mo-phong-cong-thanh-toan";
    public static final String DEFAULT_SIMULATOR_WEBHOOK_SECRET = "mo-phong-local-only";

    private String mode = MODE_MO_PHONG;
    private String providerCode = DEFAULT_PROVIDER_CODE;
    private String webhookSecret = DEFAULT_SIMULATOR_WEBHOOK_SECRET;
    private String previousWebhookSecret = "";
    private String simulatorBaseUrl = DEFAULT_SIMULATOR_BASE_URL;
    private String simulatorStorePath = "";
    private long signatureMaxFutureSkewSeconds = 300L;
    private long signatureMaxAgeSeconds = 0L;

    public String getNormalizedMode() {
        return mode == null || mode.isBlank() ? MODE_MO_PHONG : mode.trim().toLowerCase(Locale.ROOT);
    }

    public String getNormalizedSimulatorBaseUrl() {
        String base = simulatorBaseUrl == null || simulatorBaseUrl.isBlank()
                ? DEFAULT_SIMULATOR_BASE_URL
                : simulatorBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getProviderCode() {
        return providerCode;
    }

    public void setProviderCode(String providerCode) {
        this.providerCode = providerCode;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public String getPreviousWebhookSecret() {
        return previousWebhookSecret;
    }

    public void setPreviousWebhookSecret(String previousWebhookSecret) {
        this.previousWebhookSecret = previousWebhookSecret;
    }

    public String getSimulatorBaseUrl() {
        return simulatorBaseUrl;
    }

    public void setSimulatorBaseUrl(String simulatorBaseUrl) {
        this.simulatorBaseUrl = simulatorBaseUrl;
    }

    public Path resolveSimulatorStorePath() {
        if (simulatorStorePath != null && !simulatorStorePath.isBlank()) {
            return Path.of(simulatorStorePath.trim());
        }
        String code = (providerCode == null || providerCode.isBlank())
                ? DEFAULT_PROVIDER_CODE
                : providerCode.trim();
        String safeCode = code.replaceAll("[^a-zA-Z0-9._-]", "_");
        return Path.of(System.getProperty("java.io.tmpdir"), "se214-mo-phong-cong-" + safeCode + ".json");
    }

    public String getSimulatorStorePath() {
        return simulatorStorePath;
    }

    public void setSimulatorStorePath(String simulatorStorePath) {
        this.simulatorStorePath = simulatorStorePath;
    }

    public long getSignatureMaxFutureSkewSeconds() {
        return signatureMaxFutureSkewSeconds;
    }

    public void setSignatureMaxFutureSkewSeconds(long signatureMaxFutureSkewSeconds) {
        this.signatureMaxFutureSkewSeconds = signatureMaxFutureSkewSeconds;
    }

    public long getSignatureMaxAgeSeconds() {
        return signatureMaxAgeSeconds;
    }

    public void setSignatureMaxAgeSeconds(long signatureMaxAgeSeconds) {
        this.signatureMaxAgeSeconds = signatureMaxAgeSeconds;
    }
}
