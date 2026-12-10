package com.realestates.backend.wallet.infrastructure.payment;

/**
 * Danh sách kịch bản giả lập callback của cổng thanh toán mô phỏng có nhãn {@code [MÔ PHỎNG]}
 * (S3-02, AC-11.2, AC-11.3, UC-10).
 */
public enum KichBanGiaLapCallback {
    /** Thanh toán thành công trong hạn 5 phút và callback đến đúng hạn. */
    DUNG_HAN,
    /** Thanh toán thành công trong hạn 5 phút nhưng callback đến muộn sau hạn (AC-11.3: không gắn dấu quá hạn). */
    THANH_TOAN_TRONG_HAN_CALLBACK_MUON,
    /** Thanh toán thực sự quá hạn 5 phút tại cổng (AC-11.3: vẫn cộng 1 lần sau xác minh và gắn dấu quá hạn). */
    THANH_TOAN_QUA_HAN,
    /** Gửi lặp lại callback cùng mã thu tiền cổng duy nhất (AC-11.2: chỉ cộng tối đa 1 lần). */
    TRUNG_LAP,
    /** Callback giả mạo hoặc bị sửa nội dung dẫn tới sai chữ ký HMAC-SHA256 (AC-11.2). */
    SAI_CHU_KY,
    /** Callback mang mã yêu cầu nạp sai/không khớp (AC-11.2). */
    SAI_MA_YEU_CAU,
    /** Callback mang số tiền khác với số tiền yêu cầu nạp ban đầu (AC-11.2). */
    SAI_SO_TIEN,
    /** Callback mang đơn vị tiền tệ khác VND, ví dụ USD (AC-11.2). */
    SAI_DON_VI_TIEN_TE,
    /** Cổng xác nhận giao dịch thất bại (state-giao-dich-nap.mmd). */
    THAT_BAI,
    /** Cổng xác nhận giao dịch bị hủy (state-giao-dich-nap.mmd). */
    DA_HUY,
    /** Giả lập dữ liệu đến từ redirect URL trình duyệt (S3-02: bắt buộc bị từ chối). */
    NGUON_REDIRECT_URL,
    /** Giả lập dữ liệu do client tự khai (S3-02: bắt buộc bị từ chối). */
    NGUON_CLIENT_TU_KHAI
}
