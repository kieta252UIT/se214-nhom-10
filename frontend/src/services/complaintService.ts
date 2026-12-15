import api, { API_BASE_URL, ensureCsrfToken } from "@/services/api";
import type {
  AnhBangChungKhieuNaiResponse,
  ChiTietKhieuNaiResponse,
  GuiKhieuNaiRequest,
  TrangKhieuNaiResponse,
  TrangThaiKhieuNai,
} from "@/types/complaint";

export function generateComplaintIntentKey(prefix = "CMP"): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `${prefix}-${Date.now()}-${Math.random().toString(36).substring(2, 11)}`;
}

export interface LayDanhSachKhieuNaiCuaToiParams {
  trang?: number;
  kichThuoc?: number;
  trangThai?: TrangThaiKhieuNai;
  giaoDichGocId?: string;
}

/**
 * URL proxy đọc ảnh bằng chứng khiếu nại qua phiên cookie (GET /api/complaint-images/{imageId}/content).
 * Chỉ dùng đường dẫn tương đối cùng origin để tránh rò rỉ hoặc điều hướng URL ngoài hệ thống.
 */
export function complaintImageContentUrl(
  imageId: string,
  urlNoiDung?: string | null
): string {
  if (urlNoiDung && urlNoiDung.startsWith("/api/complaint-images/")) {
    return urlNoiDung;
  }
  return `${API_BASE_URL.replace(/\/$/, "")}/complaint-images/${encodeURIComponent(imageId)}/content`;
}

export const complaintService = {
  /**
   * Tải 1 ảnh bằng chứng khiếu nại (POST /api/complaint-images).
   * Bắt buộc header Idempotency-Key (TS3-016) và trường multipart `file` theo OpenAPI S3.
   */
  async uploadComplaintImage(
    file: File,
    idempotencyKey: string
  ): Promise<AnhBangChungKhieuNaiResponse> {
    await ensureCsrfToken();
    const formData = new FormData();
    formData.append("file", file);

    const response = await api.post<AnhBangChungKhieuNaiResponse>(
      "/complaint-images",
      formData,
      {
        headers: {
          "Content-Type": "multipart/form-data",
          "Idempotency-Key": idempotencyKey,
        },
      }
    );
    return response.data;
  },

  /**
   * Gửi mới hoặc gửi lại khiếu nại giao dịch (POST /api/me/complaints).
   */
  async createComplaint(
    payload: GuiKhieuNaiRequest,
    idempotencyKey: string
  ): Promise<ChiTietKhieuNaiResponse> {
    await ensureCsrfToken();

    const cleanBody: GuiKhieuNaiRequest = payload.phieuTruocId
      ? {
          giaoDichGocId: payload.giaoDichGocId,
          lyDo: payload.lyDo.trim(),
          anhBangChungIds: payload.anhBangChungIds,
          phieuTruocId: payload.phieuTruocId,
          canCuBoSung: (payload.canCuBoSung ?? "").trim(),
        }
      : {
          giaoDichGocId: payload.giaoDichGocId,
          lyDo: payload.lyDo.trim(),
          anhBangChungIds: payload.anhBangChungIds,
        };

    const response = await api.post<ChiTietKhieuNaiResponse>(
      "/me/complaints",
      cleanBody,
      {
        headers: {
          "Idempotency-Key": idempotencyKey,
        },
      }
    );
    return response.data;
  },

  /**
   * Danh sách phiếu khiếu nại của người dùng đăng nhập (GET /api/me/complaints).
   */
  async getMyComplaints(
    params?: LayDanhSachKhieuNaiCuaToiParams,
    signal?: AbortSignal
  ): Promise<TrangKhieuNaiResponse> {
    const queryParams: Record<string, string | number> = {};
    if (typeof params?.trang === "number") queryParams.trang = params.trang;
    if (typeof params?.kichThuoc === "number") queryParams.kichThuoc = params.kichThuoc;
    if (params?.trangThai) queryParams.trangThai = params.trangThai;
    if (params?.giaoDichGocId) queryParams.giaoDichGocId = params.giaoDichGocId;

    const response = await api.get<TrangKhieuNaiResponse>("/me/complaints", {
      params: queryParams,
      signal,
    });
    return response.data;
  },

  /**
   * Chi tiết phiếu khiếu nại kèm ảnh bằng chứng, tổng đã bù và lịch sử phiếu liên quan
   * (GET /api/me/complaints/{complaintId}).
   */
  async getMyComplaintDetail(
    complaintId: string,
    signal?: AbortSignal
  ): Promise<ChiTietKhieuNaiResponse> {
    const response = await api.get<ChiTietKhieuNaiResponse>(
      `/me/complaints/${encodeURIComponent(complaintId)}`,
      { signal }
    );
    return response.data;
  },
};
