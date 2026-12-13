package com.realestates.backend.wallet.domain.payment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cơ chế ký và xác minh chữ ký thông báo (callback/webhook) bằng HMAC-SHA256 thuần miền (S3-02, AC-11.2).
 *
 * Quy ước chuỗi ký chuẩn (Canonical Signing Input):
 * {@code "v1." + thoiDiemKyEpochSeconds + "." + rawPayload}
 *
 * Đặc tính bảo mật:
 * - So sánh hằng thời gian ({@link MessageDigest#isEqual}) để chống tấn công timing side-channel.
 * - Gắn chặt timestamp vào chữ ký để chống thay đổi thời điểm ký hoặc ghép payload chéo.
 * - Hỗ trợ xoay khóa bí mật an toàn (secret rotation) qua {@code biMatWebhookTruocDo}.
 * - Không bao giờ ghi hoặc trả khóa bí mật trong thông điệp lỗi.
 */
public final class QuyTacChuKyCallbackHmacSha256 {

    public static final String THUAT_TOAN_HMAC = "HmacSHA256";
    public static final String PHIEN_BAN_CHU_KY = "v1";
    public static final String TIEN_TO_CHU_KY = "v1=";

    public static final String HEADER_CHU_KY = "X-Payment-Signature";
    public static final String HEADER_THOI_DIEM_KY = "X-Payment-Timestamp";
    public static final String HEADER_MA_SU_KIEN = "X-Payment-Event-Id";
    public static final String HEADER_MA_NHA_CUNG_CAP = "X-Payment-Provider";
    public static final String HEADER_CHE_DO_CONG = "X-Payment-Mode";

    private static final int DO_DAI_HEX_SHA256 = 64;

    private QuyTacChuKyCallbackHmacSha256() {
    }

    public record KetQuaKiemTraChuKy(
            boolean hopLe,
            LyDoTuChoiXacMinhCallback maLoi,
            String thongDiep,
            Instant thoiDiemKy,
            boolean khopBiMatTruocDo
    ) {
        public static KetQuaKiemTraChuKy thanhCong(Instant thoiDiemKy, boolean khopBiMatTruocDo) {
            return new KetQuaKiemTraChuKy(
                    true,
                    null,
                    "Xác minh chữ ký HMAC-SHA256 hợp lệ.",
                    thoiDiemKy,
                    khopBiMatTruocDo
            );
        }

        public static KetQuaKiemTraChuKy thatBai(LyDoTuChoiXacMinhCallback maLoi, String thongDiep) {
            Objects.requireNonNull(maLoi, "maLoi không được null");
            return new KetQuaKiemTraChuKy(false, maLoi, thongDiep, null, false);
        }
    }

    /**
     * Tạo chuỗi chữ ký định dạng {@code v1=<64-hex-lowercase>} cho payload thô và thời điểm ký.
     */
    public static String kyDuLieu(String biMatWebhook, Instant thoiDiemKy, String rawPayload) {
        Objects.requireNonNull(thoiDiemKy, "thoiDiemKy không được null");
        return kyDuLieu(biMatWebhook, thoiDiemKy.getEpochSecond(), rawPayload);
    }

    /**
     * Tạo chuỗi chữ ký định dạng {@code v1=<64-hex-lowercase>} theo epoch seconds (UTC).
     */
    public static String kyDuLieu(String biMatWebhook, long thoiDiemKyEpochSeconds, String rawPayload) {
        if (biMatWebhook == null || biMatWebhook.isBlank()) {
            throw new IllegalArgumentException("Khóa bí mật webhook không được để trống.");
        }
        if (rawPayload == null || rawPayload.isEmpty()) {
            throw new IllegalArgumentException("Nội dung payload cần ký không được để trống.");
        }
        byte[] macBytes = tinhHmacSha256Bytes(biMatWebhook, taoChuoiKyChuan(thoiDiemKyEpochSeconds, rawPayload));
        return TIEN_TO_CHU_KY + HexFormat.of().formatHex(macBytes);
    }

    /**
     * Xác minh chữ ký callback theo khóa bí mật hiện tại (và tùy chọn khóa bí mật trước đó khi xoay khóa).
     *
     * @param lechTuongLaiToiDaGiay giới hạn lệch đồng hồ về tương lai (ví dụ 300s)
     * @param tuoiChuKyToiDaGiay    tuổi tối đa của chữ ký; đặt {@code <= 0} để không từ chối webhook đến muộn/retry
     *                              (AC-11.3 yêu cầu webhook đến muộn vẫn được xác minh nguồn và cộng đúng 1 lần)
     */
    public static KetQuaKiemTraChuKy xacMinhChuKy(
            String biMatWebhookHienTai,
            String biMatWebhookTruocDo,
            String thoiDiemKyHeader,
            String chuKyHeader,
            String rawPayload,
            Instant thoiDiemHienTai,
            long lechTuongLaiToiDaGiay,
            long tuoiChuKyToiDaGiay
    ) {
        Objects.requireNonNull(thoiDiemHienTai, "thoiDiemHienTai không được null");

        if (biMatWebhookHienTai == null || biMatWebhookHienTai.isBlank()) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.CONG_CHUA_CAU_HINH_BI_MAT,
                    "Cổng thanh toán chưa được cấu hình khóa bí mật xác minh chữ ký callback."
            );
        }
        if (rawPayload == null || rawPayload.isBlank()) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.DU_LIEU_CALLBACK_KHONG_HOP_LE,
                    "Nội dung thông báo callback rỗng hoặc không hợp lệ."
            );
        }
        if (chuKyHeader == null || chuKyHeader.isBlank()) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.THIEU_CHU_KY,
                    "Thiếu chữ ký xác thực thông báo từ cổng thanh toán (" + HEADER_CHU_KY + ")."
            );
        }

        Instant thoiDiemKy = phanTichThoiDiemKy(thoiDiemKyHeader);
        if (thoiDiemKy == null) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE,
                    "Thiếu hoặc sai định dạng thời điểm ký thông báo (" + HEADER_THOI_DIEM_KY + ")."
            );
        }

        long maxFutureSkew = Math.max(0L, lechTuongLaiToiDaGiay);
        if (thoiDiemKy.isAfter(thoiDiemHienTai.plusSeconds(maxFutureSkew))) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE,
                    "Thời điểm ký thông báo vượt quá giới hạn lệch đồng hồ tương lai cho phép."
            );
        }
        if (tuoiChuKyToiDaGiay > 0 && thoiDiemKy.isBefore(thoiDiemHienTai.minusSeconds(tuoiChuKyToiDaGiay))) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE,
                    "Chữ ký thông báo đã vượt quá tuổi hợp lệ theo cấu hình."
            );
        }

        byte[] chuKyNhanDuoc = giaiMaChuKyHex(chuKyHeader.trim());
        if (chuKyNhanDuoc == null) {
            return KetQuaKiemTraChuKy.thatBai(
                    LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE,
                    "Định dạng chữ ký thông báo không hợp lệ (yêu cầu v1=<64 ký tự hex>)."
            );
        }

        String chuoiKyChuan = taoChuoiKyChuan(thoiDiemKy.getEpochSecond(), rawPayload);
        byte[] kyVongHienTai = tinhHmacSha256Bytes(biMatWebhookHienTai, chuoiKyChuan);
        if (MessageDigest.isEqual(kyVongHienTai, chuKyNhanDuoc)) {
            return KetQuaKiemTraChuKy.thanhCong(thoiDiemKy, false);
        }

        if (biMatWebhookTruocDo != null && !biMatWebhookTruocDo.isBlank()) {
            byte[] kyVongTruocDo = tinhHmacSha256Bytes(biMatWebhookTruocDo, chuoiKyChuan);
            if (MessageDigest.isEqual(kyVongTruocDo, chuKyNhanDuoc)) {
                return KetQuaKiemTraChuKy.thanhCong(thoiDiemKy, true);
            }
        }

        return KetQuaKiemTraChuKy.thatBai(
                LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE,
                "Chữ ký HMAC-SHA256 không khớp với nội dung thông báo callback."
        );
    }

    /**
     * Tính mã băm SHA-256 dạng hex chữ thường phục vụ kiểm toàn vẹn bản xuất nguồn đối soát độc lập.
     */
    public static String bamSha256Hex(String input) {
        Objects.requireNonNull(input, "input không được null");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không khởi tạo được thuật toán SHA-256.", ex);
        }
    }

    public static String taoChuoiKyChuan(long thoiDiemKyEpochSeconds, String rawPayload) {
        return PHIEN_BAN_CHU_KY + "." + thoiDiemKyEpochSeconds + "." + rawPayload;
    }

    private static Instant phanTichThoiDiemKy(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return null;
        }
        String trimmed = rawHeader.trim();
        try {
            long epochSeconds = Long.parseLong(trimmed);
            if (epochSeconds <= 0 || epochSeconds > Instant.MAX.getEpochSecond()) {
                return null;
            }
            return Instant.ofEpochSecond(epochSeconds);
        } catch (NumberFormatException ignored) {
            try {
                return Instant.parse(trimmed);
            } catch (DateTimeException ex) {
                return null;
            }
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static byte[] giaiMaChuKyHex(String signatureHeader) {
        if (!signatureHeader.startsWith(TIEN_TO_CHU_KY)) {
            return null;
        }
        String hexPart = signatureHeader.substring(TIEN_TO_CHU_KY.length());
        if (hexPart.length() != DO_DAI_HEX_SHA256) {
            return null;
        }
        try {
            return HexFormat.of().parseHex(hexPart);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static byte[] tinhHmacSha256Bytes(String secret, String message) {
        try {
            Mac mac = Mac.getInstance(THUAT_TOAN_HMAC);
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), THUAT_TOAN_HMAC);
            mac.init(keySpec);
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không thể tính toán chữ ký HMAC-SHA256.", ex);
        }
    }
}
