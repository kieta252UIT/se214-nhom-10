package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Service thực thi tác vụ nền tính điểm gợi ý bất động sản (Background Recommendation Job)
 * với cơ chế:
 * - Chu kỳ chạy mỗi phút (Job 1 phút)
 * - Cập nhật phần thay đổi (Incremental / Delta - checkpoint bền vững last_processed_at & watermark)
 * - Khóa phân tán Lease + fencing token + gia hạn heartbeat nền (SDD-23)
 * - Retry khi gặp lỗi tạm thời (Thử lại có giới hạn)
 * - Fallback hợp lệ khi job gặp sự cố (AC-03.2 & AC-03.3 - Gần trước, mới sau).
 */
@Service
public class JobTinhDiemGoiYNenService implements TrangThaiJobGoiYPort {

    public static final String TEN_JOB = "JOB_TINH_DIEM_GOI_Y";
    public static final Duration CUA_SO_CAP_NHAT_MAC_DINH_1_PHUT = Duration.ofMinutes(1);
    public static final Duration CUA_SO_CAP_NHAT_MAC_DINH_5_PHUT = Duration.ofMinutes(5);
    public static final Duration CUA_SO_LICH_SU_MAC_DINH_30_NGAY = Duration.ofDays(30);
    public static final Duration THOI_HAN_LEASE_MAC_DINH = Duration.ofMinutes(2);
    public static final Duration CHU_KY_GIA_HAN_LEASE_MAC_DINH = Duration.ofSeconds(30);
    public static final int SO_LAN_RETRY_MAC_DINH = 3;
    public static final long THOI_GIAN_CHO_RETRY_MS_MAC_DINH = 50L;
    private static final Instant MOC_SAU_CUNG = Instant.parse("9999-12-31T23:59:59Z");
    private static final Logger log = LoggerFactory.getLogger(JobTinhDiemGoiYNenService.class);

    private final JobLeaseRepository jobLeaseRepository;
    private final LichSuXemRepository lichSuXemRepository;
    private final DiemGoiYRepository diemGoiYRepository;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private final Clock clock;
    private final String instanceId;
    private final Duration thoiHanLease;
    private final Duration chuKyGiaHanLease;
    private final int soLanRetryToiDa;
    private final long thoiGianChoRetryMs;

    // Watermark lưu thời điểm chạy thành công lần trước để chỉ quét người dùng có thay đổi
    private volatile Instant thoiDiemChayLanTruoc = null;

    // Trạng thái phục vụ cơ chế Fallback (AC-03.3)
    private volatile boolean dangKichHoatFallback = false;
    private volatile Instant thoiDiemLoiGanNhat = null;
    private volatile String thongDiepLoiGanNhat = null;

    public record KetQuaChayJob(
            boolean thanhCong,
            int soUserDaTinh,
            int soDiemDaLuu,
            String thongDiep,
            int soLanRetry,
            boolean daKichHoatFallback
    ) {
        public KetQuaChayJob(boolean thanhCong, int soUserDaTinh, int soDiemDaLuu, String thongDiep) {
            this(thanhCong, soUserDaTinh, soDiemDaLuu, thongDiep, 0, false);
        }
    }

    @Autowired
    public JobTinhDiemGoiYNenService(
            JobLeaseRepository jobLeaseRepository,
            LichSuXemRepository lichSuXemRepository,
            DiemGoiYRepository diemGoiYRepository,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            @Value("${app.recommendation.job-max-retries:3}") int soLanRetryToiDa,
            @Value("${app.recommendation.job-retry-delay-ms:50}") long thoiGianChoRetryMs
    ) {
        this(
                jobLeaseRepository,
                lichSuXemRepository,
                diemGoiYRepository,
                kiemTraTinPort,
                new ThuatToanTinhDiemGoiY(),
                Clock.systemUTC(),
                UUID.randomUUID().toString(),
                THOI_HAN_LEASE_MAC_DINH,
                soLanRetryToiDa,
                thoiGianChoRetryMs
        );
    }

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
                SO_LAN_RETRY_MAC_DINH,
                THOI_GIAN_CHO_RETRY_MS_MAC_DINH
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
                THOI_HAN_LEASE_MAC_DINH,
                CHU_KY_GIA_HAN_LEASE_MAC_DINH,
                SO_LAN_RETRY_MAC_DINH,
                0L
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
        this(
                jobLeaseRepository,
                lichSuXemRepository,
                diemGoiYRepository,
                kiemTraTinPort,
                thuatToanTinhDiem,
                clock,
                instanceId,
                THOI_HAN_LEASE_MAC_DINH,
                chuKyGiaHanLease,
                SO_LAN_RETRY_MAC_DINH,
                0L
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
            Duration thoiHanLease,
            int soLanRetryToiDa,
            long thoiGianChoRetryMs
    ) {
        this(
                jobLeaseRepository,
                lichSuXemRepository,
                diemGoiYRepository,
                kiemTraTinPort,
                thuatToanTinhDiem,
                clock,
                instanceId,
                thoiHanLease,
                CHU_KY_GIA_HAN_LEASE_MAC_DINH,
                soLanRetryToiDa,
                thoiGianChoRetryMs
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
            Duration thoiHanLease,
            Duration chuKyGiaHanLease,
            int soLanRetryToiDa,
            long thoiGianChoRetryMs
    ) {
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository, "jobLeaseRepository không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.diemGoiYRepository = Objects.requireNonNull(diemGoiYRepository, "diemGoiYRepository không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.thuatToanTinhDiem = Objects.requireNonNull(thuatToanTinhDiem, "thuatToanTinhDiem không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.instanceId = instanceId != null ? instanceId : UUID.randomUUID().toString();
        this.thoiHanLease = thoiHanLease != null ? thoiHanLease : THOI_HAN_LEASE_MAC_DINH;
        this.chuKyGiaHanLease = (chuKyGiaHanLease != null && !chuKyGiaHanLease.isZero() && !chuKyGiaHanLease.isNegative())
                ? chuKyGiaHanLease
                : CHU_KY_GIA_HAN_LEASE_MAC_DINH;
        this.soLanRetryToiDa = Math.max(1, soLanRetryToiDa);
        this.thoiGianChoRetryMs = Math.max(0, thoiGianChoRetryMs);
    }

    public String getInstanceId() {
        return instanceId;
    }

    public Instant getThoiDiemChayLanTruoc() {
        return thoiDiemChayLanTruoc;
    }

    public void setThoiDiemChayLanTruoc(Instant thoiDiemChayLanTruoc) {
        this.thoiDiemChayLanTruoc = thoiDiemChayLanTruoc;
    }

    // --- Triển khai TrangThaiJobGoiYPort cho Fallback ---

    @Override
    public boolean isDangKichHoatFallback() {
        return dangKichHoatFallback;
    }

    @Override
    public Instant getThoiDiemLoiGanNhat() {
        return thoiDiemLoiGanNhat;
    }

    @Override
    public String getThongDiepLoiGanNhat() {
        return thongDiepLoiGanNhat;
    }

    public void resetTrangThaiFallback() {
        this.dangKichHoatFallback = false;
        this.thoiDiemLoiGanNhat = null;
        this.thongDiepLoiGanNhat = null;
    }

    /**
     * Thực hiện chu kỳ chạy tính điểm nền theo yêu cầu S2-10 & SDD-23:
     * - Giành khóa phân tán Lease với fencing token và gia hạn heartbeat nền.
     * - Quét phần thay đổi dựa trên checkpoint bền vững last_processed_at, watermark và hàng đợi chờ tính.
     * - Áp dụng cơ chế Retry khi gặp lỗi tạm thời.
     * - Kích hoạt Fallback hợp lệ ("Gần trước, mới sau") khi các lần Retry thất bại.
     */
    public KetQuaChayJob chayJobTinhDiemNen(Duration cuaSoCapNhatTuongTac) {
        int soLanThuDaThucHien = 0;
        Exception loiCuoiCung = null;
        Instant thoiDiemLoiCuoiCung = null;
        boolean daGhiLoiDungChung = false;

        while (soLanThuDaThucHien < soLanRetryToiDa) {
            Instant thoiDiemBatDau = clock.instant();
            String leaseToken = null;
            ScheduledExecutorService heartbeatScheduler = null;
            ScheduledFuture<?> heartbeatFuture = null;

            try {
                // 1. Cố gắng giành lease với fencing token
                Optional<String> leaseTokenOpt = jobLeaseRepository.acquireLeaseToken(
                        TEN_JOB,
                        instanceId,
                        thoiHanLease,
                        thoiDiemBatDau
                );

                if (leaseTokenOpt.isEmpty()) {
                    log.info("Tiến trình {} bỏ qua nhịp chạy vì lease đang thuộc về tiến trình khác", instanceId);
                    return new KetQuaChayJob(false, 0, 0, "Lease đang được giữ bởi tiến trình khác", soLanThuDaThucHien, false);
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
                                TEN_JOB, activeToken, thoiHanLease, clock.instant())) {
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
                } else if (cuaSoCapNhatTuongTac != null) {
                    tuThoiDiemQuet = now.minus(cuaSoCapNhatTuongTac);
                } else if (thoiDiemChayLanTruoc != null) {
                    tuThoiDiemQuet = thoiDiemChayLanTruoc.isAfter(now) ? now : thoiDiemChayLanTruoc;
                } else {
                    tuThoiDiemQuet = now.minus(CUA_SO_CAP_NHAT_MAC_DINH_5_PHUT);
                }

                Set<UUID> tapUserCanTinh = new LinkedHashSet<>();
                tapUserCanTinh.addAll(taiKhoanCanTinhTuDiem.keySet());
                tapUserCanTinh.addAll(taiKhoanCanTinhTuXem.keySet());
                if ((mocXuLyCuOpt.isEmpty() && thoiDiemChayLanTruoc == null)
                        || tapUserCanTinh.isEmpty()
                        || cuaSoCapNhatTuongTac != null) {
                    tapUserCanTinh.addAll(lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(tuThoiDiemQuet, now));
                    tapUserCanTinh.addAll(diemGoiYRepository.findTaiKhoanCanTinhLaiTrongKhoang(tuThoiDiemQuet, now));
                }
                // Đưa vào tập tính lại các tài khoản có tương tác vừa rời khỏi cửa sổ 30 ngày trong khoảng checkpoint
                Instant mocHetHanTu = tuThoiDiemQuet.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
                Instant mocHetHanDen = now.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
                if (mocHetHanDen.isAfter(mocHetHanTu)) {
                    tapUserCanTinh.addAll(lichSuXemRepository.findTaiKhoanCoTuongTacHetHan30Ngay(mocHetHanTu, mocHetHanDen));
                }
                // Cùng thứ tự khóa cho điểm và hai LinkedHashMap xác nhận hàng đợi khi các worker chạy chồng.
                List<UUID> danhSachUserId = MaTranQuyenSprint2.sapXepThuTuKhoaUuid(tapUserCanTinh);

                if (danhSachUserId.isEmpty()) {
                    boolean checkpointed = !leaseMatTrongNen.get() && jobLeaseRepository.executeWithValidLeaseChecked(
                            TEN_JOB,
                            activeToken,
                            clock.instant(),
                            () -> chotCheckpoint(activeToken, now, leaseMatTrongNen)
                    );
                    dungHeartbeat(heartbeatFuture, heartbeatScheduler);
                    if (!checkpointed) {
                        return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease khi cập nhật checkpoint", soLanThuDaThucHien, false);
                    }
                    thoiDiemChayLanTruoc = now;
                    resetTrangThaiFallback();
                    nhaLeaseAnToan(activeToken);
                    return new KetQuaChayJob(true, 0, 0, "Không có tương tác mới nào trong cửa sổ đã quét", soLanThuDaThucHien, false);
                }

                // 3. Lấy danh sách tin công khai hợp lệ (BR-01)
                List<ThongTinTinGoiY> danhSachTin = kiemTraTinPort.layDanhSachTinCongKhaiHopLe(null, now);
                Map<UUID, ThongTinTinGoiY> mapTin = danhSachTin.stream()
                        .collect(Collectors.toMap(ThongTinTinGoiY::tinId, t -> t, (t1, t2) -> t1));

                Map<UUID, ThuatToanTinhDiemGoiY.DiemNhomSoThich> hoSoTheoTaiKhoan = new LinkedHashMap<>();

                // 4. Tính toán điểm nền độc lập GPS cho từng user trong cửa sổ trượt 30 ngày
                Instant tuThoiDiem30Ngay = now.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
                for (UUID userId : danhSachUserId) {
                    if (leaseMatTrongNen.get()) {
                        return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease trong quá trình tính điểm", soLanThuDaThucHien, false);
                    }
                    List<LichSuXem> lichSu30Ngay = lichSuXemRepository.findByTaiKhoanIdTrongKhoang(userId, tuThoiDiem30Ngay, now);
                    List<UUID> tinYeuThichIds = diemGoiYRepository.findTinYeuThichByTaiKhoanId(userId);
                    List<LichSuXem> lichSuHopNhat = new ArrayList<>(lichSu30Ngay);
                    for (UUID favTinId : tinYeuThichIds) {
                        if (favTinId != null) {
                            lichSuHopNhat.add(LichSuXem.taoMoi(userId, favTinId, now));
                        }
                    }

                    // Chỉ sao chép bản đồ khi lịch sử chứa tin ngoài tập công khai.
                    Map<UUID, ThongTinTinGoiY> mapTinLichSu = mapTin;
                    Set<UUID> thieuTinIds = new HashSet<>();
                    for (LichSuXem ls : lichSuHopNhat) {
                        if (ls.tinId() != null && !mapTinLichSu.containsKey(ls.tinId())) {
                            thieuTinIds.add(ls.tinId());
                        }
                    }
                    if (!thieuTinIds.isEmpty()) {
                        mapTinLichSu = new HashMap<>(mapTin);
                        mapTinLichSu.putAll(kiemTraTinPort.layThongTinTinTheoIds(thieuTinIds));
                    }

                    hoSoTheoTaiKhoan.put(userId, thuatToanTinhDiem.tinhDiemNhomSoThich(lichSuHopNhat, mapTinLichSu, now));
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

                if (leaseMatTrongNen.get()) {
                    return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease tại bước ghi", soLanThuDaThucHien, false);
                }

                // 5. Giữ heartbeat đến khi giao dịch hoàn tất. Chỉ giữ điểm mới của một tài khoản trong bộ nhớ.
                boolean ghiThanhCong = jobLeaseRepository.executeWithRenewableLease(
                        TEN_JOB, activeToken, clock,
                        () -> {
                            for (UUID userId : danhSachUserId) {
                                if (leaseMatTrongNen.get()) {
                                    return false;
                                }
                                var hoSo = hoSoTheoTaiKhoan.get(userId);
                                List<DiemGoiY> diemMoi = new ArrayList<>(danhSachTin.size());
                                for (ThongTinTinGoiY tin : danhSachTin) {
                                    BigDecimal diem = thuatToanTinhDiem.tinhDiemNenDocLapViTri(tin, hoSo, now);
                                    diemMoi.add(new DiemGoiY(userId, tin.tinId(), diem, now));
                                }
                                diemGoiYRepository.deleteByTaiKhoanId(userId);
                                diemGoiYRepository.saveAll(diemMoi);
                            }
                            if (!daTinhTuDiem.isEmpty()) {
                                diemGoiYRepository.xacNhanDaTinhLai(daTinhTuDiem);
                            }
                            if (!daTinhTuXem.isEmpty()) {
                                lichSuXemRepository.xacNhanDaTinhDiem(daTinhTuXem);
                            }
                            return !leaseMatTrongNen.get();
                        },
                        () -> chotCheckpoint(activeToken, now, leaseMatTrongNen)
                );
                dungHeartbeat(heartbeatFuture, heartbeatScheduler);
                if (!ghiThanhCong) {
                    return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease tại bước ghi", soLanThuDaThucHien, false);
                }

                thoiDiemChayLanTruoc = now;
                resetTrangThaiFallback();
                nhaLeaseAnToan(activeToken);

                return new KetQuaChayJob(
                        true,
                        danhSachUserId.size(),
                        danhSachUserId.size() * danhSachTin.size(),
                        "Tính toán thành công điểm nền cho " + danhSachUserId.size() + " tài khoản",
                        soLanThuDaThucHien,
                        false
                );

            } catch (Exception ex) {
                Instant failedAt = clock.instant();
                soLanThuDaThucHien++;
                loiCuoiCung = ex;
                thoiDiemLoiCuoiCung = failedAt;
                dungHeartbeat(heartbeatFuture, heartbeatScheduler);
                boolean hetLuotThu = soLanThuDaThucHien >= soLanRetryToiDa;
                log.warn("Tiến trình {} chạy job thất bại lần {}/{}: {}",
                        instanceId, soLanThuDaThucHien, soLanRetryToiDa, ex.getMessage());

                try {
                    if (leaseToken != null) {
                        if (hetLuotThu) {
                            jobLeaseRepository.recordFailure(TEN_JOB, leaseToken, failedAt);
                            daGhiLoiDungChung = true;
                        }
                        jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, leaseToken, failedAt);
                    } else if (hetLuotThu) {
                        jobLeaseRepository.recordAcquireFailure(TEN_JOB, instanceId, failedAt);
                        daGhiLoiDungChung = true;
                    }
                } catch (Exception recordEx) {
                    log.warn("Không thể ghi nhận trạng thái lỗi hoặc nhả lease cho job {}", TEN_JOB, recordEx);
                }

                if (!hetLuotThu && thoiGianChoRetryMs > 0) {
                    try {
                        Thread.sleep(thoiGianChoRetryMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            } finally {
                dungHeartbeat(heartbeatFuture, heartbeatScheduler);
            }
        }

        // Khi tất cả các lần Retry đều thất bại -> Kích hoạt cơ chế Fallback (AC-03.3)
        Instant failedAtFinal = thoiDiemLoiCuoiCung != null ? thoiDiemLoiCuoiCung : clock.instant();
        if (!daGhiLoiDungChung) {
            try {
                jobLeaseRepository.recordAcquireFailure(TEN_JOB, instanceId, failedAtFinal);
            } catch (Exception recordEx) {
                log.warn("Không thể ghi nhận trạng thái lỗi cuối cho job {}", TEN_JOB, recordEx);
            }
        }
        this.dangKichHoatFallback = true;
        this.thoiDiemLoiGanNhat = failedAtFinal;
        this.thongDiepLoiGanNhat = loiCuoiCung != null ? loiCuoiCung.getMessage() : "Lỗi không xác định";
        log.error("Job tính điểm nền thất bại sau {} lần thử, kích hoạt Fallback: {}",
                soLanThuDaThucHien, thongDiepLoiGanNhat);

        return new KetQuaChayJob(
                false,
                0,
                0,
                "Job thất bại sau " + soLanThuDaThucHien + " lần thử: " + thongDiepLoiGanNhat,
                soLanThuDaThucHien,
                true
        );
    }

    private boolean chotCheckpoint(String token, Instant mocQuet, AtomicBoolean leaseMatTrongNen) {
        // Đọc lại giờ sau khi khóa dòng lease. Mốc quét có thể sớm hơn nhiều so với lúc ghi xong.
        return !leaseMatTrongNen.get()
                && jobLeaseRepository.renewLeaseWithToken(TEN_JOB, token, thoiHanLease, clock.instant())
                && jobLeaseRepository.updateLastProcessedAtWithToken(TEN_JOB, token, mocQuet);
    }

    private void nhaLeaseAnToan(String activeToken) {
        try {
            jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, activeToken, clock.instant());
        } catch (Exception ex) {
            log.warn("Đã lưu thành công điểm và checkpoint nhưng lỗi khi nhả lease {} (TTL sẽ tự giải phóng): {}",
                    TEN_JOB, ex.getMessage());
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
     * Chạy job mỗi phút (Job 1 phút - Task S2-10).
     * Mặc định quét cửa sổ 1 phút hoặc delta từ lần chạy trước.
     */
    public KetQuaChayJob chayJobMoiPhut() {
        return chayJobTinhDiemNen(CUA_SO_CAP_NHAT_MAC_DINH_1_PHUT);
    }

    /**
     * Chạy job cập nhật phần thay đổi dựa theo watermark/checkpoint của lần chạy trước.
     */
    public KetQuaChayJob chayJobCapNhatPhanThayDoi() {
        return chayJobTinhDiemNen(null);
    }

    /**
     * Chạy chu kỳ tính điểm nền mặc định (cập nhật phần thay đổi dựa trên checkpoint last_processed_at).
     */
    public KetQuaChayJob chayJobTinhDiemNen() {
        return chayJobTinhDiemNen(null);
    }

    /**
     * Tự động kích hoạt job theo lịch định kỳ mỗi phút
     * (mặc định 1 phút = 60.000 ms theo Task S2-10 và kiến trúc SDD-23).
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
