package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.YDinhTaoTaiKhoanRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryYDinhTaoTaiKhoanRepository implements YDinhTaoTaiKhoanRepository {
    private final Map<UUID, YDinh> data = new HashMap<>();

    @Override
    public synchronized Optional<YDinh> khoa(UUID adminId, String key) {
        return data.values().stream().filter(y -> y.adminId().equals(adminId) && y.key().equals(key)).findFirst();
    }

    @Override
    public synchronized void them(YDinh y, Instant now) {
        data.put(y.id(), y);
    }

    @Override
    public synchronized boolean tiepQuan(UUID id, UUID leaseCu, UUID leaseMoi, Instant hetHan) {
        YDinh y = data.get(id);
        if (y == null || !leaseCu.equals(y.lease())) return false;
        data.put(id, new YDinh(id, y.adminId(), y.key(), y.hash(), leaseMoi, hetHan, y.providerId(), null));
        return true;
    }

    @Override
    public synchronized boolean ketThuc(YDinh y, UUID providerId, String snapshot) {
        return data.replace(y.id(), y, new YDinh(y.id(), y.adminId(), y.key(), y.hash(), null, null, providerId, snapshot));
    }

    @Override
    public synchronized void huy(UUID id, UUID lease) {
        data.computeIfPresent(id, (k, y) -> lease.equals(y.lease()) ? null : y);
    }

    @Override
    public synchronized List<YDinh> choThuHoi() {
        return data.values().stream().filter(YDinh::canThuHoi).toList();
    }

    @Override
    public synchronized void daThuHoi(UUID id, UUID providerId) {
        data.computeIfPresent(id, (k, y) -> y.canThuHoi() && providerId.equals(y.providerId()) ? null : y);
    }
}
