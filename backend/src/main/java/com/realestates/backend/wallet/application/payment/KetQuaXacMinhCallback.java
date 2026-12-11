package com.realestates.backend.wallet.application.payment;

import com.realestates.backend.wallet.domain.payment.DoiChieuKhoanThuNapVi;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.NguonXacNhanThanhToan;
import java.util.Objects;

/**
 * Kết quả xác minh nguồn, chữ ký và tra cứu khoản thu từ cổng thanh toán (seq-nap-tien.mmd).
 */
public record KetQuaXacMinhCallback(
        boolean hopLe,
        NguonXacNhanThanhToan nguonXacNhan,
        LyDoTuChoiXacMinhCallback maLoi,
        String thongDiep,
        String maSuKienWebhook,
        BangChungThuTienCong bangChung
) {
    public static KetQuaXacMinhCallback thanhCong(
            NguonXacNhanThanhToan nguonXacNhan,
            String maSuKienWebhook,
            BangChungThuTienCong bangChung,
            String thongDiep
    ) {
        Objects.requireNonNull(nguonXacNhan, "nguonXacNhan không được null");
        if (!nguonXacNhan.laNguonDangTinCay()) {
            throw new IllegalArgumentException("Không thể tạo kết quả xác minh hợp lệ từ nguồn không đáng tin cậy.");
        }
        Objects.requireNonNull(bangChung, "bangChung không được null");
        return new KetQuaXacMinhCallback(true, nguonXacNhan, null, thongDiep, maSuKienWebhook, bangChung);
    }

    public static KetQuaXacMinhCallback tuChoi(
            NguonXacNhanThanhToan nguonXacNhan,
            LyDoTuChoiXacMinhCallback maLoi,
            String thongDiep,
            String maSuKienWebhook
    ) {
        Objects.requireNonNull(maLoi, "maLoi không được null");
        return new KetQuaXacMinhCallback(false, nguonXacNhan, maLoi, thongDiep, maSuKienWebhook, null);
    }

    public DoiChieuKhoanThuNapVi.BangChungKhoanThuDaXacMinh toBangChungDoiChieu() {
        if (!hopLe || bangChung == null) {
            throw new IllegalStateException("Không thể chuyển kết quả xác minh không hợp lệ sang bằng chứng đối chiếu.");
        }
        return bangChung.toBangChungDoiChieu(nguonXacNhan);
    }
}
