package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryViDienTuRepository implements ViDienTuRepository {

    private final ConcurrentMap<UUID, ViDienTu> storeById = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UUID> taiKhoanToViId = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, ReentrantLock> accountLocks = new ConcurrentHashMap<>();

    @Override
    public synchronized Optional<ViDienTu> findByTaiKhoanId(UUID taiKhoanId) {
        if (taiKhoanId == null) {
            return Optional.empty();
        }
        UUID viId = taiKhoanToViId.get(taiKhoanId);
        if (viId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(storeById.get(viId));
    }

    @Override
    public synchronized Optional<ViDienTu> findByTaiKhoanIdForUpdate(UUID taiKhoanId) {
        return findByTaiKhoanId(taiKhoanId);
    }

    @Override
    public synchronized Optional<ViDienTu> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(storeById.get(id));
    }

    @Override
    public synchronized Optional<ViDienTu> findByIdForUpdate(UUID id) {
        return findById(id);
    }

    @Override
    public synchronized ViDienTu createIfAbsent(UUID taiKhoanId) {
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        return findByTaiKhoanId(taiKhoanId).orElseGet(() -> save(ViDienTu.khoiTao(taiKhoanId)));
    }

    @Override
    public <T> T thucThiTrongKhoaTaiKhoan(UUID taiKhoanId, Supplier<T> action) {
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        Objects.requireNonNull(action, "action không được null");
        ReentrantLock lock = accountLocks.computeIfAbsent(taiKhoanId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public synchronized ViDienTu save(ViDienTu vi) {
        Objects.requireNonNull(vi, "vi không được null");
        UUID existingViId = taiKhoanToViId.get(vi.taiKhoanId());
        if (existingViId != null && !existingViId.equals(vi.id())) {
            throw new DuplicateKeyException(
                    "Vi phạm ràng buộc duy nhất vi_dien_tu_tai_khoan_id_key: mỗi tài khoản chỉ có một ví điện tử"
            );
        }
        storeById.put(vi.id(), vi);
        taiKhoanToViId.put(vi.taiKhoanId(), vi.id());
        return vi;
    }

    public synchronized void clear() {
        storeById.clear();
        taiKhoanToViId.clear();
        accountLocks.clear();
    }
}
