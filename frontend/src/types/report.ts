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
