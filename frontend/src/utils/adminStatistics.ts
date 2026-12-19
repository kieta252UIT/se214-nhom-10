import type { ApiErrorResponse } from "@/types/api";
import type {
  BoLocDoanhThu,
  ChuoiThongKeDoanhThuItemDto,
  KyThongKe,
  SoNguyenThongKe,
  ThongKeDoanhThuResponse,
  ThongKeTinVaViPhamResponse,
} from "@/types/adminFinance";

const muiGio = "Asia/Ho_Chi_Minh";

export function kyMacDinh(hienTai = new Date()): KyThongKe {
  const parts = new Intl.DateTimeFormat("vi-VN", {
    timeZone: muiGio, year: "numeric", month: "2-digit", day: "2-digit",
  }).formatToParts(hienTai);
  const { year, month, day } = Object.fromEntries(parts.map(({ type, value }) => [type, value]));
  return { tuNgay: `${year}-${month}-01`, denNgay: `${year}-${month}-${day}` };
}

// Backend trả 400 khi kỳ dài hơn 366 ngày (tính cả hai đầu).
export const SO_NGAY_TOI_DA = 366;

function soNgay(ngay: string) {
  return Date.parse(`${ngay}T00:00:00Z`) / 86_400_000;
}

export function kiemTraKy({ tuNgay, denNgay }: KyThongKe) {
  if (!tuNgay || !denNgay) return "Vui lòng chọn đủ ngày bắt đầu và ngày kết thúc.";
  if (tuNgay > denNgay) return "Ngày bắt đầu không được sau ngày kết thúc.";
  if (soNgay(denNgay) - soNgay(tuNgay) >= SO_NGAY_TOI_DA) {
    return `Kỳ thống kê tối đa ${SO_NGAY_TOI_DA} ngày.`;
  }
  return null;
}

const nhanTrangThaiDichVu = new Map([
  ["hoat_dong", "Hoạt động bình thường"],
  ["suy_giam", "Suy giảm"],
]);

export function trangThaiDichVu(ma: string) {
  return nhanTrangThaiDichVu.get(ma) ?? ma;
}

export function thamSoTin({ tuNgay, denNgay }: KyThongKe) {
  return { tuNgay, denNgay };
}

export function thamSoDoanhThu(boLoc: BoLocDoanhThu) {
  return { ...thamSoTin(boLoc), nhomTheo: boLoc.nhomTheo ?? "ngay" };
}

export function dinhDangGio(iso: string) {
  return new Date(iso).toLocaleString("vi-VN", { timeZone: muiGio });
}

export function dinhDangVnd(vnd: SoNguyenThongKe) {
  return `${vnd.toLocaleString("vi-VN")} đ`;
}

export function chiSoDoanhThu(data: ThongKeDoanhThuResponse | ChuoiThongKeDoanhThuItemDto) {
  return [
    { nhan: "Mua gói thành công", giaTri: dinhDangVnd(data.tongTienMuaGoiThanhCongVnd) },
    { nhan: "Bồi hoàn liên quan gói", giaTri: dinhDangVnd(data.tongBoiHoanLienQuanGoiVnd) },
    { nhan: "Doanh thu sau bồi hoàn", giaTri: dinhDangVnd(data.doanhThuSauBoiHoanVnd) },
    { nhan: "Nạp ví (tính riêng)", giaTri: dinhDangVnd(data.tongTienNapViVnd) },
  ];
}

export function chiSoDo(value: number | bigint | null, donVi: string) {
  if (value === null) return "Chưa có dữ liệu";
  const so = typeof value === "bigint"
    ? value.toLocaleString("vi-VN")
    : value.toLocaleString("vi-VN", { maximumSignificantDigits: 17 });
  return `${so} ${donVi}`;
}

// Đọc từ chuỗi JSON gốc trước khi Axios chuyển int64 thành number đã làm tròn.
export function docJsonThongKe(raw: unknown) {
  if (typeof raw !== "string" || !raw.trimStart().startsWith("{")) return raw;
  return JSON.parse(raw, (_key: string, value: unknown, context?: { source?: string }) => {
    if (typeof value !== "number" || !Number.isInteger(value) || Number.isSafeInteger(value)) {
      return value;
    }
    if (!context?.source) throw new Error("Không thể đọc chính xác số nguyên lớn.");
    return BigInt(context.source);
  });
}

function tatCaBangKhong(data: ThongKeDoanhThuResponse | ChuoiThongKeDoanhThuItemDto) {
  return !data.tongTienMuaGoiThanhCongVnd && !data.tongBoiHoanLienQuanGoiVnd &&
    !data.doanhThuSauBoiHoanVnd && !data.tongTienNapViVnd;
}

export function khongCoGiaoDich(data: ThongKeDoanhThuResponse) {
  return tatCaBangKhong(data) && data.chuoiTheoKy.every(tatCaBangKhong) &&
    data.truyVetBoiHoanLienQuanGoi.length === 0;
}

export function khongCoTinVaBaoCao(data: ThongKeTinVaViPhamResponse) {
  return !data.soTinMoi && !data.soQuyetDinhPheDuyet && !data.soQuyetDinhTuChoi &&
    !data.soTinViPhamDuyNhat && !Object.values(data.baoCaoTheoTrangThai).some(Boolean);
}

export type TrangThaiTai<T> =
  | { trangThai: "dangTai" }
  | { trangThai: "loi"; thongDiep: string; thuLai: boolean }
  | { trangThai: "thanhCong"; duLieu: T };

function loiTai(error: unknown) {
  const loi = error as ApiErrorResponse | null;
  switch (loi?.status) {
    case 400:
      return {
        thongDiep: loi.truongLoi?.[0]?.thongDiep || loi.message ||
          "Bộ lọc không hợp lệ. Vui lòng kiểm tra lại kỳ thống kê.",
        thuLai: false,
      };
    case 401:
      return { thongDiep: "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.", thuLai: false };
    case 403:
      return { thongDiep: "Bạn không có quyền xem dữ liệu này.", thuLai: false };
    default:
      return { thongDiep: "Chưa lấy được dữ liệu. Vui lòng thử lại.", thuLai: true };
  }
}

export async function taiThongKe<T>(
  tai: (signal: AbortSignal) => Promise<T>,
  signal: AbortSignal,
  capNhat: (state: TrangThaiTai<T>) => void
) {
  capNhat({ trangThai: "dangTai" });
  try {
    const duLieu = await tai(signal);
    if (!signal.aborted) capNhat({ trangThai: "thanhCong", duLieu });
  } catch (error) {
    if (!signal.aborted) capNhat({ trangThai: "loi", ...loiTai(error) });
  }
}
