export type TrangThaiKhieuNai =
  | "cho_giai_quyet"
  | "da_chap_thuan"
  | "da_tu_choi";

export interface AnhBangChungKhieuNaiResponse {
  id: string;
  tenTepGoc: string;
  kichThuocByte: number;
  dinhDang: "image/jpeg" | "image/png" | "image/webp" | string;
  urlNoiDung: string;
  taoLuc: string;
}

export type GuiKhieuNaiRequest =
  | {
      giaoDichGocId: string;
      lyDo: string;
      anhBangChungIds: string[];
      phieuTruocId?: null;
      canCuBoSung?: string | null;
    }
  | {
      giaoDichGocId: string;
      lyDo: string;
      anhBangChungIds: string[];
      phieuTruocId: string;
      canCuBoSung: string;
    };

export interface KhieuNaiItemResponse {
  id: string;
  giaoDichGocId: string;
  loaiGiaoDichGoc: string;
  soTienGiaoDichGocVnd: number;
  nguoiGuiId: string;
  emailNguoiGui?: string | null;
  phieuTruocId?: string | null;
  trangThai: TrangThaiKhieuNai;
  lyDo: string;
  canCuBoSung?: string | null;
  soTienBuDeXuatVnd?: number | null;
  soTienDaBuPhieuNayVnd: number;
  tongDaBuGiaoDichGocVnd: number;
  lyDoQuyetDinh?: string | null;
  soLuongAnh: number;
  taoLuc: string;
  quyetDinhLuc?: string | null;
}

export interface ChiTietKhieuNaiResponse {
  id: string;
  giaoDichGocId: string;
  loaiGiaoDichGoc: string;
  soTienGiaoDichGocVnd: number;
  nguoiGuiId: string;
  emailNguoiGui?: string | null;
  phieuTruocId?: string | null;
  trangThai: TrangThaiKhieuNai;
  lyDo: string;
  canCuBoSung?: string | null;
  anhBangChung: AnhBangChungKhieuNaiResponse[];
  thietHaiXacMinhToiDaVnd: number;
  tongDaBuGiaoDichGocVnd: number;
  phanThietHaiChuaBuVnd: number;
  soTienDaBuPhieuNayVnd: number;
  lyDoQuyetDinh?: string | null;
  nguoiQuyetDinhId?: string | null;
  quyetDinhLuc?: string | null;
  taoLuc: string;
  lichSuPhieuLienQuan: KhieuNaiItemResponse[];
}

export interface TrangKhieuNaiResponse {
  noiDung: KhieuNaiItemResponse[];
  trang: number;
  kichThuoc: number;
  tongSo: number;
}
