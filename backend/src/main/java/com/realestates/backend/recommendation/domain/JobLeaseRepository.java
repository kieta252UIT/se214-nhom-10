package com.realestates.backend.recommendation.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BooleanSupplier;

public interface JobLeaseRepository {

    boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now);

    Optional<String> acquireLeaseToken(String jobName, String instanceId, Duration duration, Instant now);

    boolean isLeaseHeldBy(String jobName, String instanceId, Instant now);

    boolean updateLastProcessedAt(String jobName, String instanceId, Instant lastProcessedAt);

    boolean updateLastProcessedAtWithToken(String jobName, String leaseToken, Instant lastProcessedAt);

    /** Callback trả false khi mất lease. Lỗi thực thi phải được ném ra cho bên gọi xử lý. */
    boolean executeWithValidLeaseChecked(String jobName, String leaseToken, Instant now, BooleanSupplier action);

    /** Chạy thao tác ghi khi còn lease; trả false nếu đã mất lease. */
    default boolean executeWithValidLease(String jobName, String leaseToken, Instant now, Runnable action) {
        return executeWithValidLeaseChecked(jobName, leaseToken, now, () -> {
            action.run();
            return true;
        });
    }

    /** Ghi điểm và chốt checkpoint nguyên tử. Adapter giữ khóa suốt lượt ghi có thể gia hạn ngay trên luồng ghi. */
    default boolean executeWithRenewableLease(String jobName, String token, Clock clock,
            BooleanSupplier ghi, BooleanSupplier chot) {
        return executeWithValidLeaseChecked(jobName, token, clock.instant(),
                () -> ghi.getAsBoolean() && executeWithValidLeaseChecked(jobName, token, clock.instant(), chot));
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
