package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

/**
 * Hiện thực trong bộ nhớ cho chế độ app.repository.type=in-memory (mặc định khi chạy cục bộ/kiểm thử API).
 * Mô phỏng các ràng buộc duy nhất của V3: một phiếu cho_admin mỗi tài khoản và (tai_khoan_id, loai_thao_tac, ma_y_dinh).
 * Không thay thế kiểm thử khóa/ACID trên PostgreSQL thật.
 */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryQuanTriTaiKhoanRepository implements QuanTriTaiKhoanRepository {

    private record AuditRow(UUID nguoiThucHienId, UUID taiKhoanMucTieuId, String hanhDong, String json, String lyDo,
                            Instant thoiDiem) {
    }

    private final TaiKhoanRepository taiKhoanRepository;
    private final Map<UUID, YeuCauKhoaRow> yeuCauTheoId = new ConcurrentHashMap<>();
    private final Map<String, BanGhiReplay> replayTheoKhoa = new ConcurrentHashMap<>();
    private final List<SuKienViPhamRow> suKienViPham = new ArrayList<>();
    private final Map<UUID, UUID> chuTinTheoSuKien = new ConcurrentHashMap<>();
    private final List<AuditRow> nhatKy = new ArrayList<>();

    public InMemoryQuanTriTaiKhoanRepository(TaiKhoanRepository taiKhoanRepository) {
        this.taiKhoanRepository = Objects.requireNonNull(taiKhoanRepository);
    }

    // ------------------------------------------------------------------ Hỗ trợ kiểm thử

    /** Nạp một sự kiện vi phạm (thay cho luồng UC-14a chưa có ở chế độ in-memory). */
    public synchronized void themSuKienViPham(UUID chuTinId, SuKienViPhamRow suKien) {
        suKienViPham.add(suKien);
        chuTinTheoSuKien.put(suKien.id(), chuTinId);
    }

    /**
     * Ghi nhận sự kiện vi phạm duy nhất theo {@code tin_id} (khớp {@code ON CONFLICT (tin_id) DO NOTHING}),
     * dùng chung giữa luồng xử lý báo cáo {@code in-memory} và luồng đề xuất khóa tài khoản.
     */
    public synchronized void ghiNhanSuKienViPhamNeuChuaCo(
            UUID chuTinId,
            UUID tinId,
            UUID phienBanKetLuanId,
            Instant thoiDiem,
            UUID baoCaoId
    ) {
        for (int i = 0; i < suKienViPham.size(); i++) {
            SuKienViPhamRow cu = suKienViPham.get(i);
            if (tinId.equals(cu.tinId())) {
                if (baoCaoId != null && !cu.baoCaoDaXacNhanIds().contains(baoCaoId)) {
                    List<UUID> baoCaoMoi = new ArrayList<>(cu.baoCaoDaXacNhanIds());
                    baoCaoMoi.add(baoCaoId);
                    suKienViPham.set(i, new SuKienViPhamRow(
                            cu.id(),
                            cu.tinId(),
                            cu.phienBanKetLuanId(),
                            cu.thoiDiem(),
                            baoCaoMoi
                    ));
                }
                return;
            }
        }
        SuKienViPhamRow moi = new SuKienViPhamRow(
                UUID.randomUUID(),
                tinId,
                phienBanKetLuanId,
                thoiDiem,
                baoCaoId == null ? List.of() : List.of(baoCaoId)
        );
        suKienViPham.add(moi);
        chuTinTheoSuKien.put(moi.id(), chuTinId);
    }

    public synchronized List<String> cacHanhDongNhatKy() {
        return nhatKy.stream().map(AuditRow::hanhDong).toList();
    }

    public synchronized void clear() {
        yeuCauTheoId.clear();
        replayTheoKhoa.clear();
        suKienViPham.clear();
        chuTinTheoSuKien.clear();
        nhatKy.clear();
    }

    // ------------------------------------------------------------------ Đọc

    @Override
    public synchronized TrangTaiKhoan timTaiKhoan(BoLocTaiKhoan boLoc, int trang, int kichThuoc) {
        List<TaiKhoanRow> tatCa = taiKhoanRepository.findAllForAdminListing().stream()
                .filter(tk -> khopBoLoc(tk, boLoc))
                .sorted(Comparator.comparing((TaiKhoan tk) -> tk.getEmail().toLowerCase(Locale.ROOT))
                        .thenComparing(TaiKhoan::getId))
                .map(InMemoryQuanTriTaiKhoanRepository::sangRow)
                .toList();
        return new TrangTaiKhoan(catTrang(tatCa, trang, kichThuoc), tatCa.size());
    }

    @Override
    public Optional<TaiKhoanRow> docTaiKhoanKhongKhoa(UUID taiKhoanId) {
        return taiKhoanRepository.findById(taiKhoanId).map(InMemoryQuanTriTaiKhoanRepository::sangRow);
    }

    @Override
    public Optional<UUID> docTaiKhoanBiDeXuatKhongKhoa(UUID yeuCauId) {
        return Optional.ofNullable(yeuCauTheoId.get(yeuCauId)).map(YeuCauKhoaRow::taiKhoanBiDeXuatId);
    }

    @Override
    public synchronized TrangYeuCauKhoa timYeuCauKhoa(String trangThai, int trang, int kichThuoc) {
        List<YeuCauKhoaChiTiet> tatCa = yeuCauTheoId.values().stream()
                .filter(y -> trangThai == null || trangThai.equals(y.trangThai()))
                .sorted(Comparator.comparing(YeuCauKhoaRow::taoLuc).reversed().thenComparing(YeuCauKhoaRow::id))
                .map(y -> new YeuCauKhoaChiTiet(
                        y,
                        docTaiKhoanKhongKhoa(y.taiKhoanBiDeXuatId()).orElse(null),
                        docTaiKhoanKhongKhoa(y.nguoiDeXuatId()).orElse(null)
                ))
                .toList();
        return new TrangYeuCauKhoa(catTrang(tatCa, trang, kichThuoc), tatCa.size());
    }

    @Override
    public Optional<BanGhiReplay> timReplay(UUID taiKhoanId, String loaiThaoTac, String maYDinh) {
        return Optional.ofNullable(replayTheoKhoa.get(khoaReplay(taiKhoanId, loaiThaoTac, maYDinh)));
    }

    // ------------------------------------------------------------------ Trong giao dịch

    @Override
    public void khoaPhienChuaThuHoiTrongGiaoDich(UUID taiKhoanId) {
        // Khóa JVM của CurrentPermissionAndCsrfService đã tuần tự hóa các thao tác trên cùng tài khoản.
    }

    @Override
    public Optional<YeuCauKhoaRow> khoaYeuCauKhoaTrongGiaoDich(UUID yeuCauId) {
        return Optional.ofNullable(yeuCauTheoId.get(yeuCauId));
    }

    @Override
    public synchronized List<YeuCauKhoaRow> khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(UUID taiKhoanId) {
        return yeuCauTheoId.values().stream()
                .filter(y -> y.taiKhoanBiDeXuatId().equals(taiKhoanId))
                .sorted(Comparator.comparing(YeuCauKhoaRow::id))
                .toList();
    }

    @Override
    public Optional<BanGhiReplay> timReplayTrongGiaoDich(UUID taiKhoanId, String loaiThaoTac, String maYDinh) {
        return timReplay(taiKhoanId, loaiThaoTac, maYDinh);
    }

    @Override
    public synchronized List<SuKienViPhamRow> docSuKienViPhamCuaChuTinTrongGiaoDich(UUID chuTinId) {
        return suKienViPham.stream()
                .filter(s -> chuTinId.equals(chuTinTheoSuKien.get(s.id())))
                .sorted(Comparator.comparing(SuKienViPhamRow::thoiDiem).thenComparing(SuKienViPhamRow::id))
                .toList();
    }

    @Override
    public synchronized void taoYeuCauKhoaTrongGiaoDich(YeuCauKhoaRow yeuCau) {
        boolean daCoChoAdmin = yeuCauTheoId.values().stream()
                .anyMatch(y -> y.taiKhoanBiDeXuatId().equals(yeuCau.taiKhoanBiDeXuatId())
                        && YEU_CAU_CHO_ADMIN.equals(y.trangThai()));
        if (daCoChoAdmin && YEU_CAU_CHO_ADMIN.equals(yeuCau.trangThai())) {
            throw new DuplicateKeyException("uq_yeu_cau_khoa_cho_admin");
        }
        yeuCauTheoId.put(yeuCau.id(), yeuCau);
    }

    @Override
    public synchronized void capNhatQuyetDinhYeuCauKhoaTrongGiaoDich(
            UUID yeuCauId, String trangThaiMoi, UUID nguoiQuyetDinhId, Instant quyetDinhLuc, String lyDoQuyetDinh
    ) {
        YeuCauKhoaRow cu = yeuCauTheoId.get(yeuCauId);
        if (cu == null || !YEU_CAU_CHO_ADMIN.equals(cu.trangThai())) {
            throw new IllegalStateException("Phiếu khóa " + yeuCauId + " không còn ở trạng thái cho_admin.");
        }
        yeuCauTheoId.put(yeuCauId, new YeuCauKhoaRow(
                cu.id(), cu.taiKhoanBiDeXuatId(), cu.nguoiDeXuatId(), trangThaiMoi, cu.lyDoDeXuat(),
                cu.snapshotCanCuJson(), cu.taoLuc(), nguoiQuyetDinhId, quyetDinhLuc, lyDoQuyetDinh
        ));
    }

    @Override
    public synchronized void luuReplayTrongGiaoDich(
            UUID taiKhoanId, String loaiThaoTac, String maYDinh, String duLieuBam, String ketQuaJson, Instant taoLuc
    ) {
        String khoa = khoaReplay(taiKhoanId, loaiThaoTac, maYDinh);
        if (replayTheoKhoa.putIfAbsent(khoa, new BanGhiReplay(duLieuBam, ketQuaJson)) != null) {
            throw new DuplicateKeyException("uq_yeu_cau_y_dinh");
        }
    }

    @Override
    public synchronized void ghiNhatKyTaiKhoanTrongGiaoDich(
            UUID nguoiThucHienId, UUID taiKhoanMucTieuId, String hanhDong, String duLieuTruocSauJson, String lyDo,
            Instant thoiDiem
    ) {
        nhatKy.add(new AuditRow(nguoiThucHienId, taiKhoanMucTieuId, hanhDong, duLieuTruocSauJson, lyDo, thoiDiem));
    }

    // ------------------------------------------------------------------ Tiện ích

    private static String khoaReplay(UUID taiKhoanId, String loai, String maYDinh) {
        return taiKhoanId + "|" + loai + "|" + maYDinh;
    }

    private static boolean khopBoLoc(TaiKhoan tk, BoLocTaiKhoan boLoc) {
        if (boLoc == null) {
            return true;
        }
        if (boLoc.vaiTro() != null && !boLoc.vaiTro().equals(tk.getVaiTro().getGiaTri())) {
            return false;
        }
        if (boLoc.trangThai() != null && !boLoc.trangThai().equals(tk.getTrangThai().getGiaTri())) {
            return false;
        }
        if (boLoc.tuKhoa() != null) {
            String k = boLoc.tuKhoa().toLowerCase(Locale.ROOT);
            return chua(tk.getEmail(), k) || chua(tk.getHoTen(), k) || chua(tk.getSoDienThoai(), k);
        }
        return true;
    }

    private static boolean chua(String s, String k) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(k);
    }

    private static TaiKhoanRow sangRow(TaiKhoan tk) {
        return new TaiKhoanRow(
                tk.getId(), tk.getEmail(), tk.getHoTen(), tk.getSoDienThoai(),
                tk.getVaiTro().getGiaTri(), tk.getTrangThai().getGiaTri(), tk.isEmailDaXacMinh()
        );
    }

    private static <T> List<T> catTrang(List<T> tatCa, int trang, int kichThuoc) {
        long tu = (long) trang * kichThuoc;
        if (tu >= tatCa.size()) {
            return List.of();
        }
        int den = (int) Math.min(tatCa.size(), tu + kichThuoc);
        return List.copyOf(tatCa.subList((int) tu, den));
    }
}
