package com.realestates.backend.admin.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cổng lưu trữ cho nhánh Quản trị Sprint 2 (S2-07, S2-09; UC-14b, UC-15/16, UC-17, UC-18) theo
 * docs/ma-tran-quyen-replay-va-thu-tu-khoa-sprint-2.md và migration V3.
 *
 * <p>Mọi phương thức có hậu tố {@code TrongGiaoDich} phải được gọi bên trong giao dịch do
 * {@code CurrentPermissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction} mở,
 * sau khi đã giữ khóa Bậc [1] tai_khoan và Bậc [2] phien_xac_thuc của người gọi.</p>
 */
public interface QuanTriTaiKhoanRepository {

    String LOAI_CAP_NHAT_TAI_KHOAN = "cap_nhat_tai_khoan_quan_tri";
    String LOAI_MO_KHOA_TAI_KHOAN = "mo_khoa_tai_khoan";
    String LOAI_TAO_YEU_CAU_KHOA = "tao_yeu_cau_khoa";
    String LOAI_QUYET_DINH_YEU_CAU_KHOA = "quyet_dinh_yeu_cau_khoa";

    String YEU_CAU_CHO_ADMIN = "cho_admin";
    String YEU_CAU_DA_DUYET = "da_duyet";
    String YEU_CAU_BI_TU_CHOI = "bi_tu_choi";

    /** Bộ lọc danh sách tài khoản cho GET /api/admin/accounts (giá trị null = không lọc). */
    record BoLocTaiKhoan(String tuKhoa, String vaiTro, String trangThai) {
    }

    /** Một dòng tài khoản đọc cho màn quản trị (không chứa định danh provider hay mốc thu hồi). */
    record TaiKhoanRow(
            UUID id,
            String email,
            String hoTen,
            String soDienThoai,
            String vaiTro,
            String trangThai,
            boolean emailDaXacMinh
    ) {
    }

    record TrangTaiKhoan(List<TaiKhoanRow> noiDung, long tongSo) {
    }

    /** Bản ghi Replay đã commit trên se214.yeu_cau_ghi. */
    record BanGhiReplay(String duLieuBam, String ketQuaJson) {
    }

    /** Một dòng se214.yeu_cau_khoa_tai_khoan. {@code snapshotCanCuJson} là JSON object dạng chuỗi. */
    record YeuCauKhoaRow(
            UUID id,
            UUID taiKhoanBiDeXuatId,
            UUID nguoiDeXuatId,
            String trangThai,
            String lyDoDeXuat,
            String snapshotCanCuJson,
            Instant taoLuc,
            UUID nguoiQuyetDinhId,
            Instant quyetDinhLuc,
            String lyDoQuyetDinh
    ) {
    }

    /** Phiếu khóa kèm tóm tắt tài khoản bị đề xuất và người đề xuất cho màn quản trị. */
    record YeuCauKhoaChiTiet(YeuCauKhoaRow yeuCau, TaiKhoanRow taiKhoanBiDeXuat, TaiKhoanRow nguoiDeXuat) {
    }

    record TrangYeuCauKhoa(List<YeuCauKhoaChiTiet> noiDung, long tongSo) {
    }

    /** Một sự kiện vi phạm (tối đa 1/tin) của chủ tin kèm các báo cáo đã xác nhận trên tin đó. */
    record SuKienViPhamRow(
            UUID id,
            UUID tinId,
            UUID phienBanKetLuanId,
            Instant thoiDiem,
            List<UUID> baoCaoDaXacNhanIds
    ) {
        public SuKienViPhamRow {
            baoCaoDaXacNhanIds = baoCaoDaXacNhanIds == null ? List.of() : List.copyOf(baoCaoDaXacNhanIds);
        }
    }

    // ---------------------------------------------------------------- Đọc ngoài giao dịch ghi

    TrangTaiKhoan timTaiKhoan(BoLocTaiKhoan boLoc, int trang, int kichThuoc);

    /** Đọc không khóa một tài khoản (chỉ dùng để hiển thị, không dùng để kiểm quyền). */
    Optional<TaiKhoanRow> docTaiKhoanKhongKhoa(UUID taiKhoanId);

    /** Đọc không khóa cột bất biến tai_khoan_bi_de_xuat_id của phiếu để truyền vào bộ điều phối khóa Bậc [1]. */
    Optional<UUID> docTaiKhoanBiDeXuatKhongKhoa(UUID yeuCauId);

    TrangYeuCauKhoa timYeuCauKhoa(String trangThai, int trang, int kichThuoc);

    Optional<BanGhiReplay> timReplay(UUID taiKhoanId, String loaiThaoTac, String maYDinh);

    // ---------------------------------------------------------------- Trong giao dịch ghi

    /**
     * [Bậc 2] Khóa các dòng phien_xac_thuc chưa thu hồi của tài khoản mục tiêu theo ORDER BY id ASC FOR UPDATE
     * (UC-17 nhánh chấp thuận, trước khi khóa phiếu ở Bậc [3]).
     */
    void khoaPhienChuaThuHoiTrongGiaoDich(UUID taiKhoanId);

    /** [Bậc 3] Khóa một phiếu khóa theo id (FOR UPDATE). */
    Optional<YeuCauKhoaRow> khoaYeuCauKhoaTrongGiaoDich(UUID yeuCauId);

    /** [Bậc 3] Khóa toàn bộ phiếu khóa của một tài khoản theo ORDER BY id ASC FOR UPDATE. */
    List<YeuCauKhoaRow> khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(UUID taiKhoanId);

    /**
     * Tra Replay trong giao dịch đã khóa dòng tài khoản người gọi (Bậc 1), theo khóa duy nhất
     * (tai_khoan_id, loai_thao_tac, ma_y_dinh). Không FOR UPDATE: se214_runtime chỉ có SELECT, INSERT trên
     * yeu_cau_ghi; khóa tài khoản người gọi đã tuần tự hóa các ý định cùng người gọi.
     */
    Optional<BanGhiReplay> timReplayTrongGiaoDich(UUID taiKhoanId, String loaiThaoTac, String maYDinh);

    /** Đọc các sự kiện vi phạm của chủ tin theo thứ tự thoi_diem tăng dần (kèm báo cáo da_xac_nhan). */
    List<SuKienViPhamRow> docSuKienViPhamCuaChuTinTrongGiaoDich(UUID chuTinId);

    void taoYeuCauKhoaTrongGiaoDich(YeuCauKhoaRow yeuCau);

    void capNhatQuyetDinhYeuCauKhoaTrongGiaoDich(
            UUID yeuCauId,
            String trangThaiMoi,
            UUID nguoiQuyetDinhId,
            Instant quyetDinhLuc,
            String lyDoQuyetDinh
    );

    void luuReplayTrongGiaoDich(
            UUID taiKhoanId,
            String loaiThaoTac,
            String maYDinh,
            String duLieuBam,
            String ketQuaJson,
            Instant taoLuc
    );

    /** Ghi se214.nhat_ky_kiem_toan với đối tượng là tài khoản (tin_id = NULL). */
    void ghiNhatKyTaiKhoanTrongGiaoDich(
            UUID nguoiThucHienId,
            UUID taiKhoanMucTieuId,
            String hanhDong,
            String duLieuTruocSauJson,
            String lyDo,
            Instant thoiDiem
    );
}
