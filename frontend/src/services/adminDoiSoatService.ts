import api from "@/services/api";
import type {
  ChayDoiSoatRequest,
  ChiTietPhienDoiSoatResponse,
  TrangPhienDoiSoatResponse,
  TrangThaiDoiSoat,
} from "@/types/adminFinance";

export interface LayDanhSachPhienDoiSoatParams {
  trangThai?: TrangThaiDoiSoat;
  trang?: number;
  kichThuoc?: number;
}

export type DinhDangXuatDoiSoat = "csv" | "json";

function taoIdempotencyKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `recon-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`;
}

/**
 * Khóa idempotency gắn với "ý định" chạy (kỳ + ghi chú) và sống ở mức module,
 * không phụ thuộc modal: đóng/mở lại form hay bấm lại sau lỗi mạng vẫn dùng đúng
 * khóa cũ nên không tạo thêm phiên trùng. Xóa khi server trả kết quả hoặc từ chối
 * bằng 4xx; giữ lại khi chưa rõ kết quả (lỗi mạng, timeout, 408, 429, 5xx).
 */
const khoaChayDangCho = new Map<string, string>();

function laTuChoiChacChan(e: unknown): boolean {
  const loi = e as { status?: number; code?: string } | null;
  const status = loi?.status;
  if (!status || loi?.code === "NETWORK_ERROR") return false;
  return status >= 400 && status < 500 && status !== 408 && status !== 429;
}

function chuKyYDinh(body: ChayDoiSoatRequest): string {
  return JSON.stringify({
    tuNgay: body.tuNgay,
    denNgay: body.denNgay,
    ghiChu: body.ghiChu ?? "",
  });
}

/** UC-22 (S3-10): 4 API Admin đối soát — /api/admin/reconciliations. */
export const adminDoiSoatService = {
  async chayThuCong(
    payload: ChayDoiSoatRequest
  ): Promise<{ phien: ChiTietPhienDoiSoatResponse; phatLai: boolean }> {
    const body: ChayDoiSoatRequest = {
      tuNgay: payload.tuNgay,
      denNgay: payload.denNgay,
      ghiChu: payload.ghiChu?.trim() ? payload.ghiChu.trim() : null,
    };
    const chuKy = chuKyYDinh(body);
    let khoa = khoaChayDangCho.get(chuKy);
    if (!khoa) {
      khoa = taoIdempotencyKey();
      khoaChayDangCho.set(chuKy, khoa);
    }
    try {
      const response = await api.post<ChiTietPhienDoiSoatResponse>(
        "/admin/reconciliations/run",
        body,
        { headers: { "Idempotency-Key": khoa } }
      );
      khoaChayDangCho.delete(chuKy);
      return { phien: response.data, phatLai: response.status === 200 };
    } catch (e) {
      if (laTuChoiChacChan(e)) khoaChayDangCho.delete(chuKy);
      throw e;
    }
  },

  async layDanhSach(
    params: LayDanhSachPhienDoiSoatParams = {}
  ): Promise<TrangPhienDoiSoatResponse> {
    const response = await api.get<TrangPhienDoiSoatResponse>(
      "/admin/reconciliations",
      { params }
    );
    return response.data;
  },

  async layChiTiet(id: string): Promise<ChiTietPhienDoiSoatResponse> {
    const response = await api.get<ChiTietPhienDoiSoatResponse>(
      `/admin/reconciliations/${encodeURIComponent(id)}`
    );
    return response.data;
  },

  /** Tải ảnh chụp nguồn cổng của phiên về máy (csv hoặc json). */
  async xuatNguon(id: string, format: DinhDangXuatDoiSoat): Promise<void> {
    const response = await api.get<Blob>(
      `/admin/reconciliations/${encodeURIComponent(id)}/export`,
      { params: { format }, responseType: "blob" }
    );
    const url = URL.createObjectURL(response.data);
    const a = document.createElement("a");
    a.href = url;
    a.download = `doi-soat-${id}.${format}`;
    try {
      document.body.appendChild(a);
      a.click();
    } finally {
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }
  },
};
