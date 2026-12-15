package com.realestates.backend.wallet.infrastructure;

import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryDieuChinhViRepository implements DieuChinhViRepository {

    private final GiaoDichViRepository giaoDichViRepository;
    private final List<LienKetDieuChinh> lienKet = new ArrayList<>();

    public InMemoryDieuChinhViRepository(GiaoDichViRepository giaoDichViRepository) {
        this.giaoDichViRepository = Objects.requireNonNull(giaoDichViRepository);
    }

    @Override
    public synchronized Optional<GiaoDichVi> timTheoMaYDinh(String maYDinh) {
        return lienKet.stream()
                .map(lk -> timGiaoDich(lk.viId(), lk.giaoDichViId()).orElseThrow())
                .filter(g -> maYDinh.equals(g.maYDinh()))
                .findFirst();
    }

    @Override
    public Optional<GiaoDichGoc> khoaGiaoDichGoc(UUID viId, UUID giaoDichGocId) {
        return timGiaoDich(viId, giaoDichGocId).filter(g -> "thanh_cong".equals(g.trangThai()))
                .map(g -> new GiaoDichGoc(g.id(), g.chieuBienDong(), g.soTien()));
    }

    @Override
    public synchronized BigDecimal tongDaBuThietHai(UUID giaoDichGocId) {
        return lienKet.stream()
                .filter(lk -> lk.laBuThietHai() && giaoDichGocId.equals(lk.giaoDichGocId()))
                .map(lk -> timGiaoDich(lk.viId(), lk.giaoDichViId()).map(GiaoDichVi::soTien).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public synchronized void luuLienKet(LienKetDieuChinh lk) {
        lienKet.add(Objects.requireNonNull(lk));
    }

    @Override
    public synchronized List<DongDieuChinh> timTheoVi(UUID viId, int trang, int kichThuoc) {
        return lienKet.stream()
                .filter(lk -> viId.equals(lk.viId()))
                .sorted(Comparator.comparing(LienKetDieuChinh::taoLuc).reversed())
                .skip((long) trang * kichThuoc)
                .limit(kichThuoc)
                .map(lk -> new DongDieuChinh(
                        timGiaoDich(lk.viId(), lk.giaoDichViId()).orElseThrow(),
                        lk.nguoiThucHienId(), lk.laBuThietHai(), lk.lyDo()))
                .toList();
    }

    @Override
    public synchronized long demTheoVi(UUID viId) {
        return lienKet.stream().filter(lk -> viId.equals(lk.viId())).count();
    }

    public synchronized void clear() {
        lienKet.clear();
    }

    private Optional<GiaoDichVi> timGiaoDich(UUID viId, UUID id) {
        return giaoDichViRepository.findByViId(viId).stream().filter(g -> g.id().equals(id)).findFirst();
    }
}
