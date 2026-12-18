package com.realestates.backend.wallet.application.payment;

import java.time.Instant;
import java.util.Optional;

/**
 * Port cổng thanh toán theo kiến trúc Port/Adapter (Hexagonal) thuộc Module M05 — Tài chính và dịch vụ
 * (SDD 0.16 ADR-0004, ADR-0005, OPEN-01, class.mmd: {@code CongThanhToanGateway}, S3-02).
 *
 * Nguyên tắc bắt buộc:
 * 1. Tách hoàn toàn tầng Application/Domain khỏi nhà cung cấp cụ thể (OPEN-01 còn mở).
 * 2. Không bao giờ giữ khóa hay transaction CSDL khi gọi bất kỳ phương thức nào của Port này.
 * 3. Tuyệt đối không dùng redirect URL hay dữ liệu client tự khai làm nguồn xác nhận cộng tiền (AC-11.2).
 * 4. Nguồn đối soát độc lập phải tách biệt khỏi bảng {@code se214.giao_dich_vi} và có thể báo thiếu nguồn (AC-13.2).
 */
public interface CongThanhToanPort {

    /**
     * Trả thông tin nhà cung cấp hiện tại, chế độ thật/mô phỏng và nhãn {@code [MÔ PHỎNG]} nếu đang giả lập.
     */
    ThongTinNhaCungCapCong thongTinNhaCungCap();

    /**
     * {@code false} khi chạy fail-closed (chưa có nhà cung cấp thật): bên gọi phải từ chối trước khi ghi dữ liệu nạp.
     */
    default boolean daCauHinh() {
        return true;
    }

    /**
     * Tạo mới hoặc tra cứu phiên thanh toán nạp ví một cách lũy đẳng (idempotent) theo {@code maYeuCauNap} / {@code maYDinh}
     * (seq-nap-tien.mmd: {@code taoHoacTraCuuPhienThanhToan}).
     */
    KetQuaPhienThanhToan taoHoacTraCuuPhienThanhToan(YeuCauTaoPhienThanhToan yeuCau);

    /**
     * Xác minh nguồn gửi, chữ ký mật mã callback và tra cứu/đối chiếu bản ghi thu tiền chính thức tại cổng
     * (seq-nap-tien.mmd: {@code xacMinhNguonVaTraCuuKhoanThu}).
     */
    KetQuaXacMinhCallback xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho callbackTho);

    /**
     * Tra cứu bằng chứng thu tiền trực tiếp từ nguồn cổng theo mã yêu cầu nạp và/hoặc mã thu tiền cổng
     * (class.mmd: {@code traCuuBangChungThuTienNeuLienQuan}; phục vụ khôi phục mất callback UC-10 và khiếu nại UC-23).
     */
    Optional<BangChungThuTienCong> traCuuBangChungThuTien(String maYeuCauNap, String maThuTienCong);

    /**
     * Lấy ảnh chụp nguồn thu tiền độc lập của cổng trong kỳ nửa mở {@code [tuLuc, denLuc)} kèm mốc chốt
     * (seq-doi-soat-giao-dich.mmd: {@code layNguonThuTienDocLapTheoKy}, UC-22, AC-13.1, AC-13.2).
     */
    NguonDoiSoatDocLap layNguonThuTienDocLapTheoKy(Instant tuLuc, Instant denLuc);
}
