import { create } from "zustand";
import type { AuthState, UserProfile, UserRole } from "@/types/auth";
import api, { setCsrfToken } from "@/services/api";
import { withAuthCookieLock } from "@/services/authCookieLock";

export interface AuthNotice {
  text: string;
  unverifiedEmail?: string;
}

interface AuthStore extends AuthState {
  authNotice: AuthNotice | null;
  setAuth: (user: UserProfile) => void;
  clearAuth: () => void;
  setAuthNotice: (notice: AuthNotice | null) => void;
  clearAuthNotice: () => void;
  handleSessionInvalidated: (reasonMessage: string, unverifiedEmail?: string) => void;
  setLoading: (loading: boolean) => void;
  checkSession: () => Promise<void>;
  logout: () => Promise<void>;
}

export const useAuthStore = create<AuthStore>((set) => ({
  user: null,
  role: "KHACH",
  isAuthenticated: false,
  isLoading: true,
  authNotice: null,

  setAuth: (user: UserProfile) => {
    set({
      user,
      role: user.vaiTro,
      isAuthenticated: true,
      isLoading: false,
      authNotice: null,
    });
  },

  clearAuth: () => {
    set({
      user: null,
      role: "KHACH",
      isAuthenticated: false,
      isLoading: false,
      authNotice: null,
    });
  },

  setAuthNotice: (authNotice: AuthNotice | null) => {
    set({ authNotice });
  },

  clearAuthNotice: () => {
    set({ authNotice: null });
  },

  handleSessionInvalidated: (reasonMessage: string, unverifiedEmail?: string) => {
    set({
      user: null,
      role: "KHACH",
      isAuthenticated: false,
      isLoading: false,
      authNotice: {
        text: reasonMessage,
        unverifiedEmail,
      },
    });
  },

  setLoading: (isLoading: boolean) => {
    set({ isLoading });
  },

  checkSession: async () => {
    await withAuthCookieLock(async () => {
      try {
        set({ isLoading: true });
        // GET /api/me giữ cùng khóa với các thao tác có thể thay cookie phiên.
        const response = await api.get<UserProfile>("/me");
        if (response.data) {
          if (response.data.trangThai === "bi_khoa") {
            set({
              user: null,
              role: "KHACH",
              isAuthenticated: false,
              isLoading: false,
              authNotice: {
                text: "Tài khoản của bạn đã bị khóa bởi Quản trị viên.",
              },
            });
            return;
          }
          set({
            user: response.data,
            role: response.data.vaiTro || "NGUOI_DUNG",
            isAuthenticated: true,
            isLoading: false,
          });
        }
      } catch (error: unknown) {
        const failure = error as { status?: number; code?: string };
        if (failure?.status === 503 || failure?.code === "NETWORK_ERROR") {
          // Lỗi gián đoạn khi kiểm tra phiên không chứng minh cookie đã mất hiệu lực.
          set({ isLoading: false });
          return;
        }
        // Khi chưa đăng nhập, phiên hết hạn/thu hồi hoặc tài khoản bị khóa.
        set({
          user: null,
          role: "KHACH" as UserRole,
          isAuthenticated: false,
          isLoading: false,
        });
      }
    });
  },

  logout: async () => {
    try {
      await withAuthCookieLock(async () => {
        const { data: csrf } = await api.get<{ csrfToken: string }>("/csrf");
        setCsrfToken(csrf.csrfToken);
        await api.post("/auth/logout", undefined, {
          headers: { "X-CSRF-Token": csrf.csrfToken },
        });
      });
    } catch {
      // Bỏ qua lỗi mạng khi logout để luôn xóa trạng thái ở client
    } finally {
      set({
        user: null,
        role: "KHACH",
        isAuthenticated: false,
        isLoading: false,
        authNotice: null,
      });
    }
  },
}));
