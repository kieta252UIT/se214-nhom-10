import api, { ensureCsrfToken } from "@/services/api";
import type {
  KetQuaMuaGoiResponse,
  TaoYeuCauNapViRequest,
  ThongTinMuaGoiResponse,
  TrangThaiGiaoDichVi,
  TrangYeuCauNapViResponse,
  ViDienTuResponse,
  YeuCauMuaGoiRequest,
  YeuCauNapViResponse,
} from "@/types/wallet";
import { walletServerClock } from "@/utils/walletDepositState";

export function generatePurchaseIntentKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `BOOST-${Date.now()}-${Math.random().toString(36).substring(2, 11)}`;
}

export function generateDepositIntentKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `DEP-${Date.now()}-${Math.random().toString(36).substring(2, 11)}`;
}

export interface LayDanhSachNapViParams {
  trang?: number;
  kichThuoc?: number;
  trangThai?: TrangThaiGiaoDichVi;
}

function syncClockFromHeaders(
  headers: Record<string, unknown> | undefined,
  extra?: { taoLuc?: string | null; isNewlyCreated?: boolean }
): void {
  const dateHeader = typeof headers?.date === "string" ? headers.date : null;
  walletServerClock.updateFromResponse({
    dateHeader,
    taoLuc: extra?.taoLuc,
    isNewlyCreated: extra?.isNewlyCreated,
  });
}

export const walletService = {
  /**
   * Lấy thông tin ví điện tử và sổ giao dịch gần đây của người dùng đăng nhập (GET /api/me/wallet)
   */
  async getMyWallet(): Promise<ViDienTuResponse> {
    const response = await api.get<ViDienTuResponse>("/me/wallet");
    syncClockFromHeaders(response.headers as Record<string, unknown> | undefined);
    return response.data;
  },

  /**
   * Khởi tạo số dư thử nghiệm có ghi sổ giao dịch minh bạch trong môi trường kiểm thử Sprint 2
   * (POST /api/me/wallet/seed-test-balance)
   */
  async seedTestBalance(soTien?: number, ghiChu?: string): Promise<ViDienTuResponse> {
    const response = await api.post<ViDienTuResponse>("/me/wallet/seed-test-balance", {
      soTien: soTien ?? 500000,
      ghiChu: ghiChu ?? "Khởi tạo số dư thử nghiệm phục vụ kiểm thử Sprint 2",
    });
    return response.data;
  },

  /**
   * Lấy báo giá gói đẩy tin, trạng thái gói hiện tại của tin và số dư ví (GET /api/listings/{listingId}/boost-quote)
   */
  async getBoostQuote(listingId: string): Promise<ThongTinMuaGoiResponse> {
    const response = await api.get<ThongTinMuaGoiResponse>(
      `/listings/${listingId}/boost-quote`
    );
    return response.data;
  },

  /**
   * Mua mới hoặc cộng dồn gói đẩy tin với một mã ý định duy nhất (POST /api/listings/{listingId}/boost-purchases)
   */
  async purchaseBoostPackage(
    listingId: string,
    payload: YeuCauMuaGoiRequest,
    idempotencyKey?: string
  ): Promise<KetQuaMuaGoiResponse> {
    const key = idempotencyKey || payload.maYDinh || generatePurchaseIntentKey();
    const body: YeuCauMuaGoiRequest = {
      maGoi: payload.maGoi,
      maYDinh: key,
      dongYCongDon: Boolean(payload.dongYCongDon),
    };

    const response = await api.post<KetQuaMuaGoiResponse>(
      `/listings/${listingId}/boost-purchases`,
      body,
      {
        headers: {
          "Idempotency-Key": key,
        },
      }
    );
    return response.data;
  },

  /**
   * Tạo hoặc khôi phục yêu cầu nạp tiền vào ví theo Idempotency-Key (POST /api/me/wallet/deposits)
   */
  async createDeposit(
    payload: TaoYeuCauNapViRequest,
    idempotencyKey: string
  ): Promise<YeuCauNapViResponse> {
    await ensureCsrfToken();
    const cleanBody: TaoYeuCauNapViRequest = {
      soTienVnd: payload.soTienVnd,
      ...(payload.urlQuayLaiHienThi
        ? { urlQuayLaiHienThi: payload.urlQuayLaiHienThi }
        : {}),
    };
    const response = await api.post<YeuCauNapViResponse>(
      "/me/wallet/deposits",
      cleanBody,
      {
        headers: {
          "Idempotency-Key": idempotencyKey,
        },
      }
    );
    syncClockFromHeaders(
      response.headers as Record<string, unknown> | undefined,
      {
        taoLuc: response.data.taoLuc,
        isNewlyCreated: response.status === 201,
      }
    );
    return response.data;
  },

  /**
   * Danh sách yêu cầu nạp ví của người dùng đăng nhập (GET /api/me/wallet/deposits)
   */
  async getDeposits(
    params?: LayDanhSachNapViParams,
    signal?: AbortSignal
  ): Promise<TrangYeuCauNapViResponse> {
    const queryParams: Record<string, string | number> = {};
    if (typeof params?.trang === "number") queryParams.trang = params.trang;
    if (typeof params?.kichThuoc === "number") {
      queryParams.kichThuoc = params.kichThuoc;
    }
    if (params?.trangThai) queryParams.trangThai = params.trangThai;

    const response = await api.get<TrangYeuCauNapViResponse>(
      "/me/wallet/deposits",
      {
        params: queryParams,
        signal,
      }
    );
    syncClockFromHeaders(response.headers as Record<string, unknown> | undefined);
    return response.data;
  },

  /**
   * Lấy trạng thái thật từ server của một yêu cầu nạp ví (GET /api/me/wallet/deposits/{depositId})
   */
  async getDepositDetail(
    depositId: string,
    signal?: AbortSignal
  ): Promise<YeuCauNapViResponse> {
    const response = await api.get<YeuCauNapViResponse>(
      `/me/wallet/deposits/${encodeURIComponent(depositId)}`,
      { signal }
    );
    syncClockFromHeaders(response.headers as Record<string, unknown> | undefined);
    return response.data;
  },
};
