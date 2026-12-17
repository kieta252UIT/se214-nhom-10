package com.realestates.backend.wallet.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Liên kết bút toán Admin điều chỉnh ví với giao dịch gốc (se214.boi_hoan_dieu_chinh_vi, V14; S3-08, UC-24, AC-14.3).
 * Đọc giao dịch gốc để kiểm trần bù và mọi phương thức ghi phải chạy trong giao dịch đã khóa tài khoản chủ ví (Bậc 1).
 */
public interface DieuChinhViRepository {

    String LOAI_DIEU_CHINH = "dieu_chinh";

    record LienKetDieuChinh(
            UUID giaoDichViId,
            UUID viId,
            UUID nguoiThucHienId,
            boolean laBuThietHai,
            UUID giaoDichGocId,
            String lyDo,
            Instant taoLuc
    ) {
    }

    /** Phần giao dịch gốc cần cho kiểm trần bù (không đọc ma_y_dinh: bút toán nạp/khởi tạo có thể không có). */
    record GiaoDichGoc(UUID id, String chieuBienDong, BigDecimal soTien) {
    }

    record DongDieuChinh(GiaoDichVi giaoDich, UUID nguoiThucHienId, boolean laBuThietHai, String lyDo) {
    }

    /** Bút toán điều chỉnh Admin đã ghi theo mã ý định (mã đã gắn id Admin), trên mọi ví — phục vụ Replay. */
    Optional<GiaoDichVi> timTheoMaYDinh(String maYDinh);

    /**
     * Đọc giao dịch gốc thành công thuộc đúng ví. Không FOR UPDATE: giao_dich_vi chỉ ghi thêm (se214_runtime
     * chỉ có SELECT, INSERT); khóa tài khoản chủ ví đã tuần tự hóa các lần bù trên cùng giao dịch gốc.
     */
    Optional<GiaoDichGoc> docGiaoDichGoc(UUID viId, UUID giaoDichGocId);

    /** Tổng đã bù cho giao dịch gốc: mọi bồi hoàn qua phiếu + điều chỉnh bù (FR-13, AC-13.3, AC-14.3). */
    BigDecimal tongDaBuThietHai(UUID giaoDichGocId);

    /** Tổng đã bù theo các giao dịch trên một trang. Giao dịch chưa bù có thể vắng mặt. */
    Map<UUID, Long> tongDaBuTheoTrang(List<UUID> giaoDichGocIds);

    void luuLienKet(LienKetDieuChinh lienKet);

    void luuBoiHoan(UUID phieuId, UUID adminId, GiaoDichVi hoan);

    /** Lịch sử điều chỉnh Admin của ví, mới nhất trước. */
    List<DongDieuChinh> timTheoVi(UUID viId, int trang, int kichThuoc);

    long demTheoVi(UUID viId);
}
