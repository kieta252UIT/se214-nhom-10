import api, { API_BASE_URL, ensureCsrfToken } from "@/services/api";
import type { ListingReportPayload, ListingReportResult, ReportImage } from "@/types/report";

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
