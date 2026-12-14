import api, { API_BASE_URL, ensureCsrfToken } from "@/services/api";
import type {
  BaoCaoChoKdvResponse,
  KetQuaQuyetDinhBaoCaoResponse,
  ListingReportPayload,
  ListingReportResult,
  QuyetDinhBaoCaoPayload,
  ReportImage,
  TrangBaoCaoChoKdvResponse,
  TrangThaiBaoCaoKdv,
} from "@/types/report";

function formatStrongETag(version: number | string): string {
  const str = String(version ?? 0).trim();
  if (str.startsWith('"') && str.endsWith('"')) {
    return str;
  }
  return `"${str}"`;
}

function generateIdempotencyKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `rep-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`;
}

const reportDecisionKeys = new Map<string, string>();

function getOrCreateReportDecisionKey(
  reportId: string,
  ifMatchHeader: string,
  payload: QuyetDinhBaoCaoPayload,
  explicitKey?: string,
): string {
  const signature = JSON.stringify({
    reportId,
    ifMatch: ifMatchHeader,
    phienBanDaDuyetDaXemId: payload.phienBanDaDuyetDaXemId,
    ketLuan: payload.ketLuan,
    lyDo: payload.lyDo.trim(),
  });
  if (explicitKey) {
    reportDecisionKeys.set(signature, explicitKey);
    return explicitKey;
  }
  const existing = reportDecisionKeys.get(signature);
  if (existing) {
    return existing;
  }
  const created = generateIdempotencyKey();
  reportDecisionKeys.set(signature, created);
  return created;
}

export async function uploadReportImage(file: File): Promise<ReportImage> {
  await ensureCsrfToken();
  const data = new FormData();
  data.append("tep", file);
  const response = await api.post<ReportImage>("/report-images", data, {
    headers: { "Content-Type": "multipart/form-data" },
  });
  return response.data;
}

export async function submitListingReport(
  listingId: string,
  payload: ListingReportPayload,
  idempotencyKey: string,
): Promise<ListingReportResult> {
  await ensureCsrfToken();
  const response = await api.post<ListingReportResult>(
    `/listings/${encodeURIComponent(listingId)}/reports`,
    payload,
    { headers: { "Idempotency-Key": idempotencyKey } },
  );
  return response.data;
}

export function reportImageContentUrl(imageId: string): string {
  return `${API_BASE_URL.replace(/\/$/, "")}/report-images/${encodeURIComponent(imageId)}/content`;
}

export function moderationReportImageContentUrl(
  reportId: string,
  imageId: string,
): string {
  return `${API_BASE_URL.replace(/\/$/, "")}/moderation/reports/${encodeURIComponent(reportId)}/images/${encodeURIComponent(imageId)}/content`;
}

export async function getModerationReports(
  trangThai: TrangThaiBaoCaoKdv = "cho_xu_ly",
  trang = 0,
  kichThuoc = 50,
  signal?: AbortSignal,
): Promise<TrangBaoCaoChoKdvResponse> {
  const response = await api.get<TrangBaoCaoChoKdvResponse>("/moderation/reports", {
    params: { trangThai, trang, kichThuoc },
    signal,
  });
  return response.data;
}

export async function getModerationReportDetail(
  reportId: string,
  signal?: AbortSignal,
): Promise<{ data: BaoCaoChoKdvResponse; etag: string }> {
  const response = await api.get<BaoCaoChoKdvResponse>(
    `/moderation/reports/${encodeURIComponent(reportId)}`,
    { signal },
  );
  const headerEtag = response.headers?.etag || response.headers?.ETag;
  const etag = headerEtag
    ? String(headerEtag)
    : formatStrongETag(response.data.phienBanCapNhatTin);
  return {
    data: response.data,
    etag,
  };
}

export async function submitReportDecision(
  reportId: string,
  payload: QuyetDinhBaoCaoPayload,
  options: {
    ifMatch: number | string;
    idempotencyKey?: string;
  },
): Promise<KetQuaQuyetDinhBaoCaoResponse> {
  await ensureCsrfToken();
  const ifMatchHeader = formatStrongETag(options.ifMatch);
  const idempotencyKey = getOrCreateReportDecisionKey(
    reportId,
    ifMatchHeader,
    payload,
    options.idempotencyKey,
  );
  const response = await api.post<KetQuaQuyetDinhBaoCaoResponse>(
    `/moderation/reports/${encodeURIComponent(reportId)}/decision`,
    {
      phienBanDaDuyetDaXemId: payload.phienBanDaDuyetDaXemId,
      ketLuan: payload.ketLuan,
      lyDo: payload.lyDo.trim(),
    },
    {
      headers: {
        "If-Match": ifMatchHeader,
        "Idempotency-Key": idempotencyKey,
      },
    },
  );
  return response.data;
}

// UC-14b: KDV gửi phiếu đề xuất khóa. Máy chủ tự kiểm đủ điều kiện và phiếu đang chờ.
export async function createLockRequest(
  payload: { taiKhoanBiDeXuatId: string; lyDo: string },
  idempotencyKey: string,
): Promise<void> {
  await ensureCsrfToken();
  await api.post("/moderation/lock-requests", payload, {
    headers: { "Idempotency-Key": idempotencyKey },
  });
}
