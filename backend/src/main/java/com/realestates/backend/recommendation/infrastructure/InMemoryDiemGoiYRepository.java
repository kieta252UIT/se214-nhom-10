package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.favorite.domain.YeuThichRepository;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryDiemGoiYRepository implements DiemGoiYRepository {

    // Key: taiKhoanId -> Map<tinId, DiemGoiY>
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<UUID, DiemGoiY>> store = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Instant> dirtyAccounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> dirtyVersions = new ConcurrentHashMap<>();
    private final YeuThichRepository yeuThichRepository;

    public InMemoryDiemGoiYRepository() {
        this(null);
    }

    @Autowired
    public InMemoryDiemGoiYRepository(@Autowired(required = false) YeuThichRepository yeuThichRepository) {
        this.yeuThichRepository = yeuThichRepository;
    }

    @Override
    public List<DiemGoiY> findByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        var map = store.get(taiKhoanId);
        if (map == null) {
            return List.of();
        }
        return new ArrayList<>(map.values());
    }

    @Override
    public Optional<DiemGoiY> findByTaiKhoanIdAndTinId(UUID taiKhoanId, UUID tinId) {
        if (taiKhoanId == null || tinId == null) {
            return Optional.empty();
        }
        var map = store.get(taiKhoanId);
        if (map == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(map.get(tinId));
    }

    @Override
    public void save(DiemGoiY diemGoiY) {
        if (diemGoiY == null) {
            return;
        }
        InMemoryJobLeaseRepository.ghiKhiChot(() ->
                store.computeIfAbsent(diemGoiY.taiKhoanId(), k -> new ConcurrentHashMap<>())
                        .put(diemGoiY.tinId(), diemGoiY));
    }

    @Override
    public void saveAll(List<DiemGoiY> danhSachDiem) {
        if (danhSachDiem == null) {
            return;
        }
        InMemoryJobLeaseRepository.ghiKhiChot(() -> danhSachDiem.forEach(this::save));
    }

    @Override
    public void deleteByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId != null) {
            InMemoryJobLeaseRepository.ghiKhiChot(() -> store.remove(taiKhoanId));
        }
    }

    @Override
    public void danhDauCanTinhLai(UUID taiKhoanId, Instant thoiDiem) {
        if (taiKhoanId != null && thoiDiem != null) {
            dirtyAccounts.put(taiKhoanId, thoiDiem);
            dirtyVersions.merge(taiKhoanId, 1L, Long::sum);
        }
    }

    @Override
    public List<UUID> findTaiKhoanCanTinhLaiTrongKhoang(Instant tuThoiDiem, Instant denThoiDiem) {
        if (tuThoiDiem == null || denThoiDiem == null) {
            return List.of();
        }
        return dirtyAccounts.entrySet().stream()
                .filter(e -> !e.getValue().isBefore(tuThoiDiem) && !e.getValue().isAfter(denThoiDiem))
                .map(java.util.Map.Entry::getKey)
                .toList();
    }

    @Override
    public java.util.Map<UUID, Long> findTaiKhoanCanTinhLai() {
        return java.util.Map.copyOf(dirtyVersions);
    }

    @Override
    public void xacNhanDaTinhLai(java.util.Map<UUID, Long> daXuLyTheoPhienBan) {
        if (daXuLyTheoPhienBan == null || daXuLyTheoPhienBan.isEmpty()) {
            return;
        }
        InMemoryJobLeaseRepository.ghiKhiChot(() -> daXuLyTheoPhienBan.forEach((id, phienBan) -> {
            if (id != null && phienBan != null && dirtyVersions.remove(id, phienBan)) {
                dirtyAccounts.remove(id);
            }
        }));
    }

    @Override
    public List<UUID> findTinYeuThichByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null || yeuThichRepository == null) {
            return List.of();
        }
        return yeuThichRepository.docDanhSachTinId(taiKhoanId);
    }

    public void clear() {
        store.clear();
        dirtyAccounts.clear();
        dirtyVersions.clear();
    }
}
