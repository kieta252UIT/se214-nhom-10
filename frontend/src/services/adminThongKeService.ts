import api from "@/services/api";
import type {
  BoLocDoanhThu,
  ChuoiThongKeDoanhThuItemDto,
  GiamSatHeThongResponse,
  KyThongKe,
  ThongKeDoanhThuResponse,
  ThongKeTinVaViPhamResponse,
} from "@/types/adminFinance";
import { docJsonThongKe, thamSoDoanhThu, thamSoTin } from "@/utils/adminStatistics";

function laSoNguyen(value: unknown) {
  return typeof value === "bigint" || Number.isSafeInteger(value);
}

function duSoTien(row: ThongKeDoanhThuResponse | ChuoiThongKeDoanhThuItemDto) {
  return [
    row.tongTienMuaGoiThanhCongVnd,
    row.tongBoiHoanLienQuanGoiVnd,
    row.doanhThuSauBoiHoanVnd,
    row.tongTienNapViVnd,
  ].every(laSoNguyen);
}

export async function layThongKeDoanhThuVaNapVi(boLoc: BoLocDoanhThu, signal?: AbortSignal) {
  const { data } = await api.get<ThongKeDoanhThuResponse>("/admin/statistics/revenue", {
    params: thamSoDoanhThu(boLoc),
    transformResponse: docJsonThongKe,
    signal,
  });
  if (
    !data?.tuNgay || !data.denNgay || !duSoTien(data) ||
    !Array.isArray(data.chuoiTheoKy) ||
    !data.chuoiTheoKy.every((row) => typeof row.ky === "string" && duSoTien(row)) ||
    !Array.isArray(data.truyVetBoiHoanLienQuanGoi) ||
    !data.truyVetBoiHoanLienQuanGoi.every((row) =>
      row.giaoDichBoiHoanId && row.lanMuaGocId && row.thoiDiemMuaGoc &&
      row.thoiDiemGhiNhanBoiHoan && laSoNguyen(row.soTienBoiHoanVnd) &&
      typeof row.khacKyMuaVaBoiHoan === "boolean"
    )
  ) throw new Error("Phản hồi doanh thu không hợp lệ.");
  return data;
}

export async function layThongKeTinVaViPham(boLoc: KyThongKe, signal?: AbortSignal) {
  const { data } = await api.get<ThongKeTinVaViPhamResponse>("/admin/statistics/listings", {
    params: thamSoTin(boLoc),
    transformResponse: docJsonThongKe,
    signal,
  });
  if (
    !data?.tuNgay || !data.denNgay ||
    !data.baoCaoTheoTrangThai || typeof data.baoCaoTheoTrangThai !== "object" ||
    Array.isArray(data.baoCaoTheoTrangThai) ||
    ![data.soTinMoi, data.soQuyetDinhPheDuyet, data.soQuyetDinhTuChoi,
      data.soTinViPhamDuyNhat, ...Object.values(data.baoCaoTheoTrangThai)].every(laSoNguyen)
  ) throw new Error("Phản hồi thống kê tin không hợp lệ.");
  return data;
}

export async function layGiamSatHeThong(signal?: AbortSignal) {
  const { data } = await api.get<GiamSatHeThongResponse>("/admin/monitoring/overview", {
    transformResponse: docJsonThongKe,
    signal,
  });
  const phien = data?.phienDoiSoatGanNhat;
  if (
    !data?.capNhatLuc || typeof data.trangThaiDichVu !== "string" ||
    !Number.isFinite(data.tyLeLoiApiPhanTram) || !laSoNguyen(data.soJobThatBai24h) ||
    ![data.p95TimKiemMs, data.p95GoiYMs].every((v) => v === null || Number.isFinite(v)) ||
    (data.tuoiDiemGoiYPhut !== null && !laSoNguyen(data.tuoiDiemGoiYPhut)) ||
    (phien !== null && (
      !phien?.id || !phien.taoLuc || !phien.tuLuc || !phien.denLuc ||
      !["khop_hoan_toan", "co_sai_lech"].includes(phien.trangThai) ||
      !phien.trangThaiNguonCong || !phien.maNguonCong || typeof phien.laMoPhong !== "boolean" ||
      !laSoNguyen(phien.soDongSaiLech)
    ))
  ) throw new Error("Phản hồi giám sát không hợp lệ.");
  return data;
}
