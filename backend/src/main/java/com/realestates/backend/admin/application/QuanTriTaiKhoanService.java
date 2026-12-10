package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.BanGhiReplay;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.BoLocTaiKhoan;
import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository.TrangTaiKhoan;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.dto.TrangTaiKhoanQuanTri;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.admin.exception.AdminNotFoundException;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * UC-15/16 (S2-07): danh sách tài khoản, cập nhật hồ sơ và vai trò; UC-18 (S2-09): mở khóa có căn cứ email.
 * Quyền luôn đọc từ se214.tai_khoan / se214.phien_xac_thuc trên kho chính và kiểm lại dưới khóa trong giao dịch ghi
 * (S2-02 Bảng 1 nguyên tắc 1–2, Bảng 3 §3.1 sáu bước, Bảng 4 thứ tự khóa đa tài khoản).
 */
@Service
public class QuanTriTaiKhoanService {

    static final String THONG_DIEP_GIAN_DOAN = "Chức năng quản trị tài khoản đang tạm gián đoạn. Vui lòng thử lại sau.";

    static final String TRUONG_HO_TEN = "hoTen";
    static final String TRUONG_SO_DIEN_THOAI = "soDienThoai";
    static final String TRUONG_VAI_TRO = "vaiTro";
    static final String TRUONG_LY_DO = "lyDo";
    static final String TRUONG_CAN_CU_EMAIL = "canCuEmail";

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final QuanTriTaiKhoanRepository quanTriRepository;
    private final TaiKhoanRepository taiKhoanRepository;
    private final Clock clock;

    @Autowired
    public QuanTriTaiKhoanService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository,
            TaiKhoanRepository taiKhoanRepository
    ) {
        this(permissionAndCsrfService, quanTriRepository, taiKhoanRepository, Clock.systemUTC());
    }

    public QuanTriTaiKhoanService(
            CurrentPermissionAndCsrfService permissionAndCsrfService,
            QuanTriTaiKhoanRepository quanTriRepository,
            TaiKhoanRepository taiKhoanRepository,
            Clock clock
    ) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.quanTriRepository = Objects.requireNonNull(quanTriRepository);
        this.taiKhoanRepository = Objects.requireNonNull(taiKhoanRepository);
        this.clock = Objects.requireNonNull(clock);
    }

    // =================================================================== GET /api/admin/accounts

    public TrangTaiKhoanQuanTri layDanhSachTaiKhoan(
            String rawSessionCookie,
            String rawTuKhoa,
            String rawVaiTro,
            String rawTrangThai,
            String rawTrang,
            String rawKichThuoc
    ) {
        // Kiểm phiên + RBAC trước khi kiểm tham số để khách/sai vai trò nhận đúng 401/403
        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.TAO_CAP_NHAT_KHOA_MO_KHOA_TAI_KHOAN, null, null
        );
        QuanTriDauVao.PhanTrang phanTrang = QuanTriDauVao.docPhanTrang(rawTrang, rawKichThuoc);
        BoLocTaiKhoan boLoc = new BoLocTaiKhoan(
                QuanTriDauVao.docTuKhoa(rawTuKhoa),
                QuanTriDauVao.docBoLocVaiTro(rawVaiTro),
                QuanTriDauVao.docBoLocTrangThaiTaiKhoan(rawTrangThai)
        );
        TrangTaiKhoan trang;
        try {
            trang = quanTriRepository.timTaiKhoan(boLoc, phanTrang.trang(), phanTrang.kichThuoc());
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
        List<TaiKhoanQuanTri> noiDung = trang.noiDung().stream().map(QuanTriJson::tuTaiKhoanRow).toList();
        return new TrangTaiKhoanQuanTri(noiDung, phanTrang.trang(), phanTrang.kichThuoc(), trang.tongSo());
    }

    // =================================================================== PATCH /api/admin/accounts/{accountId}

    public TaiKhoanQuanTri capNhatTaiKhoan(
            String rawSessionCookie,
            UUID accountId,
            String rawIdempotencyKey,
            Map<String, Object> payload
    ) {
        return capNhatTaiKhoan(rawSessionCookie, accountId, rawIdempotencyKey, () -> payload);
    }

    /** Đọc body (docPayload) chỉ sau khi kiểm phiên + vai trò vòng ngoài: sai vai trò nhận 403 kể cả khi JSON hỏng. */
    public TaiKhoanQuanTri capNhatTaiKhoan(
            String rawSessionCookie,
            UUID accountId,
            String rawIdempotencyKey,
            Supplier<Map<String, Object>> docPayload
    ) {
        Objects.requireNonNull(accountId, "accountId không được null");

        // Bước 2: phiên + RBAC vòng ngoài trước, sau đó allowlist {hoTen, soDienThoai, vaiTro}, header, cú pháp
        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.CAP_NHAT_HO_SO_VA_VAI_TRO_QUAN_TRI, null, null
        );
        Map<String, Object> payload = docPayload.get();
        CurrentPermissionAndCsrfService.kiemTraTruongChoPhepCapNhatTaiKhoanQuanTri(payload);
        if (payload == null || payload.isEmpty()) {
            throw QuanTriDauVao.loi("body", "Cần ít nhất một trường hoTen, soDienThoai hoặc vaiTro.");
        }
        String maYDinh = QuanTriDauVao.chuanHoaMaYDinh(rawIdempotencyKey);

        boolean coHoTen = payload.containsKey(TRUONG_HO_TEN);
        boolean coSoDienThoai = payload.containsKey(TRUONG_SO_DIEN_THOAI);
        boolean coVaiTro = payload.containsKey(TRUONG_VAI_TRO);
        String hoTenMoi = coHoTen ? QuanTriDauVao.docHoTen(payload.get(TRUONG_HO_TEN)) : null;
        String soDienThoaiMoi = coSoDienThoai ? QuanTriDauVao.docSoDienThoai(payload.get(TRUONG_SO_DIEN_THOAI)) : null;
        VaiTroTaiKhoan vaiTroMoi = coVaiTro ? QuanTriDauVao.docVaiTro(payload.get(TRUONG_VAI_TRO), TRUONG_VAI_TRO) : null;

        // du_lieu_bam: { accountId, hoTen, soDienThoai, vaiTro } — trường vắng mặt và null phân biệt bằng cờ "co*"
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("accountId", QuanTriDauVao.uuidChuThuong(accountId));
        canonical.put("coHoTen", coHoTen);
        canonical.put("hoTen", hoTenMoi);
        canonical.put("coSoDienThoai", coSoDienThoai);
        canonical.put("soDienThoai", soDienThoaiMoi);
        canonical.put("coVaiTro", coVaiTro);
        canonical.put("vaiTro", vaiTroMoi != null ? vaiTroMoi.getGiaTri() : null);
        String duLieuBam = ChuanHoaJson.bamYeuCau(
                "PATCH", "/api/admin/accounts/" + QuanTriDauVao.uuidChuThuong(accountId), canonical
        );

        try {
            return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                    rawSessionCookie,
                    ThaoTacNghiepVu.CAP_NHAT_HO_SO_VA_VAI_TRO_QUAN_TRI,
                    List.of(accountId),
                    null,
                    null,
                    CurrentPermissionAndCsrfService::kiemTraTruongChoPhepCapNhatTaiKhoanQuanTri,
                    payload,
                    (admin, taiKhoanDaKhoa) -> {
                        // Bước 4: Replay
                        Optional<BanGhiReplay> replay = quanTriRepository.timReplayTrongGiaoDich(
                                admin.getTaiKhoanId(), QuanTriTaiKhoanRepository.LOAI_CAP_NHAT_TAI_KHOAN, maYDinh
                        );
                        if (replay.isPresent()) {
                            return phatLaiTaiKhoan(replay.get(), duLieuBam);
                        }

                        // Bước 5: tiền điều kiện động dưới khóa
                        TaiKhoan mucTieu = taiKhoanDaKhoa.get(accountId);
                        if (mucTieu == null) {
                            throw new AdminNotFoundException("Không tìm thấy tài khoản.");
                        }
                        if (!MaTranQuyenSprint2.duocPhepCapNhatTaiKhoanQuanTri(
                                admin, accountId, mucTieu.getVaiTro(), vaiTroMoi
                        )) {
                            throw new AdminConflictException(
                                    AdminConflictException.MA_LOI_KHONG_THE_TU_HA_QUYEN,
                                    "Quản trị viên không thể tự hạ quyền của chính mình."
                            );
                        }

                        // Bước 6: ghi tai_khoan + audit + snapshot Replay trong cùng giao dịch
                        Instant moc = clock.instant();
                        TaiKhoan sauCapNhat = TaiKhoan.khoiPhucTuLuuTru(
                                mucTieu.getId(),
                                mucTieu.getSupabaseAuthUserId(),
                                mucTieu.getEmail(),
                                coHoTen ? hoTenMoi : mucTieu.getHoTen(),
                                coSoDienThoai ? soDienThoaiMoi : mucTieu.getSoDienThoai(),
                                coVaiTro ? vaiTroMoi : mucTieu.getVaiTro(),
                                mucTieu.getTrangThai(),
                                mucTieu.isEmailDaXacMinh(),
                                mucTieu.getMocThuHoi(),
                                mucTieu.getTrangThaiDongBoAuth(),
                                mucTieu.getMaThaoTacAuth(),
                                mucTieu.getCapNhatAuthLuc(),
                                mucTieu.getTaoLuc(),
                                moc
                        );
                        taiKhoanRepository.save(sauCapNhat);

                        TaiKhoanQuanTri truoc = QuanTriJson.tuTaiKhoan(mucTieu);
                        TaiKhoanQuanTri sau = QuanTriJson.tuTaiKhoan(sauCapNhat);
                        quanTriRepository.ghiNhatKyTaiKhoanTrongGiaoDich(
                                admin.getTaiKhoanId(),
                                accountId,
                                "cap_nhat_tai_khoan",
                                taoTruocSau(QuanTriJson.taiKhoanSangMap(truoc), QuanTriJson.taiKhoanSangMap(sau)),
                                null,
                                moc
                        );
                        quanTriRepository.luuReplayTrongGiaoDich(
                                admin.getTaiKhoanId(),
                                QuanTriTaiKhoanRepository.LOAI_CAP_NHAT_TAI_KHOAN,
                                maYDinh,
                                duLieuBam,
                                QuanTriJson.taoSnapshot(200, QuanTriJson.taiKhoanSangMap(sau)),
                                moc
                        );
                        return sau;
                    }
            );
        } catch (DuplicateKeyException ex) {
            return phatLaiSauTrungKhoa(
                    rawSessionCookie, QuanTriTaiKhoanRepository.LOAI_CAP_NHAT_TAI_KHOAN, maYDinh, duLieuBam, ex
            );
        }
    }

    // =================================================================== POST /api/admin/accounts/{accountId}/unlock

    public TaiKhoanQuanTri moKhoaTaiKhoan(
            String rawSessionCookie,
            UUID accountId,
            String rawIdempotencyKey,
            Map<String, Object> payload
    ) {
        return moKhoaTaiKhoan(rawSessionCookie, accountId, rawIdempotencyKey, () -> payload);
    }

    /** Đọc body (docPayload) chỉ sau khi kiểm phiên + vai trò vòng ngoài: sai vai trò nhận 403 kể cả khi JSON hỏng. */
    public TaiKhoanQuanTri moKhoaTaiKhoan(
            String rawSessionCookie,
            UUID accountId,
            String rawIdempotencyKey,
            Supplier<Map<String, Object>> docPayload
    ) {
        Objects.requireNonNull(accountId, "accountId không được null");

        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.MO_KHOA_TAI_KHOAN_CO_CAN_CU, null, null
        );
        Map<String, Object> payload = docPayload.get();
        CurrentPermissionAndCsrfService.kiemTraKhongCoTruongTuKhaiBiCam(payload);
        QuanTriDauVao.kiemTraChiCoTruong(payload, List.of(TRUONG_LY_DO, TRUONG_CAN_CU_EMAIL));
        String maYDinh = QuanTriDauVao.chuanHoaMaYDinh(rawIdempotencyKey);
        String lyDo = QuanTriDauVao.docVanBanBatBuoc(payload, TRUONG_LY_DO);
        String canCuEmail = QuanTriDauVao.docVanBanBatBuoc(payload, TRUONG_CAN_CU_EMAIL);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("accountId", QuanTriDauVao.uuidChuThuong(accountId));
        canonical.put("lyDo", lyDo);
        canonical.put("canCuEmail", canCuEmail);
        String duLieuBam = ChuanHoaJson.bamYeuCau(
                "POST", "/api/admin/accounts/" + QuanTriDauVao.uuidChuThuong(accountId) + "/unlock", canonical
        );

        try {
            return permissionAndCsrfService.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                    rawSessionCookie,
                    ThaoTacNghiepVu.MO_KHOA_TAI_KHOAN_CO_CAN_CU,
                    List.of(accountId),
                    null,
                    null,
                    null,
                    payload,
                    (admin, taiKhoanDaKhoa) -> {
                        Optional<BanGhiReplay> replay = quanTriRepository.timReplayTrongGiaoDich(
                                admin.getTaiKhoanId(), QuanTriTaiKhoanRepository.LOAI_MO_KHOA_TAI_KHOAN, maYDinh
                        );
                        if (replay.isPresent()) {
                            return phatLaiTaiKhoan(replay.get(), duLieuBam);
                        }

                        TaiKhoan mucTieu = taiKhoanDaKhoa.get(accountId);
                        if (mucTieu == null) {
                            throw new AdminNotFoundException("Không tìm thấy tài khoản.");
                        }
                        if (mucTieu.getTrangThai() != TrangThaiTaiKhoan.BI_KHOA) {
                            throw new AdminConflictException(
                                    AdminConflictException.MA_LOI_TRANG_THAI_KHONG_HOP_LE,
                                    "Tài khoản không ở trạng thái bị khóa."
                            );
                        }

                        Instant moc = clock.instant();
                        // AC-09.2: giữ nguyên moc_thu_hoi để phiên/token cũ trước khi khóa không sống lại (401)
                        TaiKhoan daMo = mucTieu.capNhatTrangThai(TrangThaiTaiKhoan.HOAT_DONG, moc);
                        taiKhoanRepository.save(daMo);

                        TaiKhoanQuanTri truoc = QuanTriJson.tuTaiKhoan(mucTieu);
                        TaiKhoanQuanTri sau = QuanTriJson.tuTaiKhoan(daMo);
                        Map<String, Object> sauAudit = QuanTriJson.taiKhoanSangMap(sau);
                        sauAudit.put("canCuEmail", canCuEmail);
                        quanTriRepository.ghiNhatKyTaiKhoanTrongGiaoDich(
                                admin.getTaiKhoanId(),
                                accountId,
                                "mo_khoa_tai_khoan",
                                taoTruocSau(QuanTriJson.taiKhoanSangMap(truoc), sauAudit),
                                lyDo,
                                moc
                        );
                        quanTriRepository.luuReplayTrongGiaoDich(
                                admin.getTaiKhoanId(),
                                QuanTriTaiKhoanRepository.LOAI_MO_KHOA_TAI_KHOAN,
                                maYDinh,
                                duLieuBam,
                                QuanTriJson.taoSnapshot(200, QuanTriJson.taiKhoanSangMap(sau)),
                                moc
                        );
                        return sau;
                    }
            );
        } catch (DuplicateKeyException ex) {
            return phatLaiSauTrungKhoa(
                    rawSessionCookie, QuanTriTaiKhoanRepository.LOAI_MO_KHOA_TAI_KHOAN, maYDinh, duLieuBam, ex
            );
        }
    }

    // =================================================================== Tiện ích

    static String taoTruocSau(Map<String, Object> truoc, Map<String, Object> sau) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("truoc", truoc);
        m.put("sau", sau);
        return ChuanHoaJson.toJsonString(m);
    }

    private static TaiKhoanQuanTri phatLaiTaiKhoan(BanGhiReplay replay, String duLieuBamMoi) {
        if (!replay.duLieuBam().equals(duLieuBamMoi)) {
            throw new AdminConflictException(
                    AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Mã Idempotency-Key đã được sử dụng cho một nội dung yêu cầu khác."
            );
        }
        JsonNode body = QuanTriJson.docBodySnapshot(replay.ketQuaJson());
        return QuanTriJson.taiKhoanTuNode(body);
    }

    /**
     * Hai request cùng ý định chèn yeu_cau_ghi gần như đồng thời: request thua nhận DuplicateKeyException sau rollback.
     * Kiểm lại quyền hiện tại của người gọi trước khi phát lại để không lộ snapshot cho phiên đã mất quyền.
     */
    private TaiKhoanQuanTri phatLaiSauTrungKhoa(
            String rawSessionCookie,
            String loaiThaoTac,
            String maYDinh,
            String duLieuBam,
            DuplicateKeyException ex
    ) {
        ThaoTacNghiepVu thaoTac = QuanTriTaiKhoanRepository.LOAI_MO_KHOA_TAI_KHOAN.equals(loaiThaoTac)
                ? ThaoTacNghiepVu.MO_KHOA_TAI_KHOAN_CO_CAN_CU
                : ThaoTacNghiepVu.CAP_NHAT_HO_SO_VA_VAI_TRO_QUAN_TRI;
        PrincipalPhienHienTai admin = permissionAndCsrfService.kiemTraQuyenThaoTac(rawSessionCookie, thaoTac, null, null);
        Optional<BanGhiReplay> replay = quanTriRepository.timReplay(admin.getTaiKhoanId(), loaiThaoTac, maYDinh);
        if (replay.isPresent()) {
            return phatLaiTaiKhoan(replay.get(), duLieuBam);
        }
        throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
    }
}
