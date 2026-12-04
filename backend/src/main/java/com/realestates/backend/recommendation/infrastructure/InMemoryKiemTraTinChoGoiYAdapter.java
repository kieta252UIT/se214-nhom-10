package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.listing.domain.NoiDungTinDauVao;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.wallet.domain.GoiDayTinRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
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

    private final InMemoryTinDangRepository tinDangRepository;
    private final TaiKhoanRepository taiKhoanRepository;
    private final GoiDayTinRepository goiDayTinRepository;
    private final CopyOnWriteArrayList<ThongTinTinGoiY> danhSachTin = new CopyOnWriteArrayList<>();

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

    public Optional<UUID> timChuTinId(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        if (tinDangRepository != null) {
            Optional<InMemoryTinDangRepository.TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(tinId);
            if (tinOpt.isPresent()) {
                return Optional.ofNullable(tinOpt.get().chuId());
            }
        }
        return danhSachTin.stream()
                .filter(t -> t.tinId().equals(tinId))
                .map(ThongTinTinGoiY::chuId)
                .findFirst();
    }

    public boolean coTinCongKhaiHopLeBR01(UUID tinId) {
        if (tinId == null) {
            return false;
        }
        if (tinDangRepository != null) {
            Optional<InMemoryTinDangRepository.TinLuuTru> tinOpt = tinDangRepository.timTinTheoId(tinId);
            if (tinOpt.isPresent()) {
                InMemoryTinDangRepository.TinLuuTru tin = tinOpt.get();
                if (!"da_duyet".equals(tin.trangThai())) {
                    return false;
                }
                if (taiKhoanRepository != null) {
                    return taiKhoanRepository.findById(tin.chuId())
                            .map(tk -> tk.getTrangThai() == TrangThaiTaiKhoan.HOAT_DONG)
                            .orElse(false);
                }
                return true;
            }
        }
        return danhSachTin.stream()
                .anyMatch(t -> t.tinId().equals(tinId) && t.hopLeCongKhaiBR01());
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinCongKhaiHopLe(TieuChiGoiY tieuChi, Instant now) {
        return layNguonTinHienTai(now).stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(t -> thoaManTieuChi(t, tieuChi))
                .sorted((t1, t2) -> t2.ngayDang().compareTo(t1.ngayDang()))
                .limit(200)
                .toList();
    }

    @Override
    public List<ThongTinTinGoiY> layDanhSachTinTaiTroHopLe(TieuChiGoiY tieuChi, Instant now) {
        return layNguonTinHienTai(now).stream()
                .filter(ThongTinTinGoiY::hopLeCongKhaiBR01)
                .filter(ThongTinTinGoiY::coGoiTaiTroHieuLuc)
                .filter(t -> thoaManTieuChi(t, tieuChi))
                .toList();
    }

    private List<ThongTinTinGoiY> layNguonTinHienTai(Instant now) {
        Map<UUID, ThongTinTinGoiY> ketQua = new LinkedHashMap<>();
        if (tinDangRepository != null) {
            for (InMemoryTinDangRepository.TinLuuTru tin : tinDangRepository.layTatCaTin()) {
                UUID phienBanId = tin.phienBanDaDuyetId() != null ? tin.phienBanDaDuyetId() : tin.phienBanHienTaiId();
                Optional<InMemoryTinDangRepository.PhienBanLuuTru> phienBanOpt = phienBanId != null
                        ? tinDangRepository.timPhienBanTheoId(phienBanId)
                        : Optional.empty();
                if (phienBanOpt.isEmpty()) {
                    continue;
                }
                NoiDungTinDauVao nd = phienBanOpt.get().noiDung();
                String trangThaiChu = "hoat_dong";
                if (taiKhoanRepository != null) {
                    trangThaiChu = taiKhoanRepository.findById(tin.chuId())
                            .map(tk -> tk.getTrangThai().getGiaTri())
                            .orElse("bi_khoa");
                }
                boolean coGoiTaiTro = false;
                if (goiDayTinRepository != null) {
                    Instant thoiDiem = now != null ? now : Instant.now();
                    coGoiTaiTro = goiDayTinRepository.findGoiChuaKetThuc(tin.id())
                            .filter(g -> g.laDangHieuLuc(thoiDiem))
                            .isPresent();
                }
                BigDecimal giaChuan = nd.giaGoc() != null ? nd.giaGoc() : BigDecimal.ZERO;
                BigDecimal giaTheoM2 = (nd.dienTichM2() != null && nd.dienTichM2().compareTo(BigDecimal.ZERO) > 0)
                        ? giaChuan.divide(nd.dienTichM2(), 2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                ViTriToaDo viTri = parseViTri(nd.viDo(), nd.kinhDo());
                ketQua.put(tin.id(), new ThongTinTinGoiY(
                        tin.id(),
                        tin.chuId(),
                        nd.tieuDe(),
                        nd.moTa(),
                        nd.loaiGiaoDich() != null ? nd.loaiGiaoDich().getGiaTri() : null,
                        nd.loaiBds() != null ? nd.loaiBds().getGiaTri() : null,
                        nd.giaGoc(),
                        nd.donViGia() != null ? nd.donViGia().getGiaTri() : null,
                        giaChuan,
                        giaTheoM2,
                        nd.dienTichM2(),
                        nd.diaChi(),
                        nd.khuVuc(),
                        viTri,
                        tin.ngayDang() != null ? tin.ngayDang() : phienBanOpt.get().taoLuc(),
                        null,
                        tin.trangThai(),
                        trangThaiChu,
                        coGoiTaiTro
                ));
            }
        }
        for (ThongTinTinGoiY tinMock : danhSachTin) {
            ketQua.putIfAbsent(tinMock.tinId(), tinMock);
        }
        return List.copyOf(ketQua.values());
    }

    private static ViTriToaDo parseViTri(String viDo, String kinhDo) {
        if (viDo == null || viDo.isBlank() || kinhDo == null || kinhDo.isBlank()) {
            return null;
        }
        try {
            return new ViTriToaDo(new BigDecimal(viDo.trim()), new BigDecimal(kinhDo.trim()));
        } catch (NumberFormatException ex) {
            return null;
        }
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
