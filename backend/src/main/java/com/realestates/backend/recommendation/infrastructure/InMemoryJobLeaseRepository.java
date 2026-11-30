package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.JobLease;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryJobLeaseRepository implements JobLeaseRepository {

    private final ConcurrentHashMap<String, JobLease> store = new ConcurrentHashMap<>();

    @Override
    public synchronized boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now) {
        JobLease current = store.get(jobName);

        if (current == null || !current.conHieuLuc(now) || current.thuocVe(instanceId)) {
            Instant lastProcessedAt = current != null ? current.lastProcessedAt() : null;
            JobLease updated = new JobLease(
                    jobName,
                    instanceId,
                    now.plus(duration),
                    now,
                    lastProcessedAt
            );
            store.put(jobName, updated);
            return true;
        }

        return false;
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
            JobLease updated = new JobLease(
                    jobName,
                    instanceId,
                    current.leaseUntil(),
                    current.lastHeartbeat(),
                    lastProcessedAt
            );
            store.put(jobName, updated);
            return true;
        }
        return false;
    }

    @Override
    public synchronized Optional<Instant> findLastProcessedAt(String jobName) {
        JobLease current = store.get(jobName);
        return (current != null && current.lastProcessedAt() != null)
                ? Optional.of(current.lastProcessedAt())
                : Optional.empty();
    }

    @Override
    public synchronized boolean releaseLease(String jobName, String instanceId, Instant now) {
        JobLease current = store.get(jobName);
        if (current != null && current.thuocVe(instanceId)) {
            // Giải phóng lease bằng cách đặt leaseUntil = now, giữ nguyên lastProcessedAt
            store.put(jobName, new JobLease(jobName, instanceId, now, now, current.lastProcessedAt()));
            return true;
        }
        return false;
    }

    @Override
    public Optional<JobLease> findByName(String jobName) {
        return Optional.ofNullable(store.get(jobName));
    }

    public void clear() {
        store.clear();
    }
}
