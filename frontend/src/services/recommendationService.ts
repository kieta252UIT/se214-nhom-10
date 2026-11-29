import api, { API_BASE_URL } from "@/services/api";
import type {
  GhiNhanTuongTacRequest,
  GhiNhanTuongTacResponse,
  GoiYQueryParams,
  GoiYResponse,
  TinGoiYItemDto,
} from "@/types/recommendation";

const CACHE_KEY_RECOMMENDATIONS = "bds_cached_recommendations";

/**
 * Service tích hợp API Gợi ý bất động sản và Ghi nhận tương tác người dùng
 * FR-03 / UC-03, FR-04 / UC-04, AC-03, Q14, Q16, Q28, BR-01, BR-06
 */
export const recommendationService = {
  /**
   * Gọi API GET /api/recommendations lấy danh sách gợi ý bất động sản (Tự nhiên & Được tài trợ).
   * Tự động gửi cookie phiên HttpOnly (withCredentials: true).
   */
  async layDanhSachGoiY(params?: GoiYQueryParams): Promise<GoiYResponse> {
    try {
      const response = await api.get<GoiYResponse>("/recommendations", {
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

      const data = response.data;
      this.luuVaoCache(data);
      return data;
    } catch (error) {
      console.warn("Lỗi khi gọi API gợi ý GET /api/recommendations:", error);
      // Fallback về cache trước đó nếu có để giao diện không bị gián đoạn
      const cached = this.layTuCache();
      if (cached) {
        return cached;
      }
      throw error;
    }
  },

  /**
   * Gọi API POST /api/recommendations/interactions để ghi nhận lượt xem từ trang chi tiết (UC-03, UC-04, Q28).
   * - Người dùng đăng nhập: lưu vào bảng lich_su_xem để cập nhật điểm nền trong 5 phút.
   * - Khách: ghi nhận xem tin công khai (thanhCong: false).
   */
  async ghiNhanTuongTac(
    tinId: string,
    loaiTuongTac: string = "xem"
  ): Promise<GhiNhanTuongTacResponse> {
    const payload: GhiNhanTuongTacRequest = {
      tinId,
      loaiTuongTac,
    };

    const response = await api.post<GhiNhanTuongTacResponse>(
      "/recommendations/interactions",
      payload
    );

    return response.data;
  },

  /**
   * Định dạng giá hiển thị chuẩn Việt Nam (tỷ, triệu, triệu/tháng)
   */
  formatPrice(giaGoc: number | string, donViGia?: string, loaiGiaoDich?: string): string {
    const rawGia = typeof giaGoc === "number" ? giaGoc : parseFloat(String(giaGoc)) || 0;

    let suffix = "";
    if (loaiGiaoDich === "cho_thue" || donViGia?.includes("thang")) {
      suffix = "/tháng";
    } else if (donViGia?.includes("nam")) {
      suffix = "/năm";
    } else if (donViGia?.includes("ngay")) {
      suffix = "/ngày";
    } else if (donViGia?.includes("m2")) {
      suffix = "/m²";
    }

    if (rawGia >= 1_000_000_000) {
      const scaled = (rawGia / 1_000_000_000).toFixed(1).replace(/\.0$/, "");
      return `${scaled} tỷ${suffix}`;
    }
    if (rawGia >= 1_000_000) {
      const scaled = (rawGia / 1_000_000).toFixed(1).replace(/\.0$/, "");
      return `${scaled} triệu${suffix}`;
    }
    return `${rawGia.toLocaleString("vi-VN")} VNĐ${suffix}`;
  },

  /**
   * Phân giải URL ảnh đại diện cho tin gợi ý.
   * Nếu có anhDaiDienId (UUID) -> dẫn về /api/images/{anhDaiDienId}/content.
   */
  resolveImageUrl(anhDaiDienId?: string | null, fallbackIndex: number = 0): string {
    if (anhDaiDienId && /^[0-9a-f-]{36}$/i.test(anhDaiDienId)) {
      return `${API_BASE_URL}/images/${anhDaiDienId}/content`;
    }

    const defaultImages = [
      "https://images.unsplash.com/photo-1600607687920-4e2a09cf159d?auto=format&fit=crop&w=900&q=82",
      "https://images.unsplash.com/photo-1600585154340-be6161a56a0c?auto=format&fit=crop&w=900&q=82",
      "https://images.unsplash.com/photo-1616486338812-3dadae4b4ace?auto=format&fit=crop&w=900&q=82",
      "https://images.unsplash.com/photo-1512917774080-9991f1c4c750?auto=format&fit=crop&w=900&q=82",
      "https://images.unsplash.com/photo-1600566753376-12c8ab7fb75b?auto=format&fit=crop&w=900&q=82",
    ];
    return defaultImages[fallbackIndex % defaultImages.length];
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

  luuVaoCache(data: GoiYResponse): void {
    try {
      sessionStorage.setItem(CACHE_KEY_RECOMMENDATIONS, JSON.stringify(data));
    } catch {
      // Bỏ qua lỗi quota sessionStorage
    }
  },

  layTuCache(): GoiYResponse | null {
    try {
      const raw = sessionStorage.getItem(CACHE_KEY_RECOMMENDATIONS);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  },

  timTinTheoId(tinId: string): TinGoiYItemDto | undefined {
    const cached = this.layTuCache();
    if (!cached) return undefined;
    const all = [...(cached.duocTaiTro || []), ...(cached.goiYTuNhien || [])];
    return all.find((item) => String(item.tinId) === String(tinId));
  },
};
