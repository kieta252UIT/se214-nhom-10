package com.realestates.backend.wallet.infrastructure.payment.payos;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Sổ payOS trong bộ nhớ cho chế độ kho in-memory và cho test. */
public class InMemoryKhoPhienPayos implements KhoPhienPayos {

    private final Map<String, PhienPayos> theoMa = new LinkedHashMap<>();

    @Override
    public synchronized Optional<PhienPayos> timTheoMaYeuCau(String maYeuCauNap) {
        return Optional.ofNullable(theoMa.get(maYeuCauNap));
    }

    @Override
    public synchronized Optional<PhienPayos> timTheoOrderCode(long orderCode) {
        return theoMa.values().stream().filter(p -> p.orderCode() == orderCode).findFirst();
    }

    @Override
    public synchronized Optional<PhienPayos> timTheoPaymentLinkId(String paymentLinkId) {
        return theoMa.values().stream().filter(p -> paymentLinkId.equals(p.paymentLinkId())).findFirst();
    }

    @Override
    public synchronized boolean themNeuChuaCo(PhienPayos phien) {
        if (theoMa.containsKey(phien.maYeuCauNap()) || timTheoOrderCode(phien.orderCode()).isPresent()) {
            return false;
        }
        theoMa.put(phien.maYeuCauNap(), phien);
        return true;
    }

    @Override
    public synchronized void ganLienKet(String maYeuCauNap, String paymentLinkId, String urlThanhToan) {
        PhienPayos p = theoMa.get(maYeuCauNap);
        if (p != null) {
            theoMa.put(maYeuCauNap, new PhienPayos(p.maYeuCauNap(), p.orderCode(), paymentLinkId, urlThanhToan,
                    p.soTienVnd(), p.taoLuc(), p.hanThanhToan(), p.trangThai(), p.soTienDaThuVnd(), p.thuTienLuc(),
                    p.daNhanWebhook()));
        }
    }

    @Override
    public synchronized void ghiKetQua(String maYeuCauNap, String trangThai, Long soTienDaThuVnd, Instant thuTienLuc,
                                       boolean tuWebhook) {
        PhienPayos p = theoMa.get(maYeuCauNap);
        if (p == null) {
            return;
        }
        boolean webhook = p.daNhanWebhook() || tuWebhook;
        if (p.thanhCong()) {
            theoMa.put(maYeuCauNap, new PhienPayos(p.maYeuCauNap(), p.orderCode(), p.paymentLinkId(), p.urlThanhToan(),
                    p.soTienVnd(), p.taoLuc(), p.hanThanhToan(), p.trangThai(), p.soTienDaThuVnd(), p.thuTienLuc(),
                    webhook));
            return;
        }
        theoMa.put(maYeuCauNap, new PhienPayos(p.maYeuCauNap(), p.orderCode(), p.paymentLinkId(), p.urlThanhToan(),
                p.soTienVnd(), p.taoLuc(), p.hanThanhToan(), trangThai, soTienDaThuVnd, thuTienLuc, webhook));
    }

    @Override
    public synchronized List<PhienPayos> chuaKetThucTaoTruoc(Instant denLuc) {
        return theoMa.values().stream()
                .filter(p -> !p.daKetThuc() && p.paymentLinkId() != null && p.taoLuc().isBefore(denLuc))
                .sorted(Comparator.comparing(PhienPayos::taoLuc).thenComparing(PhienPayos::orderCode))
                .toList();
    }

    @Override
    public synchronized List<PhienPayos> thanhCongTrongKy(Instant tuLuc, Instant denLuc) {
        return theoMa.values().stream()
                .filter(p -> p.thanhCong() && p.thuTienLuc() != null
                        && !p.thuTienLuc().isBefore(tuLuc) && p.thuTienLuc().isBefore(denLuc))
                .sorted(Comparator.comparing(PhienPayos::thuTienLuc).thenComparing(PhienPayos::orderCode))
                .toList();
    }
}
