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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Service thực thi tác vụ nền tính điểm gợi ý bất động sản (Background Recommendation Job)
 * với cơ chế khóa phân tán Lease chống đụng độ khi chạy đa tiến trình theo kiến trúc SDD-23.
 */
@Service
public class JobTinhDiemGoiYNenService {

    public static final String TEN_JOB = "JOB_TINH_DIEM_GOI_Y";
    private static final Logger log = LoggerFactory.getLogger(JobTinhDiemGoiYNenService.class);

    private final JobLeaseRepository jobLeaseRepository;
    private final LichSuXemRepository lichSuXemRepository;
    private final DiemGoiYRepository diemGoiYRepository;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private final Clock clock;
    private final String instanceId;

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
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository, "jobLeaseRepository không được null");
        this.lichSuXemRepository = Objects.requireNonNull(lichSuXemRepository, "lichSuXemRepository không được null");
        this.diemGoiYRepository = Objects.requireNonNull(diemGoiYRepository, "diemGoiYRepository không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.thuatToanTinhDiem = Objects.requireNonNull(thuatToanTinhDiem, "thuatToanTinhDiem không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.instanceId = instanceId != null ? instanceId : UUID.randomUUID().toString();
    }

    public String getInstanceId() {
        return instanceId;
    }

    /**
     * Thực hiện một chu kỳ chạy tính điểm nền (được gọi từ Spring @Scheduled hoặc gọi thủ công / test).
     */
    public KetQuaChayJob chayJobTinhDiemNen(Duration cuaSoCapNhatTuongTac) {
        Instant now = clock.instant();
        String leaseToken = null;

        try {
            // 1. Cố gắng giành lease trong 2 phút
            Optional<String> leaseTokenOpt = jobLeaseRepository.acquireLeaseToken(
                    TEN_JOB,
                    instanceId,
                    Duration.ofMinutes(2),
                    now
            );

            if (leaseTokenOpt.isEmpty()) {
                log.info("Tiến trình {} bỏ qua nhịp chạy vì lease đang thuộc về tiến trình khác", instanceId);
                return new KetQuaChayJob(false, 0, 0, "Lease đang được giữ bởi tiến trình khác");
            }
            final String activeToken = leaseTokenOpt.get();
            leaseToken = activeToken;

            // 2. Mốc quét: Lưu mốc xử lý thành công và tiếp tục từ mốc đó
            // Tránh bỏ sót tương tác xảy ra trong lúc job đang chạy hoặc thời gian chờ fixedDelay
            Instant mocQuetHienTai = now;
            Optional<Instant> mocXuLyCuOpt = jobLeaseRepository.findLastProcessedAt(TEN_JOB);
            Instant tuThoiDiem;
            if (mocXuLyCuOpt.isPresent() && mocXuLyCuOpt.get() != null) {
                tuThoiDiem = mocXuLyCuOpt.get();
                if (tuThoiDiem.isAfter(mocQuetHienTai)) {
                    tuThoiDiem = mocQuetHienTai;
                }
            } else {
                tuThoiDiem = mocQuetHienTai.minus(cuaSoCapNhatTuongTac != null ? cuaSoCapNhatTuongTac : Duration.ofMinutes(5));
            }

            Map<UUID, Long> taiKhoanCanTinh = lichSuXemRepository.findTaiKhoanCanTinhDiem();
            Set<UUID> tapUserId = new LinkedHashSet<>(taiKhoanCanTinh.keySet());
            if (mocXuLyCuOpt.isEmpty() || taiKhoanCanTinh.isEmpty()) {
                tapUserId.addAll(lichSuXemRepository.findTaiKhoanCoTuongTacTrongKhoang(tuThoiDiem, mocQuetHienTai));
            }
            List<UUID> danhSachUserId = List.copyOf(tapUserId);

            if (danhSachUserId.isEmpty()) {
                boolean checkpointed = jobLeaseRepository.executeWithValidLease(TEN_JOB, activeToken, clock.instant(),
                        () -> jobLeaseRepository.updateLastProcessedAtWithToken(TEN_JOB, activeToken, mocQuetHienTai));
                if (checkpointed) {
                    jobLeaseRepository.releaseLeaseWithToken(TEN_JOB, activeToken, clock.instant());
                } else {
                    return new KetQuaChayJob(false, 0, 0, "Mất quyền giữ lease khi cập nhật checkpoint");
                }
                return new KetQuaChayJob(true, 0, 0, "Không có tương tác mới nào trong khoảng thời gian xử lý");
            }

            // 3. Lấy danh sách tin công khai hợp lệ (BR-01)
            List<ThongTinTinGoiY> danhSachTin = kiemTraTinPort.layDanhSachTinCongKhaiHopLe(null, mocQuetHienTai);
            Map<UUID, ThongTinTinGoiY> mapTin = danhSachTin.stream()
                    .collect(Collectors.toMap(ThongTinTinGoiY::tinId, t -> t, (t1, t2) -> t1));

            List<DiemGoiY> tatCaDiemMoi = new ArrayList<>();

            // 4. Tính toán điểm cho từng user và kiểm quyền giữ lease ngay tại bước ghi
            for (UUID userId : danhSachUserId) {
                List<LichSuXem> lichSu = lichSuXemRepository.findByTaiKhoanId(userId);
                List<DiemGoiY> danhSachDiemMoi = new ArrayList<>();

                for (ThongTinTinGoiY tin : danhSachTin) {
                    BigDecimal diem = thuatToanTinhDiem.tinhDiemNenLichSu(
                            tin,
                            lichSu,
                            mapTin,
                            mocQuetHienTai
                    );
                    danhSachDiemMoi.add(new DiemGoiY(userId, tin.tinId(), diem, mocQuetHienTai));
                }

                tatCaDiemMoi.addAll(danhSachDiemMoi);
            }

            Map<UUID, Long> taiKhoanDaTinh = new LinkedHashMap<>();
            for (UUID userId : danhSachUserId) {
                Long version = taiKhoanCanTinh.get(userId);
                if (version != null) {
                    taiKhoanDaTinh.put(userId, version);
                }
            }

            // Khóa dòng lease, xác thực fencing token, ghi điểm, xác nhận đã xử lý và checkpoint trong cùng giao dịch.
            boolean ghiThanhCong = jobLeaseRepository.executeWithValidLease(
                    TEN_JOB,
                    activeToken,
                    clock.instant(),
                    () -> {
                        diemGoiYRepository.saveAll(tatCaDiemMoi);
                        if (!taiKhoanDaTinh.isEmpty()) {
                            lichSuXemRepository.xacNhanDaTinhDiem(taiKhoanDaTinh);
                        }
                        if (!jobLeaseRepository.updateLastProcessedAtWithToken(TEN_JOB, activeToken, mocQuetHienTai)) {
                            throw new IllegalStateException("Không thể cập nhật checkpoint với lease token hiện tại");
                        }
                    }
            );
            if (!ghiThanhCong) {
                log.warn("Tiến trình {} mất lease trước khi ghi điểm", instanceId);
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
        }
    }

    /**
     * Tự động kích hoạt job theo lịch định kỳ (mặc định 5 phút = 300.000 ms theo Q28 & SDD-23).
     */
    @Scheduled(fixedDelayString = "${app.recommendation.job-interval-ms:300000}")
    public void scheduledRun() {
        try {
            chayJobTinhDiemNen(Duration.ofMinutes(5));
        } catch (Exception e) {
            log.warn("Lỗi khi chạy scheduled job tính điểm nền: {}", e.getMessage());
        }
    }
}
