package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.DoiSoatRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryDoiSoatRepository implements DoiSoatRepository {

    private final Map<UUID, PhienDoiSoat> phien = new LinkedHashMap<>();
    private final Map<UUID, List<SaiLech>> saiLech = new LinkedHashMap<>();

    // shortcut: chế độ in-memory không quét sổ ví toàn cục nên sổ cái kỳ luôn rỗng; đối soát thật chạy trên PostgreSQL.
    @Override
    public SoCaiKy docSoCai(Instant tuLuc, Instant denLuc, Instant mocChot, Collection<String> maThuTienCong) {
        return new SoCaiKy(List.of(), List.of(), Map.of(), List.of());
    }

    @Override
    public synchronized void luu(PhienDoiSoat p, List<SaiLech> ds) {
        Objects.requireNonNull(p);
        boolean trung = phien.values().stream().anyMatch(c ->
                (p.maYDinh() != null && p.maYDinh().equals(c.maYDinh()) && Objects.equals(p.nguoiChayId(), c.nguoiChayId()))
                        || (TU_DONG.equals(p.loaiChay()) && TU_DONG.equals(c.loaiChay()) && !"that_bai".equals(c.trangThaiXuLy())
                        && p.tuLuc().equals(c.tuLuc()) && p.denLuc().equals(c.denLuc())));
        if (trung) {
            throw new DuplicateKeyException("Trùng phiên đối soát.");
        }
        phien.put(p.id(), voiSoDong(p, ds.size()));
        saiLech.put(p.id(), List.copyOf(ds));
    }

    @Override
    public synchronized boolean hoanTat(PhienDoiSoat p, List<SaiLech> ds) {
        PhienDoiSoat cu = phien.get(p.id());
        if (cu == null || !"dang_chay".equals(cu.trangThaiXuLy()) || !cu.taoLuc().equals(p.taoLuc())) {
            return false;
        }
        phien.put(p.id(), voiSoDong(p, ds.size()));
        saiLech.put(p.id(), List.copyOf(ds));
        return true;
    }

    @Override
    public synchronized void danhDauThatBai(UUID phienId, Instant taoLuc, Instant luc) {
        PhienDoiSoat p = phien.get(phienId);
        if (p != null && "dang_chay".equals(p.trangThaiXuLy()) && p.taoLuc().equals(taoLuc)) {
            phien.put(phienId, voiTrangThai(p, "that_bai", p.taoLuc(), luc));
        }
    }

    @Override
    public synchronized boolean nhanLaiDatCho(UUID phienId, Instant taoLucMoi, Instant boDoTruoc) {
        PhienDoiSoat p = phien.get(phienId);
        boolean duoc = p != null && THU_CONG.equals(p.loaiChay()) && ("that_bai".equals(p.trangThaiXuLy())
                || ("dang_chay".equals(p.trangThaiXuLy()) && p.taoLuc().isBefore(boDoTruoc)));
        if (duoc) {
            phien.put(phienId, voiTrangThai(p, "dang_chay", taoLucMoi, null));
        }
        return duoc;
    }

    private static PhienDoiSoat voiTrangThai(PhienDoiSoat p, String trangThaiXuLy, Instant taoLuc, Instant hoanTatLuc) {
        return new PhienDoiSoat(p.id(), p.loaiChay(), p.nguoiChayId(), p.maYDinh(), p.duLieuBam(), p.tuLuc(), p.denLuc(),
                p.ghiChu(), p.maNguonCong(), p.laMoPhong(), trangThaiXuLy, null, null, null, null, null, null, null, null,
                null, null, null, null, taoLuc, hoanTatLuc, null, null, 0);
    }

    @Override
    public synchronized Optional<PhienDoiSoat> timTheoId(UUID id) {
        return Optional.ofNullable(phien.get(id)).filter(p -> "da_xong".equals(p.trangThaiXuLy()));
    }

    @Override
    public synchronized Optional<PhienDoiSoat> timTheoYDinh(UUID nguoiChayId, String maYDinh) {
        return phien.values().stream()
                .filter(p -> Objects.equals(nguoiChayId, p.nguoiChayId()) && Objects.equals(maYDinh, p.maYDinh()))
                .findFirst();
    }

    @Override
    public synchronized boolean coPhienTuDongHieuLuc(Instant tuLuc, Instant denLuc) {
        return phien.values().stream().anyMatch(p -> TU_DONG.equals(p.loaiChay()) && !"that_bai".equals(p.trangThaiXuLy())
                && p.tuLuc().equals(tuLuc) && p.denLuc().equals(denLuc));
    }

    @Override
    public synchronized List<SaiLech> saiLechCuaPhien(UUID phienId) {
        return saiLech.getOrDefault(phienId, List.of());
    }

    @Override
    public synchronized List<PhienDoiSoat> timTrang(String trangThai, int trang, int kichThuoc) {
        return loc(trangThai).stream().skip((long) trang * kichThuoc).limit(kichThuoc).toList();
    }

    @Override
    public synchronized long dem(String trangThai) {
        return loc(trangThai).size();
    }

    private List<PhienDoiSoat> loc(String trangThai) {
        List<PhienDoiSoat> ds = new ArrayList<>(phien.values().stream()
                .filter(p -> "da_xong".equals(p.trangThaiXuLy()))
                .filter(p -> trangThai == null || trangThai.equals(p.trangThai())).toList());
        ds.sort(Comparator.comparing(PhienDoiSoat::taoLuc).reversed());
        return ds;
    }

    private static PhienDoiSoat voiSoDong(PhienDoiSoat p, int soDong) {
        return new PhienDoiSoat(p.id(), p.loaiChay(), p.nguoiChayId(), p.maYDinh(), p.duLieuBam(), p.tuLuc(), p.denLuc(),
                p.ghiChu(), p.maNguonCong(), p.laMoPhong(), p.trangThaiXuLy(), p.mocChot(), p.trangThai(),
                p.trangThaiNguonCong(), p.lyDoThieuNguon(), p.checksumNguonCong(), p.tongSoDuDauKyVnd(),
                p.tongNapTrongKyVnd(), p.tongHoanTrongKyVnd(), p.tongDieuChinhRongVnd(), p.tongMuaGoiTrongKyVnd(),
                p.tongSoDuCuoiKyVnd(), p.tongThuCongVnd(), p.taoLuc(), p.hoanTatLuc(), p.nguonCongJson(),
                p.nguonCongCsv(), soDong);
    }
}
