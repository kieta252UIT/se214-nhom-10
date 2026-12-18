package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.JobLease;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryJobLeaseRepository implements JobLeaseRepository {

    // Chỉ công bố các lô điểm và xác nhận hàng đợi khi chốt thành công trên cùng luồng.
    private static final ThreadLocal<List<Runnable>> GHI_CHO_CHOT = new ThreadLocal<>();

    static void ghiKhiChot(Runnable ghi) {
        var choChot = GHI_CHO_CHOT.get();
        if (choChot == null) {
            ghi.run();
        } else {
            choChot.add(ghi);
        }
    }

    private final ConcurrentHashMap<String, JobLease> store = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> tokens = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Instant> failures = new ConcurrentHashMap<>();

    @Override
    public synchronized boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now) {
        return acquireLeaseToken(jobName, instanceId, duration, now).isPresent();
    }

    @Override
    public synchronized Optional<String> acquireLeaseToken(String jobName, String instanceId, Duration duration, Instant now) {
        JobLease current = store.get(jobName);
        if (current == null || !current.conHieuLuc(now) || current.thuocVe(instanceId)) {
            Instant lastProcessedAt = current != null ? current.lastProcessedAt() : null;
            String token = UUID.randomUUID().toString();
            JobLease updated = new JobLease(
                    jobName,
                    instanceId,
                    now.plus(duration),
                    now,
                    lastProcessedAt
            );
            store.put(jobName, updated);
            tokens.put(jobName, token);
            return Optional.of(token);
        }
        return Optional.empty();
    }

    @Override
    public synchronized boolean isLeaseHeldBy(String jobName, String instanceId, Instant now) {
        JobLease current = store.get(jobName);
        return current != null && current.thuocVe(instanceId) && current.conHieuLuc(now);
    }

    @Override
    public synchronized boolean updateLastProcessedAt(String jobName, String instanceId, Instant lastProcessedAt) {
        JobLease current = store.get(jobName);
        if (current != null && current.thuocVe(instanceId)) {
            store.put(jobName, new JobLease(
                    jobName,
                    instanceId,
                    current.leaseUntil(),
                    current.lastHeartbeat(),
                    lastProcessedAt
            ));
            return true;
        }
        return false;
    }

    @Override
    public synchronized boolean updateLastProcessedAtWithToken(String jobName, String leaseToken, Instant lastProcessedAt) {
        if (!leaseToken.equals(tokens.get(jobName))) return false;
        JobLease current = store.get(jobName);
        if (current == null) return false;
        ghiKhiChot(() -> {
            failures.remove(jobName);
            store.put(jobName, new JobLease(jobName, current.instanceId(), current.leaseUntil(),
                    current.lastHeartbeat(), lastProcessedAt));
        });
        return true;
    }

    @Override
    public synchronized boolean executeWithValidLeaseChecked(String jobName, String leaseToken, Instant now, BooleanSupplier action) {
        JobLease current = store.get(jobName);
        if (current == null || !leaseToken.equals(tokens.get(jobName)) || !current.conHieuLuc(now)) {
            return false;
        }
        // Lần kiểm tra thứ hai trước khi chốt dùng chung các thao tác chờ của lượt ghi.
        if (GHI_CHO_CHOT.get() != null) {
            return action.getAsBoolean();
        }
        var choChot = new ArrayList<Runnable>();
        GHI_CHO_CHOT.set(choChot);
        try {
            if (!action.getAsBoolean() || !leaseToken.equals(tokens.get(jobName))) {
                return false;
            }
        } finally {
            GHI_CHO_CHOT.remove();
        }
        choChot.forEach(Runnable::run);
        return true;
    }

    @Override
    public synchronized Optional<Instant> findLastProcessedAt(String jobName) {
        JobLease current = store.get(jobName);
        return (current != null && current.lastProcessedAt() != null)
                ? Optional.of(current.lastProcessedAt())
                : Optional.empty();
    }

    @Override
    public synchronized Optional<Instant> findLastFailedAt(String jobName) {
        return Optional.ofNullable(failures.get(jobName));
    }

    @Override
    public synchronized boolean recordFailure(String jobName, String leaseToken, Instant failedAt) {
        if (!leaseToken.equals(tokens.get(jobName))) return false;
        failures.merge(jobName, failedAt, (existing, incoming) -> incoming.isAfter(existing) ? incoming : existing);
        return true;
    }

    @Override
    public synchronized boolean recordAcquireFailure(String jobName, String instanceId, Instant failedAt) {
        failures.merge(jobName, failedAt, (existing, incoming) -> incoming.isAfter(existing) ? incoming : existing);
        return true;
    }

    @Override
    public synchronized boolean releaseLease(String jobName, String instanceId, Instant now) {
        JobLease current = store.get(jobName);
        if (current != null && current.thuocVe(instanceId)) {
            store.put(jobName, new JobLease(jobName, instanceId, now, now, current.lastProcessedAt()));
            return true;
        }
        return false;
    }

    @Override
    public synchronized boolean releaseLeaseWithToken(String jobName, String leaseToken, Instant now) {
        JobLease current = store.get(jobName);
        if (current != null && leaseToken != null && leaseToken.equals(tokens.get(jobName))) {
            tokens.put(jobName, UUID.randomUUID().toString());
            store.put(jobName, new JobLease(jobName, current.instanceId(), now, now, current.lastProcessedAt()));
            return true;
        }
        return false;
    }

    @Override
    public synchronized boolean renewLeaseWithToken(String jobName, String leaseToken, Duration duration, Instant now) {
        JobLease current = store.get(jobName);
        if (current != null && current.conHieuLuc(now) && leaseToken != null && leaseToken.equals(tokens.get(jobName))) {
            Instant candidateLeaseUntil = now.plus(duration);
            Instant effectiveLeaseUntil = candidateLeaseUntil.isAfter(current.leaseUntil())
                    ? candidateLeaseUntil
                    : current.leaseUntil();
            Instant effectiveHeartbeat = now.isAfter(current.lastHeartbeat())
                    ? now
                    : current.lastHeartbeat();
            store.put(jobName, new JobLease(
                    jobName, current.instanceId(), effectiveLeaseUntil, effectiveHeartbeat, current.lastProcessedAt()));
            return true;
        }
        return false;
    }

    @Override
    public synchronized Optional<JobLease> findByName(String jobName) {
        return Optional.ofNullable(store.get(jobName));
    }

    public synchronized void clear() {
        store.clear();
        tokens.clear();
        failures.clear();
    }
}
