package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.recommendation.application.ThuatToanTinhDiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"app.repository.type=postgres", "spring.task.scheduling.enabled=false"})
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlJobLeaseFencingTests {

    @Autowired JobLeaseRepository leaseRepository;
    @Autowired DiemGoiYRepository diemGoiYRepository;
    @Autowired LichSuXemRepository lichSuXemRepository;
    @Autowired KiemTraTinChoGoiYPort kiemTraTinPort;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void staleWorkerReadCannotWriteAfterAnotherConnectionTakesOverLease() throws Exception {
        String job = "test-fencing-" + UUID.randomUUID();
        UUID userId = insertAccount("fencing-user");
        UUID tinId = insertListing(userId);
        Instant start = Instant.parse("2026-11-24T10:00:00Z");
        Instant takeover = start.plus(Duration.ofMinutes(3));
        String tokenA = leaseRepository.acquireLeaseToken(job, "worker-a", Duration.ofMinutes(2), start).orElseThrow();
        CountDownLatch aReadLease = new CountDownLatch(1);
        CountDownLatch bCommitted = new CountDownLatch(1);
        AtomicReference<Integer> pidA = new AtomicReference<>();
        AtomicReference<Integer> pidB = new AtomicReference<>();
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
                boolean wrote = leaseRepository.executeWithValidLeaseChecked(job, tokenA, takeover, () -> {
                    diemGoiYRepository.saveAll(List.of(
                            new DiemGoiY(userId, tinId, new BigDecimal("12.0000"), takeover.plusSeconds(10))));
                    return leaseRepository.updateLastProcessedAtWithToken(job, tokenA, takeover.plusSeconds(10));
                });
                assertThat(wrote).isFalse();
            } catch (Throwable ex) {
                failure.set(ex);
            }
        });

        Thread workerB = new Thread(() -> {
            try {
                if (!aReadLease.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("worker A timed out");
                String tokenB = leaseRepository.acquireLeaseToken(job, "worker-b", Duration.ofMinutes(2), takeover).orElseThrow();
                boolean wrote = leaseRepository.executeWithValidLeaseChecked(job, tokenB, takeover, () -> {
                    pidB.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    diemGoiYRepository.saveAll(List.of(
                            new DiemGoiY(userId, tinId, new BigDecimal("88.5000"), takeover)));
                    assertThat(leaseRepository.updateLastProcessedAtWithToken(job, tokenB, takeover)).isTrue();
                    return true;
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
            var savedScore = diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinId).orElseThrow();
            assertThat(savedScore.diem()).isEqualByComparingTo("88.5000");
            assertThat(savedScore.capNhatLuc()).isEqualTo(takeover);
            assertThat(leaseRepository.findLastProcessedAt(job)).contains(takeover);
        } finally {
            cleanup(job, userId, tinId);
        }
    }

    @Test
    void exceptionAfterSaveAllRollsBackBothScoresAndCheckpoint() {
        String job = "test-rollback-" + UUID.randomUUID();
        UUID userId = insertAccount("rollback-user");
        UUID tinId = insertListing(userId);
        Instant t0 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t1 = t0.plus(Duration.ofMinutes(1));
        String token = leaseRepository.acquireLeaseToken(job, "worker-rollback", Duration.ofMinutes(2), t0).orElseThrow();
        assertThat(leaseRepository.updateLastProcessedAtWithToken(job, token, t0)).isTrue();

        try {
            assertThatThrownBy(() -> leaseRepository.executeWithValidLeaseChecked(job, token, t1, () -> {
                diemGoiYRepository.saveAll(List.of(new DiemGoiY(userId, tinId, new BigDecimal("91.2500"), t1)));
                assertThat(leaseRepository.updateLastProcessedAtWithToken(job, token, t1)).isTrue();
                throw new IllegalStateException("simulated failure after saveAll");
            })).hasMessageContaining("simulated failure after saveAll");

            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinId)).isEmpty();
            assertThat(leaseRepository.findLastProcessedAt(job)).contains(t0);
        } finally {
            cleanup(job, userId, tinId);
        }
    }

    @Test
    void runnableOverloadRunsInTransactionHoldsLeaseLockAndRollsBack() throws Exception {
        String job = "test-runnable-" + UUID.randomUUID();
        UUID userId = insertAccount("runnable-user");
        UUID tinId = insertListing(userId);
        Instant t0 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t1 = t0.plus(Duration.ofMinutes(1));
        String token = leaseRepository.acquireLeaseToken(job, "worker-runnable", Duration.ofMinutes(2), t0).orElseThrow();
        assertThat(leaseRepository.updateLastProcessedAtWithToken(job, token, t0)).isTrue();

        try {
            AtomicReference<Boolean> transactionActive = new AtomicReference<>();
            AtomicReference<Throwable> lockAttempt = new AtomicReference<>();
            boolean ran = leaseRepository.executeWithValidLease(job, token, t1, () -> {
                transactionActive.set(TransactionSynchronizationManager.isActualTransactionActive());
                // Kết nối khác không được khóa dòng lease khi thao tác ghi còn đang chạy.
                lockAttempt.set(CompletableFuture.supplyAsync(() -> {
                    try {
                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbc.queryForList(
                                "SELECT job_name FROM se214.job_lease WHERE job_name = ? FOR UPDATE NOWAIT", job));
                        return null;
                    } catch (Throwable ex) {
                        return ex;
                    }
                }).join());
            });
            assertThat(ran).isTrue();
            assertThat(transactionActive.get()).isTrue();
            assertThat(lockAttempt.get()).isNotNull();
            assertThat(NestedExceptionUtils.getMostSpecificCause(lockAttempt.get()))
                    .isInstanceOfSatisfying(SQLException.class, ex -> assertThat(ex.getSQLState()).isEqualTo("55P03"));

            assertThatThrownBy(() -> leaseRepository.executeWithValidLease(job, token, t1, () -> {
                diemGoiYRepository.saveAll(List.of(new DiemGoiY(userId, tinId, new BigDecimal("77.0000"), t1)));
                assertThat(leaseRepository.updateLastProcessedAtWithToken(job, token, t1)).isTrue();
                throw new IllegalStateException("simulated runnable failure");
            })).hasMessageContaining("simulated runnable failure");
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinId)).isEmpty();
            assertThat(leaseRepository.findLastProcessedAt(job)).contains(t0);

            AtomicReference<Boolean> staleRan = new AtomicReference<>(false);
            assertThat(leaseRepository.executeWithValidLease(job, "stale-token", t1, () -> staleRan.set(true))).isFalse();
            assertThat(staleRan.get()).isFalse();
        } finally {
            cleanup(job, userId, tinId);
        }
    }

    @Test
    void lateCommittedViewAfterJobAdvancedCheckpointIsStillPickedUp() throws Exception {
        String jobName = JobTinhDiemGoiYNenService.TEN_JOB;
        UUID userId = insertAccount("late-commit-user");
        UUID tinId = insertListing(userId);
        Instant t1 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t2 = t1.plusSeconds(60);
        Instant t3 = t2.plusSeconds(60);

        CountDownLatch viewInserted = new CountDownLatch(1);
        CountDownLatch jobAdvancedCheckpoint = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Thread viewTxThread = new Thread(() -> {
            try {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    lichSuXemRepository.save(LichSuXem.taoMoi(userId, tinId, t1));
                    viewInserted.countDown();
                    try {
                        if (!jobAdvancedCheckpoint.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timed out waiting for job checkpoint");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
            } catch (Throwable ex) {
                failure.set(ex);
                viewInserted.countDown();
            }
        });

        try {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", jobName);
            jdbc.update("DELETE FROM se214.goi_y_tai_khoan_can_tinh");
            jdbc.update("DELETE FROM se214.lich_su_xem WHERE thoi_diem_xem >= ? AND thoi_diem_xem <= ?",
                    Timestamp.from(t2.minus(Duration.ofMinutes(10))),
                    Timestamp.from(t3.plus(Duration.ofMinutes(1))));
            viewTxThread.start();
            assertThat(viewInserted.await(10, TimeUnit.SECONDS)).isTrue();

            JobTinhDiemGoiYNenService jobAtT2 = new JobTinhDiemGoiYNenService(
                    leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinPort,
                    new ThuatToanTinhDiemGoiY(), Clock.fixed(t2, ZoneOffset.UTC), "worker-t2");
            var resT2 = jobAtT2.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(resT2.thanhCong()).isTrue();
            assertThat(resT2.soUserDaTinh()).isZero();
            assertThat(leaseRepository.findLastProcessedAt(jobName)).contains(t2);

            jobAdvancedCheckpoint.countDown();
            viewTxThread.join(10000);
            if (failure.get() != null) {
                throw new AssertionError("View transaction failed", failure.get());
            }

            JobTinhDiemGoiYNenService jobAtT3 = new JobTinhDiemGoiYNenService(
                    leaseRepository, lichSuXemRepository, diemGoiYRepository, kiemTraTinPort,
                    new ThuatToanTinhDiemGoiY(), Clock.fixed(t3, ZoneOffset.UTC), "worker-t3");
            var resT3 = jobAtT3.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(resT3.thanhCong()).isTrue();
            assertThat(resT3.soUserDaTinh()).isEqualTo(1);
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinId)).isPresent();
        } finally {
            cleanup(jobName, userId, tinId);
        }
    }

    @Test
    void newWorkerReadsCheckpointAfterRestartAndProcessesInteractionsOlderThan5Minutes() {
        UUID userId = insertAccount("restart-user");
        UUID tinId = insertListing(userId);
        Instant t0 = Instant.parse("2026-11-24T10:00:00Z");
        Instant interactionAt = t0.plusSeconds(30);
        Instant restartAt = t0.plus(Duration.ofMinutes(8));

        try {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", JobTinhDiemGoiYNenService.TEN_JOB);
            jdbc.update("DELETE FROM se214.goi_y_tai_khoan_can_tinh");
            jdbc.update("DELETE FROM se214.lich_su_xem WHERE thoi_diem_xem >= ? AND thoi_diem_xem <= ?",
                    Timestamp.from(t0.minus(Duration.ofMinutes(10))),
                    Timestamp.from(restartAt.plus(Duration.ofMinutes(1))));
            JobTinhDiemGoiYNenService workerBeforeRestart = new JobTinhDiemGoiYNenService(
                    leaseRepository,
                    lichSuXemRepository,
                    diemGoiYRepository,
                    kiemTraTinPort,
                    new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(t0, ZoneOffset.UTC),
                    "worker-before-restart"
            );
            var firstRun = workerBeforeRestart.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(firstRun.thanhCong()).isTrue();
            assertThat(leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB)).contains(t0);

            lichSuXemRepository.save(new LichSuXem(UUID.randomUUID(), userId, tinId, interactionAt));

            JobTinhDiemGoiYNenService workerAfterRestart = new JobTinhDiemGoiYNenService(
                    leaseRepository,
                    lichSuXemRepository,
                    diemGoiYRepository,
                    kiemTraTinPort,
                    new ThuatToanTinhDiemGoiY(),
                    Clock.fixed(restartAt, ZoneOffset.UTC),
                    "worker-after-restart"
            );
            var secondRun = workerAfterRestart.chayJobTinhDiemNen(Duration.ofMinutes(5));
            assertThat(secondRun.thanhCong()).isTrue();
            assertThat(secondRun.soUserDaTinh()).isEqualTo(1);
            assertThat(diemGoiYRepository.findByTaiKhoanIdAndTinId(userId, tinId)).isPresent();
            assertThat(leaseRepository.findLastProcessedAt(JobTinhDiemGoiYNenService.TEN_JOB)).contains(restartAt);
        } finally {
            cleanup(JobTinhDiemGoiYNenService.TEN_JOB, userId, tinId);
        }
    }

    @Test
    void outOfOrderRenewWithSameTokenDoesNotShrinkLeaseUntilOrAllowEarlyTakeover() {
        String job = "test-renew-order-" + UUID.randomUUID();
        Instant t100000 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t100030 = Instant.parse("2026-11-24T10:00:30Z");
        Instant t100140 = Instant.parse("2026-11-24T10:01:40Z");
        Instant t100240 = Instant.parse("2026-11-24T10:02:40Z");
        Instant t100340 = Instant.parse("2026-11-24T10:03:40Z");
        Duration twoMinutes = Duration.ofMinutes(2);

        try {
            String tokenA = leaseRepository.acquireLeaseToken(job, "worker-a", twoMinutes, t100000).orElseThrow();

            // Lần gia hạn mới hơn (10:01:40 -> hạn 10:03:40)
            assertThat(leaseRepository.renewLeaseWithToken(job, tokenA, twoMinutes, t100140)).isTrue();
            // Lần gia hạn cũ đến muộn (10:00:30 -> nếu không dùng GREATEST sẽ kéo lùi về 10:02:30)
            assertThat(leaseRepository.renewLeaseWithToken(job, tokenA, twoMinutes, t100030)).isTrue();

            var lease = leaseRepository.findByName(job).orElseThrow();
            assertThat(lease.leaseUntil()).isEqualTo(t100340);
            assertThat(lease.lastHeartbeat()).isEqualTo(t100140);

            // Ở 10:02:40, worker B chưa thể tiếp quản vì hạn thực tế vẫn là 10:03:40
            assertThat(leaseRepository.acquireLeaseToken(job, "worker-b", twoMinutes, t100240)).isEmpty();
            assertThat(leaseRepository.isLeaseHeldBy(job, "worker-a", t100240)).isTrue();
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
        }
    }

    @Test
    void lateRenewWithTimestampBeforeReleaseDoesNotReextendReleasedLeaseOrBlockTakeover() {
        String job = "test-release-renew-" + UUID.randomUUID();
        Instant t100000 = Instant.parse("2026-11-24T10:00:00Z");
        Instant t100030 = Instant.parse("2026-11-24T10:00:30Z");
        Instant t100035 = Instant.parse("2026-11-24T10:00:35Z");
        Instant t100040 = Instant.parse("2026-11-24T10:00:40Z");
        Instant t100041 = Instant.parse("2026-11-24T10:00:41Z");
        Duration twoMinutes = Duration.ofMinutes(2);

        try {
            String tokenA = leaseRepository.acquireLeaseToken(job, "worker-a", twoMinutes, t100000).orElseThrow();
            assertThat(leaseRepository.updateLastProcessedAtWithToken(job, tokenA, t100035)).isTrue();

            // Worker A nhả lease lúc 10:00:40 -> vô hiệu hóa tokenA nhưng vẫn giữ checkpoint
            assertThat(leaseRepository.releaseLeaseWithToken(job, tokenA, t100040)).isTrue();

            // Heartbeat đến muộn mang timestamp 10:00:30 (trước lúc nhả) không được gia hạn lại lease
            assertThat(leaseRepository.renewLeaseWithToken(job, tokenA, twoMinutes, t100030)).isFalse();

            var afterRelease = leaseRepository.findByName(job).orElseThrow();
            assertThat(afterRelease.leaseUntil()).isEqualTo(t100040);
            assertThat(leaseRepository.findLastProcessedAt(job)).contains(t100035);

            // Worker B có thể lấy được lease ngay sau lúc nhả (10:00:41)
            assertThat(leaseRepository.acquireLeaseToken(job, "worker-b", twoMinutes, t100041)).isPresent();
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
        }
    }

    @Test
    void recordAcquireFailureDoesNotOverwriteNewerLastFailedAtBeforeOrAfterCheckpoint() {
        String job = "test-acquire-fail-order-" + UUID.randomUUID();
        Instant tOlderFailure = Instant.parse("2026-11-24T10:00:00Z");
        Instant tCheckpoint = Instant.parse("2026-11-24T10:00:10Z");
        Instant tNewerFailure = Instant.parse("2026-11-24T10:00:30Z");

        try {
            String tokenB = leaseRepository.acquireLeaseToken(job, "worker-b", Duration.ofMinutes(2), tCheckpoint).orElseThrow();
            assertThat(leaseRepository.updateLastProcessedAtWithToken(job, tokenB, tCheckpoint)).isTrue();
            assertThat(leaseRepository.recordFailure(job, tokenB, tNewerFailure)).isTrue();

            assertThat(leaseRepository.recordAcquireFailure(job, "worker-a", tOlderFailure)).isTrue();

            assertThat(leaseRepository.findLastFailedAt(job)).contains(tNewerFailure);
            assertThat(leaseRepository.isFallbackActive(job)).isTrue();
        } finally {
            jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", job);
        }
    }

    private UUID insertAccount(String prefix) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tai_khoan (id, supabase_auth_user_id, email, vai_tro, trang_thai, email_da_xac_minh)
                VALUES (?, ?, ?, 'nguoi_dung', 'hoat_dong', true)
                """, id, UUID.randomUUID(), prefix + "+" + id + "@example.test");
        return id;
    }

    private UUID insertListing(UUID ownerId) {
        UUID tinId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-24T09:00:00Z");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO se214.tin_bat_dong_san
                        (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                    VALUES (?, ?, 'da_duyet', ?, ?, ?)
                    """, tinId, ownerId, Timestamp.from(now), versionId, versionId);
            jdbc.update("""
                    INSERT INTO se214.phien_ban_tin
                        (id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds, gia_goc, don_vi_gia,
                         dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do, ket_qua_so_bo, ket_qua_kiem_duyet,
                         nguoi_duyet_id, thoi_diem_quyet_dinh)
                    VALUES (?, ?, 1, 'Tin fencing test', 'Mô tả test', 'ban', 'can_ho', 1500000000, 'vnd_tong',
                            50, 'Địa chỉ test', 'Quan 1', 10.77, 106.70, 'hop_le', 'da_duyet', ?, ?)
                    """, versionId, tinId, ownerId, Timestamp.from(now));
        });
        return tinId;
    }

    private void cleanup(String jobName, UUID userId, UUID tinId) {
        jdbc.update("DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = ? OR tin_id = ?", userId, tinId);
        jdbc.update("DELETE FROM se214.diem_goi_y WHERE tai_khoan_id = ? OR tin_id = ?", userId, tinId);
        jdbc.update("DELETE FROM se214.job_lease WHERE job_name = ?", jobName);
    }
}
