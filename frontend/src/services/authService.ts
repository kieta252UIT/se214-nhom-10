import api, { setCsrfToken } from "@/services/api";
import { withAuthCookieLock } from "@/services/authCookieLock";
import type {
  RegisterPayload,
  LoginPayload,
  VerifyEmailPayload,
  ResendVerificationPayload,
  QuenMatKhauPayload,
  DatLaiMatKhauPayload,
  DatLaiKetQua,
  GuiEmailKetQua,
  XacMinhKetQua,
  DangNhapKetQua,
} from "@/types/auth";

async function postAuthUnlocked<T>(path: string, payload?: unknown): Promise<T> {
  const { data: csrf } = await api.get<{ csrfToken: string }>("/csrf");
  setCsrfToken(csrf.csrfToken);
  const { data } = await api.post<T>(path, payload, {
    headers: { "X-CSRF-Token": csrf.csrfToken },
  });
  return data;
}

function postAuth<T>(path: string, payload?: unknown): Promise<T> {
  return withAuthCookieLock(() => postAuthUnlocked<T>(path, payload));
}

/**
 * Service tập trung xử lý các API Xác thực và Phiên (FR-15 / UC-25, UC-26, UC-27)
 */
export const authService = {
  /**
   * Đăng ký tài khoản Người dùng công khai (UC-25 / POST /api/auth/register)
   */
  async register(payload: RegisterPayload): Promise<GuiEmailKetQua> {
    return postAuth<GuiEmailKetQua>("/auth/register", payload);
  },

  /**
   * Đăng nhập tạo phiên opaque và nhận cookie HttpOnly (UC-27 / POST /api/auth/login)
   */
  async login(payload: LoginPayload): Promise<DangNhapKetQua> {
    return postAuth<DangNhapKetQua>("/auth/login", payload);
  },

  /**
   * Hoàn tất xác minh email qua tokenHash từ link hoặc mã OTP (UC-26 / POST /api/auth/email/verify)
   */
  async verifyEmail(payload: VerifyEmailPayload): Promise<XacMinhKetQua> {
    return postAuth<XacMinhKetQua>("/auth/email/verify", payload);
  },

  /**
   * Yêu cầu gửi lại liên kết / email xác minh (UC-26 / POST /api/auth/email/verification-requests)
   */
  async resendVerification(payload: ResendVerificationPayload): Promise<GuiEmailKetQua> {
    return postAuth<GuiEmailKetQua>("/auth/email/verification-requests", payload);
  },

  /**
   * Đăng xuất thu hồi phiên (UC-28 / POST /api/auth/logout)
   */
  async logout(): Promise<void> {
    await postAuth<void>("/auth/logout");
  },

  /**
   * Yêu cầu gửi OTP đặt lại mật khẩu qua email (POST /api/auth/password/reset-requests)
   */
  async requestPasswordReset(payload: QuenMatKhauPayload): Promise<GuiEmailKetQua> {
    return postAuth<GuiEmailKetQua>("/auth/password/reset-requests", payload);
  },

  /**
   * Xác nhận OTP 6 chữ số hoặc tokenHash và đặt lại mật khẩu mới (POST /api/auth/password/reset)
   */
  async resetPassword(payload: DatLaiMatKhauPayload): Promise<DatLaiKetQua> {
    const trimmedOtp = payload.otp?.trim();
    const trimmedTokenHash = payload.tokenHash?.trim() || trimmedOtp || "";
    const body: Record<string, string> = {
      tokenHash: trimmedTokenHash,
      matKhauMoi: payload.matKhauMoi,
    };
    if (trimmedOtp) {
      body.otp = trimmedOtp;
    }
    if (payload.email && payload.email.trim()) {
      body.email = payload.email.trim().toLowerCase();
    }
    return postAuth<DatLaiKetQua>("/auth/password/reset", body);
  },

  /** Đặt lại mật khẩu rồi logout browser hiện tại dưới cùng khóa cookie. */
  async resetPasswordAndLogout(payload: DatLaiMatKhauPayload): Promise<{
    result: DatLaiKetQua;
    logoutCompleted: boolean;
  }> {
    return withAuthCookieLock(async () => {
      const trimmedOtp = payload.otp?.trim();
      const trimmedTokenHash = payload.tokenHash?.trim() || trimmedOtp || "";
      const body: Record<string, string> = {
        tokenHash: trimmedTokenHash,
        matKhauMoi: payload.matKhauMoi,
      };
      if (trimmedOtp) {
        body.otp = trimmedOtp;
      }
      if (payload.email && payload.email.trim()) {
        body.email = payload.email.trim().toLowerCase();
      }

      const result = await postAuthUnlocked<DatLaiKetQua>("/auth/password/reset", body);
      try {
        await postAuthUnlocked<void>("/auth/logout");
        return { result, logoutCompleted: true };
      } catch {
        // Reset đã thành công; không retry logout vì browser có thể đã đổi phiên.
        return { result, logoutCompleted: false };
      }
    });
  },
};
