package com.realestates.backend.wallet.infrastructure.payment;

import com.realestates.backend.wallet.application.payment.BangChungThuTienCong;
import com.realestates.backend.wallet.application.payment.CongThanhToanKhongKhaDungException;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.KetQuaXacMinhCallback;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.application.payment.ThongTinNhaCungCapCong;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.application.payment.YeuCauTaoPhienThanhToan;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.LyDoTuChoiXacMinhCallback;
import com.realestates.backend.wallet.domain.payment.QuyTacChuKyCallbackHmacSha256;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapter dự phòng fail-closed khi hệ thống không bật chế độ {@code mo_phong} nhưng OPEN-01
 * chưa chốt và chưa triển khai adapter cho nhà cung cấp thanh toán thực tế.
 *
 * Tuyệt đối không âm thầm giả lập tiền thật hoặc báo khớp đối soát khi thiếu nhà cung cấp thật.
 */
public class CongThanhToanChuaCauHinhAdapter implements CongThanhToanPort {

    private final CongThanhToanProperties properties;
    private final Clock clock;

    public CongThanhToanChuaCauHinhAdapter(CongThanhToanProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public CongThanhToanChuaCauHinhAdapter(CongThanhToanProperties properties, Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
    }

    @Override
    public ThongTinNhaCungCapCong thongTinNhaCungCap() {
        return new ThongTinNhaCungCapCong(
                "cong_that_chua_cau_hinh",
                "Cổng thanh toán thực tế chưa được cấu hình (OPEN-01)",
                CheDoCongThanhToan.SANDBOX_THAT,
                false,
                "",
                "OPEN-01 chưa chốt nhà cung cấp thanh toán thực tế (mode=" + properties.getNormalizedMode() + ")."
        );
    }

    @Override
    public boolean daCauHinh() {
        return false;
    }

    @Override
    public KetQuaPhienThanhToan taoHoacTraCuuPhienThanhToan(YeuCauTaoPhienThanhToan yeuCau) {
        throw CongThanhToanKhongKhaDungException.chuaCauHinh(
                "Cổng thanh toán thực tế chưa được cấu hình (OPEN-01, mode=" + properties.getNormalizedMode() + ")."
        );
    }

    @Override
    public KetQuaXacMinhCallback xacMinhNguonVaTraCuuKhoanThu(ThongBaoCallbackTho callbackTho) {
        return KetQuaXacMinhCallback.tuChoi(
                callbackTho != null ? callbackTho.nguonGui() : null,
                LyDoTuChoiXacMinhCallback.CONG_CHUA_CAU_HINH_BI_MAT,
                "Cổng thanh toán thực tế chưa được cấu hình (OPEN-01); từ chối mọi callback để bảo toàn bất biến.",
                callbackTho != null ? callbackTho.maSuKienWebhook() : null
        );
    }

    @Override
    public Optional<BangChungThuTienCong> traCuuBangChungThuTien(String maYeuCauNap, String maThuTienCong) {
        return Optional.empty();
    }

    @Override
    public NguonDoiSoatDocLap layNguonThuTienDocLapTheoKy(Instant tuLuc, Instant denLuc) {
        Objects.requireNonNull(tuLuc, "tuLuc không được null");
        Objects.requireNonNull(denLuc, "denLuc không được null");
        if (!denLuc.isAfter(tuLuc)) {
            throw new IllegalArgumentException("Kỳ đối soát không hợp lệ: denLuc phải lớn hơn tuLuc.");
        }
        Instant mocChot = clock.instant();
        String maNguon = "UNCONFIGURED_RECON_" + tuLuc.getEpochSecond() + "_" + denLuc.getEpochSecond();
        String checksum = QuyTacChuKyCallbackHmacSha256.bamSha256Hex(
                maNguon + "|thieu_nguon|" + tuLuc + "|" + denLuc + "|" + mocChot
        );
        return new NguonDoiSoatDocLap(
                maNguon,
                "Nguồn đối soát cổng thanh toán thực tế chưa được cấu hình (OPEN-01)",
                "cong_that_chua_cau_hinh",
                CheDoCongThanhToan.SANDBOX_THAT,
                false,
                "",
                tuLuc,
                denLuc,
                mocChot,
                TrangThaiNguonDoiSoat.THIEU_NGUON,
                "Chưa cấu hình nhà cung cấp thanh toán thực tế (OPEN-01); không được phép kết luận khớp hoàn toàn.",
                List.of(),
                0,
                BigDecimal.ZERO,
                checksum
        );
    }
}
