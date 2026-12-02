package com.realestates.backend.recommendation.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

public interface LichSuXemRepository {

    void save(LichSuXem lichSu);

    default Optional<UUID> findChuTinId(UUID tinId) {
        return Optional.empty();
    }

    default boolean saveIfTinCongKhai(LichSuXem lichSu) {
        save(lichSu);
        return true;
    }

    default boolean saveIfTinCongKhai(LichSuXem lichSu, Map<UUID, String> lockedAccountStates) {
        return saveIfTinCongKhai(lichSu);
    }

    default <T> T thucThiTrongGiaoDichKhoaTaiKhoanTheoThuTuUuid(
            List<UUID> accountIds,
            Function<Map<UUID, String>, T> action
    ) {
        return action.apply(null);
    }

    List<LichSuXem> findByTaiKhoanId(UUID taiKhoanId);

    /**
     * Tìm danh sách các tài khoản có phát sinh tương tác trong khoảng thời gian xác định
     * (phục vụ quét cửa sổ 5 phút của job nền theo AC-03.2 & Q28).
     */
    List<UUID> findTaiKhoanCoTuongTacTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem);

    final class ChuTinChuaDuocKhoaException extends RuntimeException {
        private final UUID chuTinId;

        public ChuTinChuaDuocKhoaException(UUID chuTinId) {
            super("Chủ tin chưa được khóa trong giao dịch hiện tại");
            this.chuTinId = chuTinId;
        }

        public UUID getChuTinId() {
            return chuTinId;
        }
    }
}
