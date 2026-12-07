package com.realestates.backend.recommendation.application;

import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Service thực thi tác vụ nền tính điểm gợi ý bất động sản (Background Recommendation Job)
 * với cơ chế khóa phân tán Lease + fencing token + mốc checkpoint last_processed_at theo SDD-23.
 */
@Service
public class JobTinhDiemGoiYNenService {

    public static final String TEN_JOB = "JOB_TINH_DIEM_GOI_Y";
    public static final Duration CUA_SO_CAP_NHAT_MAC_DINH_5_PHUT = Duration.ofMinutes(5);
    public static final Duration CUA_SO_LICH_SU_MAC_DINH_30_NGAY = Duration.ofDays(30);
    public static final Duration THOI_HAN_LEASE_MAC_DINH = Duration.ofMinutes(2);
    public static final Duration CHU_KY_GIA_HAN_LEASE_MAC_DINH = Duration.ofSeconds(30);
    private static final Instant MOC_SAU_CUNG = Instant.parse("9999-12-31T23:59:59Z");
    private static final Logger log = LoggerFactory.getLogger(JobTinhDiemGoiYNenService.class);

    private final JobLeaseRepository jobLeaseRepository;
    private final LichSuXemRepository lichSuXemRepository;
    private final DiemGoiYRepository diemGoiYRepository;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private final Clock clock;
    private final String instanceId;
    private final Duration chuKyGiaHanLease;

    public record KetQuaChayJob(
            boolean thanhCong,
            int soUserDaTinh,
            int soDiemDaLuu,
            String thongDiep
    ) {
    }

    @Autowired
    public JobTinhDiemGoiYNenService(
            JobLeaseRepository jobLeaseRepository,
            LichSuXemRepository lichSuXemRepository,
            DiemGoiYRepository diemGoiYRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort
    ) {
        this(
                jobLeaseRepository,
                lichSuXemRepository,
                diemGoiYRepository,
                kiemTraTinPort,
                new ThuatToanTinhDiemGoiY(),
                Clock.systemUTC(),
                UUID.randomUUID().toString()
        );
    }

    public JobTinhDiemGoiYNenService(
            JobLeaseRepository jobLeaseRepository,
            LichSuXemRepository lichSuXemRepository,
            DiemGoiYRepository diemGoiYRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            String instanceId
    ) {
        this(
                jobLeaseRepository,
                lichSuXemRepository,
                diemGoiYRepository,
                kiemTraTinPort,
                thuatToanTinhDiem,
                clock,
                instanceId,
                CHU_KY_GIA_HAN_LEASE_MAC_DINH
        );
    }

    public JobTinhDiemGoiYNenService(
            JobLeaseRepository jobLeaseRepository,
            LichSuXemRepository lichSuXemRepository,
            DiemGoiYRepository diemGoiYRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            String instanceId,
            Duration chuKyGiaHanLease
    ) {
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository, "jobLeaseRepository không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.diemGoiYRepository = Objects.requireNonNull(diemGoiYRepository, "diemGoiYRepository không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.thuatToanTinhDiem = Objects.requireNonNull(thuatToanTinhDiem, "thuatToanTinhDiem không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.instanceId = instanceId != null ? instanceId : UUID.randomUUID().toString();
        this.chuKyGiaHanLease = (chuKyGiaHanLease != null && !chuKyGiaHanLease.isZero() && !chuKyGiaHanLease.isNegative())
                ? chuKyGiaHanLease
                : CHU_KY_GIA_HAN_LEASE_MAC_DINH;
    }

    public String getInstanceId() {
        return instanceId;
    }

    /**
     * Thực hiện một chu kỳ chạy tính điểm nền (được gọi từ Spring @Scheduled mỗi phút hoặc gọi thủ công / test).
     */
    public KetQuaChayJob chayJobTinhDiemNen(Duration cuaSoCapNhatTuongTac) {
        Instant thoiDiemBatDau = clock.instant();
        String leaseToken = null;
        ScheduledExecutorService heartbeatScheduler = null;
        ScheduledFuture<?> heartbeatFuture = null;

        try {
            // 1. Cố gắng giành lease với fencing token trong 2 phút
            Optional<String> leaseTokenOpt = jobLeaseRepository.acquireLeaseToken(
                    TEN_JOB,
                    instanceId,
                    THOI_HAN_LEASE_MAC_DINH,
                    thoiDiemBatDau
            );

            if (leaseTokenOpt.isEmpty()) {
                log.info("Tiến trình {} bỏ qua nhịp chạy vì lease đang thuộc về tiến trình khác", instanceId);
                return new KetQuaChayJob(false, 0, 0, "Lease đang được giữ bởi tiến trình khác");
            }
            final String activeToken = leaseTokenOpt.get();
            leaseToken = activeToken;

            // Gia hạn lease định kỳ theo thời gian ngay cả khi một truy vấn đọc DB bị chậm
            AtomicBoolean leaseMatTrongNen = new AtomicBoolean(false);
            long intervalMs = Math.max(1L, chuKyGiaHanLease.toMillis());
            heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "goi-y-lease-heartbeat-" + instanceId);
                t.setDaemon(true);
                return t;
            });
            heartbeatFuture = heartbeatScheduler.scheduleWithFixedDelay(() -> {
                try {
                    if (!jobLeaseRepository.renewLeaseWithToken(
                            TEN_JOB, activeToken, THOI_HAN_LEASE_MAC_DINH, clock.instant())) {
                        leaseMatTrongNen.set(true);
                    }
                } catch (Exception ex) {
                    log.warn("Lỗi khi gia hạn lease nền cho job {}: {}", TEN_JOB, ex.getMessage());
                }
            }, intervalMs, intervalMs, TimeUnit.MILLISECONDS);

            // 2. Đọc phiên bản hàng đợi trước khi chốt mốc trên (now) để mọi dấu đã đọc đều nằm trong phạm vi tính
            Map<UUID, Long> taiKhoanCanTinhTuDiem = diemGoiYRepository.findTaiKhoanCanTinhLai();
            Map<UUID, Long> taiKhoanCanTinhTuXem = lichSuXemRepository.findTaiKhoanCanTinhDiem();
            Instant now = clock.instant();

            Optional<Instant> mocXuLyCuOpt = jobLeaseRepository.findLastProcessedAt(TEN_JOB);
            Instant tuThoiDiemQuet;
            if (mocXuLyCuOpt.isPresent() && mocXuLyCuOpt.get() != null) {
                tuThoiDiemQuet = mocXuLyCuOpt.get().isAfter(now) ? now : mocXuLyCuOpt.get();
            } else {
                Duration cuaSoQuet = cuaSoCapNhatTuongTac != null ? cuaSoCapNhatTuongTac : CUA_SO_CAP_NHAT_MAC_DINH_5_PHUT;
                tuThoiDiemQuet = now.minus(cuaSoQuet);
            }

            Set<UUID> tapUserCanTinh = new LinkedHashSet<>();
            tapUserCanTinh.addAll(taiKhoanCanTinhTuDiem.keySet());
            tapUserCanTinh.addAll(taiKhoanCanTinhTuXem.keySet());
            if (mocXuLyCuOpt.isEmpty() || tapUserCanTinh.isEmpty() || cuaSoCapNhatTuongTac != null) {
                tapUserCanTinh.addAll(lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(tuThoiDiemQuet, now));
                tapUserCanTinh.addAll(diemGoiYRepository.findTaiKhoanCanTinhLaiTrongKhoang(tuThoiDiemQuet, now));
            }
            // Đưa vào tập tính lại các tài khoản có tương tác vừa rời khỏi cửa sổ 30 ngày trong khoảng checkpoint
            Instant mocHetHanTu = tuThoiDiemQuet.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
            Instant mocHetHanDen = now.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
            if (mocHetHanDen.isAfter(mocHetHanTu)) {
                tapUserCanTinh.addAll(lichSuXemRepository.findTaiKhoanCoTuongTacHetHan30Ngay(mocHetHanTu, mocHetHanDen));
            }
            List<UUID> danhSachUserId = List.copyOf(tapUserCanTinh);

            if (danhSachUserId.isEmpty()) {
                dungHeartbeat(heartbeatFuture, heartbeatScheduler);
                boolean checkpointed = !leaseMatTrongNen.get() && jobLeaseRepository.executeWithValidLease(
                        TEN_JOB,
                        activeToken,
                        clock.instant(),
                        () -> {
                            if (!jobLeaseRepository.updateLastProcessedAtWithToken(TEN_JOB, activeToken, now)) {
                                throw new IllegalStateException("Không thể cập nhật checkpoint với lease token hiện tại");
                            }
                        }
                );
                if (!checkpointed) {
                    return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease khi cập nhật checkpoint");
                }
                jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, activeToken, clock.instant());
                return new KetQuaChayJob(true, 0, 0, "Không có tương tác mới nào trong cửa sổ 5 phút");
            }

            // 3. Lấy danh sách tin công khai hợp lệ (BR-01)
            List<ThongTinTinGoiY> danhSachTin = kiemTraTinPort.layDanhSachTinCongKhaiHopLe(null, now);
            Map<UUID, ThongTinTinGoiY> mapTin = danhSachTin.stream()
                    .collect(Collectors.toMap(ThongTinTinGoiY::tinId, t -> t, (t1, t2) -> t1));

            List<DiemGoiY> tatCaDiemMoi = new ArrayList<>();

            // 4. Tính toán điểm nền độc lập GPS cho từng user trong cửa sổ trượt 30 ngày
            Instant tuThoiDiem30Ngay = now.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
            for (UUID userId : danhSachUserId) {
                if (leaseMatTrongNen.get()
                        || !jobLeaseRepository.renewLeaseWithToken(TEN_JOB, activeToken, THOI_HAN_LEASE_MAC_DINH, clock.instant())) {
                    return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease trong quá trình tính điểm");
                }
                List<LichSuXem> lichSu30Ngay = lichSuXemRepository.findByTaiKhoanIdTrongKhoang(userId, tuThoiDiem30Ngay, now);
                List<UUID> tinYeuThichIds = diemGoiYRepository.findTinYeuThichByTaiKhoanId(userId);
                List<LichSuXem> lichSuHopNhat = new ArrayList<>(lichSu30Ngay);
                for (UUID favTinId : tinYeuThichIds) {
                    if (favTinId != null) {
                        lichSuHopNhat.add(LichSuXem.taoMoi(userId, favTinId, now));
                    }
                }

                // Tra cứu thêm thông tin loại BĐS / khu vực cho các tin đã xem/yêu thích nhưng nằm ngoài tập 200 tin ứng viên
                Map<UUID, ThongTinTinGoiY> mapTinLichSu = new HashMap<>(mapTin);
                Set<UUID> thieuTinIds = new HashSet<>();
                for (LichSuXem ls : lichSuHopNhat) {
                    if (ls.tinId() != null && !mapTinLichSu.containsKey(ls.tinId())) {
                        thieuTinIds.add(ls.tinId());
                    }
                }
                if (!thieuTinIds.isEmpty()) {
                    mapTinLichSu.putAll(kiemTraTinPort.layThongTinTinTheoIds(thieuTinIds));
                }

                ThuatToanTinhDiemGoiY.DiemNhomSoThich hoSoNhom =
                        thuatToanTinhDiem.tinhDiemNhomSoThich(lichSuHopNhat, mapTinLichSu, now);

                for (ThongTinTinGoiY tin : danhSachTin) {
                    BigDecimal diem = thuatToanTinhDiem.tinhDiemNenDocLapViTri(
                            tin,
                            hoSoNhom,
                            now
                    );
                    tatCaDiemMoi.add(new DiemGoiY(userId, tin.tinId(), diem, now));
                }
            }

            // Chỉ xác nhận những dấu chờ đã được tính đầy đủ đến mốc now (không xóa dấu của dữ liệu phát sinh sau now)
            Set<UUID> taiKhoanCoDauSauMoc = new HashSet<>(
                    diemGoiYRepository.findTaiKhoanCanTinhLaiTrongKhoang(now.plusNanos(1), MOC_SAU_CUNG)
            );
            Map<UUID, Long> daTinhTuDiem = new LinkedHashMap<>();
            Map<UUID, Long> daTinhTuXem = new LinkedHashMap<>();
            for (UUID userId : danhSachUserId) {
                boolean coDuLieuChuaTinhSauMoc = taiKhoanCoDauSauMoc.contains(userId)
                        || !lichSuXemRepository.findByTaiKhoanIdTrongKhoang(userId, now.plusNanos(1), MOC_SAU_CUNG).isEmpty();
                if (coDuLieuChuaTinhSauMoc) {
                    continue;
                }
                Long verDiem = taiKhoanCanTinhTuDiem.get(userId);
                if (verDiem != null) {
                    daTinhTuDiem.put(userId, verDiem);
                }
                Long verXem = taiKhoanCanTinhTuXem.get(userId);
                if (verXem != null) {
                    daTinhTuXem.put(userId, verXem);
                }
            }

            // Dừng heartbeat trước khi khóa dòng lease để ghi, tránh tranh chấp khóa với luồng gia hạn nền
            dungHeartbeat(heartbeatFuture, heartbeatScheduler);
            if (leaseMatTrongNen.get()) {
                return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease tại bước ghi");
            }

            // 5. Khóa dòng lease, xác thực fencing token, xóa điểm lỗi thời, ghi điểm mới, xác nhận đã xử lý và tiến mốc checkpoint trong cùng giao dịch
            boolean ghiThanhCong = jobLeaseRepository.executeWithValidLease(
                    TEN_JOB,
                    activeToken,
                    clock.instant(),
                    () -> {
                        for (UUID userId : danhSachUserId) {
                            diemGoiYRepository.deleteByTaiKhoanId(userId);
                        }
                        diemGoiYRepository.saveAll(tatCaDiemMoi);
                        if (!daTinhTuDiem.isEmpty()) {
                            diemGoiYRepository.xacNhanDaTinhLai(daTinhTuDiem);
                        }
                        if (!daTinhTuXem.isEmpty()) {
                            lichSuXemRepository.xacNhanDaTinhDiem(daTinhTuXem);
                        }
                        if (!jobLeaseRepository.updateLastProcessedAtWithToken(TEN_JOB, activeToken, now)) {
                            throw new IllegalStateException("Không thể cập nhật checkpoint với lease token hiện tại");
                        }
                    }
            );
            if (!ghiThanhCong) {
                return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease tại bước ghi");
            }

            jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, activeToken, clock.instant());

            return new KetQuaChayJob(
                    true,
                    danhSachUserId.size(),
                    tatCaDiemMoi.size(),
                    "Tính toán thành công điểm nền cho " + danhSachUserId.size() + " tài khoản"
            );

        } catch (Exception ex) {
            log.error("Lỗi trong quá trình chạy job tính điểm nền", ex);
            try {
                Instant failedAt = clock.instant();
                if (leaseToken != null) {
                    jobLeaseRepository.recordFailure(TEN_JOB, leaseToken, failedAt);
                    jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, leaseToken, failedAt);
                } else {
                    jobLeaseRepository.recordAcquireFailure(TEN_JOB, instanceId, failedAt);
                }
            } catch (Exception recordEx) {
                log.warn("Không thể ghi nhận trạng thái lỗi cho job {}", TEN_JOB, recordEx);
            }
            throw ex;
        } finally {
            dungHeartbeat(heartbeatFuture, heartbeatScheduler);
        }
    }

    private static void dungHeartbeat(ScheduledFuture<?> heartbeatFuture, ScheduledExecutorService heartbeatScheduler) {
        if (heartbeatFuture != null) {
            heartbeatFuture.cancel(false);
        }
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
            try {
                heartbeatScheduler.awaitTermination(1, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Chạy chu kỳ tính điểm nền với cửa sổ cập nhật mặc định 5 phút và cửa sổ lịch sử 30 ngày.
     */
    public KetQuaChayJob chayJobTinhDiemNen() {
        return chayJobTinhDiemNen(null);
    }

    /**
     * Tự động kích hoạt job mỗi phút (60.000 ms) để cập nhật phần thay đổi dựa trên checkpoint last_processed_at.
     */
    @Scheduled(fixedDelayString = "${app.recommendation.job-interval-ms:60000}")
    public void scheduledRun() {
        try {
            chayJobTinhDiemNen();
        } catch (Exception e) {
            log.warn("Lỗi khi chạy scheduled job tính điểm nền: {}", e.getMessage());
        }
    }
}
