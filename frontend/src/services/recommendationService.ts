import api, { API_BASE_URL } from "@/services/api";
import type {
  GoiYQueryParams,
  GoiYResponse,
} from "@/types/recommendation";

/**
 * Service tích hợp API gợi ý bất động sản (FR-03 / UC-03, AC-03, Q14, Q16, BR-01, BR-06)
 */
export const recommendationService = {
  /**
   * Gọi API GET /api/recommendations lấy danh sách gợi ý bất động sản (Tự nhiên & Được tài trợ).
   * Tự động gửi cookie phiên HttpOnly (withCredentials: true).
   */
  async layDanhSachGoiY(params?: GoiYQueryParams, signal?: AbortSignal): Promise<GoiYResponse> {
    try {
      const response = await api.get<GoiYResponse>("/recommendations", {
        signal,
        params: {
          viDo: params?.viDo,
          kinhDo: params?.kinhDo,
          loaiBds: params?.loaiBds,
          loaiGiaoDich: params?.loaiGiaoDich,
          giaMin: params?.giaMin,
          giaMax: params?.giaMax,
          khuVuc: params?.khuVuc,
          limit: params?.limit ?? 12,
        },
      });

      return response.data;
    } catch (error) {
      if (!signal?.aborted) console.warn("Lỗi khi gọi API gợi ý GET /api/recommendations:", error);
      throw error;
    }
  },

  /**
   * Phân giải URL ảnh đại diện cho tin gợi ý.
   * Nếu có anhDaiDienId (UUID) -> dẫn về /api/images/{anhDaiDienId}/content.
   */
  resolveImageUrl(anhDaiDienId?: string | null): string {
    if (anhDaiDienId && /^[0-9a-f-]{36}$/i.test(anhDaiDienId)) {
      return `${API_BASE_URL}/images/${anhDaiDienId}/content`;
    }

    return "/no-photo.svg";
  },

  /**
   * Ánh xạ mã enum loại BĐS sang tên tiếng Việt
   */
  mapLoaiBdsLabel(loaiBds?: string): string {
    switch (loaiBds) {
      case "can_ho":
        return "Căn hộ chung cư";
      case "nha_rieng":
        return "Nhà riêng";
      case "dat":
        return "Đất nền";
      case "phong_tro":
        return "Phòng trọ";
      case "khac":
      default:
        return "Bất động sản";
    }
  },
};
