package com.realestates.backend.wallet.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import com.realestates.backend.wallet.dto.ViDienTuResponse;
import com.realestates.backend.wallet.exception.TestBalanceSeedDisabledException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ViDienTuApplicationService {

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final ViDienTuRepository viDienTuRepository;
    private final GiaoDichViRepository giaoDichViRepository;
    private final Clock clock;
    private final boolean allowTestBalanceSeed;

    @Autowired
    public ViDienTuApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository,
            @Value("${app.wallet.allow-test-balance-seed:false}") boolean allowTestBalanceSeed
    ) {
        this(permissionAndCsrfService, viDienTuRepository, giaoDichViRepository, Clock.systemUTC(), allowTestBalanceSeed);
    }

    public ViDienTuApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository
    ) {
        this(permissionAndCsrfService, viDienTuRepository, giaoDichViRepository, Clock.systemUTC(), false);
    }

    public ViDienTuApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository,
            Clock clock
    ) {
        this(permissionAndCsrfService, viDienTuRepository, giaoDichViRepository, clock, true);
    }

    public ViDienTuApplicationService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            ViDienTuRepository viDienTuRepository,
            GiaoDichViRepository giaoDichViRepository,
            Clock clock,
            boolean allowTestBalanceSeed
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService, "permissionAndCsrfService không được null");
        this.viDienTuRepository = Objects.requireNonNull(viDienTuRepository, "viDienTuRepository không được null");
        this.giaoDichViRepository = Objects.requireNonNull(giaoDichViRepository, "giaoDichViRepository không được null");
        this.clock = Objects.requireNonNull(clock, "clock không được null");
        this.allowTestBalanceSeed = allowTestBalanceSeed;
    }

    public boolean isAllowTestBalanceSeed() {
        return allowTestBalanceSeed;
    }

    public ViDienTuResponse layViCuaToi(String rawSessionCookie) {
        PrincipalPhienHienTai principal = permissionAndCsrfService.kiemTraPhienVaQuyenHienTai(rawSessionCookie);
        if (principal.getVaiTro() != VaiTroTaiKhoan.NGUOI_DUNG) {
            throw new InsufficientPermissionException("Chỉ tài khoản Người dùng mới được sử dụng ví điện tử cá nhân.");
        }

        UUID taiKhoanId = principal.getTaiKhoanId();
        ViDienTu vi = viDienTuRepository.findByTaiKhoanId(taiKhoanId)
                .orElseGet(() -> viDienTuRepository.createIfAbsent(taiKhoanId));

        List<GiaoDichVi> danhSachGiaoDich = giaoDichViRepository.findByViId(vi.id());

        List<ViDienTuResponse.GiaoDichViItemDto> giaoDichDtos = danhSachGiaoDich.stream()
                .map(gd -> new ViDienTuResponse.GiaoDichViItemDto(
                        gd.id(),
                        gd.loai(),
                        gd.trangThai(),
                        gd.chieuBienDong(),
                        gd.soTien(),
                        gd.soDuSau(),
                        gd.thoiDiemGhiNhan(),
                        gd.ghiChu()
                ))
                .toList();

        return new ViDienTuResponse(
                vi.id(),
                vi.taiKhoanId(),
                vi.soDuVnd(),
                vi.capNhatLuc(),
                giaoDichDtos
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public ViDienTuResponse khoiTaoSoDuThu(String rawSessionCookie, BigDecimal soTien, String ghiChu) {
        PrincipalPhienHienTai principal = permissionAndCsrfService.kiemTraPhienVaQuyenHienTai(rawSessionCookie);
        if (principal.getVaiTro() != VaiTroTaiKhoan.NGUOI_DUNG) {
            throw new InsufficientPermissionException("Chỉ tài khoản Người dùng mới được thao tác trên ví điện tử cá nhân.");
        }
        if (!allowTestBalanceSeed) {
            throw new TestBalanceSeedDisabledException();
        }
        BigDecimal amount = soTien != null
                ? chuanHoaSoTienSeed(soTien)
                : new BigDecimal("500000");
        String note = (ghiChu != null && !ghiChu.isBlank())
                ? ghiChu
                : "Khởi tạo số dư thử nghiệm phục vụ kiểm thử Sprint 2";
        khoiTaoSoDuThuNhatQuan(principal.getTaiKhoanId(), amount, note);
        return layViCuaToi(rawSessionCookie);
    }

    @Transactional(rollbackFor = Exception.class)
    public ViDienTu khoiTaoSoDuThuNhatQuan(UUID taiKhoanId, BigDecimal soTien, String ghiChu) {
        Objects.requireNonNull(taiKhoanId, "taiKhoanId không được null");
        Objects.requireNonNull(soTien, "soTien không được null");
        BigDecimal soTienChuan = chuanHoaSoTienSeed(soTien);

        return viDienTuRepository.thucThiTrongKhoaTaiKhoan(taiKhoanId, () -> {
            Instant now = clock.instant();
            ViDienTu vi = viDienTuRepository.findByTaiKhoanIdForUpdate(taiKhoanId).orElse(null);
            if (vi == null) {
                viDienTuRepository.createIfAbsent(taiKhoanId);
                vi = viDienTuRepository.findByTaiKhoanIdForUpdate(taiKhoanId)
                        .orElseThrow(() -> new IllegalStateException("Không thể khóa ví sau khi khởi tạo."));
            }

            BigDecimal soDuTruoc = vi.soDuVnd();
            vi = vi.congTien(soTienChuan, now);
            viDienTuRepository.save(vi);

            GiaoDichVi butToan = GiaoDichVi.taoButToanCongTien(
                    vi.id(),
                    "khoi_tao_thu_nghiem",
                    soTienChuan,
                    soDuTruoc,
                    vi.soDuVnd(),
                    "SEED_INTENT_" + UUID.randomUUID(),
                    ghiChu != null ? ghiChu : "Khởi tạo số dư thử nghiệm minh bạch theo sổ giao dịch",
                    now
            );
            giaoDichViRepository.save(butToan);

            return vi;
        });
    }

    private static BigDecimal chuanHoaSoTienSeed(BigDecimal soTien) {
        if (soTien.compareTo(BigDecimal.ZERO) <= 0 || soTien.stripTrailingZeros().scale() > 0) {
            throw new AuthValidationException(
                    "DU_LIEU_KHONG_HOP_LE",
                    "Số tiền khởi tạo phải là số nguyên dương (VND).",
                    List.of(new FieldErrorItem(
                            "soTien",
                            "DU_LIEU_KHONG_HOP_LE",
                            "Số tiền khởi tạo phải là số nguyên dương (VND)."
                    ))
            );
        }
        return soTien.stripTrailingZeros().setScale(0, RoundingMode.UNNECESSARY);
    }

    public boolean kiemToanNhatQuanSoDu(UUID viId) {
        Objects.requireNonNull(viId, "viId không được null");
        ViDienTu vi = viDienTuRepository.findById(viId).orElseThrow(() -> new IllegalArgumentException("Ví không tồn tại"));
        List<GiaoDichVi> danhSach = giaoDichViRepository.findByViIdAndTrangThai(viId, "thanh_cong");

        BigDecimal tong = BigDecimal.ZERO;
        for (GiaoDichVi gd : danhSach) {
            if ("cong".equals(gd.chieuBienDong())) {
                tong = tong.add(gd.soTien());
            } else if ("tru".equals(gd.chieuBienDong())) {
                tong = tong.subtract(gd.soTien());
            }
        }
        return vi.soDuVnd().compareTo(tong) == 0;
    }
}
