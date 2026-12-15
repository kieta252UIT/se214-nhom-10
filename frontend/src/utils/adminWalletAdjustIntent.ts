import type {
  DieuChinhViRequest,
  DieuChinhViResponse,
} from "@/types/adminFinance";

export const WALLET_ADJUST_PENDING_PREFIX = "se214.admin.walletAdjust.pending.";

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

export function readPendingWalletAdjustIntent(
  adminUserId: string | undefined,
  accountId: string,
  storage: StorageLike | null = getDefaultStorage()
): PendingWalletAdjustIntent | null {
  if (!storage || !accountId) return null;
  const k = walletAdjustPendingStorageKey(adminUserId, accountId);
  try {
    const raw = storage.getItem(k);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as PendingWalletAdjustIntent;
    if (
      parsed &&
      typeof parsed.key === "string" &&
      parsed.body &&
      typeof parsed.body.soTienVnd === "number" &&
      typeof parsed.body.lyDo === "string" &&
      parsed.accountId === accountId
    ) {
      return parsed;
    }
    storage.removeItem(k);
    return null;
  } catch {
    storage.removeItem(k);
    return null;
  }
}

export function savePendingWalletAdjustIntent(
  adminUserId: string | undefined,
  intent: PendingWalletAdjustIntent,
  storage: StorageLike | null = getDefaultStorage()
): void {
  if (!storage) return;
  try {
    storage.setItem(
      walletAdjustPendingStorageKey(adminUserId, intent.accountId),
      JSON.stringify(intent)
    );
  } catch {
    // Bỏ qua lỗi quota/quyền storage
  }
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
 * Liệt kê mọi yêu cầu điều chỉnh ví chưa rõ kết quả của Quản trị viên hiện tại
 * (sống sót qua lần đóng/mở modal, chuyển trang và đăng nhập lại sau 401).
 */
export function listPendingWalletAdjustIntents(
  adminUserId: string | undefined,
  storage: StorageLike | null = getDefaultStorage()
): PendingWalletAdjustIntent[] {
  if (!storage) return [];
  const scopePrefix = `${WALLET_ADJUST_PENDING_PREFIX}${normalizeAdminScope(adminUserId)}.`;
  const results: PendingWalletAdjustIntent[] = [];
  for (let i = 0; i < storage.length; i += 1) {
    const k = storage.key(i);
    if (!k || !k.startsWith(scopePrefix)) continue;
    const accountId = k.slice(scopePrefix.length);
    const parsed = readPendingWalletAdjustIntent(adminUserId, accountId, storage);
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
 * với bảo toàn Idempotency-Key + payload trong storage ngoài modal.
 */
export async function executePersistentWalletAdjustment(params: {
  adminUserId: string | undefined;
  accountId: string;
  accountEmail?: string | null;
  accountName?: string | null;
  buildNewBody: () => DieuChinhViRequest | null;
  generateKey: () => string;
  submitApi: (
    accountId: string,
    body: DieuChinhViRequest,
    idempotencyKey: string
  ) => Promise<DieuChinhViResponse>;
  storage?: StorageLike | null;
}): Promise<
  | { status: "cancelled_invalid" }
  | { status: "succeeded"; result: DieuChinhViResponse; keyUsed: string }
  | {
      status: "failed";
      error: unknown;
      retainedPending: PendingWalletAdjustIntent | null;
      keyUsed: string;
    }
> {
  const storage = params.storage === undefined ? getDefaultStorage() : params.storage;
  const existing = readPendingWalletAdjustIntent(
    params.adminUserId,
    params.accountId,
    storage
  );
  const isRetry = existing !== null;

  let intent: PendingWalletAdjustIntent;
  if (existing) {
    intent = existing;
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
  }

  // Lưu bền ngoài modal TRƯỚC khi gọi mạng để đóng/mở lại modal vẫn giữ đúng khóa và payload
  savePendingWalletAdjustIntent(params.adminUserId, intent, storage);

  try {
    const result = await params.submitApi(
      params.accountId,
      intent.body,
      intent.key
    );
    clearPendingWalletAdjustIntent(params.adminUserId, params.accountId, storage);
    return { status: "succeeded", result, keyUsed: intent.key };
  } catch (error) {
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
      clearPendingWalletAdjustIntent(params.adminUserId, params.accountId, storage);
      return {
        status: "failed",
        error,
        retainedPending: null,
        keyUsed: intent.key,
      };
    }
    // Mất phản hồi / lỗi mạng / 5xx / CSRF: GIỮ nguyên khóa + payload ngoài modal
    savePendingWalletAdjustIntent(params.adminUserId, intent, storage);
    return {
      status: "failed",
      error,
      retainedPending: intent,
      keyUsed: intent.key,
    };
  }
}
