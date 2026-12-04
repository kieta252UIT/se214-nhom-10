package com.realestates.backend.favorite.infrastructure;

import com.realestates.backend.favorite.domain.YeuThichRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

/** Kho yêu thích trong bộ nhớ cho chế độ in-memory. */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryYeuThichRepository implements YeuThichRepository {

    private final ConcurrentHashMap<UUID, Set<UUID>> store = new ConcurrentHashMap<>();

    @Override
    public boolean luu(UUID taiKhoanId, UUID tinId) {
        if (taiKhoanId == null || tinId == null) {
            return false;
        }
        store.computeIfAbsent(taiKhoanId, ignored -> ConcurrentHashMap.newKeySet()).add(tinId);
        return true;
    }

    @Override
    public void bo(UUID taiKhoanId, UUID tinId) {
        if (taiKhoanId == null || tinId == null) {
            return;
        }
        Set<UUID> set = store.get(taiKhoanId);
        if (set != null) {
            set.remove(tinId);
        }
    }

    @Override
    public TrangYeuThich docDanhSach(UUID taiKhoanId, long boQua, int gioiHan) {
        return new TrangYeuThich(List.of(), 0);
    }

    @Override
    public List<UUID> docDanhSachTinId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return List.of();
        }
        Set<UUID> set = store.get(taiKhoanId);
        return set == null ? List.of() : List.copyOf(set);
    }

    public void clear() {
        store.clear();
    }
}
