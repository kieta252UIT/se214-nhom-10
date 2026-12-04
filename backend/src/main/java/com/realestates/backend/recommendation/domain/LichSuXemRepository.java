package com.realestates.backend.recommendation.domain;

import com.realestates.backend.auth.domain.TaiKhoan;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface LichSuXemRepository {

    void save(LichSuXem lichSu);

    default Optional<UUID> findChuTinId(UUID tinId) {
        return Optional.empty();
    }

    default boolean saveIfTinCongKhai(LichSuXem lichSu) {
        save(lichSu);
        return true;
    }

    default boolean saveIfTinCongKhai(LichSuXem lichSu, Map<UUID, TaiKhoan> lockedAccounts) {
        return saveIfTinCongKhai(lichSu);
    }

    List<LichSuXem> findByTaiKhoanId(UUID taiKhoanId);

    /**
     * Tìm danh sách các tài khoản có phát sinh tương tác trong khoảng thời gian xác định
     * (phục vụ quét cửa sổ 5 phút của job nền theo AC-03.2 & Q28).
     */
    List<UUID> findTaiKhoanCoTuongTacTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem);

    default Map<UUID, Long> findTaiKhoanCanTinhDiem() {
        return Map.of();
    }

    default void xacNhanDaTinhDiem(Map<UUID, Long> daXuLyTheoPhienBan) {
    }

    final class ChuTinChuaDuocKhoaException extends RuntimeException {
        private final UUID chuTinId;

        public ChuTinChuaDuocKhoaException(UUID chuTinId) {
            this.chuTinId = chuTinId;
        }

        public UUID getChuTinId() {
            return chuTinId;
        }
    }
}
