package com.realestates.backend.report.infrastructure;

import com.realestates.backend.report.domain.KiemTraDauVaoBaoCao;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2.AnhBangChungBaoCaoTruyCap;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository.TinLuuTru;
import com.realestates.backend.report.domain.BaoCaoViPhamRepository;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham;
import com.realestates.backend.report.domain.QuyTacGuiBaoCaoViPham.KetQuaKiemTraMucTieu;
import com.realestates.backend.report.dto.BaoCaoGhiKetQua;
import java.time.Clock;
import java.time.Instant;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryBaoCaoViPhamRepository implements BaoCaoViPhamRepository, AnhBangChungRepository {

    public static final String TRANG_THAI_DA_DONG = "da_dong";
    public static final String LY_DO_DONG_TIN_DA_XOA = "tin_da_xoa";

    public record BaoCaoLuuTru(
            UUID id,
            UUID tinId,
            UUID nguoiGuiId,
            UUID phienBanThamChieuId,
            String lyDo,
            String moTa,
            String trangThai,
            Instant guiLuc,
            String lyDoDong,
            Instant dongLuc,
            UUID phienBanKetLuanId,
            UUID nguoiXuLyId,
            Instant xuLyLuc,
            String lyDoQuyetDinh
    ) {
        public BaoCaoLuuTru(
                UUID id,
                UUID tinId,
                UUID nguoiGuiId,
                UUID phienBanThamChieuId,
                String lyDo,
                String moTa,
                String trangThai,
                Instant guiLuc
        ) {
            this(id, tinId, nguoiGuiId, phienBanThamChieuId, lyDo, moTa, trangThai, guiLuc, null, null, null, null, null, null);
        }

        public BaoCaoLuuTru(
                UUID id,
                UUID tinId,
                UUID nguoiGuiId,
                UUID phienBanThamChieuId,
                String lyDo,
                String moTa,
                String trangThai,
                Instant guiLuc,
                String lyDoDong,
                Instant dongLuc
        ) {
            this(id, tinId, nguoiGuiId, phienBanThamChieuId, lyDo, moTa, trangThai, guiLuc, lyDoDong, dongLuc, null, null, null, null);
        }
    }

    public record AnhBangChungLuuTru(
            AnhTam tep,
            UUID baoCaoId,
            Integer thuTu,
            String trangThai
    ) {
        public UUID id() {
            return tep.id();
        }

        public UUID nguoiTaiId() {
            return tep.nguoiTaiId();
        }
    }

    public record AuditBaoCaoLuuTru(
            UUID id,
            UUID nguoiThucHienId,
            UUID tinId,
            UUID phienBanTinId,
            String hanhDong,
            String duLieuTruocSauJson,
            String lyDo,
            Instant thoiDiem
    ) {
    }

    public record ThongBaoLuuTru(
            UUID id,
            UUID nguoiNhanId,
            UUID baoCaoId,
            String loaiThongBao,
            String tieuDe,
            String noiDung,
            boolean daDoc,
            Instant taoLuc
    ) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final InMemoryTinDangRepository tinDangRepository;
    private final QuanTriTaiKhoanRepository quanTriTaiKhoanRepository;

    private final ConcurrentMap<UUID, BaoCaoLuuTru> baoCaoTheoId = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Instant> anhBangChungTaoLuc = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, AnhBangChungLuuTru> anhBangChungTheoId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, KetQuaYeuCauGuiBaoCao> yeuCauGhiTheoKhoa = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, AuditBaoCaoLuuTru> auditTheoId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ThongBaoLuuTru> thongBaoTheoKhoa = new ConcurrentHashMap<>();

    public InMemoryBaoCaoViPhamRepository(InMemoryTinDangRepository tinDangRepository,
                                          QuanTriTaiKhoanRepository quanTriTaiKhoanRepository) {
        this.tinDangRepository = Objects.requireNonNull(tinDangRepository, "tinDangRepository không được null");
        this.quanTriTaiKhoanRepository = Objects.requireNonNull(quanTriTaiKhoanRepository);
        this.tinDangRepository.dangKyXuLyKhiXoaTin(this::dongBaoCaoChoXuLyKhiXoaTin);
    }

    @Override
    public synchronized void ghiAnhChoTai(AnhTam anh) {
        if (anhBangChungTheoId.putIfAbsent(anh.id(), new AnhBangChungLuuTru(anh, null, null, "cho_tai")) != null) {
            throw new IllegalStateException("ID ảnh bằng chứng đã tồn tại.");
        }
        anhBangChungTaoLuc.put(anh.id(), Instant.now());
    }

    @Override
    public synchronized boolean xacNhanDaTai(UUID id) {
        AnhBangChungLuuTru anh = anhBangChungTheoId.get(id);
        if (anh == null || !"cho_tai".equals(anh.trangThai())) {
            return false;
        }
        anhBangChungTheoId.put(id, new AnhBangChungLuuTru(anh.tep(), null, null, MaTranQuyenSprint2.ANH_TAM));
        return true;
    }

    @Override
    public synchronized KetQuaBoAnh boAnhChoTai(AnhTam anh) {
        AnhBangChungLuuTru hienCo = anhBangChungTheoId.get(anh.id());
        if (hienCo != null && "cho_tai".equals(hienCo.trangThai())) {
            anhBangChungTheoId.put(anh.id(), new AnhBangChungLuuTru(hienCo.tep(), null, null, "cho_don"));
            return new KetQuaBoAnh(true, Optional.of(anh.id()));
        }
        if (hienCo != null && !"cho_don".equals(hienCo.trangThai())) {
            return new KetQuaBoAnh(false, Optional.empty());
        }
        AnhTam choDon = new AnhTam(UUID.randomUUID(), anh.nguoiTaiId(), anh.khoaTep(), anh.mimeType(),
                anh.kichThuocByte());
        anhBangChungTheoId.put(choDon.id(), new AnhBangChungLuuTru(choDon, null, null, "cho_don"));
        anhBangChungTaoLuc.put(choDon.id(), Instant.now());
        return new KetQuaBoAnh(true, Optional.of(choDon.id()));
    }

    @Override
    public synchronized void danhDauAnhQuaHanChoDon(Instant mocHetHan) {
        anhBangChungTheoId.replaceAll((id, anh) ->
                (MaTranQuyenSprint2.ANH_TAM.equals(anh.trangThai()) || "cho_tai".equals(anh.trangThai()))
                        && !anhBangChungTaoLuc.getOrDefault(id, Instant.MAX).isAfter(mocHetHan)
                        ? new AnhBangChungLuuTru(anh.tep(), null, null, "cho_don")
                        : anh);
    }

    @Override
    public synchronized List<AnhChoDon> layAnhChoDon(int gioiHan, int boQua) {
        return anhBangChungTheoId.values().stream()
                .filter(anh -> "cho_don".equals(anh.trangThai()))
                .sorted(java.util.Comparator.comparing(anh -> anh.tep().id()))
                .skip(boQua)
                .limit(gioiHan)
                .map(anh -> new AnhChoDon(anh.id(), anh.tep().khoaTep()))
                .toList();
    }

    @Override
    public synchronized void xoaAnhChoDon(UUID id) {
        AnhBangChungLuuTru anh = anhBangChungTheoId.get(id);
        if (anh != null && "cho_don".equals(anh.trangThai())) {
            anhBangChungTheoId.remove(id);
            anhBangChungTaoLuc.remove(id);
        }
    }

    @Override
    public synchronized Optional<AnhDeDoc> timAnhDeDoc(UUID id) {
        AnhBangChungLuuTru anh = anhBangChungTheoId.get(id);
        if (anh == null) {
            return Optional.empty();
        }
        UUID chuTinId = null;
        boolean thuocCanCu = false;
        if (anh.baoCaoId() != null) {
            BaoCaoLuuTru baoCao = baoCaoTheoId.get(anh.baoCaoId());
            if (baoCao != null && anh.nguoiTaiId().equals(baoCao.nguoiGuiId())) {
                chuTinId = tinDangRepository.timTinTheoId(baoCao.tinId()).map(TinLuuTru::chuId).orElse(null);
                thuocCanCu = chuTinId != null && thuocCanCuPhieuKhoa(chuTinId, baoCao);
            }
        }
        return Optional.of(new AnhDeDoc(new AnhBangChungBaoCaoTruyCap(
                anh.trangThai(), anh.nguoiTaiId(), anh.baoCaoId(), chuTinId, thuocCanCu),
                anh.tep().khoaTep(), anh.tep().mimeType()));
    }

    @Override
    public Optional<UUID> docChuTinKhongKhoa(UUID tinId) {
        if (tinId == null) {
            return Optional.empty();
        }
        return tinDangRepository.timTinTheoId(tinId).map(TinLuuTru::chuId);
    }

    @Override
    public synchronized Optional<KetQuaYeuCauGuiBaoCao> timYeuCauGuiBaoCao(UUID nguoiGuiId, String maYDinh) {
        if (nguoiGuiId == null || maYDinh == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(yeuCauGhiTheoKhoa.get(khoaYeuCau(nguoiGuiId, maYDinh)));
    }

    @Override
    public synchronized KetQuaGhiBaoCao ghiBaoCaoTrongTransaction(DuLieuGhiBaoCao duLieu, Clock clock) {
        UUID nguoiGuiId = duLieu.nguoiGui().getTaiKhoanId();

        // Bước 4: Kiểm tra Replay trước khi kiểm tra trạng thái động của tin và biên 24 giờ (AC-06.4)
        String khoaYeuCau = khoaYeuCau(nguoiGuiId, duLieu.maYDinh());
        KetQuaYeuCauGuiBaoCao daLuu = yeuCauGhiTheoKhoa.get(khoaYeuCau);
        if (daLuu != null) {
            if (!daLuu.duLieuBam().equals(duLieu.duLieuBam())) {
                throw new LoiNghiepVuBaoCaoException(
                        LoaiLoiBaoCao.XUNG_DOT_MA_Y_DINH,
                        "Mã Idempotency-Key đã được sử dụng cho một nội dung báo cáo khác."
                );
            }
            return new KetQuaGhiBaoCao(daLuu.ketQua(), true);
        }

        // Bước 5a: Kiểm tra tin mục tiêu và trạng thái chủ tin dưới khóa (AC-06.3, QD-S2-01)
        TinLuuTru tin = tinDangRepository.timTinTheoId(duLieu.tinId()).orElse(null);
        UUID chuTinId = tin != null ? tin.chuId() : null;
        TrangThaiTaiKhoan trangThaiChuTin = null;
        if (chuTinId != null) {
            TaiKhoan chuTin = duLieu.taiKhoanDaKhoa().get(chuTinId);
            if (chuTin == null) {
                throw new ChuTinChuaDuocKhoaException(chuTinId);
            }
            trangThaiChuTin = chuTin.getTrangThai();
        }

        KetQuaKiemTraMucTieu danhGia = QuyTacGuiBaoCaoViPham.danhGiaTinMucTieu(
                duLieu.nguoiGui(),
                chuTinId,
                trangThaiChuTin,
                tin != null ? tin.trangThai() : null,
                tin != null ? tin.phienBanDaDuyetId() : null
        );
        switch (danhGia) {
            case KHONG_TIM_THAY_HOAC_RIENG_TU -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.TIN_KHONG_TON_TAI_HOAC_RIENG_TU,
                    "Không tìm thấy tài nguyên yêu cầu."
            );
            case CHU_TIN_TU_BAO_CAO -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.CHU_TIN_TU_BAO_CAO,
                    "Chủ tin không được phép tự báo cáo vi phạm tin đăng của chính mình."
            );
            case TIN_DANG_CHO_KIEM_DUYET -> throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.TIN_DANG_CHO_KIEM_DUYET,
                    "Tin đăng đang chờ kiểm duyệt lại. Bạn có thể gửi báo cáo khi tin được duyệt và đủ điều kiện công khai."
            );
            case HOP_LE -> {
                // Tiếp tục kiểm biên 24 giờ
            }
        }

        // Bước 5b: Đếm số báo cáo của (nguoi_gui_id, tin_id) trong cửa sổ 24 giờ trượt đóng [mocHienTai - 24h, mocHienTai]
        Instant mocHienTai = clock.instant();
        long soBaoCao24Gio = baoCaoTheoId.values().stream()
                .filter(bc -> bc.nguoiGuiId().equals(nguoiGuiId) && bc.tinId().equals(duLieu.tinId()))
                .filter(bc -> QuyTacGuiBaoCaoViPham.namTrongCuaSo24Gio(bc.guiLuc(), mocHienTai))
                .count();
        if (QuyTacGuiBaoCaoViPham.daDatGioiHan24Gio(soBaoCao24Gio)) {
            throw new LoiNghiepVuBaoCaoException(
                    LoaiLoiBaoCao.VUOT_HAN_MUC_24_GIO,
                    "Bạn đã đạt giới hạn tối đa 5 báo cáo cho tin đăng này trong vòng 24 giờ."
            );
        }

        // Bước 5c: Kiểm tra ảnh bằng chứng tạm thuộc đúng người gửi (Bậc [7])
        List<UUID> anhIds = duLieu.anhIds();
        if (!anhIds.isEmpty()) {
            List<UUID> orderedAnhIds = MaTranQuyenSprint2.sapXepThuTuKhoaUuid(anhIds);
            for (UUID anhId : orderedAnhIds) {
                AnhBangChungLuuTru anh = anhBangChungTheoId.get(anhId);
                if (anh == null
                        || !nguoiGuiId.equals(anh.nguoiTaiId())
                        || !MaTranQuyenSprint2.ANH_TAM.equals(anh.trangThai())
                        || anh.baoCaoId() != null) {
                    throw new LoiNghiepVuBaoCaoException(
                            LoaiLoiBaoCao.ANH_BANG_CHUNG_KHONG_HOP_LE,
                            "Danh sách ảnh bằng chứng chứa ảnh không tồn tại, không ở trạng thái tạm hoặc không thuộc người gửi."
                    );
                }
                Instant taoLuc = anhBangChungTaoLuc.get(anhId);
                if (taoLuc != null && KiemTraDauVaoBaoCao.anhTamDaHetHan(taoLuc, clock.instant())) {
                    throw new LoiNghiepVuBaoCaoException(
                            LoaiLoiBaoCao.ANH_BANG_CHUNG_KHONG_HOP_LE,
                            "Ảnh bằng chứng đã quá hạn 1 giờ, vui lòng tải lại.");
                }
            }
        }

        // Bước 6: Ghi báo cáo, gắn ảnh bằng chứng, lưu snapshot Replay và audit
        UUID baoCaoId = UUID.randomUUID();
        UUID phienBanThamChieuId = tin.phienBanDaDuyetId();
        BaoCaoLuuTru baoCaoMoi = new BaoCaoLuuTru(
                baoCaoId,
                duLieu.tinId(),
                nguoiGuiId,
                phienBanThamChieuId,
                duLieu.lyDo(),
                duLieu.moTa(),
                QuyTacGuiBaoCaoViPham.TRANG_THAI_CHO_XU_LY,
                mocHienTai,
                null,
                null
        );
        baoCaoTheoId.put(baoCaoId, baoCaoMoi);

        for (int i = 0; i < anhIds.size(); i++) {
            UUID anhId = anhIds.get(i);
            AnhBangChungLuuTru cu = anhBangChungTheoId.get(anhId);
            anhBangChungTheoId.put(anhId, new AnhBangChungLuuTru(
                    cu.tep(),
                    baoCaoId,
                    i + 1,
                    MaTranQuyenSprint2.ANH_DA_GAN
            ));
        }

        BaoCaoGhiKetQua ketQua = new BaoCaoGhiKetQua(
                baoCaoId,
                duLieu.tinId(),
                phienBanThamChieuId,
                QuyTacGuiBaoCaoViPham.TRANG_THAI_CHO_XU_LY,
                duLieu.lyDo(),
                duLieu.moTa(),
                anhIds,
                mocHienTai
        );
        yeuCauGhiTheoKhoa.put(khoaYeuCau, new KetQuaYeuCauGuiBaoCao(duLieu.duLieuBam(), ketQua));

        UUID auditId = UUID.randomUUID();
        auditTheoId.put(auditId, new AuditBaoCaoLuuTru(
                auditId,
                nguoiGuiId,
                duLieu.tinId(),
                phienBanThamChieuId,
                QuyTacGuiBaoCaoViPham.HANH_DONG_AUDIT_GUI_BAO_CAO,
                taoAuditJson(ketQua),
                duLieu.lyDo(),
                mocHienTai
        ));

        return new KetQuaGhiBaoCao(ketQua, false);
    }

    @Override
    public synchronized void danhDauAnhBangChungTamChoDon(UUID nguoiTaiId, List<UUID> anhIds) {
        if (nguoiTaiId == null || anhIds == null || anhIds.isEmpty()) {
            return;
        }
        for (UUID anhId : MaTranQuyenSprint2.sapXepThuTuKhoaUuid(anhIds)) {
            AnhBangChungLuuTru anh = anhBangChungTheoId.get(anhId);
            if (anh != null
                    && nguoiTaiId.equals(anh.nguoiTaiId())
                    && MaTranQuyenSprint2.ANH_TAM.equals(anh.trangThai())
                    && anh.baoCaoId() == null) {
                anhBangChungTheoId.put(anhId, new AnhBangChungLuuTru(
                        anh.tep(),
                        null,
                        null,
                        "cho_don"
                ));
            }
        }
    }

    /**
     * Đồng bộ hành vi với PostgreSqlTinDangRepository.dongBaoCaoChoXuLy:
     * khi chủ tin xóa tin, tự động đóng mọi báo cáo đang cho_xu_ly sang da_dong (ly_do_dong = 'tin_da_xoa').
     */
    public synchronized int dongBaoCaoChoXuLyKhiXoaTin(UUID tinId, Instant dongLuc) {
        if (tinId == null) {
            return 0;
        }
        Instant thoiDiemDong = dongLuc != null ? dongLuc : Instant.now();
        int soLuongDong = 0;
        for (Map.Entry<UUID, BaoCaoLuuTru> entry : baoCaoTheoId.entrySet()) {
            BaoCaoLuuTru bc = entry.getValue();
            if (tinId.equals(bc.tinId()) && QuyTacGuiBaoCaoViPham.TRANG_THAI_CHO_XU_LY.equals(bc.trangThai())) {
                baoCaoTheoId.put(bc.id(), new BaoCaoLuuTru(
                        bc.id(),
                        bc.tinId(),
                        bc.nguoiGuiId(),
                        bc.phienBanThamChieuId(),
                        bc.lyDo(),
                        bc.moTa(),
                        TRANG_THAI_DA_DONG,
                        bc.guiLuc(),
                        LY_DO_DONG_TIN_DA_XOA,
                        thoiDiemDong
                ));
                ghiThongBaoAnToan(
                        bc.nguoiGuiId(),
                        bc.id(),
                        "bao_cao_dong_tin_xoa",
                        "Báo cáo đã được đóng",
                        "Tin đăng bạn báo cáo đã được chủ tin xóa trước khi kiểm duyệt viên xử lý.",
                        thoiDiemDong
                );
                soLuongDong++;
            }
        }
        return soLuongDong;
    }

    // Các phương thức dùng chung với InMemoryKiemDuyetBaoCaoRepository và fixture kiểm thử
    public synchronized List<BaoCaoLuuTru> layTatCaBaoCao() {
        return List.copyOf(baoCaoTheoId.values());
    }

    public synchronized Optional<BaoCaoLuuTru> timBaoCaoTheoId(UUID baoCaoId) {
        return baoCaoId == null ? Optional.empty() : Optional.ofNullable(baoCaoTheoId.get(baoCaoId));
    }

    /** Cùng điều kiện với truy vấn PostgreSQL: báo cáo đã xác nhận và nằm trong căn cứ một phiếu khóa của chủ tin. */
    private boolean thuocCanCuPhieuKhoa(UUID chuTinId, BaoCaoLuuTru baoCao) {
        if (!"da_xac_nhan".equals(baoCao.trangThai())) {
            return false;
        }
        String id = baoCao.id().toString();
        return quanTriTaiKhoanRepository.khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(chuTinId).stream()
                .anyMatch(phieu -> {
                    JsonNode baoCaoIds = JSON.readTree(phieu.snapshotCanCuJson()).path("baoCaoIds");
                    return baoCaoIds.isArray()
                            && baoCaoIds.valueStream().anyMatch(muc -> id.equals(muc.asString("")));
                });
    }

    public synchronized void capNhatBaoCao(BaoCaoLuuTru baoCao) {
        Objects.requireNonNull(baoCao, "baoCao không được null");
        baoCaoTheoId.put(baoCao.id(), baoCao);
    }

    public synchronized List<AnhBangChungLuuTru> layAnhBangChungTheoBaoCao(UUID baoCaoId) {
        if (baoCaoId == null) {
            return List.of();
        }
        return anhBangChungTheoId.values().stream()
                .filter(a -> baoCaoId.equals(a.baoCaoId()) && MaTranQuyenSprint2.ANH_DA_GAN.equals(a.trangThai()))
                .sorted(Comparator.comparing(AnhBangChungLuuTru::thuTu, Comparator.nullsLast(Integer::compareTo)))
                .toList();
    }

    public synchronized void ghiAuditBaoCao(AuditBaoCaoLuuTru audit) {
        Objects.requireNonNull(audit, "audit không được null");
        auditTheoId.put(audit.id(), audit);
    }

    public synchronized void ghiThongBaoAnToan(
            UUID nguoiNhanId,
            UUID baoCaoId,
            String loaiThongBao,
            String tieuDe,
            String noiDung,
            Instant taoLuc
    ) {
        if (nguoiNhanId == null || baoCaoId == null || loaiThongBao == null) {
            return;
        }
        String khoa = baoCaoId + "|" + loaiThongBao;
        thongBaoTheoKhoa.putIfAbsent(khoa, new ThongBaoLuuTru(
                UUID.randomUUID(),
                nguoiNhanId,
                baoCaoId,
                loaiThongBao,
                tieuDe,
                noiDung,
                false,
                taoLuc
        ));
    }

    public synchronized List<ThongBaoLuuTru> layThongBaoTheoBaoCao(UUID baoCaoId) {
        if (baoCaoId == null) {
            return List.of();
        }
        return thongBaoTheoKhoa.values().stream()
                .filter(tb -> baoCaoId.equals(tb.baoCaoId()))
                .toList();
    }

    public synchronized List<ThongBaoLuuTru> layThongBaoTheoNguoiNhan(UUID nguoiNhanId) {
        if (nguoiNhanId == null) {
            return List.of();
        }
        return thongBaoTheoKhoa.values().stream()
                .filter(tb -> nguoiNhanId.equals(tb.nguoiNhanId()))
                .toList();
    }

    public synchronized UUID luuAnhBangChungTamChoTest(UUID nguoiTaiId) {
        UUID anhId = UUID.randomUUID();
        ghiAnhChoTai(new AnhTam(anhId, nguoiTaiId, anhId + ".jpg", "image/jpeg", 1));
        xacNhanDaTai(anhId);
        return anhId;
    }

    public synchronized Optional<AnhBangChungLuuTru> timAnhBangChungChoTest(UUID anhId) {
        return Optional.ofNullable(anhBangChungTheoId.get(anhId));
    }

    public synchronized UUID luuBaoCaoChoTest(
            UUID tinId,
            UUID nguoiGuiId,
            UUID phienBanThamChieuId,
            String lyDo,
            String trangThai,
            Instant guiLuc
    ) {
        UUID id = UUID.randomUUID();
        baoCaoTheoId.put(id, new BaoCaoLuuTru(
                id, tinId, nguoiGuiId, phienBanThamChieuId, lyDo, null, trangThai, guiLuc, null, null
        ));
        return id;
    }

    public synchronized List<BaoCaoLuuTru> layBaoCaoTheoTinChoTest(UUID tinId) {
        List<BaoCaoLuuTru> result = new ArrayList<>();
        for (BaoCaoLuuTru bc : baoCaoTheoId.values()) {
            if (bc.tinId().equals(tinId)) {
                result.add(bc);
            }
        }
        return List.copyOf(result);
    }

    public synchronized List<AuditBaoCaoLuuTru> layAuditTheoTinChoTest(UUID tinId) {
        return auditTheoId.values().stream()
                .filter(a -> a.tinId().equals(tinId))
                .toList();
    }

    public synchronized void xoaTatCaChoTest() {
        baoCaoTheoId.clear();
        anhBangChungTheoId.clear();
        yeuCauGhiTheoKhoa.clear();
        auditTheoId.clear();
        thongBaoTheoKhoa.clear();
    }

    private static String khoaYeuCau(UUID nguoiGuiId, String maYDinh) {
        return nguoiGuiId + "|" + QuyTacGuiBaoCaoViPham.LOAI_THAO_TAC_GUI_BAO_CAO + "|" + maYDinh;
    }

    private static String taoAuditJson(BaoCaoGhiKetQua ketQua) {
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("baoCaoId", ketQua.baoCaoId().toString());
        sau.put("trangThai", ketQua.trangThai());
        sau.put("phienBanThamChieuId", ketQua.phienBanThamChieuId().toString());
        sau.put("anhIds", ketQua.anhIds().stream().map(UUID::toString).toList());
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("truoc", null);
        audit.put("sau", sau);
        return ChuanHoaJson.toJsonString(audit);
    }
}
