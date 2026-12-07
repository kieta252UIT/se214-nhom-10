package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.TaiKhoanRow;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaChiTiet;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaRow;
import com.realestates.backend.admin.dto.KetQuaQuyetDinhYeuCauKhoa;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.dto.YeuCauKhoaTaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Chuyển đổi DTO nhánh Quản trị sang/từ snapshot Replay {@code ket_qua_json}
 * ({@code {"httpStatus", "etag", "location", "body"}} theo S2-02 §3.2) và JSON căn cứ phiếu khóa.
 */
final class QuanTriJson {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> KIEU_MAP = new TypeReference<>() {
    };

    private QuanTriJson() {
    }

    // ------------------------------------------------------------------ Snapshot Replay

    static String taoSnapshot(int httpStatus, Map<String, Object> body) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("httpStatus", httpStatus);
        snapshot.put("etag", null);
        snapshot.put("location", null);
        snapshot.put("body", body);
        return ChuanHoaJson.toJsonString(snapshot);
    }

    static JsonNode docBodySnapshot(String ketQuaJson) {
        if (ketQuaJson == null || ketQuaJson.isBlank()) {
            throw new IllegalStateException("Bản ghi Replay yeu_cau_ghi thiếu ket_qua_json.");
        }
        JsonNode root = OBJECT_MAPPER.readTree(ketQuaJson);
        JsonNode body = root.get("body");
        if (body == null || !body.isObject()) {
            throw new IllegalStateException("Snapshot Replay không có body hợp lệ.");
        }
        return body;
    }

    // ------------------------------------------------------------------ Tài khoản

    static TaiKhoanQuanTri tuTaiKhoan(TaiKhoan tk) {
        return new TaiKhoanQuanTri(
                tk.getId(),
                tk.getEmail(),
                tk.getHoTen(),
                tk.getSoDienThoai(),
                tk.getVaiTro().getGiaTri(),
                tk.getTrangThai().getGiaTri(),
                tk.isEmailDaXacMinh()
        );
    }

    static TaiKhoanQuanTri tuTaiKhoanRow(TaiKhoanRow row) {
        if (row == null) {
            return null;
        }
        return new TaiKhoanQuanTri(
                row.id(),
                row.email(),
                row.hoTen(),
                row.soDienThoai(),
                row.vaiTro(),
                row.trangThai(),
                row.emailDaXacMinh()
        );
    }

    static Map<String, Object> taiKhoanSangMap(TaiKhoanQuanTri tk) {
        if (tk == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", tk.id().toString());
        m.put("email", tk.email());
        m.put("hoTen", tk.hoTen());
        m.put("soDienThoai", tk.soDienThoai());
        m.put("vaiTro", tk.vaiTro());
        m.put("trangThai", tk.trangThai());
        m.put("emailDaXacMinh", tk.emailDaXacMinh());
        return m;
    }

    static TaiKhoanQuanTri taiKhoanTuNode(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        return new TaiKhoanQuanTri(
                UUID.fromString(n.get("id").asString()),
                chuoiHoacNull(n, "email"),
                chuoiHoacNull(n, "hoTen"),
                chuoiHoacNull(n, "soDienThoai"),
                chuoiHoacNull(n, "vaiTro"),
                chuoiHoacNull(n, "trangThai"),
                n.get("emailDaXacMinh").asBoolean()
        );
    }

    // ------------------------------------------------------------------ Phiếu khóa

    static YeuCauKhoaTaiKhoan tuYeuCauKhoa(YeuCauKhoaRow row, TaiKhoanQuanTri taiKhoanBiDeXuat, String nguoiDeXuatHoTen) {
        return new YeuCauKhoaTaiKhoan(
                row.id(),
                taiKhoanBiDeXuat,
                row.nguoiDeXuatId(),
                nguoiDeXuatHoTen,
                row.trangThai(),
                row.lyDoDeXuat(),
                docCanCu(row.snapshotCanCuJson()),
                row.taoLuc(),
                row.nguoiQuyetDinhId(),
                row.quyetDinhLuc(),
                row.lyDoQuyetDinh()
        );
    }

    static YeuCauKhoaTaiKhoan tuYeuCauKhoaChiTiet(YeuCauKhoaChiTiet ct) {
        return tuYeuCauKhoa(
                ct.yeuCau(),
                tuTaiKhoanRow(ct.taiKhoanBiDeXuat()),
                ct.nguoiDeXuat() != null ? ct.nguoiDeXuat().hoTen() : null
        );
    }

    static Map<String, Object> yeuCauKhoaSangMap(YeuCauKhoaTaiKhoan yc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", yc.id().toString());
        m.put("taiKhoanBiDeXuat", taiKhoanSangMap(yc.taiKhoanBiDeXuat()));
        m.put("nguoiDeXuatId", yc.nguoiDeXuatId().toString());
        m.put("nguoiDeXuatHoTen", yc.nguoiDeXuatHoTen());
        m.put("trangThai", yc.trangThai());
        m.put("lyDoDeXuat", yc.lyDoDeXuat());
        m.put("canCu", yc.canCu());
        m.put("taoLuc", yc.taoLuc().toString());
        m.put("nguoiQuyetDinhId", yc.nguoiQuyetDinhId() != null ? yc.nguoiQuyetDinhId().toString() : null);
        m.put("quyetDinhLuc", yc.quyetDinhLuc() != null ? yc.quyetDinhLuc().toString() : null);
        m.put("lyDoQuyetDinh", yc.lyDoQuyetDinh());
        return m;
    }

    static YeuCauKhoaTaiKhoan yeuCauKhoaTuNode(JsonNode n) {
        JsonNode canCuNode = n.get("canCu");
        Map<String, Object> canCu = (canCuNode == null || canCuNode.isNull())
                ? Map.of()
                : OBJECT_MAPPER.convertValue(canCuNode, KIEU_MAP);
        return new YeuCauKhoaTaiKhoan(
                UUID.fromString(n.get("id").asString()),
                taiKhoanTuNode(n.get("taiKhoanBiDeXuat")),
                UUID.fromString(n.get("nguoiDeXuatId").asString()),
                chuoiHoacNull(n, "nguoiDeXuatHoTen"),
                chuoiHoacNull(n, "trangThai"),
                chuoiHoacNull(n, "lyDoDeXuat"),
                canCu,
                Instant.parse(n.get("taoLuc").asString()),
                uuidHoacNull(n, "nguoiQuyetDinhId"),
                instantHoacNull(n, "quyetDinhLuc"),
                chuoiHoacNull(n, "lyDoQuyetDinh")
        );
    }

    static Map<String, Object> ketQuaQuyetDinhSangMap(KetQuaQuyetDinhYeuCauKhoa kq) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("yeuCau", yeuCauKhoaSangMap(kq.yeuCau()));
        m.put("taiKhoan", taiKhoanSangMap(kq.taiKhoan()));
        return m;
    }

    static KetQuaQuyetDinhYeuCauKhoa ketQuaQuyetDinhTuNode(JsonNode n) {
        return new KetQuaQuyetDinhYeuCauKhoa(
                yeuCauKhoaTuNode(n.get("yeuCau")),
                taiKhoanTuNode(n.get("taiKhoan"))
        );
    }

    // ------------------------------------------------------------------ Căn cứ

    static Map<String, Object> docCanCu(String snapshotCanCuJson) {
        if (snapshotCanCuJson == null || snapshotCanCuJson.isBlank()) {
            return Map.of();
        }
        return OBJECT_MAPPER.readValue(snapshotCanCuJson, KIEU_MAP);
    }

    // ------------------------------------------------------------------ Tiện ích

    private static String chuoiHoacNull(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return (v == null || v.isNull()) ? null : v.asString();
    }

    private static UUID uuidHoacNull(JsonNode n, String field) {
        String s = chuoiHoacNull(n, field);
        return s == null ? null : UUID.fromString(s);
    }

    private static Instant instantHoacNull(JsonNode n, String field) {
        String s = chuoiHoacNull(n, field);
        return s == null ? null : Instant.parse(s);
    }
}
