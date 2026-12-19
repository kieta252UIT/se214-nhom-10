package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.ThongKeRepository;
import com.realestates.backend.admin.dto.GiamSatHeThongResponse;
import com.realestates.backend.admin.dto.PhienDoiSoatTomTatResponse;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.recommendation.domain.JobLeaseRepository;
import com.realestates.backend.wallet.domain.DoiSoatRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * UC-21 (S3-11, AC-10.3): chỉ số giám sát vận hành cho Admin, chỉ đọc. Không có nguồn đo thì trả null, không bịa số.
 * <ul>
 *   <li>{@code tyLeLoiApiPhanTram}, {@code p95TimKiemMs}, {@code p95GoiYMs}: {@link BoDoApiGanDay}, 60 phút gần nhất
 *   của instance đang trả lời. Chưa có yêu cầu nào thì tỷ lệ lỗi là 0 (0 lỗi), P95 là null.</li>
 *   <li>{@code tuoiDiemGoiYPhut}: số phút trọn từ checkpoint thành công gần nhất của job tính điểm gợi ý
 *   ({@code job_lease.last_processed_at}); job chưa chạy xong lần nào thì null.</li>
 *   <li>{@code soJobThatBai24h}: số phiên đối soát tự động 02:00 thất bại trong 24 giờ, cộng 1 nếu job tính điểm gợi ý
 *   có lần thất bại trong 24 giờ chưa được lần chạy thành công sau đó xóa ({@code job_lease.last_failed_at}).</li>
 *   <li>{@code phienDoiSoatGanNhat}: phiên đã xong mới nhất (khop_hoan_toan/co_sai_lech), chưa có thì null.</li>
 *   <li>{@code trangThaiDichVu}: {@code suy_giam} khi có job thất bại trong 24 giờ hoặc tỷ lệ lỗi từ
 *   {@link #NGUONG_LOI_PHAN_TRAM}% trên ít nhất {@link #SO_YEU_CAU_TOI_THIEU} yêu cầu; còn lại {@code hoat_dong}.</li>
 * </ul>
 */
@Service
public class GiamSatService {

    public static final String HOAT_DONG = "hoat_dong";
    public static final String SUY_GIAM = "suy_giam";
    static final double NGUONG_LOI_PHAN_TRAM = 5.0;
    static final long SO_YEU_CAU_TOI_THIEU = 20;

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final ThongKeRepository thongKeRepository;
    private final DoiSoatRepository doiSoatRepository;
    private final JobLeaseRepository jobLeaseRepository;
    private final BoDoApiGanDay boDoApi;
    private final Clock clock;

    @Autowired
    public GiamSatService(CurrentPermissionAndCsrfService permissionAndCsrfService, ThongKeRepository thongKeRepository,
                          DoiSoatRepository doiSoatRepository, JobLeaseRepository jobLeaseRepository,
                          BoDoApiGanDay boDoApi) {
        this(permissionAndCsrfService, thongKeRepository, doiSoatRepository, jobLeaseRepository, boDoApi,
                Clock.systemUTC());
    }

    public GiamSatService(CurrentPermissionAndCsrfService permissionAndCsrfService, ThongKeRepository thongKeRepository,
                          DoiSoatRepository doiSoatRepository, JobLeaseRepository jobLeaseRepository,
                          BoDoApiGanDay boDoApi, Clock clock) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.thongKeRepository = Objects.requireNonNull(thongKeRepository);
        this.doiSoatRepository = Objects.requireNonNull(doiSoatRepository);
        this.jobLeaseRepository = Objects.requireNonNull(jobLeaseRepository);
        this.boDoApi = Objects.requireNonNull(boDoApi);
        this.clock = Objects.requireNonNull(clock);
    }

    // =================================================================== GET /api/admin/monitoring/overview
    public GiamSatHeThongResponse layTongQuan(String rawSessionCookie) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.XEM_THONG_KE_VA_GIAM_SAT_QUAN_TRI, null, null);
        Instant now = clock.instant();
        Instant motNgayTruoc = now.minus(Duration.ofHours(24));

        BoDoApiGanDay.SoLieu api = boDoApi.docSoLieu();
        // So ngưỡng bằng tỷ lệ chưa làm tròn; chỉ làm tròn 2 chữ số khi trả về.
        double tyLeLoiTho = api.tongYeuCau() == 0 ? 0.0 : api.soLoi() * 100.0 / api.tongYeuCau();
        double tyLeLoi = Math.round(tyLeLoiTho * 100.0) / 100.0;

        String jobGoiY = JobTinhDiemGoiYNenService.TEN_JOB;
        Long tuoiDiem = jobLeaseRepository.findLastProcessedAt(jobGoiY)
                .map(moc -> Math.max(0L, Duration.between(moc, now).toMinutes()))
                .orElse(null);
        Optional<Instant> loiGoiY = jobLeaseRepository.findLastFailedAt(jobGoiY);
        long soJobThatBai = thongKeRepository.demJobDoiSoatThatBai(motNgayTruoc)
                + (loiGoiY.isPresent() && !loiGoiY.get().isBefore(motNgayTruoc) ? 1 : 0);

        PhienDoiSoatTomTatResponse phien = doiSoatRepository.timTrang(null, 0, 1).stream()
                .findFirst()
                .map(p -> new PhienDoiSoatTomTatResponse(p.id(), p.loaiChay(), p.tuLuc(), p.denLuc(), p.mocChot(),
                        p.trangThai(), p.trangThaiNguonCong(), p.maNguonCong(), p.laMoPhong(), p.soDongSaiLech(),
                        p.nguoiChayId(), p.taoLuc()))
                .orElse(null);

        boolean suyGiam = soJobThatBai > 0
                || (api.tongYeuCau() >= SO_YEU_CAU_TOI_THIEU && laTuNguongLoi(api.soLoi(), api.tongYeuCau()));
        return new GiamSatHeThongResponse(suyGiam ? SUY_GIAM : HOAT_DONG, tyLeLoi, api.p95TimKiemMs(), api.p95GoiYMs(),
                tuoiDiem, soJobThatBai, phien, now);
    }

    /** soLoi / tong >= NGUONG_LOI_PHAN_TRAM %, so bằng số nguyên để không lệch do làm tròn hay dấu phẩy động. */
    static boolean laTuNguongLoi(long soLoi, long tong) {
        return tong > 0 && soLoi * 100.0 >= NGUONG_LOI_PHAN_TRAM * tong;
    }
}
