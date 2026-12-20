package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.domain.YDinhTaoTaiKhoanRepository;
import com.realestates.backend.admin.domain.YDinhTaoTaiKhoanRepository.YDinh;
import com.realestates.backend.admin.dto.TaiKhoanQuanTri;
import com.realestates.backend.admin.exception.AdminConflictException;
import com.realestates.backend.auth.application.AuthRegistrationService;
import com.realestates.backend.auth.application.AuthRegistrationService.HoSoDangKy;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.application.SupabaseAuthPort;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AccountLockedException;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthRateLimitExceededException;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.EmailAlreadyExistsException;
import com.realestates.backend.auth.exception.EmailNotVerifiedException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.auth.exception.UnauthenticatedSessionException;
import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** UC-18. Giao tiếp với Supabase chỉ diễn ra ngoài hai giao dịch kiểm quyền. */
@Service
public class TaoTaiKhoanService {
    private static final ThaoTacNghiepVu QUYEN = ThaoTacNghiepVu.TAO_CAP_NHAT_KHOA_MO_KHOA_TAI_KHOAN;
    private final CurrentPermissionAndCsrfService permissions;
    private final YDinhTaoTaiKhoanRepository intents;
    private final TaiKhoanRepository accounts;
    private final QuanTriTaiKhoanRepository audit;
    private final ViDienTuRepository wallets;
    private final SupabaseAuthPort provider;
    private final String replayKey;

    public TaoTaiKhoanService(CurrentPermissionAndCsrfService permissions, YDinhTaoTaiKhoanRepository intents,
            TaiKhoanRepository accounts, QuanTriTaiKhoanRepository audit, ViDienTuRepository wallets,
            SupabaseAuthPort provider, SupabaseAuthProperties properties,
            @Value("${ADMIN_ACCOUNT_REPLAY_KEY:}") String key) {
        this.permissions = permissions;
        this.intents = intents;
        this.accounts = accounts;
        this.audit = audit;
        this.wallets = wallets;
        this.provider = provider;
        this.replayKey = key.isBlank() ? properties.getServiceRoleKey() : key;
    }

    public record KetQua(TaiKhoanQuanTri taiKhoan, boolean canGuiLaiEmail, boolean phatLai) {}

    public KetQua tao(String cookie, String rawKey, Supplier<Map<String, Object>> readBody) {
        permissions.kiemTraQuyenThaoTac(cookie, QUYEN, null, null);
        Map<String, Object> body = readBody.get();
        CurrentPermissionAndCsrfService.kiemTraTruongChoPhepTaoTaiKhoanQuanTri(body);
        if (body == null || body.isEmpty()) throw QuanTriDauVao.loi("body", "Thiếu thông tin tài khoản.");
        String key = QuanTriDauVao.chuanHoaMaYDinh(rawKey);
        Map<String, Object> fields = new LinkedHashMap<>(body);
        VaiTroTaiKhoan role = QuanTriDauVao.docVaiTro(fields.remove("vaiTro"), "vaiTro");
        HoSoDangKy profile = AuthRegistrationService.kiemTraDangKy(fields);
        String password = (String) fields.get("matKhau");
        String hash = fingerprint(profile, role, password);

        YDinh intent = withAdmin(cookie, admin -> reserve(admin, key, hash, profile.email()));
        if (intent.hoanTat()) return replay(intent);

        UUID providerId;
        try {
            providerId = intent.providerId() != null ? intent.providerId()
                    : provider.createManagedUser(profile, password, role.getGiaTri(), intent.id());
        } catch (EmailAlreadyExistsException | AuthRateLimitExceededException | AuthValidationException ex) {
            intents.huy(intent.id(), intent.lease());
            throw ex;
        }
        // Khi mất phản hồi từ Auth, giữ nguyên ý định để lần sau có thể nhận lại đúng user.
        KetQua result;
        try {
            result = withAdmin(cookie, admin -> {
                YDinh current = intents.khoa(admin, key).orElseThrow(TaoTaiKhoanService::busy);
                if (!intent.id().equals(current.id())) throw busy();
                if (current.hoanTat()) return replay(current);
                if (!intent.lease().equals(current.lease())) throw busy();
                Instant now = Instant.now();
                TaiKhoan account = TaiKhoan.khoiPhucTuLuuTru(UUID.randomUUID(), providerId, profile.email(),
                        profile.hoTen(), profile.soDienThoai(), role, TrangThaiTaiKhoan.HOAT_DONG, false,
                        0, "san_sang", null, now, now, now);
                accounts.save(account);
                wallets.createIfAbsent(account.getId());
                TaiKhoanQuanTri dto = QuanTriJson.tuTaiKhoan(account);
                Map<String, Object> after = QuanTriJson.taiKhoanSangMap(dto);
                audit.ghiNhatKyTaiKhoanTrongGiaoDich(admin, account.getId(), "tao_tai_khoan",
                        QuanTriTaiKhoanService.taoTruocSau(null, after), null, now);
                if (!intents.ketThuc(intent, providerId, QuanTriJson.taoSnapshot(201, after))) throw busy();
                return new KetQua(dto, false, false);
            });
        } catch (UnauthenticatedSessionException | InsufficientPermissionException | AccountLockedException
                 | EmailNotVerifiedException | EmailAlreadyExistsException ex) {
            // Ghi sau rollback. Chỉ chủ lease hiện tại được đánh dấu thu hồi, không đụng vào user đã lưu.
            if (intents.ketThuc(intent, providerId, null)) removeOrphan(intent.id(), providerId);
            throw ex;
        }
        if (result.phatLai()) return result;
        try {
            provider.sendSignupVerificationEmail(profile.email());
        } catch (AuthProviderUnavailableException | AuthRateLimitExceededException ex) {
            return new KetQua(result.taiKhoan(), true, false);
        }
        return result;
    }

    private <T> T withAdmin(String cookie, Function<UUID, T> operation) {
        return permissions.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(
                cookie, QUYEN, List.of(), null, null, null, null,
                (admin, locked) -> operation.apply(admin.getTaiKhoanId()));
    }

    private YDinh reserve(UUID admin, String key, String hash, String email) {
        YDinh old = intents.khoa(admin, key).orElse(null);
        Instant now = Instant.now();
        UUID lease = UUID.randomUUID();
        Instant expires = now.plusSeconds(30);
        if (old == null) {
            if (accounts.existsByEmail(email)) throw new EmailAlreadyExistsException();
            YDinh created = new YDinh(UUID.randomUUID(), admin, key, hash, lease, expires, null, null);
            intents.them(created, now);
            return created;
        }
        if (!old.hash().equals(hash)) {
            throw new AdminConflictException(AdminConflictException.MA_LOI_XUNG_DOT_MA_Y_DINH,
                    "Yêu cầu này đã được sử dụng cho thông tin tài khoản khác.");
        }
        if (old.hoanTat()) return old;
        if (old.canThuHoi()) throw new InsufficientPermissionException();
        if (old.hetHan().isAfter(now) || !intents.tiepQuan(old.id(), old.lease(), lease, expires)) throw busy();
        return new YDinh(old.id(), admin, key, hash, lease, expires, old.providerId(), null);
    }

    private static KetQua replay(YDinh intent) {
        return new KetQua(QuanTriJson.taiKhoanTuNode(QuanTriJson.docBodySnapshot(intent.snapshot())), false, true);
    }

    private static AdminConflictException busy() {
        return new AdminConflictException("YEU_CAU_DANG_XU_LY", "Yêu cầu đang được xử lý. Hãy thử lại sau 30 giây.");
    }

    private String fingerprint(HoSoDangKy profile, VaiTroTaiKhoan role, String password) {
        if (replayKey == null || replayKey.isBlank()) throw new AuthProviderUnavailableException();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(replayKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update("se214/admin/accounts/v1:".getBytes(StandardCharsets.UTF_8));
            String tag = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal(password.getBytes(StandardCharsets.UTF_8)));
            return ChuanHoaJson.bamYeuCau("POST", "/api/admin/accounts",
                    List.of(profile.email(), profile.hoTen(), profile.soDienThoai() == null ? "" : profile.soDienThoai(),
                            role.getGiaTri(), tag));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void thuHoiTaiKhoanTaoDo() {
        for (YDinh y : intents.choThuHoi()) removeOrphan(y.id(), y.providerId());
    }

    private void removeOrphan(UUID id, UUID providerId) {
        if (accounts.findBySupabaseAuthUserId(providerId).isEmpty() && provider.removeManagedUser(providerId)) {
            intents.daThuHoi(id, providerId);
        }
    }
}
