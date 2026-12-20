export type VaiTroTaiKhoan = "nguoi_dung" | "kiem_duyet_vien" | "quan_tri_vien";
export type TrangThaiTaiKhoan = "hoat_dong" | "bi_khoa";
export type TrangThaiYeuCauKhoa = "cho_admin" | "da_duyet" | "bi_tu_choi";
export type BoLocTrangThaiYeuCauKhoa = TrangThaiYeuCauKhoa | "tat_ca";

export interface TaiKhoanQuanTri {
  id: string;
  email: string;
  hoTen: string;
  soDienThoai: string | null;
  vaiTro: VaiTroTaiKhoan;
  trangThai: TrangThaiTaiKhoan;
  emailDaXacMinh: boolean;
}

export interface TrangKetQua<T> {
  noiDung: T[];
  trang: number;
  kichThuoc: number;
  tongSo: number;
}

export interface LayDanhSachTaiKhoanParams {
  tuKhoa?: string;
  vaiTro?: VaiTroTaiKhoan;
  trangThai?: TrangThaiTaiKhoan;
  trang?: number;
  kichThuoc?: number;
}

export interface TaoTaiKhoanBody {
  email: string;
  hoTen: string;
  soDienThoai?: string;
  vaiTro: VaiTroTaiKhoan;
  matKhau: string;
}

export interface CapNhatTaiKhoanBody {
  hoTen?: string;
  soDienThoai?: string;
  vaiTro?: VaiTroTaiKhoan;
}

export interface MoKhoaTaiKhoanBody {
  lyDo: string;
  canCuEmail: string;
}

export interface SuKienViPham {
  id: string;
  tinId: string;
  phienBanKetLuanId: string;
  thoiDiem: string;
  baoCaoIds: string[];
}

export interface CanCuYeuCauKhoa {
  soTinViPham: number;
  mocViPhamMoiNhat: string | null;
  mocTuChoiGanNhat: string | null;
  suKienViPham: SuKienViPham[];
  baoCaoIds: string[];
  suKienViPhamDaChon: string[];
}

export interface YeuCauKhoaTaiKhoan {
  id: string;
  taiKhoanBiDeXuat: TaiKhoanQuanTri;
  nguoiDeXuatId: string;
  nguoiDeXuatHoTen: string | null;
  trangThai: TrangThaiYeuCauKhoa;
  lyDoDeXuat: string;
  canCu: CanCuYeuCauKhoa;
  taoLuc: string;
  nguoiQuyetDinhId: string | null;
  quyetDinhLuc: string | null;
  lyDoQuyetDinh: string | null;
}

export interface LayDanhSachYeuCauKhoaParams {
  trangThai?: BoLocTrangThaiYeuCauKhoa;
  trang?: number;
  kichThuoc?: number;
}

export interface QuyetDinhYeuCauKhoaBody {
  quyetDinh: "chap_thuan" | "tu_choi";
  lyDo: string;
}

export interface KetQuaQuyetDinhYeuCauKhoa {
  yeuCau: YeuCauKhoaTaiKhoan;
  taiKhoan: TaiKhoanQuanTri;
}
