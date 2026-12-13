package com.realestates.backend.wallet.domain.payment;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class QuyTacChuKyCallbackHmacSha256Test {

    private static final String KHOA_KY_HIEN_TAI = String.join("-", "mo", "phong", "hmac", "hien", "tai");
    private static final String KHOA_KY_TRUOC_DO = String.join("-", "mo", "phong", "hmac", "truoc", "do");
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final String SAMPLE_PAYLOAD =
            "{\"maYeuCauNap\":\"TOPUP-001\",\"soTienVnd\":\"100000\",\"donViTienTe\":\"VND\",\"trangThai\":\"thanh_cong\"}";

    @Test
    @DisplayName("Ký và xác minh HMAC-SHA256 thành công với khóa bí mật hiện tại")
    void kyVaXacMinhThanhCong() {
        String sig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_HIEN_TAI, NOW, SAMPLE_PAYLOAD);
        assertTrue(sig.startsWith("v1="));
        assertEquals(67, sig.length());

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy result = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                sig,
                SAMPLE_PAYLOAD,
                NOW.plusSeconds(5),
                300L,
                0L
        );

        assertTrue(result.hopLe());
        assertNull(result.maLoi());
        assertEquals(NOW, result.thoiDiemKy());
        assertFalse(result.khopBiMatTruocDo());
    }

    @Test
    @DisplayName("Hỗ trợ xoay khóa (secret rotation) qua previousWebhookSecret và chấp nhận ISO-8601 timestamp")
    void hoTroXoayKhoaVaIsoTimestamp() {
        String sigOldKey = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_TRUOC_DO, NOW, SAMPLE_PAYLOAD);

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy result = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                KHOA_KY_TRUOC_DO,
                NOW.toString(),
                sigOldKey,
                SAMPLE_PAYLOAD,
                NOW.plusSeconds(10),
                300L,
                0L
        );

        assertTrue(result.hopLe());
        assertTrue(result.khopBiMatTruocDo());
    }

    @Test
    @DisplayName("AC-11.2: Từ chối khi payload bị sửa dù chỉ 1 ký tự hoặc chữ ký giả mạo")
    void tuChoiKhiSuaPayloadHoacSaiChuKy() {
        String sig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_HIEN_TAI, NOW, SAMPLE_PAYLOAD);
        String tamperedPayload = SAMPLE_PAYLOAD.replace("100000", "900000");

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy tamperedResult = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                sig,
                tamperedPayload,
                NOW.plusSeconds(2),
                300L,
                0L
        );
        assertFalse(tamperedResult.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE, tamperedResult.maLoi());

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy missingSig = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                " ",
                SAMPLE_PAYLOAD,
                NOW,
                300L,
                0L
        );
        assertFalse(missingSig.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.THIEU_CHU_KY, missingSig.maLoi());

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy badFormat = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                "invalid-prefix-abc",
                SAMPLE_PAYLOAD,
                NOW,
                300L,
                0L
        );
        assertFalse(badFormat.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.CHU_KY_KHONG_HOP_LE, badFormat.maLoi());
    }

    @Test
    @DisplayName("Từ chối khi thiếu khóa bí mật server hoặc sai lệch timestamp tương lai; cho phép webhook đến muộn khi maxAge=0")
    void kiemTraBiMatVaThoiDiemKy() {
        String sig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_HIEN_TAI, NOW, SAMPLE_PAYLOAD);

        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy noSecret = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                "",
                null,
                String.valueOf(NOW.getEpochSecond()),
                sig,
                SAMPLE_PAYLOAD,
                NOW,
                300L,
                0L
        );
        assertFalse(noSecret.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.CONG_CHUA_CAU_HINH_BI_MAT, noSecret.maLoi());

        // Timestamp vượt tương lai quá 300s -> từ chối
        Instant futureTs = NOW.plusSeconds(301);
        String futureSig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_HIEN_TAI, futureTs, SAMPLE_PAYLOAD);
        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy futureResult = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(futureTs.getEpochSecond()),
                futureSig,
                SAMPLE_PAYLOAD,
                NOW,
                300L,
                0L
        );
        assertFalse(futureResult.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE, futureResult.maLoi());

        // AC-11.3: Webhook đến muộn 2 giờ sau thời điểm ký -> vẫn hợp lệ khi maxAge = 0
        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy lateAllowed = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                sig,
                SAMPLE_PAYLOAD,
                NOW.plusSeconds(7200),
                300L,
                0L
        );
        assertTrue(lateAllowed.hopLe());

        // Nếu cấu hình rõ maxAge = 60s thì chữ ký cũ hơn 60s bị từ chối
        QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy tooOld = QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                KHOA_KY_HIEN_TAI,
                null,
                String.valueOf(NOW.getEpochSecond()),
                sig,
                SAMPLE_PAYLOAD,
                NOW.plusSeconds(61),
                300L,
                60L
        );
        assertFalse(tooOld.hopLe());
        assertEquals(LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE, tooOld.maLoi());
    }

    @Test
    @DisplayName("Review #3: Timestamp số nằm ngoài miền Instant không ném ngoại lệ và trả THOI_DIEM_KY_KHONG_HOP_LE")
    void tuChoiTimestampSoNgoaiMienInstantKhongNemNgoaiLe() {
        String sig = QuyTacChuKyCallbackHmacSha256.kyDuLieu(KHOA_KY_HIEN_TAI, NOW, SAMPLE_PAYLOAD);
        String[] outOfBoundsTimestamps = {
                String.valueOf(Instant.MAX.getEpochSecond() + 1L),
                "999999999999999999",
                String.valueOf(Long.MAX_VALUE),
                "0",
                "-100",
                "khong-phai-thoi-gian"
        };

        for (String badTs : outOfBoundsTimestamps) {
            QuyTacChuKyCallbackHmacSha256.KetQuaKiemTraChuKy res = assertDoesNotThrow(() ->
                    QuyTacChuKyCallbackHmacSha256.xacMinhChuKy(
                            KHOA_KY_HIEN_TAI,
                            null,
                            badTs,
                            sig,
                            SAMPLE_PAYLOAD,
                            NOW,
                            300L,
                            0L
                    )
            );
            assertFalse(res.hopLe());
            assertEquals(LyDoTuChoiXacMinhCallback.THOI_DIEM_KY_KHONG_HOP_LE, res.maLoi());
        }
    }
}
