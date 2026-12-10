package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Ảnh chụp nguồn thu tiền độc lập theo kỳ nửa mở {@code [tuLuc, denLuc)} kèm mốc chốt {@code mocChot}
 * phục vụ Job đối soát 02:00 Asia/Ho_Chi_Minh và đối soát thủ công (UC-22, AC-13.1, AC-13.2, S3-02, S3-10).
 */
public record NguonDoiSoatDocLap(
        String maNguon,
        String tenNguon,
        String maNhaCungCap,
        CheDoCongThanhToan cheDo,
        boolean laMoPhong,
        String nhanMoPhong,
        Instant tuLuc,
        Instant denLuc,
        Instant mocChot,
        TrangThaiNguonDoiSoat trangThaiNguon,
        String lyDoThieuNguon,
        List<KhoanThuDoiSoatDocLap> danhSachKhoanThu,
        int tongSoKhoanThuThanhCong,
        BigDecimal tongSoTienVnd,
        String checksumSha256
) {
    public NguonDoiSoatDocLap {
        if (maNguon == null || maNguon.isBlank()) {
            throw new IllegalArgumentException("maNguon không được để trống.");
        }
        if (tenNguon == null || tenNguon.isBlank()) {
            throw new IllegalArgumentException("tenNguon không được để trống.");
        }
        if (maNhaCungCap == null || maNhaCungCap.isBlank()) {
            throw new IllegalArgumentException("maNhaCungCap không được để trống.");
        }
        Objects.requireNonNull(cheDo, "cheDo không được null");
        Objects.requireNonNull(tuLuc, "tuLuc không được null");
        Objects.requireNonNull(denLuc, "denLuc không được null");
        if (!denLuc.isAfter(tuLuc)) {
            throw new IllegalArgumentException("Kỳ đối soát không hợp lệ: denLuc phải lớn hơn tuLuc.");
        }
        Objects.requireNonNull(mocChot, "mocChot không được null");
        Objects.requireNonNull(trangThaiNguon, "trangThaiNguon không được null");
        if (laMoPhong && (!tenNguon.contains("[MÔ PHỎNG]") || nhanMoPhong == null || !nhanMoPhong.contains("[MÔ PHỎNG]"))) {
            throw new IllegalArgumentException("Nguồn đối soát từ cổng mô phỏng bắt buộc gắn nhãn [MÔ PHỎNG].");
        }
        danhSachKhoanThu = danhSachKhoanThu == null ? List.of() : List.copyOf(danhSachKhoanThu);
        tongSoTienVnd = tongSoTienVnd == null ? BigDecimal.ZERO : tongSoTienVnd;
    }

    public boolean laThieuNguonHoacLoi() {
        return !trangThaiNguon.coDuLieuHopLeDeDoiSoat();
    }
}
