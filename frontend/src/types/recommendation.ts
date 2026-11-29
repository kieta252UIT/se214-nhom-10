/**
 * Định nghĩa kiểu dữ liệu DTO cho Nghiệp vụ Gợi ý bất động sản và Tương tác người dùng
 * FR-03 / UC-03: Nhận gợi ý bất động sản (AC-03.1, AC-03.2, AC-03.3, BR-01, BR-06)
 * Khớp hoàn toàn với backend DTOs:
 * - com.realestates.backend.recommendation.dto.TinGoiYItemDto
 * - com.realestates.backend.recommendation.dto.GoiYResponse
 * - com.realestates.backend.recommendation.dto.GoiYQueryRequest
 * - com.realestates.backend.recommendation.dto.GhiNhanTuongTacRequest
 */

export type LoaiGiaoDichGoiY = "ban" | "cho_thue";

export type LoaiBdsGoiY = "can_ho" | "nha_rieng" | "dat" | "phong_tro" | "khac";

/**
 * DTO một tin bất động sản gợi ý
 */
export interface TinGoiYItemDto {
  tinId: string; // UUID
  tieuDe: string;
  moTa?: string;
  loaiGiaoDich: LoaiGiaoDichGoiY | string;
  loaiBds: LoaiBdsGoiY | string;
  giaGoc: number | string;
  donViGia: string;
  dienTichM2: number | string;
  diaChi: string;
  khuVuc: string;
  viDo: number | string | null;
  kinhDo: number | string | null;
  khoangCachKm: number | null;
  diemGoiY: number | null;
  ngayDang: string;
  anhDaiDienId: string | null;
  duocTaiTro: boolean;
}

/**
 * DTO phản hồi từ API GET /api/recommendations
 * Trả 2 khu vực độc lập theo SRS & BR-06:
 * - duocTaiTro: Tối đa 5 tin có gói hiệu lực, chọn ngẫu nhiên không lặp (Q16, BR-06)
 * - goiYTuNhien: Tin công khai không gói hiệu lực theo điểm nền hoặc gần trước/mới sau
 */
export interface GoiYResponse {
  goiYTuNhien: TinGoiYItemDto[];
  duocTaiTro: TinGoiYItemDto[];
  nguCanh: string; // "C1_KHACH_KHONG_GPS" | "C2_KHACH_CO_GPS" | "C3_NGUOI_DUNG_KHONG_GPS" | "C4_NGUOI_DUNG_CO_GPS"
  dungViTriMacDinh: boolean;
  tongSoTuNhien: number;
  tongSoTaiTro: number;
}

/**
 * Tham số truy vấn gợi ý GET /api/recommendations
 */
export interface GoiYQueryParams {
  viDo?: number;
  kinhDo?: number;
  loaiBds?: string;
  loaiGiaoDich?: string;
  giaMin?: number;
  giaMax?: number;
  khuVuc?: string;
  limit?: number;
}

/**
 * Payload ghi nhận tương tác POST /api/recommendations/interactions
 */
export interface GhiNhanTuongTacRequest {
  tinId: string; // UUID
  loaiTuongTac?: string; // mặc định "xem"
}

/**
 * Kết quả ghi nhận tương tác trả về từ backend
 */
export interface GhiNhanTuongTacResponse {
  thanhCong: boolean;
  thongDiep: string;
}
