import type { PhienBanNoiDungDto } from "@/types/moderation";

export interface ReportImage {
  id: string;
  trangThai: "tam";
  mimeType: "image/jpeg" | "image/png" | "image/webp";
  kichThuocByte: number;
  duongDanDoc: string;
}

export interface ListingReportPayload {
  lyDo: string;
  moTa: string | null;
  anhIds: string[];
}

export interface ListingReportResult extends ListingReportPayload {
  baoCaoId: string;
  tinId: string;
  phienBanThamChieuId: string;
  trangThai: "cho_xu_ly";
  guiLuc: string;
}

export type TrangThaiBaoCaoKdv =
  | "cho_xu_ly"
  | "da_xac_nhan"
  | "da_bac_bo"
  | "da_dong";

export type KetLuanBaoCao = "xac_nhan_vi_pham" | "bac_bo";

export interface AnhBangChungHienThi {
  id: string;
  thuTu: number;
  duongDanDoc: string;
}

export type PhienBanNoiDungBaoCao = PhienBanNoiDungDto;

export interface TomTatBaoCaoChoKdvResponse {
  id: string;
  tinId: string;
  nguoiGuiId: string;
  lyDo: string;
  trangThai: TrangThaiBaoCaoKdv;
  guiLuc: string;
  lyDoDong: string | null;
  trangThaiTin: string;
  phienBanDaDuyetId: string | null;
  tieuDeTin: string | null;
}

export interface TrangBaoCaoChoKdvResponse {
  noiDung: TomTatBaoCaoChoKdvResponse[];
  trang: number;
  kichThuoc: number;
  tongSo: number;
}

export interface BaoCaoChoKdvResponse {
  id: string;
  tinId: string;
  nguoiGuiId: string;
  phienBanThamChieuId: string;
  lyDo: string;
  moTa: string | null;
  trangThai: TrangThaiBaoCaoKdv;
  guiLuc: string;
  lyDoDong: string | null;
  dongLuc: string | null;
  phienBanKetLuanId: string | null;
  nguoiXuLyId: string | null;
  xuLyLuc: string | null;
  lyDoQuyetDinh: string | null;
  trangThaiTin: string;
  phienBanCapNhatTin: number;
  phienBanDaDuyetId: string | null;
  phienBanDaDuyetGanNhat: PhienBanNoiDungBaoCao | null;
  anhBangChung: AnhBangChungHienThi[];
  chuTinId: string;
}

export interface QuyetDinhBaoCaoPayload {
  phienBanDaDuyetDaXemId: string;
  ketLuan: KetLuanBaoCao;
  lyDo: string;
}

export interface KetQuaQuyetDinhBaoCaoResponse {
  baoCaoId: string;
  tinId: string;
  trangThaiBaoCao: TrangThaiBaoCaoKdv;
  lyDoDong: string | null;
  phienBanKetLuanId: string | null;
  trangThaiTin: string;
  phienBanCapNhat: number;
  coTheDeXuatKhoa: boolean;
  xuLyLuc: string | null;
  ketLuan: KetLuanBaoCao | null;
}
