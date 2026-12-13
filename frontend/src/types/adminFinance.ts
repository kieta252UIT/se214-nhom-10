import type { TrangThaiKhieuNai } from "./complaint";

export type QuyetDinhKhieuNaiRequest =
  | {
      quyetDinh: "da_chap_thuan";
      soTienBuVnd: number;
      lyDo: string;
    }
  | {
      quyetDinh: "da_tu_choi";
      soTienBuVnd?: null;
      lyDo: string;
    };

export interface KetQuaQuyetDinhKhieuNaiResponse {
  phieuId: string;
  trangThai: TrangThaiKhieuNai;
  soTienDaBuPhieuNayVnd: number;
  tongDaBuGiaoDichGocVnd: number;
  phanThietHaiChuaBuConLaiVnd: number;
  giaoDichHoanTienId?: string | null;
  soDuViSauBuVnd?: number | null;
  quyetDinhLuc: string;
}

export type DieuChinhViRequest =
  | {
      chieuBienDong: "cong" | "tru";
      soTienVnd: number;
      lyDo: string;
      laBuThietHai: true;
      giaoDichGocId: string;
    }
  | {
      chieuBienDong: "cong" | "tru";
      soTienVnd: number;
      lyDo: string;
      laBuThietHai?: false;
      giaoDichGocId?: string | null;
    };

export interface DieuChinhViResponse {
  giaoDichId: string;
  viId: string;
  taiKhoanId: string;
  chieuBienDong: "cong" | "tru";
  soTienVnd: number;
  soDuTruocVnd: number;
  soDuSauVnd: number;
  lyDo: string;
  laBuThietHai: boolean;
  giaoDichGocId?: string | null;
  nguoiThucHienId: string;
  thoiDiemGhiNhan: string;
}

export interface TrangDieuChinhViResponse {
  noiDung: DieuChinhViResponse[];
  trang: number;
  kichThuoc: number;
  tongSo: number;
}

export type TrangThaiDoiSoat = "khop_hoan_toan" | "co_sai_lech";

export type TrangThaiNguonCong =
  | "SAN_SANG"
  | "THIEU_NGUON"
  | "LOI_KET_NOI_CONG";

export type LoaiSaiLechDoiSoat =
  | "CONG_THU_CHUA_CONG_VI"
  | "VI_CONG_KHONG_CO_CONG"
  | "CONG_LAP_MA_THU_TIEN"
  | "LECH_SO_TIEN"
  | "LECH_SO_DU_KY"
  | "LECH_THOI_LUONG_GOI"
  | "THIEU_NGUON_CONG";

export interface ChayDoiSoatRequest {
  tuNgay: string;
  denNgay: string;
  ghiChu?: string | null;
}

export interface DongSaiLechDoiSoatDto {
  id: string;
  loaiSaiLech: LoaiSaiLechDoiSoat | string;
  giaoDichViId?: string | null;
  taiKhoanId?: string | null;
  maYeuCauNap?: string | null;
  maThuTienCong?: string | null;
  soTienCongVnd?: number | null;
  soTienNoiBoVnd?: number | null;
  chenhLechVnd: number;
  moTa: string;
}

export interface PhienDoiSoatTomTatResponse {
  id: string;
  loaiChay: "tu_dong_02h" | "thu_cong" | string;
  tuLuc: string;
  denLuc: string;
  mocChot: string;
  trangThai: TrangThaiDoiSoat;
  trangThaiNguonCong: TrangThaiNguonCong;
  maNguonCong: string;
  laMoPhong: boolean;
  soDongSaiLech: number;
  nguoiChayId?: string | null;
  taoLuc: string;
}

export interface ChiTietPhienDoiSoatResponse {
  id: string;
  loaiChay: "tu_dong_02h" | "thu_cong" | string;
  tuLuc: string;
  denLuc: string;
  mocChot: string;
  trangThai: TrangThaiDoiSoat;
  trangThaiNguonCong: TrangThaiNguonCong;
  lyDoThieuNguon?: string | null;
  maNguonCong: string;
  laMoPhong: boolean;
  checksumNguonCong?: string | null;
  tongSoDuDauKyVnd: number;
  tongNapTrongKyVnd: number;
  tongHoanTrongKyVnd: number;
  tongDieuChinhRongVnd: number;
  tongMuaGoiTrongKyVnd: number;
  tongSoDuCuoiKyVnd: number;
  tongThuCongVnd: number;
  danhSachSaiLech: DongSaiLechDoiSoatDto[];
  nguoiChayId?: string | null;
  taoLuc: string;
}

export interface TrangPhienDoiSoatResponse {
  noiDung: PhienDoiSoatTomTatResponse[];
  trang: number;
  kichThuoc: number;
  tongSo: number;
}

export interface ChuoiThongKeDoanhThuItemDto {
  ky: string;
  tongTienMuaGoiThanhCongVnd: number;
  tongBoiHoanLienQuanGoiVnd: number;
  doanhThuSauBoiHoanVnd: number;
  tongTienNapViVnd: number;
}

export interface TruyVetBoiHoanKhacKyDto {
  giaoDichBoiHoanId: string;
  lanMuaGocId: string;
  giaoDichMuaGocId?: string | null;
  thoiDiemMuaGoc: string;
  thoiDiemGhiNhanBoiHoan: string;
  soTienBoiHoanVnd: number;
  khacKyMuaVaBoiHoan: boolean;
}

export interface ThongKeDoanhThuResponse {
  tuNgay: string;
  denNgay: string;
  tongTienMuaGoiThanhCongVnd: number;
  tongBoiHoanLienQuanGoiVnd: number;
  doanhThuSauBoiHoanVnd: number;
  tongTienNapViVnd: number;
  chuoiTheoKy: ChuoiThongKeDoanhThuItemDto[];
  truyVetBoiHoanLienQuanGoi: TruyVetBoiHoanKhacKyDto[];
}

export interface ThongKeTinVaViPhamResponse {
  tuNgay: string;
  denNgay: string;
  soTinMoi: number;
  soQuyetDinhPheDuyet: number;
  soQuyetDinhTuChoi: number;
  soTinViPhamDuyNhat: number;
  baoCaoTheoTrangThai: Record<string, number>;
}

export interface GiamSatHeThongResponse {
  trangThaiDichVu: string;
  tyLeLoiApiPhanTram: number;
  p95TimKiemMs: number | null;
  p95GoiYMs: number | null;
  tuoiDiemGoiYPhut: number | null;
  soJobThatBai24h: number;
  phienDoiSoatGanNhat: PhienDoiSoatTomTatResponse | null;
  capNhatLuc: string;
}

export interface KhoanThuXuatDoiSoatDto {
  maThuTienCong: string;
  maYeuCauNap: string;
  maPhienCong: string;
  soTienVnd: string;
  donViTienTe: "VND";
  trangThaiTaiCong: "thanh_cong" | "that_bai" | "da_huy" | "cho_thanh_toan" | string;
  thoiDiemThanhToanTaiCong: string;
  daGuiCallback: boolean;
  laMoPhong: boolean;
  nhanNguon: string;
  ghiChu?: string | null;
}

export interface NguonDoiSoatXuatJson {
  maNguon: string;
  tenNguon: string;
  maNhaCungCap: string;
  cheDo: "mo_phong" | "sandbox_that" | "san_xuat_that" | string;
  laMoPhong: boolean;
  nhanMoPhong?: string | null;
  tuLuc: string;
  denLuc: string;
  mocChot: string;
  trangThaiNguon: "san_sang" | "thieu_nguon" | "loi_ket_noi_cong" | string;
  lyDoThieuNguon?: string | null;
  tongSoKhoanThuThanhCong: number;
  tongSoTienVnd: string;
  checksumSha256: string;
  danhSachKhoanThu: KhoanThuXuatDoiSoatDto[];
}
