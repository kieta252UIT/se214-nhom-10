package com.realestates.backend.wallet.controller;

import com.realestates.backend.wallet.application.NapViApplicationService;
import com.realestates.backend.wallet.application.payment.KetQuaPhienThanhToan;
import com.realestates.backend.wallet.application.payment.ThongBaoCallbackTho;
import com.realestates.backend.wallet.dto.KetQuaWebhookThanhToanResponse;
import com.realestates.backend.wallet.exception.NapViException;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.KichBanGiaLapCallback;
import com.realestates.backend.wallet.infrastructure.payment.TuyChonGiaLapCallback;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Trang thanh toán của cổng {@code [MÔ PHỎNG]}: đóng vai phía cổng để người demo chọn kết quả thanh toán.
 *
 * <p>Chỉ tồn tại khi {@code app.payment.mode=mo_phong}; ở cổng thật các đường dẫn này trả 404.
 * Giống trang thanh toán của một cổng thật, người gọi không cần đăng nhập nhưng phải biết cả mã phiên cổng
 * lẫn mã yêu cầu nạp (hai mã ngẫu nhiên chỉ có trong liên kết thanh toán của chủ ví). Yêu cầu chọn kết quả
 * vẫn qua bộ lọc Origin và CSRF chung của ứng dụng.
 * Kết quả không được ghi thẳng vào ví: cổng mô phỏng ghi khoản thu vào sổ riêng rồi gửi webhook đã ký qua
 * đúng luồng {@link NapViApplicationService#nhanWebhook}, nên mọi kiểm tra của luồng thật vẫn chạy.
 */
@RestController
@RequestMapping(value = "/api/payments/mo-phong/phien", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(prefix = "app.payment", name = "mode", havingValue = "mo_phong", matchIfMissing = true)
public class ThanhToanMoPhongController {
    private static final Map<String, KichBanGiaLapCallback> KICH_BAN = Map.of(
            "thanh_cong", KichBanGiaLapCallback.DUNG_HAN,
            "that_bai", KichBanGiaLapCallback.THAT_BAI,
            "da_huy", KichBanGiaLapCallback.DA_HUY
    );

    private final CongThanhToanMoPhongAdapter cong;
    private final NapViApplicationService napVi;
    private final Clock clock;

    @Autowired
    public ThanhToanMoPhongController(CongThanhToanMoPhongAdapter cong, NapViApplicationService napVi) {
        this(cong, napVi, Clock.systemUTC());
    }

    public ThanhToanMoPhongController(CongThanhToanMoPhongAdapter cong, NapViApplicationService napVi, Clock clock) {
        this.cong = cong;
        this.napVi = napVi;
        this.clock = clock;
    }

    public record PhienMoPhongResponse(
            String maPhienCong,
            String maYeuCauNap,
            long soTienVnd,
            Instant hanThanhToan,
            Instant thoiGianMayChu,
            boolean conHan,
            String nhanHienThi
    ) {
    }

    public record KetQuaMoPhongRequest(String maYeuCauNap, String ketQua) {
    }

    @GetMapping("/{maPhienCong}")
    public ResponseEntity<PhienMoPhongResponse> xemPhien(
            @PathVariable String maPhienCong,
            @RequestParam(required = false) String maYeuCauNap
    ) {
        Instant bayGio = clock.instant();
        KetQuaPhienThanhToan phien = timPhien(maPhienCong, maYeuCauNap);
        return khongLuu(new PhienMoPhongResponse(
                phien.maPhienCong(), phien.maYeuCauNap(), phien.soTienVnd().longValueExact(), phien.hanThanhToan(),
                bayGio, bayGio.isBefore(phien.hanThanhToan()), phien.nhanHienThi()));
    }

    @PostMapping(value = "/{maPhienCong}/ket-qua", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<KetQuaWebhookThanhToanResponse> chonKetQua(
            @PathVariable String maPhienCong,
            @RequestBody(required = false) KetQuaMoPhongRequest yeuCau
    ) {
        KichBanGiaLapCallback kichBan = yeuCau == null || yeuCau.ketQua() == null ? null : KICH_BAN.get(yeuCau.ketQua());
        if (kichBan == null) {
            throw NapViException.duLieuKhongHopLe("Kết quả mô phỏng phải là thanh_cong, that_bai hoặc da_huy.");
        }
        Instant bayGio = clock.instant();
        KetQuaPhienThanhToan phien = timPhien(maPhienCong, yeuCau.maYeuCauNap());
        if (!bayGio.isBefore(phien.hanThanhToan())) {
            throw NapViException.duLieuKhongHopLe("Phiên thanh toán mô phỏng đã hết hạn.");
        }
        ThongBaoCallbackTho callback = cong.taoCallbackGiaLap(phien.maYeuCauNap(), kichBan,
                new TuyChonGiaLapCallback(bayGio, bayGio, null, null, null, null, null, null));
        return khongLuu(napVi.nhanWebhook(
                callback.maNhaCungCapHeader(), callback.rawPayload(), callback.chuKyHeader(),
                callback.thoiDiemKyHeader(), callback.maSuKienWebhook(), callback.maNhaCungCapHeader()));
    }

    private KetQuaPhienThanhToan timPhien(String maPhienCong, String maYeuCauNap) {
        return cong.timPhienTheoMaYeuCauNap(maYeuCauNap)
                .filter(phien -> MessageDigest.isEqual(
                        phien.maPhienCong().getBytes(StandardCharsets.UTF_8),
                        String.valueOf(maPhienCong).getBytes(StandardCharsets.UTF_8)))
                .orElseThrow(NapViException::khongTimThay);
    }

    private static <T> ResponseEntity<T> khongLuu(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
