import type { GoiHoTroDto, ThongTinMuaGoiResponse } from "../types/wallet";

/** Không dùng báo giá của tin trước khi người dùng đổi lựa chọn. */
export function availableBoostPackages(
  quote: ThongTinMuaGoiResponse | null,
  listingId?: string
): GoiHoTroDto[] {
  if (
    !listingId || !quote || quote.tinId !== listingId || !quote.duDieuKienMua ||
    !Number.isFinite(quote.soDuHienTaiVnd) || !Array.isArray(quote.cacGoiHoTro)
  ) return [];
  return quote.cacGoiHoTro.filter(pkg =>
    pkg?.maGoi && pkg.tenGoi && Number.isFinite(pkg.giaVnd) && pkg.giaVnd > 0 &&
    Number.isInteger(pkg.thoiLuongNgay) && pkg.thoiLuongNgay > 0
  );
}
