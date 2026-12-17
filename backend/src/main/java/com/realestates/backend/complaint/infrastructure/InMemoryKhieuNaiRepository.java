package com.realestates.backend.complaint.infrastructure;

import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryKhieuNaiRepository implements KhieuNaiRepository {
    private final ViDienTuRepository vi;
    private final GiaoDichViRepository so;
    private final TaiKhoanRepository taiKhoan;
    private record Khoa(UUID admin, String maYDinh) {}
    private final Map<Khoa, PhatLai> quyetDinh = new HashMap<>();
    private final Map<UUID, Phieu> phieu = new HashMap<>();
    private final Map<UUID, Anh> anh = new HashMap<>();
    private final Map<UUID, List<UUID>> thuTu = new HashMap<>();

    public InMemoryKhieuNaiRepository(ViDienTuRepository vi, GiaoDichViRepository so, TaiKhoanRepository taiKhoan) {
        this.vi = vi;
        this.so = so;
        this.taiKhoan = taiKhoan;
    }

    @Override
    public Optional<GiaoDich> giaoDichCua(UUID chu, UUID id) {
        return vi.findByTaiKhoanId(chu).flatMap(v -> so.findByViId(v.id()).stream()
                .filter(g -> id.equals(g.id()))
                .map(g -> new GiaoDich(id, v.id(), g.loai(), g.soTien().longValueExact())).findFirst());
    }

    @Override
    public synchronized Optional<Phieu> timPhieu(UUID chu, UUID id) {
        return Optional.ofNullable(phieu.get(id)).filter(p -> p.chu().equals(chu));
    }

    @Override
    public synchronized Optional<UUID> chuPhieu(UUID id) {
        return Optional.ofNullable(phieu.get(id)).map(Phieu::chu);
    }

    @Override
    public synchronized TrangQuanTri trangQuanTri(String trangThai, String tuKhoa, long boQua, int gioiHan) {
        String q = tuKhoa.toLowerCase(Locale.ROOT);
        var dong = phieu.values().stream()
                .filter(p -> trangThai == null || p.trangThai().equals(trangThai))
                .sorted(Comparator.comparing(Phieu::taoLuc).reversed().thenComparing(p -> p.id().toString()))
                .map(p -> new DongQuanTri(p, taiKhoan.findById(p.chu()).orElseThrow().getEmail()))
                .filter(d -> d.phieu().id().toString().contains(q) || d.email().toLowerCase(Locale.ROOT).contains(q)
                        || d.phieu().lyDo().toLowerCase(Locale.ROOT).contains(q)).toList();
        return new TrangQuanTri(dong.stream().skip(boQua).limit(gioiHan).toList(), dong.size());
    }

    @Override
    public synchronized Optional<PhatLai> phatLaiQuyetDinh(UUID admin, String maYDinh) {
        return Optional.ofNullable(quyetDinh.get(new Khoa(admin, maYDinh)));
    }

    @Override
    public synchronized Optional<Phieu> khoaPhieu(UUID chu, UUID id) {
        return timPhieu(chu, id);
    }

    @Override
    public synchronized void ghiQuyetDinh(Phieu p, QuyetDinh q) {
        phieu.put(p.id(), new Phieu(p.id(), p.chu(), p.goc(), p.truoc(), p.lyDo(), p.canCu(), p.maYDinh(),
                p.bam(), p.taoLuc(), q.trangThai(), q.admin(), q.lyDo(), q.luc(), q.tienBu(), p.soAnh()));
        quyetDinh.put(new Khoa(q.admin(), q.maYDinh()), new PhatLai(q.bam(), q.ketQuaJson()));
    }

    @Override
    public synchronized Optional<Phieu> phatLaiPhieu(UUID chu, String maYDinh) {
        return phieu.values().stream().filter(p -> p.chu().equals(chu) && p.maYDinh().equals(maYDinh)).findFirst();
    }

    private Stream<Phieu> loc(BoLoc loc) {
        return phieu.values().stream().filter(p -> p.chu().equals(loc.chu()))
                .filter(p -> loc.goc() == null || p.goc().id().equals(loc.goc()))
                .filter(p -> loc.trangThai() == null || p.trangThai().equals(loc.trangThai()));
    }

    @Override
    public synchronized List<Phieu> danhSach(BoLoc loc, long boQua, int gioiHan) {
        return loc(loc).sorted(Comparator.comparing(Phieu::taoLuc).reversed().thenComparing(p -> p.id().toString()))
                .skip(boQua).limit(gioiHan).toList();
    }

    @Override
    public synchronized long dem(BoLoc loc) {
        return loc(loc).count();
    }

    @Override
    public synchronized List<Phieu> khoaPhieuCungGoc(UUID chu, UUID goc) {
        return loc(new BoLoc(chu, goc, null)).toList();
    }

    @Override
    public synchronized List<Anh> anhCuaPhieu(UUID id) {
        return thuTu.getOrDefault(id, List.of()).stream().map(anh::get).toList();
    }

    @Override
    public synchronized void taoVaGanAnh(Phieu p, List<UUID> ids, Clock clock) {
        Instant moc = clock.instant();
        for (UUID id : ids) {
            Anh a = anh.get(id);
            if (a == null || !p.chu().equals(a.chu()) || !a.conTam(moc)) {
                throw LoiKhieuNai.anhKhongHopLe();
            }
        }
        phieu.put(p.id(), p);
        thuTu.put(p.id(), List.copyOf(ids));
        ids.forEach(id -> anh.put(id, anh.get(id).doiTrangThai("da_gan")));
    }

    @Override
    public synchronized Optional<Anh> timAnh(UUID id) {
        return Optional.ofNullable(anh.get(id));
    }

    @Override
    public synchronized Optional<Anh> phatLaiAnh(UUID chu, String maYDinh) {
        return anh.values().stream().filter(a -> a.chu().equals(chu) && a.maYDinh().equals(maYDinh)).findFirst();
    }

    @Override
    public synchronized void themAnh(Anh a) {
        anh.put(a.id(), a);
    }

    @Override
    public synchronized boolean xacNhan(UUID id, Instant hanDuoi) {
        Anh a = anh.get(id);
        if (a == null || !"cho_tai".equals(a.trangThai()) || !a.taoLuc().isAfter(hanDuoi)) {
            return false;
        }
        anh.put(id, a.doiTrangThai("tam"));
        return true;
    }

    @Override
    public synchronized Optional<TepChoDon> choDonSauLoi(Anh a, Instant taoLucDon, boolean daLuu) {
        // Một lần tiếp quản có thể đã đổi id hàng dọn trong lúc PUT cũ còn chạy.
        Anh cu = anh.values().stream().filter(t -> t.khoaTep().equals(a.khoaTep())).findFirst().orElse(null);
        if (cu != null && ("tam".equals(cu.trangThai()) || "da_gan".equals(cu.trangThai()))) {
            return Optional.empty();
        }
        UUID id = UUID.randomUUID();
        if (cu != null) {
            anh.remove(cu.id());
        }
        Anh don = a.choDon(id, taoLucDon, daLuu || (cu != null && cu.daLuu()));
        anh.put(id, don);
        return Optional.of(new TepChoDon(id, don.khoaTep(), taoLucDon, don.daLuu()));
    }

    @Override
    public synchronized void danhDauQuaHan(Instant hanDuoi) {
        anh.replaceAll((id, a) -> !a.taoLuc().isAfter(hanDuoi)
                && ("cho_tai".equals(a.trangThai()) || "tam".equals(a.trangThai()))
                ? a.choDon(id, a.taoLuc(), a.daLuu()) : a);
    }

    @Override
    public synchronized List<TepChoDon> choDon(int gioiHan, int boQua) {
        return anh.values().stream().filter(a -> "cho_don".equals(a.trangThai()))
                .sorted(Comparator.comparing(Anh::taoLuc).thenComparing(a -> a.id().toString()))
                .skip(boQua).limit(gioiHan).map(a -> new TepChoDon(a.id(), a.khoaTep(), a.taoLuc(), a.daLuu())).toList();
    }

    @Override
    public synchronized void xoaHangChoDon(UUID id) {
        anh.computeIfPresent(id, (key, a) -> "cho_don".equals(a.trangThai()) ? null : a);
    }
}
