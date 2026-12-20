package com.realestates.backend.report.infrastructure;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.SuKienViPhamRow;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaRow;
import com.realestates.backend.admin.infrastructure.InMemoryQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.listing.domain.AnhTinTruyCap;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.domain.NoiDungTinDauVao;
import com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository.PhienBanLuuTru;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository.TinLuuTru;
import com.realestates.backend.moderation.dto.AnhHienThi;
import com.realestates.backend.moderation.dto.GiaQuyDoiHienThi;
import com.realestates.backend.moderation.dto.PhienBanNoiDung;
import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository;
import com.realestates.backend.report.domain.KiemTraQuyetDinhBaoCao;
import com.realestates.backend.report.dto.AnhBangChungHienThi;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TomTatBaoCaoChoKdvResponse;
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository.AnhBangChungLuuTru;
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository.AuditBaoCaoLuuTru;
import com.realestates.backend.report.infrastructure.InMemoryBaoCaoViPhamRepository.BaoCaoLuuTru;
import com.realestates.backend.wallet.domain.GoiDayTin;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

/**
 * Kho đọc và xử lý báo cáo vi phạm cho KDV ở chế độ {@code in-memory}, dùng chung dữ liệu với
 * {@link InMemoryBaoCaoViPhamRepository} và {@link InMemoryTinDangRepository}.
 */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryKiemDuyetBaoCaoRepository implements KiemDuyetBaoCaoRepository {

    private static final String TRANG_THAI_CHO_XU_LY = "cho_xu_ly";
    private static final String TRANG_THAI_DA_DONG = InMemoryBaoCaoViPhamRepository.TRANG_THAI_DA_DONG;
    private static final String LY_DO_DONG_TIN_DA_XOA = InMemoryBaoCaoViPhamRepository.LY_DO_DONG_TIN_DA_XOA;
    private static final String TRANG_THAI_TIN_DA_XOA = "da_xoa";
    private static final String TRANG_THAI_TIN_BI_GO = "bi_go_vi_pham";

    private record SuKienViPhamLuuTru(UUID id, UUID tinId, UUID chuTinId, UUID phienBanKetLuanId, Instant thoiDiem) {
    }

    private final InMemoryBaoCaoViPhamRepository baoCaoViPhamRepository;
    private final InMemoryTinDangRepository tinDangRepository;
    private final InMemoryAnhTinRepository anhTinRepository;
    private final InMemoryGoiDayTinRepository goiDayTinRepository;
    private final TaiKhoanRepository taiKhoanRepository;
    private final InMemoryQuanTriTaiKhoanRepository quanTriTaiKhoanRepository;

    private final ConcurrentMap<String, KetQuaYeuCauXuLyBaoCao> yeuCauXuLyTheoKhoa = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, SuKienViPhamLuuTru> suKienViPhamTheoTinId = new ConcurrentHashMap<>();

    @Autowired
    public InMemoryKiemDuyetBaoCaoRepository(
            InMemoryBaoCaoViPhamRepository baoCaoViPhamRepository,
            InMemoryTinDangRepository tinDangRepository,
            InMemoryAnhTinRepository anhTinRepository,
            ObjectProvider<InMemoryGoiDayTinRepository> goiDayTinRepositoryProvider,
            ObjectProvider<TaiKhoanRepository> taiKhoanRepositoryProvider,
            ObjectProvider<InMemoryQuanTriTaiKhoanRepository> quanTriTaiKhoanRepositoryProvider
    ) {
        this(
                baoCaoViPhamRepository,
                tinDangRepository,
                anhTinRepository,
                goiDayTinRepositoryProvider != null ? goiDayTinRepositoryProvider.getIfAvailable() : null,
                taiKhoanRepositoryProvider != null ? taiKhoanRepositoryProvider.getIfAvailable() : null,
                quanTriTaiKhoanRepositoryProvider != null ? quanTriTaiKhoanRepositoryProvider.getIfAvailable() : null
        );
    }

    public InMemoryKiemDuyetBaoCaoRepository(
            InMemoryBaoCaoViPhamRepository baoCaoViPhamRepository,
            InMemoryTinDangRepository tinDangRepository,
            InMemoryAnhTinRepository anhTinRepository,
            InMemoryGoiDayTinRepository goiDayTinRepository
    ) {
        this(baoCaoViPhamRepository, tinDangRepository, anhTinRepository, goiDayTinRepository, null, null);
    }

    public InMemoryKiemDuyetBaoCaoRepository(
            InMemoryBaoCaoViPhamRepository baoCaoViPhamRepository,
            InMemoryTinDangRepository tinDangRepository,
            InMemoryAnhTinRepository anhTinRepository,
            InMemoryGoiDayTinRepository goiDayTinRepository,
            TaiKhoanRepository taiKhoanRepository
    ) {
        this(baoCaoViPhamRepository, tinDangRepository, anhTinRepository, goiDayTinRepository, taiKhoanRepository, null);
    }

    public InMemoryKiemDuyetBaoCaoRepository(
            InMemoryBaoCaoViPhamRepository baoCaoViPhamRepository,
            InMemoryTinDangRepository tinDangRepository,
            InMemoryAnhTinRepository anhTinRepository,
            InMemoryGoiDayTinRepository goiDayTinRepository,
            TaiKhoanRepository taiKhoanRepository,
            InMemoryQuanTriTaiKhoanRepository quanTriTaiKhoanRepository
    ) {
        this.baoCaoViPhamRepository = Objects.requireNonNull(
                baoCaoViPhamRepository, "baoCaoViPhamRepository không được null"
        );
        this.tinDangRepository = Objects.requireNonNull(
                tinDangRepository, "tinDangRepository không được null"
        );
        this.anhTinRepository = Objects.requireNonNull(
                anhTinRepository, "anhTinRepository không được null"
        );
        this.goiDayTinRepository = goiDayTinRepository;
        this.taiKhoanRepository = taiKhoanRepository;
        this.quanTriTaiKhoanRepository = quanTriTaiKhoanRepository;
    }

    @Override
    public synchronized long demBaoCaoTheoTrangThai(String trangThai) {
        if (trangThai == null) {
            return 0L;
        }
        return baoCaoViPhamRepository.layTatCaBaoCao().stream()
                .filter(bc -> trangThai.equals(bc.trangThai()))
                .count();
    }

    @Override
    public synchronized List<TomTatBaoCaoChoKdvResponse> docDanhSachBaoCao(String trangThai, int boQua, int gioiHan) {
        if (trangThai == null || gioiHan <= 0 || boQua < 0) {
            return List.of();
        }
        return baoCaoViPhamRepository.layTatCaBaoCao().stream()
                .filter(bc -> trangThai.equals(bc.trangThai()))
                .sorted(Comparator
                        .comparing(BaoCaoLuuTru::guiLuc, Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
                        .thenComparing(BaoCaoLuuTru::id, MaTranQuyenSprint2.THU_TU_KHOA_UUID_POSTGRES))
                .skip(boQua)
                .limit(gioiHan)
                .map(this::chuyenSangTomTat)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public synchronized Optional<BaoCaoChoKdvResponse> docChiTietBaoCao(UUID baoCaoId) {
        if (baoCaoId == null) {
            return Optional.empty();
        }
        Optional<BaoCaoLuuTru> baoCaoOpt = baoCaoViPhamRepository.timBaoCaoTheoId(baoCaoId);
        if (baoCaoOpt.isEmpty()) {
            return Optional.empty();
        }
        BaoCaoLuuTru bc = baoCaoOpt.get();
        Optional<TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(bc.tinId());
        if (tinOpt.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(chuyenSangChiTiet(bc, tinOpt.get()));
    }

    @Override
    public synchronized Optional<AnhTinTrongBaoCao> docAnhTinTrongNguCanhBaoCao(UUID baoCaoId, UUID anhId) {
        if (baoCaoId == null || anhId == null) {
            return Optional.empty();
        }
        Optional<BaoCaoLuuTru> baoCaoOpt = baoCaoViPhamRepository.timBaoCaoTheoId(baoCaoId);
        Optional<AnhTinTruyCap> anhOpt = anhTinRepository.timAnhDeDoc(anhId);
        if (baoCaoOpt.isEmpty() || anhOpt.isEmpty()) {
            return Optional.empty();
        }
        BaoCaoLuuTru bc = baoCaoOpt.get();
        Optional<TinLuuTru> tinBaoCaoOpt = tinDangRepository.timTinTheoId(bc.tinId());
        if (tinBaoCaoOpt.isEmpty()) {
            return Optional.empty();
        }
        TinLuuTru tinBaoCao = tinBaoCaoOpt.get();
        AnhTinTruyCap anhGoc = anhOpt.get();
        UUID tinIdCuaAnh = anhGoc.phienBanTinId() == null
                ? null
                : tinDangRepository.docPhienBan(anhGoc.phienBanTinId()).map(PhienBanLuuTru::tinId).orElse(null);

        AnhTinTruyCap anhVoiTrangThaiTinHienTai = new AnhTinTruyCap(
                anhGoc.anhId(),
                anhGoc.chuAnhId(),
                anhGoc.trangThaiAnh(),
                anhGoc.khoaTepGoc(),
                anhGoc.khoaAnhHienThi(),
                anhGoc.mimeType(),
                anhGoc.phienBanTinId(),
                tinBaoCao.trangThai(),
                tinBaoCao.phienBanHienTaiId(),
                tinBaoCao.phienBanDaDuyetId(),
                anhGoc.chuTinHoatDong()
        );
        return Optional.of(new AnhTinTrongBaoCao(bc.tinId(), tinIdCuaAnh, anhVoiTrangThaiTinHienTai));
    }

    @Override
    public synchronized Optional<ThongTinKhoaSoBo> docThongTinKhoaSoBo(UUID baoCaoId) {
        if (baoCaoId == null) {
            return Optional.empty();
        }
        Optional<BaoCaoLuuTru> baoCaoOpt = baoCaoViPhamRepository.timBaoCaoTheoId(baoCaoId);
        if (baoCaoOpt.isEmpty()) {
            return Optional.empty();
        }
        BaoCaoLuuTru bc = baoCaoOpt.get();
        Optional<TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(bc.tinId());
        if (tinOpt.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ThongTinKhoaSoBo(bc.id(), tinOpt.get().id(), tinOpt.get().chuId(), bc.nguoiGuiId()));
    }

    @Override
    public synchronized KetQuaQuyetDinhBaoCaoResponse quyetDinhTrongTransaction(
            DuLieuQuyetDinhBaoCao duLieu,
            Clock clock,
            ThongTinKhoaSoBo thongTin
    ) {
        UUID kdvId = duLieu.nguoiXuLy().getTaiKhoanId();
        String khoaReplay = khoaYeuCau(kdvId, duLieu.maYDinh());
        KetQuaYeuCauXuLyBaoCao daLuu = yeuCauXuLyTheoKhoa.get(khoaReplay);
        if (daLuu != null) {
            if (!daLuu.duLieuBam().equals(duLieu.duLieuBam())) {
                throw new LoiNghiepVuXuLyBaoCaoException(
                        LoaiLoiXuLyBaoCao.XUNG_DOT_MA_Y_DINH,
                        "Mã Idempotency-Key đã được sử dụng cho một nội dung quyết định khác."
                );
            }
            return daLuu.ketQua();
        }

        BaoCaoLuuTru baoCao = baoCaoViPhamRepository.timBaoCaoTheoId(duLieu.baoCaoId())
                .orElseThrow(() -> new LoiNghiepVuXuLyBaoCaoException(
                        LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                        "Không tìm thấy báo cáo."
                ));
        TinLuuTru tin = tinDangRepository.timTinTheoId(baoCao.tinId())
                .orElseThrow(() -> new LoiNghiepVuXuLyBaoCaoException(
                        LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                        "Không tìm thấy báo cáo."
                ));

        Instant mocHienTai = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (TRANG_THAI_DA_DONG.equals(baoCao.trangThai()) && LY_DO_DONG_TIN_DA_XOA.equals(baoCao.lyDoDong())) {
            baoCaoViPhamRepository.ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_dong_tin_xoa",
                    "Báo cáo đã được đóng",
                    "Tin đăng bạn báo cáo đã được chủ tin xóa trước khi kiểm duyệt viên xử lý.",
                    mocHienTai
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    TRANG_THAI_DA_DONG,
                    LY_DO_DONG_TIN_DA_XOA,
                    null,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    baoCao.dongLuc()
            );
            luuReplay(khoaReplay, duLieu.duLieuBam(), ketQua);
            return ketQua;
        }

        if (TRANG_THAI_TIN_DA_XOA.equals(tin.trangThai()) && TRANG_THAI_CHO_XU_LY.equals(baoCao.trangThai())) {
            BaoCaoLuuTru baoCaoDong = new BaoCaoLuuTru(
                    baoCao.id(),
                    baoCao.tinId(),
                    baoCao.nguoiGuiId(),
                    baoCao.phienBanThamChieuId(),
                    baoCao.lyDo(),
                    baoCao.moTa(),
                    TRANG_THAI_DA_DONG,
                    baoCao.guiLuc(),
                    LY_DO_DONG_TIN_DA_XOA,
                    mocHienTai,
                    null,
                    kdvId,
                    mocHienTai,
                    null
            );
            baoCaoViPhamRepository.capNhatBaoCao(baoCaoDong);
            baoCaoViPhamRepository.ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_dong_tin_xoa",
                    "Báo cáo đã được đóng",
                    "Tin đăng bạn báo cáo đã được chủ tin xóa trước khi kiểm duyệt viên xử lý.",
                    mocHienTai
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    TRANG_THAI_DA_DONG,
                    LY_DO_DONG_TIN_DA_XOA,
                    null,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    mocHienTai
            );
            ghiAudit(tin, baoCao, "dong_bao_cao_tin_xoa", null, duLieu, ketQua, mocHienTai);
            luuReplay(khoaReplay, duLieu.duLieuBam(), ketQua);
            return ketQua;
        }

        if (!TRANG_THAI_CHO_XU_LY.equals(baoCao.trangThai())) {
            throw new LoiNghiepVuXuLyBaoCaoException(
                    LoaiLoiXuLyBaoCao.BAO_CAO_DA_XU_LY,
                    "Báo cáo đã được xử lý trước đó."
            );
        }

        if (duLieu.phienBanCapNhatDaXem() != tin.phienBanCapNhat()
                || tin.phienBanDaDuyetId() == null
                || !duLieu.phienBanDaDuyetDaXemId().equals(tin.phienBanDaDuyetId())) {
            throw new LoiNghiepVuXuLyBaoCaoException(
                    LoaiLoiXuLyBaoCao.PHIEN_BAN_CU,
                    "Phiên bản đã duyệt hoặc trạng thái tin đã thay đổi. Vui lòng tải lại trước khi quyết định."
            );
        }

        UUID phienBanKetLuanId = tin.phienBanDaDuyetId();
        if (KiemTraQuyetDinhBaoCao.KET_LUAN_BAC_BO.equals(duLieu.ketLuan())) {
            baoCaoViPhamRepository.capNhatBaoCao(new BaoCaoLuuTru(
                    baoCao.id(),
                    baoCao.tinId(),
                    baoCao.nguoiGuiId(),
                    baoCao.phienBanThamChieuId(),
                    baoCao.lyDo(),
                    baoCao.moTa(),
                    "da_bac_bo",
                    baoCao.guiLuc(),
                    null,
                    null,
                    phienBanKetLuanId,
                    kdvId,
                    mocHienTai,
                    duLieu.lyDo()
            ));
            baoCaoViPhamRepository.ghiThongBaoAnToan(
                    baoCao.nguoiGuiId(),
                    baoCao.id(),
                    "bao_cao_bac_bo",
                    "Báo cáo vi phạm đã bị bác bỏ",
                    "Kiểm duyệt viên đã xem xét và bác bỏ báo cáo của bạn. Lý do: " + duLieu.lyDo(),
                    mocHienTai
            );
            KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                    baoCao.id(),
                    tin.id(),
                    "da_bac_bo",
                    null,
                    phienBanKetLuanId,
                    tin.trangThai(),
                    tin.phienBanCapNhat(),
                    false,
                    mocHienTai
            );
            ghiAudit(tin, baoCao, "bac_bo_bao_cao", duLieu.lyDo(), duLieu, ketQua, mocHienTai);
            luuReplay(khoaReplay, duLieu.duLieuBam(), ketQua);
            return ketQua;
        }

        baoCaoViPhamRepository.capNhatBaoCao(new BaoCaoLuuTru(
                baoCao.id(),
                baoCao.tinId(),
                baoCao.nguoiGuiId(),
                baoCao.phienBanThamChieuId(),
                baoCao.lyDo(),
                baoCao.moTa(),
                "da_xac_nhan",
                baoCao.guiLuc(),
                null,
                null,
                phienBanKetLuanId,
                kdvId,
                mocHienTai,
                duLieu.lyDo()
        ));

        TinLuuTru tinSauXuLy = tin;
        if (!TRANG_THAI_TIN_BI_GO.equals(tin.trangThai())) {
            tinSauXuLy = tinDangRepository.goTinDoViPham(tin.id(), duLieu.lyDo());
            ketThucGoiNeuCo(tin.id(), kdvId, mocHienTai);
        }

        suKienViPhamTheoTinId.putIfAbsent(
                tin.id(),
                new SuKienViPhamLuuTru(UUID.randomUUID(), tin.id(), tin.chuId(), phienBanKetLuanId, mocHienTai)
        );
        int soTinViPham;
        Instant mocViPhamMoiNhat;
        boolean coPhieuChoAdmin;
        Instant mocTuChoiGanNhat;
        if (quanTriTaiKhoanRepository != null) {
            quanTriTaiKhoanRepository.ghiNhanSuKienViPhamNeuChuaCo(
                    tin.chuId(),
                    tin.id(),
                    phienBanKetLuanId,
                    mocHienTai,
                    baoCao.id()
            );
            List<SuKienViPhamRow> viPhamCuaChu = quanTriTaiKhoanRepository
                    .docSuKienViPhamCuaChuTinTrongGiaoDich(tin.chuId());
            soTinViPham = viPhamCuaChu.size();
            mocViPhamMoiNhat = viPhamCuaChu.stream()
                    .map(SuKienViPhamRow::thoiDiem)
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo)
                    .orElse(null);
            List<YeuCauKhoaRow> cacPhieuKhoa = quanTriTaiKhoanRepository
                    .khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(tin.chuId());
            coPhieuChoAdmin = cacPhieuKhoa.stream()
                    .anyMatch(y -> QuanTriTaiKhoanRepository.YEU_CAU_CHO_ADMIN.equals(y.trangThai()));
            mocTuChoiGanNhat = cacPhieuKhoa.stream()
                    .filter(y -> QuanTriTaiKhoanRepository.YEU_CAU_BI_TU_CHOI.equals(y.trangThai()))
                    .map(YeuCauKhoaRow::quyetDinhLuc)
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo)
                    .orElse(null);
        } else {
            List<SuKienViPhamLuuTru> viPhamCuaChu = suKienViPhamTheoTinId.values().stream()
                    .filter(sk -> tin.chuId().equals(sk.chuTinId()))
                    .toList();
            soTinViPham = viPhamCuaChu.size();
            mocViPhamMoiNhat = viPhamCuaChu.stream()
                    .map(SuKienViPhamLuuTru::thoiDiem)
                    .max(Instant::compareTo)
                    .orElse(null);
            coPhieuChoAdmin = false;
            mocTuChoiGanNhat = null;
        }
        TaiKhoan chuTin = duLieu.taiKhoanDaKhoa().get(tin.chuId());
        if (chuTin == null && taiKhoanRepository != null) {
            chuTin = taiKhoanRepository.findById(tin.chuId()).orElse(null);
        }
        boolean coTheDeXuatKhoa = KiemDuyetBaoCaoRepository.chuTinDuDieuKienDeXuatKhoa(chuTin)
                && MaTranQuyenSprint2.duDieuKienDeXuatKhoa(
                        soTinViPham,
                        coPhieuChoAdmin,
                        mocTuChoiGanNhat,
                        mocViPhamMoiNhat
                );

        baoCaoViPhamRepository.ghiThongBaoAnToan(
                baoCao.nguoiGuiId(),
                baoCao.id(),
                "bao_cao_xac_nhan",
                "Báo cáo vi phạm đã được xác nhận",
                "Tin đăng vi phạm đã được gỡ khỏi hệ thống. Lý do: " + duLieu.lyDo(),
                mocHienTai
        );

        KetQuaQuyetDinhBaoCaoResponse ketQua = new KetQuaQuyetDinhBaoCaoResponse(
                baoCao.id(),
                tin.id(),
                "da_xac_nhan",
                null,
                phienBanKetLuanId,
                tinSauXuLy.trangThai(),
                tinSauXuLy.phienBanCapNhat(),
                coTheDeXuatKhoa,
                mocHienTai
        );
        ghiAudit(tin, baoCao, "xac_nhan_vi_pham", duLieu.lyDo(), duLieu, ketQua, mocHienTai);
        luuReplay(khoaReplay, duLieu.duLieuBam(), ketQua);
        return ketQua;
    }

    private TomTatBaoCaoChoKdvResponse chuyenSangTomTat(BaoCaoLuuTru bc) {
        Optional<TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(bc.tinId());
        if (tinOpt.isEmpty()) {
            return null;
        }
        TinLuuTru tin = tinOpt.get();
        String tieuDeTin = tin.phienBanDaDuyetId() == null
                ? null
                : tinDangRepository.docPhienBan(tin.phienBanDaDuyetId())
                        .map(pb -> pb.noiDung().tieuDe())
                        .orElse(null);
        return new TomTatBaoCaoChoKdvResponse(
                bc.id(),
                bc.tinId(),
                bc.nguoiGuiId(),
                bc.lyDo(),
                bc.trangThai(),
                bc.guiLuc(),
                bc.lyDoDong(),
                tin.trangThai(),
                tin.phienBanDaDuyetId(),
                tieuDeTin
        );
    }

    private BaoCaoChoKdvResponse chuyenSangChiTiet(BaoCaoLuuTru bc, TinLuuTru tin) {
        List<AnhBangChungHienThi> dsAnhBangChung = baoCaoViPhamRepository
                .layAnhBangChungTheoBaoCao(bc.id())
                .stream()
                .map((AnhBangChungLuuTru a) -> AnhBangChungHienThi.tu(a.id(), a.thuTu() != null ? a.thuTu() : 1))
                .toList();

        PhienBanNoiDung banDaDuyet = null;
        if (tin.phienBanDaDuyetId() != null && !TRANG_THAI_TIN_DA_XOA.equals(tin.trangThai())) {
            Optional<PhienBanLuuTru> pbOpt = tinDangRepository.docPhienBan(tin.phienBanDaDuyetId());
            if (pbOpt.isPresent()) {
                PhienBanLuuTru pb = pbOpt.get();
                NoiDungTinDauVao nd = pb.noiDung();
                List<UUID> anhIds = pb.anhIds() != null ? pb.anhIds() : List.of();
                List<AnhHienThi> dsAnhTin = new ArrayList<>(anhIds.size());
                for (int i = 0; i < anhIds.size(); i++) {
                    UUID anhId = anhIds.get(i);
                    dsAnhTin.add(new AnhHienThi(
                            anhId,
                            i + 1,
                            "/api/moderation/reports/" + bc.id() + "/images/" + anhId + "/content"
                    ));
                }
                banDaDuyet = new PhienBanNoiDung(
                        pb.id(),
                        pb.soPhienBan(),
                        nd.tieuDe(),
                        nd.moTa(),
                        nd.loaiGiaoDich().getGiaTri(),
                        nd.loaiBds().getGiaTri(),
                        toDecimalString(nd.giaGoc()),
                        nd.donViGia().getGiaTri(),
                        toDecimalString(nd.dienTichM2()),
                        nd.diaChi(),
                        nd.khuVuc(),
                        nd.viDo(),
                        nd.kinhDo(),
                        dsAnhTin,
                        pb.taoLuc(),
                        GiaQuyDoiHienThi.tinhCheDoTong(
                                nd.loaiGiaoDich().getGiaTri(),
                                nd.giaGoc(),
                                nd.donViGia().getGiaTri(),
                                nd.dienTichM2()
                        )
                );
            }
        }

        return new BaoCaoChoKdvResponse(
                bc.id(),
                bc.tinId(),
                bc.nguoiGuiId(),
                bc.phienBanThamChieuId(),
                bc.lyDo(),
                bc.moTa(),
                bc.trangThai(),
                bc.guiLuc(),
                bc.lyDoDong(),
                bc.dongLuc(),
                bc.phienBanKetLuanId(),
                bc.nguoiXuLyId(),
                bc.xuLyLuc(),
                bc.lyDoQuyetDinh(),
                tin.trangThai(),
                tin.phienBanCapNhat(),
                tin.phienBanDaDuyetId(),
                banDaDuyet,
                dsAnhBangChung,
                tin.chuId()
        );
    }

    private void ketThucGoiNeuCo(UUID tinId, UUID kdvId, Instant mocHienTai) {
        if (goiDayTinRepository == null) {
            return;
        }
        Optional<GoiDayTin> goiOpt = goiDayTinRepository.findGoiChuaKetThuc(tinId);
        if (goiOpt.isPresent()) {
            GoiDayTin cu = goiOpt.get();
            Duration thoiLuongTruoc;
            if (("dang_hoat_dong".equals(cu.trangThai()) || "dang_hieu_luc".equals(cu.trangThai()))
                    && cu.hetHanLuc() != null) {
                Duration conLai = Duration.between(mocHienTai, cu.hetHanLuc());
                thoiLuongTruoc = conLai.isNegative() ? Duration.ZERO : conLai;
            } else {
                thoiLuongTruoc = cu.thoiLuongConLai() != null && !cu.thoiLuongConLai().isNegative()
                        ? cu.thoiLuongConLai()
                        : Duration.ZERO;
            }
            goiDayTinRepository.ghiSuKienGoi(
                    cu.id(),
                    kdvId,
                    "ket_thuc_do_go_vi_pham",
                    thoiLuongTruoc,
                    Duration.ZERO,
                    mocHienTai
            );
            goiDayTinRepository.save(new GoiDayTin(
                    cu.id(),
                    cu.tinId(),
                    "ket_thuc_do_go_tin",
                    Duration.ZERO,
                    null
            ));
        }
    }

    private void ghiAudit(
            TinLuuTru tin,
            BaoCaoLuuTru baoCao,
            String hanhDong,
            String lyDo,
            DuLieuQuyetDinhBaoCao duLieu,
            KetQuaQuyetDinhBaoCaoResponse ketQua,
            Instant thoiDiem
    ) {
        Map<String, Object> truoc = new LinkedHashMap<>();
        truoc.put("trangThaiBaoCao", baoCao.trangThai());
        truoc.put("trangThaiTin", tin.trangThai());

        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("trangThaiBaoCao", ketQua.trangThaiBaoCao());
        sau.put("trangThaiTin", ketQua.trangThaiTin());
        sau.put("coTheDeXuatKhoa", ketQua.coTheDeXuatKhoa());

        Map<String, Object> truocSau = new LinkedHashMap<>();
        truocSau.put("truoc", truoc);
        truocSau.put("sau", sau);

        baoCaoViPhamRepository.ghiAuditBaoCao(new AuditBaoCaoLuuTru(
                UUID.randomUUID(),
                duLieu.nguoiXuLy().getTaiKhoanId(),
                tin.id(),
                ketQua.phienBanKetLuanId(),
                hanhDong,
                ChuanHoaJson.toJsonString(truocSau),
                lyDo,
                thoiDiem
        ));
    }

    private void luuReplay(String khoaReplay, String duLieuBam, KetQuaQuyetDinhBaoCaoResponse ketQua) {
        yeuCauXuLyTheoKhoa.put(
                khoaReplay,
                new KetQuaYeuCauXuLyBaoCao(duLieuBam, ketQua.phienBanCapNhat(), ketQua)
        );
    }

    private static String khoaYeuCau(UUID kdvId, String maYDinh) {
        return kdvId + "|" + KiemDuyetBaoCaoRepository.LOAI_THAO_TAC_XU_LY_BAO_CAO + "|" + maYDinh;
    }

    private static String toDecimalString(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }
}
