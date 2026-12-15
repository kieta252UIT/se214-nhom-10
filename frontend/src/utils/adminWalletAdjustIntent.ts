import type { ApiErrorResponse } from "@/types/api";
import type {
  DieuChinhViRequest,
  DieuChinhViResponse,
} from "@/types/adminFinance";

export const WALLET_ADJUST_PENDING_PREFIX = "se214.admin.walletAdjust.pending.";

/** Trần số tiền mỗi lần điều chỉnh khớp `DieuChinhViService.SO_TIEN_TOI_DA` (PR #57): 1.000 tỷ VNĐ. */
export const MAX_WALLET_ADJUST_VND = 1_000_000_000_000;

/**
 * Kiểm tra số tiền điều chỉnh ví ở phía giao diện khớp quy tắc server (PR #57):
 * số nguyên dương VNĐ từ 1 đến 1.000.000.000.000 (1.000 tỷ VNĐ).
 */
export function validateWalletAdjustAmount(
  rawInput: string
): { ok: true; value: number } | { ok: false; error: string } {
  const compact = rawInput.replace(/\s+/g, "").trim();
  const isPlain = /^\d+$/.test(compact);
  const isGrouped = /^\d{1,3}(\.\d{3})+$/.test(compact);
  if (!compact || (!isPlain && !isGrouped)) {
    return {
      ok: false,
      error:
        "Số tiền điều chỉnh phải là số nguyên dương (VNĐ, lớn hơn 0, không chứa số thập phân).",
    };
  }
  const digits = isGrouped ? compact.replace(/\./g, "") : compact;
  const parsed = Number(digits);
  if (!Number.isSafeInteger(parsed) || parsed > MAX_WALLET_ADJUST_VND) {
    return {
      ok: false,
      error:
        "Số tiền điều chỉnh tối đa mỗi lần là 1.000.000.000.000 VNĐ (1.000 tỷ VNĐ).",
    };
  }
  if (parsed <= 0) {
    return {
      ok: false,
      error:
        "Số tiền điều chỉnh phải là số nguyên dương lớn hơn 0 (từ 1 đến 1.000.000.000.000 VNĐ).",
    };
  }
  return { ok: true, value: parsed };
}

/**
 * Chuẩn hóa thông báo lỗi trả về từ API điều chỉnh ví (UC-24, PR #57),
 * có xử lý riêng cho SO_DU_KHONG_DU, VUOT_THIET_HAI_CHUA_BU, TRANG_THAI_KHONG_HOP_LE và XUNG_DOT_MA_Y_DINH.
 */
export function mapWalletAdjustError(err: unknown): {
  status?: number;
  code?: string;
  title: string;
  message: string;
} {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  const fieldMsg = apiErr.truongLoi?.[0]?.thongDiep;
  if (apiErr.code === "SO_DU_KHONG_DU") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      title: "Số dư ví không đủ",
      message:
        apiErr.message ||
        "Số tiền trừ vượt quá số dư hiện tại của ví. Hệ thống chặn không cho ví âm (AC-14.1).",
    };
  }
  if (apiErr.code === "VUOT_THIET_HAI_CHUA_BU") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      title: "Vượt thiệt hại chưa bù",
      message:
        apiErr.message ||
        "Số tiền cộng bù vượt quá phần thiệt hại chưa bù còn lại của giao dịch gốc (AC-14.3).",
    };
  }
  if (apiErr.code === "TRANG_THAI_KHONG_HOP_LE") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      title: "Trạng thái không hợp lệ",
      message:
        apiErr.message ||
        "Không thể điều chỉnh ví: chỉ được bù thiệt hại cho giao dịch đã trừ tiền ví hoặc số dư sau điều chỉnh vượt giới hạn cho phép.",
    };
  }
  if (apiErr.code === "XUNG_DOT_MA_Y_DINH") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      title: "Xung đột mã ý định",
      message:
        apiErr.message ||
        "Idempotency-Key đã được dùng cho yêu cầu điều chỉnh khác.",
    };
  }
  return {
    status: apiErr.status,
    code: apiErr.code,
    title: apiErr.code || "Điều chỉnh ví thất bại",
    message:
      fieldMsg ||
      apiErr.message ||
      "Chưa xác nhận được kết quả điều chỉnh ví. Khóa và nội dung đã được lưu an toàn — bạn có thể bấm Gửi lại để kiểm tra replay mà không ghi hai lần.",
  };
}

export interface StorageLike {
  readonly length: number;
  key(index: number): string | null;
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

export interface PendingWalletAdjustIntent {
  key: string;
  body: DieuChinhViRequest;
  accountId: string;
  accountEmail?: string | null;
  accountName?: string | null;
  savedAt: string;
}

function getDefaultStorage(): StorageLike | null {
  try {
    if (typeof sessionStorage !== "undefined") {
      return sessionStorage;
    }
  } catch {
    // Bỏ qua nếu môi trường chặn sessionStorage
  }
  return null;
}

function normalizeAdminScope(adminUserId?: string): string {
  return adminUserId && adminUserId.trim() ? adminUserId.trim() : "current";
}

export function walletAdjustPendingStorageKey(
  adminUserId: string | undefined,
  accountId: string
): string {
  return `${WALLET_ADJUST_PENDING_PREFIX}${normalizeAdminScope(adminUserId)}.${accountId}`;
}

export type WalletAdjustStorageBlockReason =
  | "storage_unavailable"
  | "quota_exceeded"
  | "write_failed"
  | "verify_failed"
  | "key_mismatch"
  | "pending_exists_in_storage";

export type SavePendingWalletAdjustResult =
  | { ok: true }
  | {
      ok: false;
      reason:
        | "storage_unavailable"
        | "quota_exceeded"
        | "write_failed"
        | "verify_failed";
      message: string;
      error?: unknown;
    };

export type ExecuteWalletAdjustOutcome =
  | { status: "cancelled_invalid" }
  | {
      status: "blocked_storage";
      reason: WalletAdjustStorageBlockReason;
      message: string;
      retainedPending: PendingWalletAdjustIntent | null;
      error?: unknown;
    }
  | {
      status: "succeeded";
      result: DieuChinhViResponse;
      keyUsed: string;
      superseded: boolean;
    }
  | {
      status: "failed";
      error: unknown;
      retainedPending: PendingWalletAdjustIntent | null;
      keyUsed: string;
      superseded: boolean;
    };

function isQuotaExceededError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const e = err as { name?: string; code?: number };
  return (
    e.name === "QuotaExceededError" ||
    e.name === "NS_ERROR_DOM_QUOTA_REACHED" ||
    e.code === 22 ||
    e.code === 1014
  );
}

export function readPendingWalletAdjustIntent(
  adminUserId: string | undefined,
  accountId: string,
  storage: StorageLike | null = getDefaultStorage()
): PendingWalletAdjustIntent | null {
  if (!storage || !accountId) return null;
  const k = walletAdjustPendingStorageKey(adminUserId, accountId);
  let raw: string | null;
  try {
    raw = storage.getItem(k);
  } catch {
    return null;
  }
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw) as PendingWalletAdjustIntent;
    if (
      parsed &&
      typeof parsed.key === "string" &&
      parsed.key.trim().length > 0 &&
      parsed.body &&
      typeof parsed.body.soTienVnd === "number" &&
      typeof parsed.body.lyDo === "string" &&
      parsed.accountId === accountId
    ) {
      return parsed;
    }
    try {
      storage.removeItem(k);
    } catch {
      // Bỏ qua nếu storage không cho xóa
    }
    return null;
  } catch {
    try {
      storage.removeItem(k);
    } catch {
      // Bỏ qua nếu storage không cho xóa
    }
    return null;
  }
}

export function savePendingWalletAdjustIntent(
  adminUserId: string | undefined,
  intent: PendingWalletAdjustIntent,
  storage: StorageLike | null = getDefaultStorage()
): SavePendingWalletAdjustResult {
  if (!storage) {
    return {
      ok: false,
      reason: "storage_unavailable",
      message:
        "Trình duyệt đang chặn hoặc không hỗ trợ bộ nhớ phiên (sessionStorage), nên không thể lưu mã ý định chống ghi lặp. Hệ thống đã chặn gửi lệnh để tránh điều chỉnh ví hai lần.",
    };
  }
  const k = walletAdjustPendingStorageKey(adminUserId, intent.accountId);
  try {
    storage.setItem(k, JSON.stringify(intent));
  } catch (error) {
    if (isQuotaExceededError(error)) {
      return {
        ok: false,
        reason: "quota_exceeded",
        message:
          "Bộ nhớ phiên (sessionStorage) đã đầy nên không thể lưu mã ý định chống ghi lặp. Vui lòng dọn bớt dữ liệu phiên rồi thử lại — nội dung bạn đã nhập vẫn được giữ nguyên.",
        error,
      };
    }
    return {
      ok: false,
      reason: "write_failed",
      message:
        "Không thể ghi mã ý định chống ghi lặp vào bộ nhớ phiên (sessionStorage). Hệ thống đã chặn gửi lệnh để tránh điều chỉnh ví hai lần.",
      error,
    };
  }

  // Đọc kiểm chứng ngay sau khi ghi để chặn trường hợp storage bỏ qua lỗi im lặng
  const verified = readPendingWalletAdjustIntent(
    adminUserId,
    intent.accountId,
    storage
  );
  if (!verified || verified.key !== intent.key) {
    return {
      ok: false,
      reason: "verify_failed",
      message:
        "Không thể xác nhận mã ý định chống ghi lặp vừa lưu trong bộ nhớ phiên. Hệ thống đã chặn gửi lệnh để tránh cộng/trừ ví hai lần.",
    };
  }

  return { ok: true };
}

export function clearPendingWalletAdjustIntent(
  adminUserId: string | undefined,
  accountId: string,
  storage: StorageLike | null = getDefaultStorage()
): void {
  if (!storage || !accountId) return;
  try {
    storage.removeItem(walletAdjustPendingStorageKey(adminUserId, accountId));
  } catch {
    // Bỏ qua lỗi storage
  }
}

/**
 * Chỉ xóa bản ghi chờ nếu khóa hiện tại trong storage đúng bằng `expectedKey`.
 * Tránh trường hợp phản hồi cũ của lệnh A (K1) xóa nhầm khóa K2 của lệnh mới B trên cùng tài khoản.
 */
export function clearPendingWalletAdjustIntentIfKeyMatches(
  adminUserId: string | undefined,
  accountId: string,
  expectedKey: string,
  storage: StorageLike | null = getDefaultStorage()
): boolean {
  if (!storage || !accountId || !expectedKey) return false;
  const current = readPendingWalletAdjustIntent(
    adminUserId,
    accountId,
    storage
  );
  if (!current || current.key !== expectedKey) {
    return false;
  }
  clearPendingWalletAdjustIntent(adminUserId, accountId, storage);
  return true;
}

/**
 * Liệt kê mọi yêu cầu điều chỉnh ví chưa rõ kết quả của Quản trị viên hiện tại
 * (sống sót qua lần đóng/mở modal, chuyển trang và đăng nhập lại sau 401).
 */
export function listPendingWalletAdjustIntents(
  adminUserId: string | undefined,
  storage: StorageLike | null = getDefaultStorage()
): PendingWalletAdjustIntent[] {
  if (!storage) return [];
  const scopePrefix = `${WALLET_ADJUST_PENDING_PREFIX}${normalizeAdminScope(adminUserId)}.`;
  // Gom toàn bộ khóa khớp tiền tố vào mảng trước khi đọc để việc xóa bản ghi JSON hỏng
  // bên trong readPendingWalletAdjustIntent không làm dịch chỉ số và bỏ sót khóa hợp lệ kế tiếp.
  const matchingKeys: string[] = [];
  try {
    for (let i = 0; i < storage.length; i += 1) {
      const k = storage.key(i);
      if (k && k.startsWith(scopePrefix)) {
        matchingKeys.push(k);
      }
    }
  } catch {
    return [];
  }

  const results: PendingWalletAdjustIntent[] = [];
  for (const k of matchingKeys) {
    const accountId = k.slice(scopePrefix.length);
    const parsed = readPendingWalletAdjustIntent(
      adminUserId,
      accountId,
      storage
    );
    if (parsed) results.push(parsed);
  }
  return results;
}

export function isWalletAdjustDefinitelyNotApplied(params: {
  status?: number;
  code?: string;
  isRetry: boolean;
}): boolean {
  const { status, code, isRetry } = params;
  const isCsrf = code === "CSRF_KHONG_HOP_LE" || code === "CSRF_INVALID";
  if (isCsrf || status === undefined) return false;
  return isRetry ? status === 409 : status >= 400 && status < 500;
}

/**
 * Thực thi 1 lần gửi (hoặc gửi lại sau khi mất phản hồi / đóng mở lại modal) điều chỉnh ví
 * với bảo toàn Idempotency-Key + payload trong storage ngoài modal:
 * - Lệnh mới: chỉ gọi API khi lưu thành công khóa + payload vào storage (lỗi quota/bị chặn -> chặn gửi).
 * - Gửi lại (retry): dùng chính yêu cầu đang hiển thị (`displayedPending`), chặn sinh khóa mới khi
 *   storage bị mất bản ghi và chặn gửi nếu storage đang giữ khóa khác.
 * - Phản hồi về muộn: chỉ xóa/cập nhật khi khóa hiện tại vẫn bằng `intent.key`, tuyệt đối không xóa
 *   hay ghi đè khóa của lệnh mới và không khôi phục yêu cầu cũ đã bị xóa/thay thế.
 */
export async function executePersistentWalletAdjustment(params: {
  adminUserId: string | undefined;
  accountId: string;
  accountEmail?: string | null;
  accountName?: string | null;
  displayedPending?: PendingWalletAdjustIntent | null;
  buildNewBody: () => DieuChinhViRequest | null;
  generateKey: () => string;
  submitApi: (
    accountId: string,
    body: DieuChinhViRequest,
    idempotencyKey: string
  ) => Promise<DieuChinhViResponse>;
  storage?: StorageLike | null;
}): Promise<ExecuteWalletAdjustOutcome> {
  const storage =
    params.storage === undefined ? getDefaultStorage() : params.storage;
  const stored = readPendingWalletAdjustIntent(
    params.adminUserId,
    params.accountId,
    storage
  );

  const hasDisplayedPending =
    params.displayedPending !== undefined && params.displayedPending !== null;
  let isRetry = false;
  let intent: PendingWalletAdjustIntent;
  let storageHadMatchingKeyBeforeSend = false;

  if (hasDisplayedPending) {
    const displayed = params.displayedPending as PendingWalletAdjustIntent;
    if (displayed.accountId !== params.accountId) {
      return {
        status: "blocked_storage",
        reason: "key_mismatch",
        message:
          "Yêu cầu chờ gửi lại không khớp với tài khoản ví đang mở. Hệ thống đã chặn gửi để tránh nhầm tài khoản.",
        retainedPending: stored,
      };
    }
    if (stored !== null && stored.key !== displayed.key) {
      return {
        status: "blocked_storage",
        reason: "key_mismatch",
        message:
          "Bản ghi mã ý định trong bộ nhớ phiên đã đổi sang lệnh khác. Hệ thống đã chặn gửi lại và không sinh khóa mới — vui lòng đối soát tab Lịch sử điều chỉnh & Audit.",
        retainedPending: stored,
      };
    }
    isRetry = true;
    intent = displayed;
    if (stored !== null && stored.key === displayed.key) {
      storageHadMatchingKeyBeforeSend = true;
    } else {
      // Mất bản ghi trong storage giữa 2 lần gửi: dùng đúng khóa/payload đang hiển thị (KHÔNG sinh khóa mới)
      // và cố gắng lưu lại bản ghi vào storage nếu storage ghi được.
      const reSave = savePendingWalletAdjustIntent(
        params.adminUserId,
        intent,
        storage
      );
      storageHadMatchingKeyBeforeSend = reSave.ok;
    }
  } else if (stored !== null) {
    if (params.displayedPending === null) {
      return {
        status: "blocked_storage",
        reason: "pending_exists_in_storage",
        message:
          "Tài khoản này đang có một yêu cầu điều chỉnh ví chưa rõ kết quả trong bộ nhớ phiên. Hệ thống đã khôi phục yêu cầu cũ để bạn đối soát hoặc bấm Gửi lại thay vì tạo khóa mới.",
        retainedPending: stored,
      };
    }
    isRetry = true;
    intent = stored;
    storageHadMatchingKeyBeforeSend = true;
  } else {
    const body = params.buildNewBody();
    if (!body) {
      return { status: "cancelled_invalid" };
    }
    intent = {
      key: params.generateKey(),
      body,
      accountId: params.accountId,
      accountEmail: params.accountEmail,
      accountName: params.accountName,
      savedAt: new Date().toISOString(),
    };
    const saveResult = savePendingWalletAdjustIntent(
      params.adminUserId,
      intent,
      storage
    );
    if (!saveResult.ok) {
      return {
        status: "blocked_storage",
        reason: saveResult.reason,
        message: saveResult.message,
        retainedPending: null,
        error: saveResult.error,
      };
    }
    storageHadMatchingKeyBeforeSend = true;
  }

  try {
    const result = await params.submitApi(
      params.accountId,
      intent.body,
      intent.key
    );
    const currentStored = readPendingWalletAdjustIntent(
      params.adminUserId,
      params.accountId,
      storage
    );
    const clearedMatchingKey = clearPendingWalletAdjustIntentIfKeyMatches(
      params.adminUserId,
      params.accountId,
      intent.key,
      storage
    );
    const superseded =
      (currentStored !== null && currentStored.key !== intent.key) ||
      (storageHadMatchingKeyBeforeSend && !clearedMatchingKey);
    return {
      status: "succeeded",
      result,
      keyUsed: intent.key,
      superseded,
    };
  } catch (error) {
    const currentStored = readPendingWalletAdjustIntent(
      params.adminUserId,
      params.accountId,
      storage
    );

    // Storage đã được thay thế bằng lệnh mới (khác khóa) -> tuyệt đối không xóa hoặc ghi đè bằng lệnh cũ
    if (currentStored !== null && currentStored.key !== intent.key) {
      return {
        status: "failed",
        error,
        retainedPending: currentStored,
        keyUsed: intent.key,
        superseded: true,
      };
    }

    // Bản ghi từng có trong storage trước khi gửi nhưng nay đã bị xóa (retry khác đã xong hoặc Admin đã bỏ)
    // -> tuyệt đối không khôi phục lại yêu cầu cũ
    if (currentStored === null && storageHadMatchingKeyBeforeSend) {
      return {
        status: "failed",
        error,
        retainedPending: null,
        keyUsed: intent.key,
        superseded: true,
      };
    }

    const { status, code } = (error ?? {}) as {
      status?: number;
      code?: string;
    };
    const definitelyNotApplied = isWalletAdjustDefinitelyNotApplied({
      status,
      code,
      isRetry,
    });
    if (definitelyNotApplied) {
      clearPendingWalletAdjustIntentIfKeyMatches(
        params.adminUserId,
        params.accountId,
        intent.key,
        storage
      );
      return {
        status: "failed",
        error,
        retainedPending: null,
        keyUsed: intent.key,
        superseded: false,
      };
    }

    // Mất phản hồi / lỗi mạng / 5xx / CSRF trong khi đúng khóa này vẫn đang là lệnh chờ hiện hành
    return {
      status: "failed",
      error,
      retainedPending: intent,
      keyUsed: intent.key,
      superseded: false,
    };
  }
}
