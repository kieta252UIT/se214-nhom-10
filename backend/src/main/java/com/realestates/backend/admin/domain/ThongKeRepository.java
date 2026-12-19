package com.realestates.backend.admin.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Đọc số liệu thống kê và giám sát cho Admin (S3-11, UC-19..21). Chỉ đọc, không ghi bảng nào.
 * Mọi khoảng thời gian là nửa mở {@code [tuLuc, denLuc)}; ngày trả về là ngày theo giờ Asia/Ho_Chi_Minh.
 */
public interface ThongKeRepository {

    /**
     * Tổng một ngày VN: tiền mua gói thành công (bút toán mua_goi có lần mua gói) và tiền nạp ví thành công.
     * Chỉ trả ngày có phát sinh.
     */
    record TongNgay(LocalDate ngay, long tienMuaGoiVnd, long tienNapViVnd) {
    }

    /**
     * Một khoản bù thiệt hại thành công cho lần mua gói (khiếu nại chấp thuận hoặc Admin điều chỉnh bù):
     * {@code boi_hoan_dieu_chinh_vi.la_bu_thiet_hai} và giao dịch gốc là {@code mua_goi} có {@code lan_mua_goi}.
     * {@code thoiDiemMuaGoc} là thời điểm ghi nhận bút toán mua gốc, cùng mốc dùng để cộng tiền mua gói.
     */
    record BoiHoanGoi(
            UUID giaoDichBoiHoanId,
            UUID lanMuaGocId,
            UUID giaoDichMuaGocId,
            Instant thoiDiemMuaGoc,
            Instant thoiDiemGhiNhanBoiHoan,
            long soTienVnd
    ) {
    }

    record TongTin(
            long soTinMoi,
            long soQuyetDinhPheDuyet,
            long soQuyetDinhTuChoi,
            long soTinViPhamDuyNhat,
            Map<String, Long> baoCaoTheoTrangThai
    ) {
    }

    List<TongNgay> tongTienTheoNgay(Instant tuLuc, Instant denLuc);

    /** Khoản bù liên quan gói ghi nhận trong kỳ, theo thời điểm ghi nhận rồi id. */
    List<BoiHoanGoi> boiHoanLienQuanGoi(Instant tuLuc, Instant denLuc);

    TongTin tongTinVaViPham(Instant tuLuc, Instant denLuc);

    /** Số phiên đối soát tự động 02:00 thất bại từ {@code tuLuc}. */
    long demJobDoiSoatThatBai(Instant tuLuc);
}
