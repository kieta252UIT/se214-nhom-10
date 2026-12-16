import api, { API_BASE_URL, ensureCsrfToken } from "@/services/api";
import type {
  DieuChinhViRequest,
  DieuChinhViResponse,
  KetQuaQuyetDinhKhieuNaiResponse,
  QuyetDinhKhieuNaiRequest,
  TrangDieuChinhViResponse,
} from "@/types/adminFinance";
import type {
  ChiTietKhieuNaiResponse,
  TrangKhieuNaiResponse,
  TrangThaiKhieuNai,
} from "@/types/complaint";

export function generateAdminFinanceIntentKey(prefix = "ADMF"): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`;
}

export interface LayDanhSachKhieuNaiQuanTriParams {
  trang?: number;
  kichThuoc?: number;
  trangThai?: TrangThaiKhieuNai;
  tuKhoa?: string;
}

export interface LayLichSuDieuChinhViParams {
  trang?: number;
  kichThuoc?: number;
}

/**
 * URL proxy đọc ảnh bằng chứng khiếu nại qua phiên cookie (GET /api/complaint-images/{imageId}/content).
 */
export function adminComplaintImageContentUrl(
  imageId: string,
  urlNoiDung?: string | null
): string {
  if (urlNoiDung && urlNoiDung.startsWith("/api/complaint-images/")) {
    return urlNoiDung;
  }
  return `${API_BASE_URL.replace(/\/$/, "")}/complaint-images/${encodeURIComponent(imageId)}/content`;
}

/**
 * Danh sách phiếu khiếu nại cho Quản trị viên (GET /api/admin/complaints).
 */
export async function layDanhSachKhieuNaiQuanTri(
  params?: LayDanhSachKhieuNaiQuanTriParams,
  signal?: AbortSignal
): Promise<TrangKhieuNaiResponse> {
  const queryParams: Record<string, string | number> = {};
  if (typeof params?.trang === "number") queryParams.trang = params.trang;
  if (typeof params?.kichThuoc === "number") {
    queryParams.kichThuoc = params.kichThuoc;
  }
  if (params?.trangThai) queryParams.trangThai = params.trangThai;
  if (params?.tuKhoa && params.tuKhoa.trim()) {
    queryParams.tuKhoa = params.tuKhoa.trim();
  }

  const response = await api.get<TrangKhieuNaiResponse>("/admin/complaints", {
    params: queryParams,
    signal,
  });
  return response.data;
}

/**
 * Chi tiết phiếu khiếu nại, ảnh bằng chứng và tổng đã bù (GET /api/admin/complaints/{complaintId}).
 */
export async function layChiTietKhieuNaiQuanTri(
  complaintId: string,
  signal?: AbortSignal
): Promise<ChiTietKhieuNaiResponse> {
  const response = await api.get<ChiTietKhieuNaiResponse>(
    `/admin/complaints/${encodeURIComponent(complaintId)}`,
    { signal }
  );
  return response.data;
}

/**
 * Quản trị viên quyết định chấp thuận bồi hoàn hoặc từ chối phiếu khiếu nại
 * (POST /api/admin/complaints/{complaintId}/decision).
 */
export async function quyetDinhKhieuNaiQuanTri(
  complaintId: string,
  body: QuyetDinhKhieuNaiRequest,
  idempotencyKey: string
): Promise<KetQuaQuyetDinhKhieuNaiResponse> {
  await ensureCsrfToken();

  const cleanBody: QuyetDinhKhieuNaiRequest =
    body.quyetDinh === "da_chap_thuan"
      ? {
          quyetDinh: "da_chap_thuan",
          soTienBuVnd: body.soTienBuVnd,
          lyDo: body.lyDo.trim(),
        }
      : {
          quyetDinh: "da_tu_choi",
          soTienBuVnd: null,
          lyDo: body.lyDo.trim(),
        };

  const response = await api.post<KetQuaQuyetDinhKhieuNaiResponse>(
    `/admin/complaints/${encodeURIComponent(complaintId)}/decision`,
    cleanBody,
    {
      headers: {
        "Idempotency-Key": idempotencyKey,
      },
    }
  );
  return response.data;
}

/**
 * Quản trị viên điều chỉnh cộng/trừ số dư ví (POST /api/admin/wallets/{accountId}/adjustments).
 * Khớp chặt hợp đồng OpenAPI S3 & PR #57:
 * - Bù thiệt hại (laBuThietHai=true): bắt buộc chieuBienDong="cong" và giaoDichGocId.
 * - Điều chỉnh thường (laBuThietHai=false): không gửi giaoDichGocId, không gửi laBuThietHai=null.
 */
export async function dieuChinhViQuanTri(
  accountId: string,
  body: DieuChinhViRequest,
  idempotencyKey: string
): Promise<DieuChinhViResponse> {
  await ensureCsrfToken();

  const cleanBody: DieuChinhViRequest = body.laBuThietHai
    ? {
        chieuBienDong: "cong",
        soTienVnd: body.soTienVnd,
        lyDo: body.lyDo.trim(),
        laBuThietHai: true,
        giaoDichGocId: body.giaoDichGocId.trim(),
      }
    : {
        chieuBienDong: body.chieuBienDong,
        soTienVnd: body.soTienVnd,
        lyDo: body.lyDo.trim(),
        laBuThietHai: false,
      };

  const response = await api.post<DieuChinhViResponse>(
    `/admin/wallets/${encodeURIComponent(accountId)}/adjustments`,
    cleanBody,
    {
      headers: {
        "Idempotency-Key": idempotencyKey,
      },
    }
  );
  return response.data;
}

/**
 * Lịch sử điều chỉnh ví và nhật ký số dư trước/sau (GET /api/admin/wallets/{accountId}/adjustments).
 */
export async function layLichSuDieuChinhVi(
  accountId: string,
  params?: LayLichSuDieuChinhViParams,
  signal?: AbortSignal
): Promise<TrangDieuChinhViResponse> {
  const queryParams: Record<string, number> = {};
  if (typeof params?.trang === "number") queryParams.trang = params.trang;
  if (typeof params?.kichThuoc === "number") {
    queryParams.kichThuoc = params.kichThuoc;
  }

  const response = await api.get<TrangDieuChinhViResponse>(
    `/admin/wallets/${encodeURIComponent(accountId)}/adjustments`,
    {
      params: queryParams,
      signal,
    }
  );
  return response.data;
}
