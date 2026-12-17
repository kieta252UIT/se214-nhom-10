package com.realestates.backend.admin.application;

import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AuthValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Kiểm tra cú pháp tĩnh đầu vào của nhánh Quản trị (Bước 2 trong 6 bước chuẩn S2-02 §3.1):
 * header Idempotency-Key, tham số phân trang và các trường văn bản bắt buộc.
 */
final class QuanTriDauVao {

    static final String MA_LOI_DU_LIEU_KHONG_HOP_LE = "DU_LIEU_KHONG_HOP_LE";
    static final String THONG_DIEP_KHONG_HOP_LE = "Dữ liệu gửi lên không hợp lệ.";
    static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    static final String THAM_SO_TRANG = "trang";
    static final String THAM_SO_KICH_THUOC = "kichThuoc";
    static final int TRANG_TOI_DA = 100_000;
    static final int KICH_THUOC_MAC_DINH = 20;
    static final int KICH_THUOC_TOI_DA = 50;

    /** Cùng giới hạn lý do với quyết định kiểm duyệt Sprint 1 (KiemDuyetService.DO_DAI_LY_DO_TOI_DA). */
    static final int DO_DAI_LY_DO_TOI_DA = 1000;
    static final int DO_DAI_TU_KHOA_TOI_DA = 100;
    static final int MAX_HO_TEN_CODE_POINTS = 100;
    static final int MAX_SO_DIEN_THOAI_CODE_POINTS = 32;

    private QuanTriDauVao() {
    }

    record PhanTrang(int trang, int kichThuoc) {
    }

    static String chuanHoaMaYDinh(String raw) {
        return chuanHoaMaYDinh(raw, 1);
    }

    /** openapi-sprint-3 IdempotencyKeyHeader: độ dài {@code toiThieu}..128 sau trim. */
    static String chuanHoaMaYDinh(String raw, int toiThieu) {
        if (raw == null || raw.isBlank()) {
            throw loi(HEADER_IDEMPOTENCY_KEY, "Thiếu header Idempotency-Key.");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw loi(HEADER_IDEMPOTENCY_KEY, "Idempotency-Key vượt quá " + MAX_IDEMPOTENCY_KEY_LENGTH + " ký tự.");
        }
        if (trimmed.length() < toiThieu) {
            throw loi(HEADER_IDEMPOTENCY_KEY, "Idempotency-Key tối thiểu " + toiThieu + " ký tự.");
        }
        return trimmed;
    }

    static PhanTrang docPhanTrang(String rawTrang, String rawKichThuoc) {
        return docPhanTrang(rawTrang, rawKichThuoc, KICH_THUOC_TOI_DA);
    }

    static PhanTrang docPhanTrang(String rawTrang, String rawKichThuoc, int kichThuocToiDa) {
        List<FieldErrorItem> loi = new ArrayList<>();
        int trang = docSoTrongKhoang(rawTrang, THAM_SO_TRANG, 0, 0, TRANG_TOI_DA, loi);
        int kichThuoc = docSoTrongKhoang(rawKichThuoc, THAM_SO_KICH_THUOC, KICH_THUOC_MAC_DINH, 1, kichThuocToiDa, loi);
        if (!loi.isEmpty()) {
            throw new AuthValidationException(MA_LOI_DU_LIEU_KHONG_HOP_LE, THONG_DIEP_KHONG_HOP_LE, loi);
        }
        return new PhanTrang(trang, kichThuoc);
    }

    /** Lọc theo vai trò: null/rỗng = không lọc; giá trị khác 3 vai trò hợp lệ -> 400. */
    static String docBoLocVaiTro(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        for (VaiTroTaiKhoan vaiTro : VaiTroTaiKhoan.values()) {
            if (vaiTro.getGiaTri().equals(v)) {
                return v;
            }
        }
        throw loi("vaiTro", "vaiTro phải là nguoi_dung, kiem_duyet_vien hoặc quan_tri_vien.");
    }

    static String docBoLocTrangThaiTaiKhoan(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        for (TrangThaiTaiKhoan tt : TrangThaiTaiKhoan.values()) {
            if (tt.getGiaTri().equals(v)) {
                return v;
            }
        }
        throw loi("trangThai", "trangThai phải là hoat_dong hoặc bi_khoa.");
    }

    static String docTuKhoa(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        if (v.codePointCount(0, v.length()) > DO_DAI_TU_KHOA_TOI_DA || coKyTuDieuKhien(v)) {
            throw loi("tuKhoa", "tuKhoa tối đa " + DO_DAI_TU_KHOA_TOI_DA + " ký tự và không chứa ký tự điều khiển.");
        }
        return v;
    }

    static VaiTroTaiKhoan docVaiTro(Object raw, String truong) {
        if (!(raw instanceof String s)) {
            throw loi(truong, "vaiTro phải là chuỗi nguoi_dung, kiem_duyet_vien hoặc quan_tri_vien.");
        }
        for (VaiTroTaiKhoan vaiTro : VaiTroTaiKhoan.values()) {
            if (vaiTro.getGiaTri().equals(s)) {
                return vaiTro;
            }
        }
        throw loi(truong, "vaiTro phải là nguoi_dung, kiem_duyet_vien hoặc quan_tri_vien.");
    }

    /** Họ tên: bắt buộc nếu có mặt, 1..100 code point sau trim, không ký tự điều khiển (khớp AUTH-02 khi đăng ký). */
    static String docHoTen(Object raw) {
        if (!(raw instanceof String s)) {
            throw loi("hoTen", "Họ tên phải là chuỗi khác rỗng.");
        }
        String v = s.trim();
        int cp = v.codePointCount(0, v.length());
        if (v.isEmpty() || cp > MAX_HO_TEN_CODE_POINTS || coKyTuDieuKhien(v)) {
            throw loi("hoTen", "Họ tên từ 1 đến 100 ký tự và không chứa ký tự điều khiển.");
        }
        return v;
    }

    /** Số điện thoại: null hoặc chuỗi rỗng = xóa; ngược lại tối đa 32 ký tự, không khoảng trắng/ký tự điều khiển. */
    static String docSoDienThoai(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String s)) {
            throw loi("soDienThoai", "Số điện thoại phải là chuỗi.");
        }
        String v = s.trim();
        if (v.isEmpty()) {
            return null;
        }
        int cp = v.codePointCount(0, v.length());
        if (cp > MAX_SO_DIEN_THOAI_CODE_POINTS || coKhoangTrangHoacDieuKhien(v)) {
            throw loi("soDienThoai", "Số điện thoại không được chứa khoảng trắng và tối đa 32 ký tự.");
        }
        return v;
    }

    /** Văn bản bắt buộc (lý do, căn cứ): sau trim khác rỗng, tối đa 1000 code point. */
    static String docVanBanBatBuoc(Map<String, ?> payload, String truong) {
        Object raw = payload == null ? null : payload.get(truong);
        if (!(raw instanceof String s) || s.isBlank()) {
            throw loi(truong, truong + " là bắt buộc.");
        }
        String v = s.trim();
        if (v.codePointCount(0, v.length()) > DO_DAI_LY_DO_TOI_DA) {
            throw loi(truong, truong + " tối đa " + DO_DAI_LY_DO_TOI_DA + " ký tự.");
        }
        return v;
    }

    static UUID docUuidBatBuoc(Map<String, ?> payload, String truong) {
        Object raw = payload == null ? null : payload.get(truong);
        if (!(raw instanceof String s) || s.isBlank()) {
            throw loi(truong, truong + " là bắt buộc.");
        }
        try {
            return UUID.fromString(s.trim());
        } catch (IllegalArgumentException ex) {
            throw loi(truong, truong + " phải là UUID.");
        }
    }

    /** Danh sách UUID tùy chọn, giữ thứ tự gửi lên, loại trùng; phần tử không phải UUID -> 400. */
    static List<UUID> docDanhSachUuidTuyChon(Map<String, ?> payload, String truong) {
        Object raw = payload == null ? null : payload.get(truong);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw loi(truong, truong + " phải là mảng UUID.");
        }
        List<UUID> ketQua = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String s)) {
                throw loi(truong, truong + " phải là mảng UUID.");
            }
            UUID id;
            try {
                id = UUID.fromString(s.trim());
            } catch (IllegalArgumentException ex) {
                throw loi(truong, truong + " phải là mảng UUID.");
            }
            if (!ketQua.contains(id)) {
                ketQua.add(id);
            }
        }
        return List.copyOf(ketQua);
    }

    static void kiemTraChiCoTruong(Map<String, ?> payload, List<String> choPhep) {
        if (payload == null) {
            return;
        }
        for (String key : payload.keySet()) {
            if (key == null || !choPhep.contains(key)) {
                throw loi(String.valueOf(key), "Trường không được hỗ trợ: " + key);
            }
        }
    }

    static String uuidChuThuong(UUID id) {
        return id.toString().toLowerCase(Locale.ROOT);
    }

    static AuthValidationException loi(String truong, String thongDiep) {
        return new AuthValidationException(
                MA_LOI_DU_LIEU_KHONG_HOP_LE,
                THONG_DIEP_KHONG_HOP_LE,
                List.of(new FieldErrorItem(truong, MA_LOI_DU_LIEU_KHONG_HOP_LE, thongDiep))
        );
    }

    private static int docSoTrongKhoang(
            String raw, String truong, int macDinh, int min, int max, List<FieldErrorItem> loi
    ) {
        if (raw == null || raw.isBlank()) {
            return macDinh;
        }
        try {
            int v = Integer.parseInt(raw.trim());
            if (v < min || v > max) {
                loi.add(new FieldErrorItem(truong, MA_LOI_DU_LIEU_KHONG_HOP_LE,
                        truong + " phải nằm trong khoảng " + min + ".." + max + "."));
                return macDinh;
            }
            return v;
        } catch (NumberFormatException ex) {
            loi.add(new FieldErrorItem(truong, MA_LOI_DU_LIEU_KHONG_HOP_LE, truong + " phải là số nguyên."));
            return macDinh;
        }
    }

    private static boolean coKyTuDieuKhien(String s) {
        return s.codePoints().anyMatch(Character::isISOControl);
    }

    private static boolean coKhoangTrangHoacDieuKhien(String s) {
        return s.codePoints().anyMatch(cp -> Character.isISOControl(cp) || Character.isWhitespace(cp)
                || Character.isSpaceChar(cp));
    }
}
