package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.JobLease;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class PostgreSqlJobLeaseRepository implements JobLeaseRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<JobLease> ROW_MAPPER = (rs, rowNum) -> {
        Timestamp lpaTs = rs.getTimestamp("last_processed_at");
        return new JobLease(
                rs.getString("job_name"),
                rs.getString("instance_id"),
                rs.getTimestamp("lease_until").toInstant(),
                rs.getTimestamp("last_heartbeat").toInstant(),
                lpaTs != null ? lpaTs.toInstant() : null
        );
    };

    @Autowired
    public PostgreSqlJobLeaseRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate không được null");
    }

    @Override
    public boolean acquireOrRenewLease(String jobName, String instanceId, Duration duration, Instant now) {
        return acquireLeaseToken(jobName, instanceId, duration, now).isPresent();
    }

    @Override
    public Optional<String> acquireLeaseToken(String jobName, String instanceId, Duration duration, Instant now) {
        String token = UUID.randomUUID().toString();
        Instant leaseUntil = now.plus(duration);
        String sql = """
                INSERT INTO se214.job_lease (job_name, instance_id, lease_token, lease_until, last_heartbeat)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (job_name)
                DO UPDATE SET instance_id = EXCLUDED.instance_id,
                              lease_token = EXCLUDED.lease_token,
                              lease_until = EXCLUDED.lease_until,
                              last_heartbeat = EXCLUDED.last_heartbeat
                WHERE se214.job_lease.lease_until < ?
                   OR se214.job_lease.instance_id = ?
                """;
        int rows = jdbcTemplate.update(
                sql,
                jobName,
                instanceId,
                token,
                Timestamp.from(leaseUntil),
                Timestamp.from(now),
                Timestamp.from(now),
                instanceId
        );
        return rows > 0 ? Optional.of(token) : Optional.empty();
    }

    @Override
    public boolean isLeaseHeldBy(String jobName, String instanceId, Instant now) {
        String sql = """
                SELECT COUNT(*) FROM se214.job_lease
                WHERE job_name = ? AND instance_id = ? AND lease_until > ?
                """;
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, jobName, instanceId, Timestamp.from(now));
        return count != null && count > 0;
    }

    @Override
    public boolean updateLastProcessedAt(String jobName, String instanceId, Instant lastProcessedAt) {
        String sql = """
                UPDATE se214.job_lease
                SET last_processed_at = ?, last_heartbeat = ?, last_failed_at = NULL
                WHERE job_name = ? AND instance_id = ?
                """;
        int rows = jdbcTemplate.update(
                sql,
                Timestamp.from(lastProcessedAt),
                Timestamp.from(lastProcessedAt),
                jobName,
                instanceId
        );
        return rows > 0;
    }

    @Override
    public boolean updateLastProcessedAtWithToken(String jobName, String leaseToken, Instant lastProcessedAt) {
        int rows = jdbcTemplate.update("""
                UPDATE se214.job_lease
                SET last_processed_at = ?, last_heartbeat = GREATEST(last_heartbeat, ?), last_failed_at = NULL
                WHERE job_name = ? AND lease_token = ?
                """, Timestamp.from(lastProcessedAt), Timestamp.from(lastProcessedAt), jobName, leaseToken);
        return rows > 0;
    }

    @Override
    @Transactional
    public boolean executeWithValidLeaseChecked(String jobName, String leaseToken, Instant now, BooleanSupplier action) {
        return khoaLease(jobName, leaseToken, now) && hoanTat(action.getAsBoolean());
    }

    // Phải override: bản default trên interface gọi executeWithValidLeaseChecked qua this, không qua proxy giao dịch.
    @Override
    @Transactional
    public boolean executeWithValidLease(String jobName, String leaseToken, Instant now, Runnable action) {
        return executeWithValidLeaseChecked(jobName, leaseToken, now, () -> {
            action.run();
            return true;
        });
    }

    private boolean khoaLease(String jobName, String leaseToken, Instant now) {
        List<String> tokens = jdbcTemplate.query("""
                SELECT lease_token FROM se214.job_lease
                WHERE job_name = ? AND lease_token = ? AND lease_until > ?
                FOR UPDATE
                """, (rs, rowNum) -> rs.getString(1), jobName, leaseToken, Timestamp.from(now));
        return !tokens.isEmpty();
    }

    @Override
    @Transactional
    public boolean executeWithRenewableLease(String jobName, String token, Clock clock,
            BooleanSupplier ghi, BooleanSupplier chot) {
        // Không giữ khóa dòng lease lúc ghi các lô. Heartbeat trên kết nối khác phải commit được.
        Boolean hopLe = jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM se214.job_lease
                               WHERE job_name = ? AND lease_token = ? AND lease_until > ?)
                """, Boolean.class, jobName, token, Timestamp.from(clock.instant()));
        if (!Boolean.TRUE.equals(hopLe)) {
            return false;
        }
        // Mọi thay đổi vẫn chưa commit. Mất token hoặc hết hạn phải rollback cả điểm và hàng đợi.
        return hoanTat(ghi.getAsBoolean() && khoaLease(jobName, token, clock.instant()) && chot.getAsBoolean());
    }

    private boolean hoanTat(boolean thanhCong) {
        if (!thanhCong) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return thanhCong;
    }

    @Override
    public Optional<Instant> findLastProcessedAt(String jobName) {
        String sql = "SELECT last_processed_at FROM se214.job_lease WHERE job_name = ?";
        List<Timestamp> list = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> rs.getTimestamp("last_processed_at"),
                jobName
        );
        if (list.isEmpty() || list.getFirst() == null) {
            return Optional.empty();
        }
        return Optional.of(list.getFirst().toInstant());
    }

    @Override
    public Optional<Instant> findLastFailedAt(String jobName) {
        return jdbcTemplate.query("SELECT last_failed_at FROM se214.job_lease WHERE job_name = ?",
                (rs, rowNum) -> rs.getTimestamp(1), jobName).stream()
                .filter(Objects::nonNull)
                .map(Timestamp::toInstant)
                .findFirst();
    }

    @Override
    public boolean recordFailure(String jobName, String leaseToken, Instant failedAt) {
        return jdbcTemplate.update("""
                UPDATE se214.job_lease
                SET last_failed_at = GREATEST(COALESCE(last_failed_at, ?), ?)
                WHERE job_name = ? AND lease_token = ?
                """, Timestamp.from(failedAt), Timestamp.from(failedAt), jobName, leaseToken) == 1;
    }

    @Override
    public boolean recordAcquireFailure(String jobName, String instanceId, Instant failedAt) {
        Timestamp ts = Timestamp.from(failedAt);
        return jdbcTemplate.update("""
                INSERT INTO se214.job_lease (job_name, instance_id, lease_token, lease_until, last_heartbeat, last_failed_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (job_name)
                DO UPDATE SET last_failed_at = GREATEST(
                    COALESCE(se214.job_lease.last_failed_at, EXCLUDED.last_failed_at),
                    EXCLUDED.last_failed_at
                )
                """, jobName, instanceId, UUID.randomUUID().toString(), ts, ts, ts) > 0;
    }

    @Override
    public boolean releaseLease(String jobName, String instanceId, Instant now) {
        String sql = """
                UPDATE se214.job_lease
                SET lease_until = ?
                WHERE job_name = ? AND instance_id = ?
                """;
        int rows = jdbcTemplate.update(sql, Timestamp.from(now), jobName, instanceId);
        return rows > 0;
    }

    @Override
    public boolean releaseLeaseWithToken(String jobName, String leaseToken, Instant now) {
        String invalidatedToken = UUID.randomUUID().toString();
        return jdbcTemplate.update("""
                UPDATE se214.job_lease
                SET lease_until = ?, lease_token = ?
                WHERE job_name = ? AND lease_token = ?
                """, Timestamp.from(now), invalidatedToken, jobName, leaseToken) > 0;
    }

    @Override
    public boolean renewLeaseWithToken(String jobName, String leaseToken, Duration duration, Instant now) {
        Instant leaseUntil = now.plus(duration);
        int rows = jdbcTemplate.update("""
                UPDATE se214.job_lease
                SET lease_until = GREATEST(lease_until, ?),
                    last_heartbeat = GREATEST(last_heartbeat, ?)
                WHERE job_name = ? AND lease_token = ? AND lease_until > ?
                """, Timestamp.from(leaseUntil), Timestamp.from(now), jobName, leaseToken, Timestamp.from(now));
        return rows > 0;
    }

    @Override
    public Optional<JobLease> findByName(String jobName) {
        String sql = "SELECT job_name, instance_id, lease_until, last_heartbeat, last_processed_at FROM se214.job_lease WHERE job_name = ?";
        List<JobLease> list = jdbcTemplate.query(sql, ROW_MAPPER, jobName);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }
}
