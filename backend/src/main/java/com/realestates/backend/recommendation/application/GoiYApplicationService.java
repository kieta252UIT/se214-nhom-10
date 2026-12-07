package com.realestates.backend.recommendation.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiYRepository;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.dto.GoiYQueryRequest;
import com.realestates.backend.recommendation.dto.GoiYResponse;
import com.realestates.backend.recommendation.dto.TinGoiYItemDto;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class GoiYApplicationService {

    public static final String NGU_CANH_C1_KHACH_KHONG_GPS = "C1_KHACH_KHONG_GPS";
    public static final String NGU_CANH_C2_KHACH_CO_GPS = "C2_KHACH_CO_GPS";
    public static final String NGU_CANH_C3_NGUOI_DUNG_KHONG_GPS = "C3_NGUOI_DUNG_KHONG_GPS";
    public static final String NGU_CANH_C4_NGUOI_DUNG_CO_GPS = "C4_NGUOI_DUNG_CO_GPS";

    private static final BigDecimal VI_DO_MIN = new BigDecimal("-90");
    private static final BigDecimal VI_DO_MAX = new BigDecimal("90");
    private static final BigDecimal KINH_DO_MIN = new BigDecimal("-180");
    private static final BigDecimal KINH_DO_MAX = new BigDecimal("180");

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final KiemTraTinChoGoiYPort kiemTraTinPort;
    private final DiemGoiYRepository diemGoiYRepository;
    private final JobLeaseRepository jobLeaseRepository;
    private final TrangThaiJobGoiYPort trangThaiJobPort;
    private final ThuatToanTinhDiemGoiY thuatToanTinhDiem;
    private final Clock clock;
    private final Random random;

    @Autowired
    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            @Autowired(required = false) JobLeaseRepository jobLeaseRepository,
            @Autowired(required = false) TrangThaiJobGoiYPort trangThaiJobPort
    ) {
        this(
                permissionAndCsrfService,
                kiemTraTinPort,
                diemGoiYRepository,
                jobLeaseRepository,
                trangThaiJobPort,
                new ThuatToanTinhDiemGoiY(),
                Clock.systemUTC(),
                new Random()
        );
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, (JobLeaseRepository) null, null);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            JobLeaseRepository jobLeaseRepository
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, jobLeaseRepository, null);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            TrangThaiJobGoiYPort trangThaiJobPort
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, null, trangThaiJobPort);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            Random random
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, null, null, thuatToanTinhDiem, clock, random);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            JobLeaseRepository jobLeaseRepository,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            Random random
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, jobLeaseRepository, null,
                thuatToanTinhDiem, clock, random);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            TrangThaiJobGoiYPort trangThaiJobPort,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            Random random
    ) {
        this(permissionAndCsrfService, kiemTraTinPort, diemGoiYRepository, null, trangThaiJobPort,
                thuatToanTinhDiem, clock, random);
    }

    public GoiYApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            KiemTraTinChoGoiYPort kiemTraTinPort,
            DiemGoiYRepository diemGoiYRepository,
            JobLeaseRepository jobLeaseRepository,
            TrangThaiJobGoiYPort trangThaiJobPort,
            ThuatToanTinhDiemGoiY thuatToanTinhDiem,
            Clock clock,
            Random random
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService, "permissionAndCsrfService không được null");
        this.kiemTraTinPort = Objects.requireNonNull(kiemTraTinPort, "kiemTraTinPort không được null");
        this.diemGoiYRepository = Objects.requireNonNull(diemGoiYRepository, "diemGoiYRepository không được null");
        this.jobLeaseRepository = jobLeaseRepository;
        this.trangThaiJobPort = trangThaiJobPort;
        this.thuatToanTinhDiem = Objects.requireNonNull(thuatToanTinhDiem, "thuatToanTinhDiem không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.random = Objects.requireNonNull(random, "random không được null");
    }

    /**
     * Nhận gợi ý bất động sản theo 4 ngữ cảnh độc lập (AC-03.1, AC-03.2, AC-03.3, BR-01, BR-06).
     */
    public GoiYResponse layGoiY(String rawSessionCookie, GoiYQueryRequest query) {
        kiemTraTieuChiHopLe(query);
        Instant now = clock.instant();

        // 1. Phân giải danh tính (Khách vs Người dùng)
        Optional<PrincipalPhienHienTai> principalOpt = permissionAndCsrfService
                .phanGiaiPrincipalTuyChonChoYeuCauCongKhai(rawSessionCookie);
        boolean laNguoiDung = principalOpt.isPresent();
        UUID taiKhoanId = principalOpt.map(PrincipalPhienHienTai::getTaiKhoanId).orElse(null);

        // 2. Phân giải vị trí áp dụng (Có GPS vs Không có GPS -> Mặc định TP.HCM)
        boolean coGps = query != null && query.viDo() != null && query.kinhDo() != null;
        ViTriToaDo toaDoApDung = coGps
                ? new ViTriToaDo(query.viDo(), query.kinhDo())
                : ViTriToaDo.TOA_DO_MAC_DINH_TPHCM;
        boolean dungViTriMacDinh = !coGps;

        // 3. Xác định mã ngữ cảnh (C1, C2, C3, C4)
        String nguCanh;
        if (!laNguoiDung) {
            nguCanh = dungViTriMacDinh ? NGU_CANH_C1_KHACH_KHONG_GPS : NGU_CANH_C2_KHACH_CO_GPS;
        } else {
            nguCanh = dungViTriMacDinh ? NGU_CANH_C3_NGUOI_DUNG_KHONG_GPS : NGU_CANH_C4_NGUOI_DUNG_CO_GPS;
        }

        // 4. Chuẩn bị tiêu chí lọc
        TieuChiGoiY tieuChi = query == null
                ? new TieuChiGoiY(null, null, null, null, null)
                : new TieuChiGoiY(query.loaiBds(), query.loaiGiaoDich(), query.giaMin(), query.giaMax(), query.khuVuc());

        // 5. Lấy toàn bộ ứng viên thỏa BR-01 kèm cờ tài trợ trong cùng một truy vấn (tránh mất/trùng tin khi gói đổi trạng thái)
        List<ThongTinTinGoiY> danhSachUngVien = kiemTraTinPort.layDanhSachUngVienBR01KemCoTaiTro(tieuChi, now);
        List<ThongTinTinGoiY> ungVienHopLe = danhSachUngVien == null
                ? List.of()
                : danhSachUngVien.stream()
                        .filter(t -> t != null && t.tinId() != null && t.hopLeCongKhaiBR01())
                        .toList();

        // BR-06: Phân loại tách biệt hai tập không giao nhau từ cùng kết quả truy vấn trước khi xếp hạng và lấy mẫu
        List<ThongTinTinGoiY> danhSachTuNhienHopLe = ungVienHopLe.stream()
                .filter(t -> !t.coGoiTaiTroHieuLuc())
                .toList();
        List<ThongTinTinGoiY> danhSachTaiTroHopLe = ungVienHopLe.stream()
                .filter(ThongTinTinGoiY::coGoiTaiTroHieuLuc)
                .toList();

        // 6. Xếp hạng danh sách gợi ý tự nhiên
        int limit = query == null ? 20 : query.getLimitOrFallback();
        List<TinGoiYItemDto> danhSachTuNhien = xepHangGoiYTuNhien(
                danhSachTuNhienHopLe,
                taiKhoanId,
                toaDoApDung,
                now,
                limit
        );

        // 7. Lấy mẫu khu vực Được tài trợ từ cùng ảnh chụp (BR-06: Ngẫu nhiên tối đa 5 tin)
        List<TinGoiYItemDto> danhSachTaiTro = chonNgauNhienKhuVucDuocTaiTro(danhSachTaiTroHopLe, toaDoApDung);

        return new GoiYResponse(
                danhSachTuNhien,
                danhSachTaiTro,
                nguCanh,
                dungViTriMacDinh,
                danhSachTuNhien.size(),
                danhSachTaiTro.size()
        );
    }

    private static void kiemTraTieuChiHopLe(GoiYQueryRequest query) {
        if (query == null) {
            return;
        }
        List<FieldErrorItem> errors = new ArrayList<>();
        if ((query.viDo() == null) != (query.kinhDo() == null)) {
            errors.add(new FieldErrorItem("viDo", "DU_LIEU_KHONG_HOP_LE", "Phải truyền đồng thời cả viDo và kinhDo."));
        }
        if (query.viDo() != null && (query.viDo().compareTo(VI_DO_MIN) < 0 || query.viDo().compareTo(VI_DO_MAX) > 0)) {
            errors.add(new FieldErrorItem("viDo", "DU_LIEU_KHONG_HOP_LE", "viDo phải nằm trong khoảng [-90, 90]."));
        }
        if (query.kinhDo() != null && (query.kinhDo().compareTo(KINH_DO_MIN) < 0 || query.kinhDo().compareTo(KINH_DO_MAX) > 0)) {
            errors.add(new FieldErrorItem("kinhDo", "DU_LIEU_KHONG_HOP_LE", "kinhDo phải nằm trong khoảng [-180, 180]."));
        }
        if (query.giaMin() != null && query.giaMin().compareTo(BigDecimal.ZERO) < 0) {
            errors.add(new FieldErrorItem("giaMin", "DU_LIEU_KHONG_HOP_LE", "giaMin không được âm."));
        }
        if (query.giaMax() != null && query.giaMax().compareTo(BigDecimal.ZERO) < 0) {
            errors.add(new FieldErrorItem("giaMax", "DU_LIEU_KHONG_HOP_LE", "giaMax không được âm."));
        }
        if (query.giaMin() != null && query.giaMax() != null && query.giaMin().compareTo(query.giaMax()) > 0) {
            errors.add(new FieldErrorItem("giaMin", "DU_LIEU_KHONG_HOP_LE", "giaMin không được lớn hơn giaMax."));
        }
        if (query.limit() != null && query.limit() <= 0) {
            errors.add(new FieldErrorItem("limit", "DU_LIEU_KHONG_HOP_LE", "limit phải lớn hơn 0."));
        }
        if (!errors.isEmpty()) {
            throw new AuthValidationException(
                    "DU_LIEU_KHONG_HOP_LE",
                    "Tham số gợi ý không hợp lệ.",
                    errors
            );
        }
    }

    private List<TinGoiYItemDto> xepHangGoiYTuNhien(
            List<ThongTinTinGoiY> danhSachTin,
            UUID taiKhoanId,
            ViTriToaDo toaDoApDung,
            Instant now,
            int limit
    ) {
        if (danhSachTin.isEmpty()) {
            return Collections.emptyList();
        }

        // Lọc BR-01 và BR-06 tại thời điểm đọc: chỉ tin da_duyet, chủ hoat_dong và không có gói tài trợ hiệu lực
        List<ThongTinTinGoiY> danhSachHopLe = danhSachTin.stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(t -> !t.coGoiTaiTroHieuLuc())
                .toList();

        if (danhSachHopLe.isEmpty()) {
            return Collections.emptyList();
        }

        // Nếu là người dùng có danh tính: kiểm tra trạng thái job và điểm nền
        if (taiKhoanId != null) {
            boolean localFallback = trangThaiJobPort != null && trangThaiJobPort.isDangKichHoatFallback();
            Instant localFailedAt = localFallback ? trangThaiJobPort.getThoiDiemLoiGanNhat() : null;
            if (jobLeaseRepository == null && localFallback) {
                return xepHangTuNhienGanTruoc(danhSachHopLe, toaDoApDung, now, limit);
            }
            Map<UUID, BigDecimal> mapDiemNenTam;
            try {
                if (jobLeaseRepository != null) {
                    String jobName = JobTinhDiemGoiYNenService.TEN_JOB;
                    Optional<Instant> checkpoint = jobLeaseRepository.findLastProcessedAt(jobName);
                    Optional<Instant> failure = jobLeaseRepository.findLastFailedAt(jobName);
                    boolean localFallbackStillActive = localFallback
                            && (checkpoint.isEmpty() || localFailedAt == null || !checkpoint.get().isAfter(localFailedAt));
                    boolean staleCheckpoint = checkpoint
                            .filter(value -> !value.isBefore(now.minus(Duration.ofMinutes(5))))
                            .isEmpty();
                    boolean jobFailedAfterLastSuccess = failure.isPresent()
                            && (checkpoint.isEmpty() || failure.get().isAfter(checkpoint.get()));
                    if (localFallbackStillActive
                            || staleCheckpoint
                            || jobFailedAfterLastSuccess
                            || jobLeaseRepository.isFallbackActive(jobName)) {
                        return xepHangTuNhienGanTruoc(danhSachHopLe, toaDoApDung, now, limit);
                    }
                }
                Set<UUID> tapTinHopLe = danhSachHopLe.stream()
                        .map(ThongTinTinGoiY::tinId)
                        .collect(Collectors.toSet());
                List<DiemGoiY> danhSachDiemLuu = diemGoiYRepository.findByTaiKhoanId(taiKhoanId).stream()
                        .filter(d -> tapTinHopLe.contains(d.tinId()))
                        .toList();
                boolean coDiemCongThucCu = danhSachDiemLuu.stream().anyMatch(d -> !d.laCongThucDocLapGps());
                if (coDiemCongThucCu) {
                    return xepHangTuNhienGanTruoc(danhSachHopLe, toaDoApDung, now, limit);
                }
                mapDiemNenTam = danhSachDiemLuu.stream()
                        .collect(Collectors.toMap(DiemGoiY::tinId, DiemGoiY::diem, (d1, d2) -> d1));
            } catch (RuntimeException khoDiemTamLoi) {
                mapDiemNenTam = Map.of();
            }
            Map<UUID, BigDecimal> mapDiemNen = mapDiemNenTam;

            if (!mapDiemNen.isEmpty()) {
                return danhSachHopLe.stream()
                        .map(tin -> {
                            BigDecimal khoangCach = tin.toaDo() != null
                                    ? tin.toaDo().tinhKhoangCachKm(toaDoApDung)
                                    : BigDecimal.valueOf(9999);
                            BigDecimal diemNen = mapDiemNen.get(tin.tinId());
                            BigDecimal diem = diemNen == null
                                    ? thuatToanTinhDiem.tinhDiemNguoiMoiHoacKhach(tin, toaDoApDung, now)
                                    : diemNen.multiply(new BigDecimal("0.70"))
                                            .add(thuatToanTinhDiem.tinhDiemViTri(tin.toaDo(), toaDoApDung)
                                                    .multiply(new BigDecimal("0.30")))
                                            .setScale(4, RoundingMode.HALF_UP);
                            return toDto(tin, khoangCach, diem, false);
                        })
                        .filter(Objects::nonNull)
                        .sorted(Comparator.comparing(TinGoiYItemDto::diemGoiY, Comparator.reverseOrder())
                                .thenComparing(TinGoiYItemDto::khoangCachKm)
                                .thenComparing(TinGoiYItemDto::ngayDang, Comparator.reverseOrder())
                                .thenComparing(TinGoiYItemDto::tinId))
                        .limit(limit)
                        .toList();
            }
        }

        // Fallback: Khách hoặc Người mới hoặc job lỗi -> "Gần trước, mới sau"
        return xepHangTuNhienGanTruoc(danhSachHopLe, toaDoApDung, now, limit);
    }

    private List<TinGoiYItemDto> xepHangTuNhienGanTruoc(
            List<ThongTinTinGoiY> danhSachTin,
            ViTriToaDo toaDoApDung,
            Instant now,
            int limit
    ) {
        return danhSachTin.stream()
                .map(tin -> {
                    BigDecimal khoangCach = tin.toaDo() != null
                            ? tin.toaDo().tinhKhoangCachKm(toaDoApDung)
                            : BigDecimal.valueOf(9999);
                    BigDecimal diem = thuatToanTinhDiem.tinhDiemNguoiMoiHoacKhach(tin, toaDoApDung, now);
                    return toDto(tin, khoangCach, diem, false);
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(TinGoiYItemDto::khoangCachKm)
                        .thenComparing(TinGoiYItemDto::ngayDang, Comparator.reverseOrder())
                        .thenComparing(TinGoiYItemDto::tinId))
                .limit(limit)
                .toList();
    }

    private List<TinGoiYItemDto> chonNgauNhienKhuVucDuocTaiTro(List<ThongTinTinGoiY> danhSachHopLe, ViTriToaDo toaDoApDung) {
        if (danhSachHopLe.isEmpty()) {
            return Collections.emptyList();
        }

        // Q16 & BR-06: Chọn ngẫu nhiên không lặp tối đa 5 tin, mọi tin có xác suất bằng nhau
        List<ThongTinTinGoiY> danhSachXaoTron = new ArrayList<>(danhSachHopLe);
        Collections.shuffle(danhSachXaoTron, random);

        return danhSachXaoTron.stream()
                .limit(5)
                .map(tin -> {
                    BigDecimal khoangCach = tin.toaDo() != null
                            ? tin.toaDo().tinhKhoangCachKm(toaDoApDung)
                            : BigDecimal.valueOf(9999);
                    return toDto(tin, khoangCach, BigDecimal.valueOf(100), true);
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private TinGoiYItemDto toDto(ThongTinTinGoiY tin, BigDecimal khoangCachKm, BigDecimal diem, boolean duocTaiTro) {
        if (tin == null || !tin.hopLeCongKhaiBR01()) {
            return null;
        }
        BigDecimal viDo = tin.toaDo() != null ? tin.toaDo().viDo() : null;
        BigDecimal kinhDo = tin.toaDo() != null ? tin.toaDo().kinhDo() : null;
        return new TinGoiYItemDto(
                tin.tinId(),
                tin.tieuDe(),
                tin.moTa(),
                tin.loaiGiaoDich(),
                tin.loaiBds(),
                tin.giaGoc(),
                tin.donViGia(),
                tin.dienTichM2(),
                tin.diaChi(),
                tin.khuVuc(),
                viDo,
                kinhDo,
                khoangCachKm,
                diem,
                tin.ngayDang(),
                tin.anhDaiDienId(),
                duocTaiTro
        );
    }
}
