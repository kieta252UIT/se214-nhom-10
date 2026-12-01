package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlJobLeaseFencingTests {

    @Autowired JobLeaseRepository leaseRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void staleWorkerReadCannotWriteAfterAnotherConnectionTakesOverLease() throws Exception {
        String job = "test-fencing-" + UUID.randomUUID();
        Instant start = Instant.parse("2026-11-24T10:00:00Z");
        String tokenA = leaseRepository.acquireLeaseToken(job, "worker-a", Duration.ofMinutes(2), start).orElseThrow();
        CountDownLatch aReadLease = new CountDownLatch(1);
        CountDownLatch bCommitted = new CountDownLatch(1);
        AtomicReference<Integer> pidA = new AtomicReference<>();
        AtomicReference<Integer> pidB = new AtomicReference<>();
        AtomicInteger staleWriteCount = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Thread workerA = new Thread(() -> {
            try {
                new TransactionTemplate(transactionManager).execute(status -> {
                    pidA.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    assertThat(leaseRepository.isLeaseHeldBy(job, "worker-a", start)).isTrue();
                    aReadLease.countDown();
                    try {
                        if (!bCommitted.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("worker B timed out");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    return null;
                });
                boolean wrote = leaseRepository.executeWithValidLease(job, tokenA, start.plus(Duration.ofMinutes(3)),
                        staleWriteCount::incrementAndGet);
                assertThat(wrote).isFalse();
            } catch (Throwable ex) {
                failure.set(ex);
            }
        });

        Thread workerB = new Thread(() -> {
            try {
                if (!aReadLease.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("worker A timed out");
                Instant takeover = start.plus(Duration.ofMinutes(3));
                String tokenB = leaseRepository.acquireLeaseToken(job, "worker-b", Duration.ofMinutes(2), takeover).orElseThrow();
                boolean wrote = leaseRepository.executeWithValidLease(job, tokenB, takeover, () -> {
                    pidB.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    assertThat(leaseRepository.updateLastProcessedAtWithToken(job, tokenB, takeover)).isTrue();
                });
                assertThat(wrote).isTrue();
                bCommitted.countDown();
            } catch (Throwable ex) {
                failure.set(ex);
                bCommitted.countDown();
            }
        });

        try {
            workerA.start();
            workerB.start();
            workerA.join(15000);
            workerB.join(15000);
            if (failure.get() != null) throw new AssertionError("Fencing test failed", failure.get());
            assertThat(pidA.get()).isNotNull();
            assertThat(pidB.get()).isNotNull().isNotEqualTo(pidA.get());
            assertThat(staleWriteCount).hasValue(0);
            assertThat(leaseRepository.findLastProcessedAt(job)).contains(start.plus(Duration.ofMinutes(3)));
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
        }
    }
}
