package com.realestates.backend.recommendation.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public interface JobLeaseRepository {

    /**
     * Cố gắng giành quyền sở hữu hoặc gia hạn lease theo phương thức nguyên tử CAS (Compare-And-Swap).
     * @return true nếu giành được lease hoặc gia hạn thành công; false nếu tiến trình khác đang giữ lease còn hiệu lực.
     */
    boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now);

    Optional<String> acquireLeaseToken(String jobName, String instanceId, Duration duration, Instant now);

    /**
     * Kiểm tra xem tiến trình instanceId có đang nắm giữ lease còn hiệu lực tại thời điểm now hay không.
     * Dùng để kiểm quyền giữ lease ngay tại bước ghi dữ liệu, chống việc tiến trình cũ ghi đè khi lease đã hết hạn.
     */
    boolean isLeaseHeldBy(String jobName, String instanceId, Instant now);

    /**
     * Cập nhật mốc thời gian xử lý thành công (checkpoint) cho job dưới quyền lease.
     */
    boolean updateLastProcessedAt(String jobName, String instanceId, Instant lastProcessedAt);

    boolean updateLastProcessedAtWithToken(String jobName, String leaseToken, Instant lastProcessedAt);

    boolean executeWithValidLease(String jobName, String leaseToken, Instant now, Runnable action);

    /**
     * Lấy mốc thời gian xử lý thành công gần nhất của job.
     */
    Optional<Instant> findLastProcessedAt(String jobName);

    Optional<Instant> findLastFailedAt(String jobName);

    boolean recordFailure(String jobName, String leaseToken, Instant failedAt);

    default boolean recordAcquireFailure(String jobName, String instanceId, Instant failedAt) {
        return false;
    }

    /**
     * Giải phóng lease khi job kết thúc.
     */
    boolean releaseLease(String jobName, String instanceId, Instant now);

    boolean releaseLeaseWithToken(String jobName, String leaseToken, Instant now);

    Optional<JobLease> findByName(String jobName);
}
