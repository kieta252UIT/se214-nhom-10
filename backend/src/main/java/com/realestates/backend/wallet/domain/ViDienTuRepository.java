package com.realestates.backend.wallet.domain;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

public interface ViDienTuRepository {
    Optional<ViDienTu> findByTaiKhoanId(UUID taiKhoanId);
    Optional<ViDienTu> findByTaiKhoanIdForUpdate(UUID taiKhoanId);
    Optional<ViDienTu> findById(UUID id);
    Optional<ViDienTu> findByIdForUpdate(UUID id);
    ViDienTu save(ViDienTu vi);

    default ViDienTu createIfAbsent(UUID taiKhoanId) {
        return findByTaiKhoanId(taiKhoanId)
                .orElseGet(() -> save(ViDienTu.khoiTao(taiKhoanId)));
    }

    default <T> T thucThiTrongKhoaTaiKhoan(UUID taiKhoanId, Supplier<T> action) {
        return action.get();
    }
}
