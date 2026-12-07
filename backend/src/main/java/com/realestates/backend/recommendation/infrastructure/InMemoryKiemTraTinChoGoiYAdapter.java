package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.domain.model.PriceConverter;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository.PhienBanLuuTru;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository.TinLuuTru;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.wallet.domain.GoiDayTinRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryKiemTraTinChoGoiYAdapter implements KiemTraTinChoGoiYPort {

    private final CopyOnWriteArrayList<ThongTinTinGoiY> danhSachTin = new CopyOnWriteArrayList<>();
    private final InMemoryTinDangRepository tinDangRepository;
    private final TaiKhoanRepository taiKhoanRepository;
    private final GoiDayTinRepository goiDayTinRepository;

    public InMemoryKiemTraTinChoGoiYAdapter() {
        this(null, null, null);
    }

    @Autowired
    public InMemoryKiemTraTinChoGoiYAdapter(
            @Autowired(required = false) InMemoryTinDangRepository tinDangRepository,
            @Autowired(required = false) TaiKhoanRepository taiKhoanRepository,
            @Autowired(required = false) GoiDayTinRepository goiDayTinRepository
    ) {
        this.tinDangRepository = tinDangRepository;
        this.taiKhoanRepository = taiKhoanRepository;
        this.goiDayTinRepository = goiDayTinRepository;
    }

    public void mockThemTin(ThongTinTinGoiY tin) {
        if (tin != null) {
            danhSachTin.removeIf(t -> t.tinId().equals(tin.tinId()));
            danhSachTin.add(tin);
        }
    }

    public void clear() {
        danhSachTin.clear();
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(TieuChiGoiY tieuChi, Instant now) {
        return tatCaTin(now).stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(t -> tieuChi == null || !t.coGoiTaiTroHieuLuc())
                .filter(t -> thoaManTieuChi(t, tieuChi))
                .sorted((t1, t2) -> t2.ngayDang().compareTo(t1.ngayDang()))
                .toList();
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(TieuChiGoiY tieuChi, Instant now) {
        return tatCaTin(now).stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(ThongTinTinGoiY::coGoiTaiTroHieuLuc)
                .filter(t -> thoaManTieuChi(t, tieuChi))
                .toList();
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachUngVienBR01KemCoTaiTro(TieuChiGoiY tieuChi, Instant now) {
        return tatCaTin(now).stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(t -> thoaManTieuChi(t, tieuChi))
                .sorted((t1, t2) -> t2.ngayDang().compareTo(t1.ngayDang()))
                .toList();
    }

    public java.util.Optional<UUID> timChuTinId(UUID tinId) {
        if (tinId == null) {
            return java.util.Optional.empty();
        }
        if (tinDangRepository != null) {
            java.util.Optional<TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(tinId);
            if (tinOpt.isPresent()) {
                return java.util.Optional.ofNullable(tinOpt.get().chuId());
            }
        }
        return danhSachTin.stream()
                .filter(t -> t.tinId().equals(tinId))
                .map(ThongTinTinGoiY::chuId)
                .findFirst();
    }

    public boolean coTinTrongKhoThat(UUID tinId) {
        return tinId != null && tinDangRepository != null && tinDangRepository.timTinTheoId(tinId).isPresent();
    }

    @Override
    public boolean kiemTraTinHopLeCongKhai(UUID tinId, Instant now) {
        if (tinId == null) {
            return false;
        }
        return tatCaTin(now).stream()
                .anyMatch(t -> t.tinId().equals(tinId) && t.hopLeCongKhaiBR01());
    }

    @Override
    public Map<UUID, ThongTinTinGoiY> layThongTinTinTheoIds(Collection<UUID> tinIds) {
        if (tinIds == null || tinIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ThongTinTinGoiY> result = new LinkedHashMap<>();
        Instant now = Instant.now();
        for (ThongTinTinGoiY item : tatCaTin(now)) {
            if (tinIds.contains(item.tinId())) {
                result.put(item.tinId(), item);
            }
        }
        return result;
    }

    private List<ThongTinTinGoiY> tatCaTin(Instant now) {
        Map<UUID, ThongTinTinGoiY> merged = new LinkedHashMap<>();
        if (tinDangRepository != null) {
            for (TinLuuTru tin : tinDangRepository.docTatCaTin()) {
                toThongTinTinGoiY(tin, now).ifPresent(item -> merged.put(item.tinId(), item));
            }
        }
        for (ThongTinTinGoiY mock : danhSachTin) {
            merged.put(mock.tinId(), mock);
        }
        return List.copyOf(merged.values());
    }

    private Optional<ThongTinTinGoiY> toThongTinTinGoiY(TinLuuTru tin, Instant now) {
        UUID phienBanId = tin.phienBanDaDuyetId() != null ? tin.phienBanDaDuyetId() : tin.phienBanHienTaiId();
        Optional<PhienBanLuuTru> pbOpt = tinDangRepository.docPhienBan(phienBanId);
        if (pbOpt.isEmpty()) {
            return Optional.empty();
        }
        PhienBanLuuTru pb = pbOpt.get();
        var nd = pb.noiDung();
        ViTriToaDo toaDo = null;
        try {
            toaDo = new ViTriToaDo(new BigDecimal(nd.viDo()), new BigDecimal(nd.kinhDo()));
        } catch (Exception ignored) {
        }
        BigDecimal giaTongChuan = nd.giaGoc();
        BigDecimal giaM2Chuan = nd.giaGoc();
        if (nd.giaGoc() != null && nd.dienTichM2() != null && nd.dienTichM2().compareTo(BigDecimal.ZERO) > 0) {
            try {
                var quyDoi = PriceConverter.quyDoi(nd.giaGoc(), mapDonViGia(nd.donViGia().getGiaTri()), nd.dienTichM2());
                giaTongChuan = quyDoi.giaTongChuanVnd();
                giaM2Chuan = quyDoi.giaM2ChuanVnd();
            } catch (Exception ignored) {
            }
        }
        String trangThaiChu = "hoat_dong";
        if (taiKhoanRepository != null) {
            trangThaiChu = taiKhoanRepository.findById(tin.chuId())
                    .map(tk -> tk.getTrangThai().getGiaTri())
                    .orElse("bi_khoa");
        }
        boolean coGoiTaiTro = false;
        if (goiDayTinRepository != null && now != null) {
            coGoiTaiTro = goiDayTinRepository.findGoiChuaKetThuc(tin.id())
                    .map(g -> "dang_hoat_dong".equals(g.trangThai())
                            && g.hetHanLuc() != null
                            && g.hetHanLuc().isAfter(now))
                    .orElse(false);
        }
        UUID anhDaiDienId = (pb.anhIds() != null && !pb.anhIds().isEmpty()) ? pb.anhIds().getFirst() : null;
        return Optional.of(new ThongTinTinGoiY(
                tin.id(),
                tin.chuId(),
                nd.tieuDe(),
                nd.moTa(),
                nd.loaiGiaoDich().getGiaTri(),
                nd.loaiBds().getGiaTri(),
                nd.giaGoc(),
                nd.donViGia().getGiaTri(),
                giaTongChuan,
                giaM2Chuan,
                nd.dienTichM2(),
                nd.diaChi(),
                nd.khuVuc(),
                toaDo,
                tin.ngayDang(),
                anhDaiDienId,
                tin.trangThai(),
                trangThaiChu,
                coGoiTaiTro
        ));
    }

    private static PriceConverter.DonViGia mapDonViGia(String donViGia) {
        if (donViGia == null) {
            return PriceConverter.DonViGia.TONG_VND;
        }
        return switch (donViGia.toLowerCase()) {
            case "vnd_m2" -> PriceConverter.DonViGia.VND_M2;
            case "vnd_thang" -> PriceConverter.DonViGia.VND_THANG;
            case "vnd_ngay" -> PriceConverter.DonViGia.VND_NGAY;
            case "vnd_nam" -> PriceConverter.DonViGia.VND_NAM;
            case "vnd_m2_ngay" -> PriceConverter.DonViGia.VND_M2_NGAY;
            case "vnd_m2_thang" -> PriceConverter.DonViGia.VND_M2_THANG;
            default -> PriceConverter.DonViGia.TONG_VND;
        };
    }

    private boolean thoaManTieuChi(ThongTinTinGoiY tin, TieuChiGoiY tieuChi) {
        if (tieuChi == null) {
            return true;
        }
        if (tieuChi.coLocLoaiBds() && !tieuChi.loaiBds().equalsIgnoreCase(tin.loaiBds())) {
            return false;
        }
        if (tieuChi.coLocLoaiGiaoDich() && !tieuChi.loaiGiaoDich().equalsIgnoreCase(tin.loaiGiaoDich())) {
            return false;
        }
        if (tieuChi.coLocKhuVuc() && !tieuChi.khuVuc().equalsIgnoreCase(tin.khuVuc())) {
            return false;
        }
        if (tieuChi.giaMinVnd() != null && tin.giaTongChuan() != null
                && tin.giaTongChuan().compareTo(tieuChi.giaMinVnd()) < 0) {
            return false;
        }
        if (tieuChi.giaMaxVnd() != null && tin.giaTongChuan() != null
                && tin.giaTongChuan().compareTo(tieuChi.giaMaxVnd()) > 0) {
            return false;
        }
        return true;
    }
}
