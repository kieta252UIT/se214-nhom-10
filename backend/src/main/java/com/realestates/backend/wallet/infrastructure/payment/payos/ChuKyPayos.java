package com.realestates.backend.wallet.infrastructure.payment.payos;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.JsonNode;

/**
 * Chữ ký payOS cho API payment-requests: HMAC-SHA256 (hex thường) bằng checksum key trên chuỗi
 * {@code key1=value1&key2=value2} với khóa xếp theo bảng chữ cái, giá trị không mã hóa URL.
 */
final class ChuKyPayos {

    private ChuKyPayos() {
    }

    /** Chữ ký của yêu cầu tạo link: đúng 5 trường theo tài liệu payOS. */
    static String kyYeuCauTaoLink(String checksumKey, long amount, String cancelUrl, String description,
                                  long orderCode, String returnUrl) {
        return hmacHex(checksumKey, "amount=" + amount + "&cancelUrl=" + cancelUrl + "&description=" + description
                + "&orderCode=" + orderCode + "&returnUrl=" + returnUrl);
    }

    /** Chuỗi ký của đối tượng {@code data} trong webhook: null thành rỗng, số giữ nguyên dạng số. */
    static String chuoiKyDuLieu(JsonNode data) {
        Map<String, String> sapXep = new TreeMap<>();
        for (Map.Entry<String, JsonNode> e : data.properties()) {
            sapXep.put(e.getKey(), giaTri(e.getValue()));
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : sapXep.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static String giaTri(JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) {
            return "";
        }
        if (v.isContainer()) {
            return v.toString();
        }
        String s = v.isNumber() ? v.numberValue().toString() : v.asString();
        return "null".equals(s) || "undefined".equals(s) ? "" : s;
    }

    static boolean khop(String checksumKey, JsonNode data, String chuKyNhan) {
        if (chuKyNhan == null || chuKyNhan.isBlank()) {
            return false;
        }
        byte[] mongDoi = hmacHex(checksumKey, chuoiKyDuLieu(data)).getBytes(StandardCharsets.US_ASCII);
        byte[] nhan = chuKyNhan.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(mongDoi, nhan);
    }

    static String hmacHex(String checksumKey, String duLieu) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(checksumKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(duLieu.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không tạo được chữ ký HMAC-SHA256.", ex);
        }
    }
}
