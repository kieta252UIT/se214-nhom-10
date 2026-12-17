package com.realestates.backend.recommendation.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public interface JobLeaseRepository {

    boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now);

    Optional<String> acquireLeaseToken(String jobName, String instanceId, Duration duration, Instant now);

    boolean isLeaseHeldBy(String jobName, String instanceId, Instant now);

    boolean updateLastProcessedAt(String jobName, String instanceId, Instant lastProcessedAt);

    boolean updateLastProcessedAtWithToken(String jobName, String leaseToken, Instant lastProcessedAt);

    boolean executeWithValidLease(String jobName, String leaseToken, Instant now, Runnable action);

    /** Ghi điểm và chốt checkpoint nguyên tử. Adapter giữ khóa suốt lượt ghi có thể gia hạn ngay trên luồng ghi. */
    default boolean executeWithRenewableLease(String jobName, String token, Clock clock, Runnable ghi, Runnable chot) {
        return executeWithValidLease(jobName, token, clock.instant(), () -> {
            ghi.run();
            chot.run();
        });
    }

    Optional<Instant> findLastProcessedAt(String jobName);

    Optional<Instant> findLastFailedAt(String jobName);

    boolean recordFailure(String jobName, String leaseToken, Instant failedAt);

    default boolean recordAcquireFailure(String jobName, String instanceId, Instant failedAt) {
        return false;
    }

    boolean releaseLease(String jobName, String instanceId, Instant now);

    boolean releaseLeaseWithToken(String jobName, String leaseToken, Instant now);

    Optional<JobLease> findByName(String jobName);

    default boolean renewLeaseWithToken(String jobName, String leaseToken, Duration duration, Instant now) {
        return true;
    }

    default boolean isFallbackActive(String jobName) {
        Optional<Instant> failedAt = findLastFailedAt(jobName);
        if (failedAt.isEmpty()) {
            return false;
        }
        Optional<Instant> processedAt = findLastProcessedAt(jobName);
        return processedAt.isEmpty() || failedAt.get().isAfter(processedAt.get());
    }
}
