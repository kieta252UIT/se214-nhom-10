import type { QuyetDinhKhieuNaiRequest } from "@/types/adminFinance";
import type {
  ChiTietKhieuNaiResponse,
  KhieuNaiItemResponse,
} from "@/types/complaint";

export interface ComplaintDecisionDraft {
  complaintId: string | null;
  decisionMode: "da_chap_thuan" | "da_tu_choi";
  refundAmountInput: string;
  decisionReason: string;
  decisionError: string | null;
}

export type ComplaintDetailViewState = "empty" | "loading" | "error" | "ready";

/**
 * Quyết định trạng thái hiển thị của cột chi tiết phiếu khiếu nại:
 * - Khi bỏ chọn do liên kết lỗi, giữ thông báo để có thể thử lại đúng phiếu.
 * - Đang gọi API chi tiết -> `loading`
 * - Có lỗi tải chi tiết (khi đã kết thúc loading) -> `error` (phải đứng TRƯỚC kiểm tra khớp `detail.id`
 *   để tránh kẹt "Đang tải..." vĩnh viễn khi API trả lỗi và `detail === null`)
 * - Đã tải xong đúng phiếu đang chọn -> `ready`
 */
export function resolveComplaintDetailViewState(params: {
  selectedId: string | null;
  detail: Pick<ChiTietKhieuNaiResponse, "id"> | null;
  detailLoading: boolean;
  detailError: string | null;
}): ComplaintDetailViewState {
  const { selectedId, detail, detailLoading, detailError } = params;
  if (!selectedId) return detailError ? "error" : "empty";
  if (detailLoading) return "loading";
  if (detailError) return "error";
  if (detail && detail.id === selectedId) return "ready";
  return "loading";
}

/**
 * Chỉ cập nhật từ khóa tìm kiếm và đặt lại `page = 0` khi giá trị sau `trim()` thực sự thay đổi.
 */
export function shouldApplyDebouncedSearch(
  rawSearchInput: string,
  currentSearchQuery: string
): boolean {
  return rawSearchInput.trim() !== currentSearchQuery;
}

/**
 * Chặn chuyển sang phiếu khác trong lúc đang gửi quyết định cho phiếu hiện tại.
 */
export function canChangeComplaintSelection(params: {
  submitting: boolean;
  currentSelectedId: string | null;
  nextComplaintId: string;
}): boolean {
  if (params.submitting) return false;
  return params.nextComplaintId !== params.currentSelectedId;
}

export function createEmptyDecisionDraft(
  complaintId: string | null
): ComplaintDecisionDraft {
  return {
    complaintId,
    decisionMode: "da_chap_thuan",
    refundAmountInput: "",
    decisionReason: "",
    decisionError: null,
  };
}

export function formatVndSimple(amount?: number | string | null): string {
  const num = Number(amount ?? 0);
  if (Number.isNaN(num)) return "0 VNĐ";
  return `${num.toLocaleString("vi-VN")} VNĐ`;
}

export function parsePositiveIntegerVnd(raw: string): number | null {
  const compact = raw.replace(/\s+/g, "").trim();
  const isPlain = /^\d+$/.test(compact);
  const isGrouped = /^\d{1,3}(\.\d{3})+$/.test(compact);
  if (!compact || (!isPlain && !isGrouped)) return null;
  const parsed = Number(isGrouped ? compact.replace(/\./g, "") : compact);
  if (!Number.isSafeInteger(parsed) || parsed <= 0) return null;
  return parsed;
}

/**
 * Đồng bộ ID phiếu đang chọn và bản nháp form khi danh sách thay đổi (phân trang, lọc, tìm kiếm, reload).
 * Nếu phiếu cũ không còn trong danh sách -> chuyển sang phiếu đầu tiên và BẮT BUỘC reset sạch bản nháp.
 */
export function reconcileSelectionAndDraft(params: {
  currentSelectedId: string | null;
  currentDraft: ComplaintDecisionDraft;
  nextItems: Pick<KhieuNaiItemResponse, "id">[];
}): {
  nextSelectedId: string | null;
  nextDraft: ComplaintDecisionDraft;
  selectionChanged: boolean;
} {
  const { currentSelectedId, currentDraft, nextItems } = params;
  const stillExists = Boolean(
    currentSelectedId && nextItems.some((item) => item.id === currentSelectedId)
  );
  const nextSelectedId = stillExists
    ? currentSelectedId
    : (nextItems[0]?.id ?? null);
  const selectionChanged = nextSelectedId !== currentSelectedId;

  if (selectionChanged || currentDraft.complaintId !== nextSelectedId) {
    return {
      nextSelectedId,
      nextDraft: createEmptyDecisionDraft(nextSelectedId),
      selectionChanged: true,
    };
  }

  return {
    nextSelectedId,
    nextDraft: currentDraft,
    selectionChanged: false,
  };
}

/**
 * Chặn cứng việc gửi quyết định nếu bản nháp form không khớp đúng ID phiếu đang mở chi tiết.
 */
export function canSubmitDecisionDraft(params: {
  selectedId: string | null;
  detail: Pick<ChiTietKhieuNaiResponse, "id" | "trangThai"> | null;
  draft: ComplaintDecisionDraft;
}): { ok: true } | { ok: false; reason: string } {
  const { selectedId, detail, draft } = params;
  if (!selectedId || !detail) {
    return { ok: false, reason: "Chưa tải xong chi tiết phiếu khiếu nại." };
  }
  if (detail.id !== selectedId) {
    return {
      ok: false,
      reason:
        "Chi tiết phiếu đang đồng bộ lại theo lựa chọn mới. Vui lòng đợi tải xong rồi thao tác.",
    };
  }
  if (draft.complaintId !== detail.id) {
    return {
      ok: false,
      reason:
        "Bản nháp quyết định thuộc phiếu khác và đã bị chặn gửi để tránh bồi hoàn nhầm.",
    };
  }
  if (detail.trangThai !== "cho_giai_quyet") {
    return {
      ok: false,
      reason: "Phiếu khiếu nại này không còn ở trạng thái chờ giải quyết.",
    };
  }
  return { ok: true };
}

export function buildValidatedDecisionPayload(params: {
  selectedId: string | null;
  detail: Pick<
    ChiTietKhieuNaiResponse,
    "id" | "trangThai" | "phanThietHaiChuaBuVnd"
  > | null;
  draft: ComplaintDecisionDraft;
}):
  | { ok: true; complaintId: string; body: QuyetDinhKhieuNaiRequest }
  | { ok: false; error: string } {
  const guard = canSubmitDecisionDraft(params);
  if (!guard.ok) {
    return { ok: false, error: guard.reason };
  }

  const detail = params.detail!;
  const { draft } = params;
  const trimmedReason = draft.decisionReason.trim();
  if (trimmedReason.length < 5 || trimmedReason.length > 2000) {
    return {
      ok: false,
      error: "Lý do quyết định bắt buộc từ 5 đến 2.000 ký tự.",
    };
  }

  if (draft.decisionMode === "da_chap_thuan") {
    if (detail.phanThietHaiChuaBuVnd <= 0) {
      return {
        ok: false,
        error:
          "Giao dịch gốc này đã được bù đủ mức thiệt hại xác minh tối đa (phần chưa bù = 0 VNĐ).",
      };
    }
    const amount = parsePositiveIntegerVnd(draft.refundAmountInput);
    if (amount === null) {
      return {
        ok: false,
        error:
          "Số tiền bồi hoàn phải là số nguyên dương (VNĐ, lớn hơn 0, không chứa số thập phân).",
      };
    }
    if (amount > detail.phanThietHaiChuaBuVnd) {
      return {
        ok: false,
        error: `Số tiền bồi hoàn (${formatVndSimple(amount)}) vượt quá phần thiệt hại chưa bù còn lại (${formatVndSimple(detail.phanThietHaiChuaBuVnd)}).`,
      };
    }
    return {
      ok: true,
      complaintId: detail.id,
      body: {
        quyetDinh: "da_chap_thuan",
        soTienBuVnd: amount,
        lyDo: trimmedReason,
      },
    };
  }

  return {
    ok: true,
    complaintId: detail.id,
    body: {
      quyetDinh: "da_tu_choi",
      soTienBuVnd: null,
      lyDo: trimmedReason,
    },
  };
}
