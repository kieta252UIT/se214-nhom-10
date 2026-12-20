package com.realestates.backend.wallet.infrastructure.payment.payos;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Sổ link thanh toán payOS của adapter. Không tham gia giao dịch CSDL của nghiệp vụ ví. */
public interface KhoPhienPayos {

    Optional<PhienPayos> timTheoMaYeuCau(String maYeuCauNap);

    Optional<PhienPayos> timTheoOrderCode(long orderCode);

    Optional<PhienPayos> timTheoPaymentLinkId(String paymentLinkId);

    /** {@code false} khi mã yêu cầu hoặc orderCode đã tồn tại. */
    boolean themNeuChuaCo(PhienPayos phien);

    void ganLienKet(String maYeuCauNap, String paymentLinkId, String urlThanhToan);

    /** Ghi kết quả cuối; phiên đã {@code thanh_cong} không bị ghi đè, chỉ có thể bật cờ đã nhận webhook. */
    void ghiKetQua(String maYeuCauNap, String trangThai, Long soTienDaThuVnd, Instant thuTienLuc, boolean tuWebhook);

    /** Phiên đã có link, chưa có kết quả cuối, tạo trước {@code denLuc}. */
    List<PhienPayos> chuaKetThucTaoTruoc(Instant denLuc);

    /** Phiên thành công có thời điểm thu trong kỳ nửa mở {@code [tuLuc, denLuc)}, xếp theo thời điểm thu. */
    List<PhienPayos> thanhCongTrongKy(Instant tuLuc, Instant denLuc);
}
