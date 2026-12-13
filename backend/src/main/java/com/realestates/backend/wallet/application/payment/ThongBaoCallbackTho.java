package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import java.time.Instant;

/**
 * Gói thông báo callback thô tiếp nhận tại biên server trước khi xác minh chữ ký (S3-02, AC-11.2).
 *
 * Luôn gắn rõ {@link NguonXacNhanThanhToan} để cổng/miền chủ động chặn tuyệt đối
 * mọi dữ liệu đến từ redirect URL hoặc dữ liệu client tự khai.
 */
public record ThongBaoCallbackTho(
        NguonXacNhanThanhToan nguonGui,
        String rawPayload,
        String chuKyHeader,
        String thoiDiemKyHeader,
        String maSuKienWebhook,
        String maNhaCungCapHeader,
        Instant thoiDiemTiepNhan
) {
    public static ThongBaoCallbackTho tuWebhookHttp(
            String rawPayload,
            String chuKyHeader,
            String thoiDiemKyHeader,
            String maSuKienWebhook,
            String maNhaCungCapHeader,
            Instant thoiDiemTiepNhan
    ) {
        return new ThongBaoCallbackTho(
                NguonXacNhanThanhToan.WEBHOOK_CONG_THANH_TOAN,
                rawPayload,
                chuKyHeader,
                thoiDiemKyHeader,
                maSuKienWebhook,
                maNhaCungCapHeader,
                thoiDiemTiepNhan
        );
    }

    public static ThongBaoCallbackTho tuRedirectUrlClient(String rawPayload, Instant thoiDiemTiepNhan) {
        return new ThongBaoCallbackTho(
                NguonXacNhanThanhToan.REDIRECT_URL_CLIENT,
                rawPayload,
                null,
                null,
                null,
                null,
                thoiDiemTiepNhan
        );
    }

    public static ThongBaoCallbackTho tuDuLieuClientTuKhai(
            String rawPayload,
            String chuKyGia,
            String thoiDiemKyGia,
            Instant thoiDiemTiepNhan
    ) {
        return new ThongBaoCallbackTho(
                NguonXacNhanThanhToan.DU_LIEU_CLIENT_TU_KHAI,
                rawPayload,
                chuKyGia,
                thoiDiemKyGia,
                null,
                null,
                thoiDiemTiepNhan
        );
    }
}
