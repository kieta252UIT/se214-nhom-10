package com.realestates.backend.recommendation.application;

import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.recommendation.domain.LichSuXem;
import com.realestates.backend.recommendation.domain.LichSuXemRepository;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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
 * - Cập nhật phần thay đổi (Incremental / Delta - Chỉ tính người có thay đổi)
 * - Khóa phân tán Lease (SDD-23 - CAS update, kiểm hai tiến trình chống đụng độ)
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
    public static final int SO_LAN_RETRY_MAC_DINH = 3;
    public static final long THOI_GIAN_CHO_RETRY_MS_MAC_DINH = 50L;

    private static final Logger log = LoggerFactory.getLogger(JobTinhDiemGoiYNenService.class);

    private final JobLeaseRepository jobLeaseRepository;
    private final LichSuXemRepository lichSuXemRepository;
    private final DiemGoiYRepository diemGoiYRepository;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private final Clock clock;
    private final String instanceId;
    private final Duration thoiHanLease;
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
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository, "jobLeaseRepository không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.diemGoiYRepository = Objects.requireNonNull(diemGoiYRepository, "diemGoiYRepository không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.thuatToanTinhDiem = Objects.requireNonNull(thuatToanTinhDiem, "thuatToanTinhDiem không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.instanceId = instanceId != null ? instanceId : UUID.randomUUID().toString();
        this.thoiHanLease = thoiHanLease != null ? thoiHanLease : THOI_HAN_LEASE_MAC_DINH;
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
     * Thực hiện chu kỳ chạy tính điểm nền theo yêu cầu S2-10:
     * - Giành khóa phân tán Lease (SDD-23).
     * - Chỉ quét và tính toán điểm cho người dùng CÓ THAY ĐỔI tương tác.
     * - Áp dụng cơ chế Retry khi gặp lỗi tạm thời.
     * - Kích hoạt Fallback hợp lệ ("Gần trước, mới sau") khi các lần Retry thất bại.
     */
    public KetQuaChayJob chayJobTinhDiemNen(Duration cuaSoCapNhatTuongTac) {
        Instant now = clock.instant();

        // 1. Giành quyền sở hữu Distributed Lease
        boolean daGianhLease = jobLeaseRepository.acquireOrRenewLease(
                TEN_JOB,
                instanceId,
                thoiHanLease,
                now
        );

        if (!daGianhLease) {
            log.info("Tiến trình {} bỏ qua nhịp chạy vì lease đang thuộc về tiến trình khác", instanceId);
            return new KetQuaChayJob(false, 0, 0, "Lease đang được giữ bởi tiến trình khác", 0, false);
        }

        // 2. Xác định phạm vi quét thay đổi (Incremental / Delta update - "Chỉ tính người có thay đổi")
        Instant tuThoiDiemQuet;
        if (cuaSoCapNhatTuongTac != null) {
            tuThoiDiemQuet = now.minus(cuaSoCapNhatTuongTac);
        } else if (thoiDiemChayLanTruoc != null) {
            tuThoiDiemQuet = thoiDiemChayLanTruoc;
        } else {
            tuThoiDiemQuet = now.minus(CUA_SO_CAP_NHAT_MAC_DINH_1_PHUT);
        }

        // 3. Thực thi nghiệp vụ với cơ chế Retry
        int soLanThuDaThucHien = 0;
        Exception loiCuoiCung = null;

        while (soLanThuDaThucHien < soLanRetryToiDa) {
            try {
                // a. Chỉ lấy danh sách tài khoản CÓ THAY ĐỔI tương tác trong khoảng thời gian
                List<UUID> danhSachUserId = lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(tuThoiDiemQuet, now);

                if (danhSachUserId.isEmpty()) {
                    thoiDiemChayLanTruoc = now;
                    dangKichHoatFallback = false;
                    thoiDiemLoiGanNhat = null;
                    thongDiepLoiGanNhat = null;
                    jobLeaseRepository.releaseLease(TEN_JOB, instanceId, now);
                    return new KetQuaChayJob(
                            true,
                            0,
                            0,
                            "Không có tương tác mới nào trong cửa sổ đã quét",
                            soLanThuDaThucHien,
                            false
                    );
                }

                // b. Lấy danh sách tin công khai hợp lệ theo BR-01
                List<ThongTinTinGoiY> danhSachTin = kiemTraTinPort.layDanhSachTinCongKhaiHopLe(null, now);
                Map<UUID, ThongTinTinGoiY> mapTin = danhSachTin.stream()
                        .collect(Collectors.toMap(ThongTinTinGoiY::tinId, t -> t, (t1, t2) -> t1));

                int tongDiemDaLuu = 0;

                // c. Tính toán điểm trong cửa sổ 30 ngày chỉ cho người dùng có thay đổi
                Instant tuThoiDiem30Ngay = now.minus(CUA_SO_LICH_SU_MAC_DINH_30_NGAY);
                for (UUID userId : danhSachUserId) {
                    List<LichSuXem> lichSu30Ngay = lichSuXemRepository.findByTaiKhoanIdTrongKhoang(userId, tuThoiDiem30Ngay, now);
                    List<DiemGoiY> danhSachDiemMoi = new ArrayList<>();

                    for (ThongTinTinGoiY tin : danhSachTin) {
                        BigDecimal diem = thuatToanTinhDiem.tinhDiemTongHop(
                                tin,
                                ViTriToaDo.TOA_DO_MAC_DINH_TPHCM,
                                lichSu30Ngay,
                                mapTin,
                                now
                        );
                        danhSachDiemMoi.add(new DiemGoiY(userId, tin.tinId(), diem, now));
                    }

                    diemGoiYRepository.saveAll(danhSachDiemMoi);
                    tongDiemDaLuu += danhSachDiemMoi.size();
                }

                // d. Hoàn thành thành công chu kỳ: giải phóng lease, xóa cờ fallback, cập nhật watermark
                thoiDiemChayLanTruoc = now;
                dangKichHoatFallback = false;
                thoiDiemLoiGanNhat = null;
                thongDiepLoiGanNhat = null;
                jobLeaseRepository.releaseLease(TEN_JOB, instanceId, now);

                return new KetQuaChayJob(
                        true,
                        danhSachUserId.size(),
                        tongDiemDaLuu,
                        "Tính toán thành công điểm nền cho " + danhSachUserId.size() + " tài khoản có thay đổi",
                        soLanThuDaThucHien,
                        false
                );

            } catch (Exception ex) {
                soLanThuDaThucHien++;
                loiCuoiCung = ex;
                log.warn("Tiến trình {} chạy job thất bại lần {}/{}: {}",
                        instanceId, soLanThuDaThucHien, soLanRetryToiDa, ex.getMessage());

                if (soLanThuDaThucHien < soLanRetryToiDa && thoiGianChoRetryMs > 0) {
                    try {
                        Thread.sleep(thoiGianChoRetryMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        // 4. Khi tất cả các lần Retry đều thất bại -> Kích hoạt cơ chế Fallback (AC-03.3)
        this.dangKichHoatFallback = true;
        this.thoiDiemLoiGanNhat = now;
        this.thongDiepLoiGanNhat = loiCuoiCung != null ? loiCuoiCung.getMessage() : "Lỗi không xác định";
        log.error("Job tính điểm nền thất bại sau {} lần thử, kích hoạt Fallback: {}",
                soLanThuDaThucHien, thongDiepLoiGanNhat);

        // Luôn giải phóng lease để không giữ khóa khi lỗi
        jobLeaseRepository.releaseLease(TEN_JOB, instanceId, now);

        return new KetQuaChayJob(
                false,
                0,
                0,
                "Job thất bại sau " + soLanThuDaThucHien + " lần thử: " + thongDiepLoiGanNhat,
                soLanThuDaThucHien,
                true
        );
    }

    /**
     * Chạy job mỗi phút (Job 1 phút - Task S2-10).
     * Mặc định quét cửa sổ 1 phút hoặc delta từ lần chạy trước.
     */
    public KetQuaChayJob chayJobMoiPhut() {
        return chayJobTinhDiemNen(CUA_SO_CAP_NHAT_MAC_DINH_1_PHUT);
    }

    /**
     * Chạy job cập nhật phần thay đổi dựa theo watermark của lần chạy trước.
     */
    public KetQuaChayJob chayJobCapNhatPhanThayDoi() {
        return chayJobTinhDiemNen(null);
    }

    /**
     * Chạy chu kỳ tính điểm nền mặc định (chu kỳ 1 phút theo Task S2-10).
     */
    public KetQuaChayJob chayJobTinhDiemNen() {
        return chayJobMoiPhut();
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
