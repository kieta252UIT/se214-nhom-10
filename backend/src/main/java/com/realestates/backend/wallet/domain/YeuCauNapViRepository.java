package com.realestates.backend.wallet.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

public interface YeuCauNapViRepository {
    record Trang(List<YeuCauNapVi> noiDung, long tongSo) {
    }

    record SuKienThanhToan(
            UUID yeuCauId,
            String maNhaCungCap,
            String maSuKienWebhook,
            String maThuTienCong,
            String trangThaiTaiCong,
            String hanhDong,
            Instant tiepNhanLuc
    ) {
    }

    Optional<YeuCauNapVi> findByViIdAndMaYDinh(UUID viId, String maYDinh);
    Optional<YeuCauNapVi> findByIdAndTaiKhoanId(UUID id, UUID taiKhoanId);
    Optional<UUID> findTaiKhoanIdByMaYeuCauNap(String maYeuCauNap);
    Optional<YeuCauNapVi> findByIdForUpdate(UUID id);
    Optional<YeuCauNapVi> findByMaYeuCauNapForUpdate(String maYeuCauNap);
    Trang danhSach(UUID taiKhoanId, String trangThai, long offset, int limit);
    void them(YeuCauNapVi yeuCau);
    void capNhat(YeuCauNapVi yeuCau);
    void capNhatThuLaiSau(UUID id, Instant moc);
    void ghiSuKien(SuKienThanhToan suKien);
    List<YeuCauNapVi> findDangChoDaHetHan(Instant moc, int limit);

    default <T> T thucThiTrongKhoa(Supplier<T> action) {
        return action.get();
    }
}
