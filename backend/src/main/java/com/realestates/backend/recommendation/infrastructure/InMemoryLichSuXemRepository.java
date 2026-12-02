package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryLichSuXemRepository implements LichSuXemRepository {

    private final CopyOnWriteArrayList<LichSuXem> store = new CopyOnWriteArrayList<>();
    private final InMemoryKiemTraTinChoGoiYAdapter kiemTraTinAdapter;

    public InMemoryLichSuXemRepository() {
        this.kiemTraTinAdapter = null;
    }

    @Autowired
    public InMemoryLichSuXemRepository(InMemoryKiemTraTinChoGoiYAdapter kiemTraTinAdapter) {
        this.kiemTraTinAdapter = kiemTraTinAdapter;
    }

    @Override
    public void save(LichSuXem lichSu) {
        if (lichSu != null) {
            store.add(lichSu);
        }
    }

    @Override
    public Optional<UUID> findChuTinId(UUID tinId) {
        if (kiemTraTinAdapter == null || tinId == null) {
            return Optional.empty();
        }
        return kiemTraTinAdapter.findThongTinTin(tinId).map(ThongTinTinGoiY::chuId);
    }

    @Override
    public boolean saveIfTinCongKhai(LichSuXem lichSu) {
        if (lichSu == null || lichSu.tinId() == null) {
            return false;
        }
        if (kiemTraTinAdapter != null) {
            boolean hopLe = kiemTraTinAdapter.findThongTinTin(lichSu.tinId())
                    .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                    .isPresent();
            if (!hopLe) {
                return false;
            }
        }
        save(lichSu);
        return true;
    }

    @Override
    public List<LichSuXem> findByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        return store.stream()
                .filter(ls -> ls.taiKhoanId().equals(taiKhoanId))
                .toList();
    }

    @Override
    public List<UUID> findTaiKhoanCoTuongTacTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem) {
        if (tuThoiDiem == null || denThoiDiem == null) {
            return List.of();
        }
        return store.stream()
                .filter(ls -> !ls.thoiDiemXem().isBefore(tuThoiDiem) && !ls.thoiDiemXem().isAfter(denThoiDiem))
                .map(LichSuXem::taiKhoanId)
                .distinct()
                .toList();
    }

    public void clear() {
        store.clear();
    }
}
