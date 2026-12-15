import type { KhieuNaiItemResponse } from "@/types/complaint";

export type ComplaintSummaryForPending = Pick<
  KhieuNaiItemResponse,
  "id" | "giaoDichGocId" | "trangThai"
>;

/**
 * Xác định một phiếu khiếu nại có đủ điều kiện hiển thị / cho phép bấm "Gửi lại" hay không:
 * - Bản thân phiếu đó không còn ở trạng thái `cho_giai_quyet`.
 * - Giao dịch gốc của phiếu hiện KHÔNG có phiếu `cho_giai_quyet` nào khác (AC-12.2 / TS3-017).
 */
export function canResubmitComplaint(
  item: Pick<KhieuNaiItemResponse, "trangThai" | "giaoDichGocId">,
  pendingTransactionIds: ReadonlySet<string>
): boolean {
  if (item.trangThai === "cho_giai_quyet") return false;
  return !pendingTransactionIds.has(item.giaoDichGocId);
}

/**
 * Tạo bảng ánh xạ `giaoDichGocId -> complaintId` từ danh sách phiếu đang `cho_giai_quyet` lấy từ server.
 */
export function buildPendingComplaintByTxId(
  items: readonly ComplaintSummaryForPending[]
): Record<string, string> {
  const map: Record<string, string> = {};
  for (const item of items) {
    if (item.trangThai === "cho_giai_quyet") {
      map[item.giaoDichGocId] = item.id;
    }
  }
  return map;
}

/**
 * Đối chiếu nhanh bản đồ phiếu chờ hiện tại khi tải mới danh sách hoặc chi tiết phiếu:
 * - Nếu đúng phiếu đang được ghi nhận là chờ của `giaoDichGocId` nay đã chuyển sang trạng thái khác
 *   (`da_chap_thuan` / `da_tu_choi`) -> gỡ ngay khỏi map và báo `needsServerRefresh = true`.
 * - Nếu thấy phiếu mới ở trạng thái `cho_giai_quyet` chưa có trong map -> ghi nhận vào map.
 * - Không chạm vào giao dịch gốc nếu đó là phiếu cũ đã đóng nhưng giao dịch đó đang có phiếu mới hơn chờ xử lý.
 */
export function reconcilePendingComplaintMapWithObserved(
  currentMap: Record<string, string>,
  observedItems: readonly ComplaintSummaryForPending[]
): {
  nextMap: Record<string, string>;
  changed: boolean;
  needsServerRefresh: boolean;
} {
  let nextMap = currentMap;
  let changed = false;
  let needsServerRefresh = false;

  for (const item of observedItems) {
    const currentPendingId = nextMap[item.giaoDichGocId];
    if (item.trangThai === "cho_giai_quyet") {
      if (currentPendingId !== item.id) {
        if (!changed) nextMap = { ...nextMap };
        nextMap[item.giaoDichGocId] = item.id;
        changed = true;
      }
    } else if (currentPendingId === item.id) {
      if (!changed) nextMap = { ...nextMap };
      delete nextMap[item.giaoDichGocId];
      changed = true;
      needsServerRefresh = true;
    }
  }

  return { nextMap, changed, needsServerRefresh };
}
