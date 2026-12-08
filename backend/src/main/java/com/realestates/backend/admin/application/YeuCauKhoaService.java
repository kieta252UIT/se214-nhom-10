package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.BanGhiReplay;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.SuKienViPhamRow;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.YeuCauKhoaRow;
import com.realestates.backend.admin.dto.YeuCauKhoaTaiKhoan;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Phiếu đề xuất khóa tài khoản — UC-14b (KDV) POST /api/moderation/lock-requests: kiểm ngưỡng 3 tin vi phạm và
 * quy tắc đề xuất lại sau khi Admin từ chối (AC-08.4, Q03) bằng {@link MaTranQuyenSprint2#duDieuKienDeXuatKhoa};
 * snapshot căn cứ do server dựng từ se214.su_kien_vi_pham và báo cáo da_xac_nhan.
 */
@Service
public class YeuCauKhoaService {

    static final String THONG_DIEP_GIAN_DOAN = "Chức năng phiếu khóa tài khoản đang tạm gián đoạn. Vui lòng thử lại sau.";

    static final String TRUONG_TAI_KHOAN_BI_DE_XUAT = "taiKhoanBiDeXuatId";
    static final String TRUONG_LY_DO = "lyDo";
    static final String TRUONG_SU_KIEN_VI_PHAM_IDS = "suKienViPhamIds";

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final QuanTriTaiKhoanRepository quanTriRepository;
    private final Clock clock;

    @Autowired
    public YeuCauKhoaService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository
    ) {
        this(permissionAndCsrfService, quanTriRepository, Clock.systemUTC());
    }

    public YeuCauKhoaService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.quanTriRepository = Objects.requireNonNull(quanTriRepository);
        this.clock = Objects.requireNonNull(clock);
    }

    // =================================================================== UC-14b: KDV gửi phiếu đề xuất khóa

    public YeuCauKhoaTaiKhoan taoYeuCauKhoa(String rawSessionCookie, String rawIdempotencyKey, Map<String, Object> payload) {
        return taoYeuCauKhoa(rawSessionCookie, rawIdempotencyKey, () -> payload);
    }

    /** Đọc body (docPayload) chỉ sau khi kiểm phiên + vai trò vòng ngoài: sai vai trò nhận 403 kể cả khi JSON hỏng. */
    public YeuCauKhoaTaiKhoan taoYeuCauKhoa(
            String rawSessionCookie, String rawIdempotencyKey, Supplier<Map<String, Object>> docPayload
    ) {
        // Bước 2: phiên + RBAC vòng ngoài trước khi đọc và kiểm cấu trúc payload
        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.TAO_YEU_CAU_KHOA_TAI_KHOAN, null, null
        );
        Map<String, Object> payload = docPayload.get();
        CurrentPermissionAndCsrfService.kiemTraKhongCoTruongTuKhaiBiCam(payload);
        QuanTriDauVao.kiemTraChiCoTruong(
                payload, List.of(TRUONG_TAI_KHOAN_BI_DE_XUAT, TRUONG_LY_DO, TRUONG_SU_KIEN_VI_PHAM_IDS)
        );
        String maYDinh = QuanTriDauVao.chuanHoaMaYDinh(rawIdempotencyKey);
        UUID mucTieuId = QuanTriDauVao.docUuidBatBuoc(payload, TRUONG_TAI_KHOAN_BI_DE_XUAT);
        String lyDo = QuanTriDauVao.docVanBanBatBuoc(payload, TRUONG_LY_DO);
        List<UUID> suKienDaChon = QuanTriDauVao.docDanhSachUuidTuyChon(payload, TRUONG_SU_KIEN_VI_PHAM_IDS);

        // du_lieu_bam: { taiKhoanBiDeXuatId, lyDo, suKienViPhamIds } (danh sách giữ thứ tự gửi lên, đã loại trùng)
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("taiKhoanBiDeXuatId", QuanTriDauVao.uuidChuThuong(mucTieuId));
        canonical.put("lyDo", lyDo);
        canonical.put("suKienViPhamIds", suKienDaChon.stream().map(QuanTriDauVao::uuidChuThuong).toList());
        String duLieuBam = ChuanHoaJson.bamYeuCau("POST", "/api/moderation/lock-requests", canonical);

        try {
            return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                    rawSessionCookie,
                    ThaoTacNghiepVu.TAO_YEU_CAU_KHOA_TAI_KHOAN,
                    List.of(mucTieuId),
                    null,
                    null,
                    null,
                    payload,
                    (kdv, taiKhoanDaKhoa) -> {
                        // [Bậc 3] Khóa toàn bộ phiếu của tài khoản bị đề xuất (kể cả khi chưa có phiếu nào,
                        // dòng cha tai_khoan đã được giữ FOR UPDATE ở Bậc [1])
                        List<YeuCauKhoaRow> phieuCu =
                                quanTriRepository.khoaCacYeuCauKhoaCuaTaiKhoanTrongGiaoDich(mucTieuId);

                        // Bước 4: Replay (trước mọi kiểm tra trạng thái mục tiêu)
                        Optional<BanGhiReplay> replay = quanTriRepository.timReplayTrongGiaoDich(
                                kdv.getTaiKhoanId(), QuanTriTaiKhoanRepository.LOAI_TAO_YEU_CAU_KHOA, maYDinh
                        );
                        if (replay.isPresent()) {
                            return phatLaiYeuCau(replay.get(), duLieuBam);
                        }

                        // Bước 5: mục tiêu tồn tại, không phải Admin, đang hoạt động, đủ điều kiện đề xuất
                        TaiKhoan mucTieu = taiKhoanDaKhoa.get(mucTieuId);
                        if (mucTieu == null) {
                            throw new AdminNotFoundException("Không tìm thấy tài khoản bị đề xuất.");
                        }
                        if (mucTieu.getVaiTro() == VaiTroTaiKhoan.QUAN_TRI_VIEN) {
                            throw new InsufficientPermissionException(
                                    "Không thể đề xuất khóa tài khoản Quản trị viên."
                            );
                        }
                        if (mucTieu.getTrangThai() != TrangThaiTaiKhoan.HOAT_DONG) {
                            throw new AdminConflictException(
                                    AdminConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE,
                                    "Tài khoản bị đề xuất không còn ở trạng thái hoạt động."
                            );
                        }

                        boolean coPhieuChoAdmin = phieuCu.stream()
                                .anyMatch(p -> QuanTriTaiKhoanRepository.YEU_CAU_CHO_ADMIN.equals(p.trangThai()));
                        if (coPhieuChoAdmin) {
                            throw new AdminConflictException(
                                    AdminConflictException.MA_LOI_YEU_CAU_KHOA_DANG_CHO,
                                    "Tài khoản đã có một phiếu đề xuất khóa đang chờ Quản trị viên."
                            );
                        }
                        Instant mocTuChoiGanNhat = phieuCu.stream()
                                .filter(p -> QuanTriTaiKhoanRepository.YEU_CAU_BI_TU_CHOI.equals(p.trangThai()))
                                .map(YeuCauKhoaRow::quyetDinhLuc)
                                .filter(Objects::nonNull)
                                .max(Instant::compareTo)
                                .orElse(null);

                        List<SuKienViPhamRow> suKien = quanTriRepository.docSuKienViPhamCuaChuTinTrongGiaoDich(mucTieuId);
                        Instant mocViPhamMoiNhat = suKien.stream()
                                .map(SuKienViPhamRow::thoiDiem)
                                .filter(Objects::nonNull)
                                .max(Instant::compareTo)
                                .orElse(null);
                        if (!MaTranQuyenSprint2.duDieuKienDeXuatKhoa(
                                suKien.size(), false, mocTuChoiGanNhat, mocViPhamMoiNhat
                        )) {
                            throw new AdminConflictException(
                                    AdminConflictException.MA_LOI_CHUA_DU_DIEU_KIEN_DE_XUAT_KHOA,
                                    mocTuChoiGanNhat == null
                                            ? "Tài khoản chưa đủ 3 tin vi phạm đã xác nhận để đề xuất khóa."
                                            : "Chưa có tin vi phạm mới được xác nhận sau lần Quản trị viên từ chối gần nhất."
                            );
                        }

                        Set<UUID> idSuKienCuaChu = new LinkedHashSet<>();
                        suKien.forEach(sk -> idSuKienCuaChu.add(sk.id()));
                        for (UUID id : suKienDaChon) {
                            if (!idSuKienCuaChu.contains(id)) {
                                throw QuanTriDauVao.loi(
                                        TRUONG_SU_KIEN_VI_PHAM_IDS,
                                        "Sự kiện vi phạm " + id + " không thuộc tài khoản bị đề xuất."
                                );
                            }
                        }

                        // Bước 6: chèn phiếu cho_admin + audit + snapshot Replay
                        Instant moc = clock.instant();
                        String canCuJson = ChuanHoaJson.toJsonString(
                                taoCanCu(suKien, mocViPhamMoiNhat, mocTuChoiGanNhat, suKienDaChon)
                        );
                        YeuCauKhoaRow moi = new YeuCauKhoaRow(
                                UUID.randomUUID(),
                                mucTieuId,
                                kdv.getTaiKhoanId(),
                                QuanTriTaiKhoanRepository.YEU_CAU_CHO_ADMIN,
                                lyDo,
                                canCuJson,
                                moc,
                                null,
                                null,
                                null
                        );
                        quanTriRepository.taoYeuCauKhoaTrongGiaoDich(moi);

                        YeuCauKhoaTaiKhoan ketQua = QuanTriJson.tuYeuCauKhoa(
                                moi, QuanTriJson.tuTaiKhoan(mucTieu), kdv.getHoTen()
                        );
                        Map<String, Object> sauAudit = new LinkedHashMap<>();
                        sauAudit.put("yeuCauId", moi.id().toString());
                        sauAudit.put("trangThai", moi.trangThai());
                        sauAudit.put("soTinViPham", suKien.size());
                        quanTriRepository.ghiNhatKyTaiKhoanTrongGiaoDich(
                                kdv.getTaiKhoanId(),
                                mucTieuId,
                                "tao_yeu_cau_khoa",
                                QuanTriTaiKhoanService.taoTruocSau(null, sauAudit),
                                lyDo,
                                moc
                        );
                        quanTriRepository.luuReplayTrongGiaoDich(
                                kdv.getTaiKhoanId(),
                                QuanTriTaiKhoanRepository.LOAI_TAO_YEU_CAU_KHOA,
                                maYDinh,
                                duLieuBam,
                                QuanTriJson.taoSnapshot(201, QuanTriJson.yeuCauKhoaSangMap(ketQua)),
                                moc
                        );
                        return ketQua;
                    }
            );
        } catch (DuplicateKeyException ex) {
            return phatLaiSauTrungKhoa(rawSessionCookie, maYDinh, duLieuBam);
        } catch (DataAccessException ex) {
            // Lỗi CSDL khác (mất kết nối, timeout, 42501...) -> 503 thay vì 500; lỗi nghiệp vụ không phải DataAccessException
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    /** Hai KDV cùng gửi: unique uq_yeu_cau_khoa_cho_admin; cùng ý định: uq_yeu_cau_y_dinh. */
    private YeuCauKhoaTaiKhoan phatLaiSauTrungKhoa(String rawSessionCookie, String maYDinh, String duLieuBam) {
        PrincipalPhienHienTai kdv = permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.TAO_YEU_CAU_KHOA_TAI_KHOAN, null, null
        );
        Optional<BanGhiReplay> replay;
        try {
            replay = quanTriRepository.timReplay(
                    kdv.getTaiKhoanId(), QuanTriTaiKhoanRepository.LOAI_TAO_YEU_CAU_KHOA, maYDinh
            );
        } catch (DataAccessException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
        if (replay.isPresent()) {
            return phatLaiYeuCau(replay.get(), duLieuBam);
        }
        throw new AdminConflictException(
                AdminConflictException.MA_LOI_YEU_CAU_KHOA_DANG_CHO,
                "Tài khoản đã có một phiếu đề xuất khóa đang chờ Quản trị viên."
        );
    }

    // =================================================================== Tiện ích

    /**
     * Snapshot căn cứ do server dựng từ CSDL. Khóa {@code baoCaoIds} là danh sách phẳng các báo cáo da_xac_nhan
     * dùng cho kiểm quyền đọc ảnh bằng chứng của Admin (QD-S2-02 diện 3:
     * {@code snapshot_can_cu -> 'baoCaoIds' ? bao_cao_id}).
     */
    static Map<String, Object> taoCanCu(
            List<SuKienViPhamRow> suKien,
            Instant mocViPhamMoiNhat,
            Instant mocTuChoiGanNhat,
            List<UUID> suKienDaChon
    ) {
        List<Map<String, Object>> dsSuKien = new ArrayList<>();
        List<String> baoCaoIds = new ArrayList<>();
        for (SuKienViPhamRow sk : suKien) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", sk.id().toString());
            m.put("tinId", sk.tinId().toString());
            m.put("phienBanKetLuanId", sk.phienBanKetLuanId().toString());
            m.put("thoiDiem", sk.thoiDiem().toString());
            List<String> ids = sk.baoCaoDaXacNhanIds().stream().map(UUID::toString).toList();
            m.put("baoCaoIds", ids);
            dsSuKien.add(m);
            for (String id : ids) {
                if (!baoCaoIds.contains(id)) {
                    baoCaoIds.add(id);
                }
            }
        }
        Map<String, Object> canCu = new LinkedHashMap<>();
        canCu.put("soTinViPham", suKien.size());
        canCu.put("mocViPhamMoiNhat", mocViPhamMoiNhat != null ? mocViPhamMoiNhat.toString() : null);
        canCu.put("mocTuChoiGanNhat", mocTuChoiGanNhat != null ? mocTuChoiGanNhat.toString() : null);
        canCu.put("suKienViPham", dsSuKien);
        canCu.put("baoCaoIds", baoCaoIds);
        canCu.put("suKienViPhamDaChon", suKienDaChon.stream().map(UUID::toString).toList());
        return canCu;
    }

    private static YeuCauKhoaTaiKhoan phatLaiYeuCau(BanGhiReplay replay, String duLieuBamMoi) {
        kiemTraKhopBam(replay, duLieuBamMoi);
        JsonNode body = QuanTriJson.docBodySnapshot(replay.ketQuaJson());
        return QuanTriJson.yeuCauKhoaTuNode(body);
    }

    private static void kiemTraKhopBam(BanGhiReplay replay, String duLieuBamMoi) {
        if (!replay.duLieuBam().equals(duLieuBamMoi)) {
            throw new AdminConflictException(
                    AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung yêu cầu khác."
            );
        }
    }
}
