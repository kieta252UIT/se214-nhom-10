package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.YeuCauNapVi;
import com.realestates.backend.wallet.domain.YeuCauNapViRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryYeuCauNapViRepository implements YeuCauNapViRepository {
    private final Map<UUID, YeuCauNapVi> yeuCauTheoId = new HashMap<>();
    private final List<SuKienThanhToan> suKien = new ArrayList<>();

    @Override
    public synchronized Optional<YeuCauNapVi> findByViIdAndMaYDinh(UUID viId, String maYDinh) {
        return yeuCauTheoId.values().stream()
                .filter(y -> y.viId().equals(viId) && y.maYDinh().equals(maYDinh))
                .findFirst();
    }

    @Override
    public synchronized Optional<YeuCauNapVi> findByIdAndTaiKhoanId(UUID id, UUID taiKhoanId) {
        return Optional.ofNullable(yeuCauTheoId.get(id)).filter(y -> y.taiKhoanId().equals(taiKhoanId));
    }

    @Override
    public synchronized Optional<YeuCauNapVi> findByIdForUpdate(UUID id) {
        return Optional.ofNullable(yeuCauTheoId.get(id));
    }

    @Override
    public synchronized Optional<YeuCauNapVi> findByMaYeuCauNapForUpdate(String maYeuCauNap) {
        return findByMaYeuCauNap(maYeuCauNap);
    }

    @Override
    public synchronized Optional<UUID> findTaiKhoanIdByMaYeuCauNap(String maYeuCauNap) {
        return findByMaYeuCauNap(maYeuCauNap).map(YeuCauNapVi::taiKhoanId);
    }

    @Override
    public synchronized Trang danhSach(UUID taiKhoanId, String trangThai, long offset, int limit) {
        List<YeuCauNapVi> records = yeuCauTheoId.values().stream()
                .filter(y -> y.taiKhoanId().equals(taiKhoanId))
                .filter(y -> trangThai == null || trangThai.equals(y.ketQua().trangThai()))
                .sorted(Comparator.comparing(YeuCauNapVi::taoLuc)
                        .thenComparing(y -> y.id().toString()).reversed())
                .toList();
        return new Trang(records.stream().skip(offset).limit(limit).toList(), records.size());
    }

    @Override
    public synchronized void them(YeuCauNapVi yeuCau) {
        if (yeuCauTheoId.containsKey(yeuCau.id())
                || findByViIdAndMaYDinh(yeuCau.viId(), yeuCau.maYDinh()).isPresent()
                || findByMaYeuCauNap(yeuCau.maYeuCauNap()).isPresent()) {
            throw new DuplicateKeyException("Yêu cầu nạp đã tồn tại.");
        }
        yeuCauTheoId.put(yeuCau.id(), yeuCau);
    }

    @Override
    public synchronized void capNhat(YeuCauNapVi yeuCau) {
        yeuCauTheoId.replace(yeuCau.id(), yeuCau);
    }

    @Override
    public synchronized void capNhatThuLaiSau(UUID id, Instant moc) {
        YeuCauNapVi yeuCau = yeuCauTheoId.get(id);
        if (yeuCau != null && yeuCau.dangCho()) {
            yeuCauTheoId.put(id, yeuCau.voiThuLaiSau(moc));
        }
    }

    @Override
    public synchronized void ghiSuKien(SuKienThanhToan event) {
        suKien.add(event);
    }

    @Override
    public synchronized List<YeuCauNapVi> findDangChoDaHetHan(Instant moc, int limit) {
        return yeuCauTheoId.values().stream()
                .filter(y -> y.dangCho() && !y.hanThanhToan().isAfter(moc))
                .filter(y -> y.thuLaiSau() == null || !y.thuLaiSau().isAfter(moc))
                .sorted(Comparator.comparing(YeuCauNapVi::hanThanhToan).thenComparing(y -> y.id().toString()))
                .limit(limit)
                .toList();
    }

    @Override
    public synchronized <T> T thucThiTrongKhoa(Supplier<T> action) {
        return action.get();
    }

    private Optional<YeuCauNapVi> findByMaYeuCauNap(String maYeuCauNap) {
        return yeuCauTheoId.values().stream().filter(y -> y.maYeuCauNap().equals(maYeuCauNap)).findFirst();
    }
}
