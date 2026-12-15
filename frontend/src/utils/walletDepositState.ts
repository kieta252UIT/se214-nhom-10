import type { ApiErrorResponse } from "@/types/api";
import type { YeuCauNapViResponse } from "@/types/wallet";

export interface UnresolvedDepositIntent {
  key: string;
  soTienVnd: number;
  urlQuayLaiHienThi: string;
  createdAtMs: number;
}

export interface MissingLinkRecovery {
  depositId: string;
  key: string;
  soTienVnd: number;
  urlQuayLaiHienThi: string;
  hanThanhToan: string;
}

export interface StorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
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

export function unresolvedIntentStorageKey(userId?: string): string {
  return `se214.wallet.deposit.unresolved.${userId || "me"}`;
}

export function missingLinkRecoveryStorageKey(userId?: string): string {
  return `se214.wallet.deposit.linkRecovery.${userId || "me"}`;
}

export function activeDepositStorageKey(userId?: string): string {
  return `se214.wallet.deposit.active.${userId || "me"}`;
}

export function readUnresolvedDepositIntent(
  userId?: string,
  storage: StorageLike | null = getDefaultStorage()
): UnresolvedDepositIntent | null {
  if (!storage) return null;
  try {
    const raw = storage.getItem(unresolvedIntentStorageKey(userId));
    if (!raw) return null;
    const parsed = JSON.parse(raw) as UnresolvedDepositIntent;
    if (
      parsed &&
      typeof parsed.key === "string" &&
      typeof parsed.soTienVnd === "number" &&
      typeof parsed.urlQuayLaiHienThi === "string"
    ) {
      return parsed;
    }
    return null;
  } catch {
    return null;
  }
}

export function writeUnresolvedDepositIntent(
  userId: string | undefined,
  intent: UnresolvedDepositIntent | null,
  storage: StorageLike | null = getDefaultStorage()
): void {
  if (!storage) return;
  try {
    const k = unresolvedIntentStorageKey(userId);
    if (intent) storage.setItem(k, JSON.stringify(intent));
    else storage.removeItem(k);
  } catch {
    // Bỏ qua lỗi quota/quyền storage
  }
}

export function readMissingLinkRecovery(
  userId?: string,
  storage: StorageLike | null = getDefaultStorage()
): MissingLinkRecovery | null {
  if (!storage) return null;
  try {
    const raw = storage.getItem(missingLinkRecoveryStorageKey(userId));
    if (!raw) return null;
    const parsed = JSON.parse(raw) as MissingLinkRecovery;
    if (
      parsed &&
      typeof parsed.depositId === "string" &&
      typeof parsed.key === "string" &&
      typeof parsed.soTienVnd === "number" &&
      typeof parsed.hanThanhToan === "string"
    ) {
      return parsed;
    }
    return null;
  } catch {
    return null;
  }
}

export function writeMissingLinkRecovery(
  userId: string | undefined,
  recovery: MissingLinkRecovery | null,
  storage: StorageLike | null = getDefaultStorage()
): void {
  if (!storage) return;
  try {
    const k = missingLinkRecoveryStorageKey(userId);
    if (recovery) storage.setItem(k, JSON.stringify(recovery));
    else storage.removeItem(k);
  } catch {
    // Bỏ qua lỗi quota/quyền storage
  }
}

export function readStoredActiveDepositId(
  userId?: string,
  storage: StorageLike | null = getDefaultStorage()
): string | null {
  if (!storage) return null;
  try {
    const id = storage.getItem(activeDepositStorageKey(userId));
    return id && id.trim() ? id.trim() : null;
  } catch {
    return null;
  }
}

export function writeStoredActiveDepositId(
  userId: string | undefined,
  depositId: string | null,
  storage: StorageLike | null = getDefaultStorage()
): void {
  if (!storage) return;
  try {
    const k = activeDepositStorageKey(userId);
    if (depositId) storage.setItem(k, depositId);
    else storage.removeItem(k);
  } catch {
    // Bỏ qua lỗi quota/quyền storage
  }
}

/**
 * Chỉ xóa ID phiên đang lưu trong storage nếu đúng là `expectedDepositId`,
 * tránh trường hợp phản hồi cũ của phiên A xóa nhầm ID phiên mới B.
 */
export function clearStoredActiveDepositIdIfMatches(
  userId: string | undefined,
  expectedDepositId: string,
  storage: StorageLike | null = getDefaultStorage()
): boolean {
  const current = readStoredActiveDepositId(userId, storage);
  if (current === expectedDepositId) {
    writeStoredActiveDepositId(userId, null, storage);
    return true;
  }
  return false;
}

export function isDepositExpiredAt(
  hanThanhToan: string | null | undefined,
  nowMs: number = Date.now()
): boolean {
  if (!hanThanhToan) return true;
  const deadlineMs = new Date(hanThanhToan).getTime();
  if (Number.isNaN(deadlineMs)) return true;
  return nowMs >= deadlineMs;
}

/**
 * Tính độ lệch giờ server = (giờ server) - (giờ máy người dùng).
 * Ưu tiên header HTTP `Date`; nếu proxy không phơi bày header `Date` khi tạo phiên mới (HTTP 201)
 * thì dùng `taoLuc` của phiên vừa tạo.
 */
export function computeServerClockOffsetMs(params: {
  dateHeader?: string | null;
  taoLuc?: string | null;
  isNewlyCreated?: boolean;
  clientNowMs?: number;
}): number | null {
  const clientNowMs = params.clientNowMs ?? Date.now();
  if (params.dateHeader && params.dateHeader.trim()) {
    const serverDateMs = Date.parse(params.dateHeader.trim());
    if (!Number.isNaN(serverDateMs)) {
      return serverDateMs - clientNowMs;
    }
  }
  if (params.isNewlyCreated && params.taoLuc && params.taoLuc.trim()) {
    const createdMs = Date.parse(params.taoLuc.trim());
    if (!Number.isNaN(createdMs)) {
      return createdMs - clientNowMs;
    }
  }
  return null;
}

export class ServerClockTracker {
  private offsetMs = 0;

  getOffsetMs(): number {
    return this.offsetMs;
  }

  reset(): void {
    this.offsetMs = 0;
  }

  updateFromResponse(params: {
    dateHeader?: string | null;
    taoLuc?: string | null;
    isNewlyCreated?: boolean;
    clientNowMs?: number;
  }): number {
    const computed = computeServerClockOffsetMs(params);
    if (computed !== null) {
      this.offsetMs = computed;
    }
    return this.offsetMs;
  }

  getServerNowMs(clientNowMs: number = Date.now()): number {
    return clientNowMs + this.offsetMs;
  }

  getRemainingSeconds(
    hanThanhToan: string | null | undefined,
    clientNowMs: number = Date.now()
  ): number {
    if (!hanThanhToan) return 0;
    const deadlineMs = new Date(hanThanhToan).getTime();
    if (Number.isNaN(deadlineMs)) return 0;
    return Math.max(0, Math.ceil((deadlineMs - this.getServerNowMs(clientNowMs)) / 1000));
  }

  isExpired(
    hanThanhToan: string | null | undefined,
    clientNowMs: number = Date.now()
  ): boolean {
    return isDepositExpiredAt(hanThanhToan, this.getServerNowMs(clientNowMs));
  }
}

export const walletServerClock = new ServerClockTracker();

/**
 * Chỉ chấp nhận đường dẫn tương đối nội bộ (`/path`, chặn protocol-relative `//host` và `/\host`)
 * hoặc URL tuyệt đối HTTPS (`https://...`). Chặn `http:`, `javascript:`, `data:`.
 */
export function isSafeCheckoutUrl(url?: string | null): boolean {
  if (!url) return false;
  const trimmed = url.trim();
  if (!trimmed) return false;
  if (trimmed.startsWith("/")) {
    return !trimmed.startsWith("//") && !trimmed.startsWith("/\\");
  }
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:";
  } catch {
    return false;
  }
}

/**
 * Quyết định xem khi người dùng bấm "Kiểm tra" một dòng trong bảng Lịch sử yêu cầu nạp
 * có nên cập nhật khung `activeDeposit` ở đầu trang hay KHÔNG:
 * - Nếu đang gửi POST tạo phiên mới (`isCreatingSession === true`) -> KHÔNG chen ngang.
 * - Nếu dòng đó chính là phiên đang hiển thị ở khung `activeDeposit` -> đồng bộ cập nhật.
 * - Nếu KHÔNG có phiên `cho_thanh_toan` còn hạn nào đang mở VÀ dòng vừa kiểm tra đang
 *   `cho_thanh_toan` **còn hạn theo giờ server** -> đưa lên theo dõi.
 * - Mọi trường hợp khác (đang có phiên B `cho_thanh_toan` còn hạn, đơn cũ đã đóng, hoặc
 *   đơn `cho_thanh_toan` đã quá hạn theo giờ server) -> KHÔNG ghi đè `activeDeposit`.
 */
export function shouldPromoteHistoryDepositToActive(params: {
  currentActive: Pick<YeuCauNapViResponse, "id" | "trangThai" | "hanThanhToan"> | null;
  inspected: Pick<YeuCauNapViResponse, "id" | "trangThai" | "hanThanhToan">;
  serverNowMs?: number;
  isCreatingSession?: boolean;
}): boolean {
  const {
    currentActive,
    inspected,
    serverNowMs = Date.now(),
    isCreatingSession = false,
  } = params;
  if (isCreatingSession) {
    return false;
  }
  if (currentActive && currentActive.id === inspected.id) {
    return true;
  }
  const hasLivePendingActive = Boolean(
    currentActive &&
      currentActive.trangThai === "cho_thanh_toan" &&
      !isDepositExpiredAt(currentActive.hanThanhToan, serverNowMs)
  );
  if (hasLivePendingActive) {
    return false;
  }
  return (
    inspected.trangThai === "cho_thanh_toan" &&
    !isDepositExpiredAt(inspected.hanThanhToan, serverNowMs)
  );
}

export function isRecoveryUsableForSession(
  recovery: MissingLinkRecovery | null,
  activeDeposit: Pick<YeuCauNapViResponse, "id" | "trangThai" | "urlThanhToan" | "hanThanhToan"> | null,
  nowMs: number = Date.now()
): boolean {
  if (!recovery || !activeDeposit) return false;
  if (recovery.depositId !== activeDeposit.id) return false;
  if (activeDeposit.trangThai !== "cho_thanh_toan") return false;
  if (activeDeposit.urlThanhToan) return false;
  return !isDepositExpiredAt(activeDeposit.hanThanhToan, nowMs);
}

export type DepositSubmitMode =
  | { kind: "create_new"; soTienVnd: number; urlQuayLaiHienThi: string }
  | { kind: "retry_unresolved" }
  | { kind: "recover_missing_link" };

export interface ResolvedDepositSubmission {
  key: string;
  soTienVnd: number;
  urlQuayLaiHienThi: string;
  reusedOldKey: boolean;
}

/**
 * Tách rạch ròi 3 thao tác gửi POST /api/me/wallet/deposits:
 * 1. `retry_unresolved`: phát lại đúng khóa cũ cho yêu cầu trước đó chưa rõ kết quả (lỗi mạng/5xx).
 * 2. `recover_missing_link`: khôi phục liên kết cho phiên chưa hết hạn đang thiếu `urlThanhToan`.
 * 3. `create_new`: LUÔN sinh khóa mới (không bao giờ tái dùng khóa của phiên đã hết hạn dù cùng số tiền).
 */
export function resolveDepositSubmission(params: {
  mode: DepositSubmitMode;
  unresolvedIntent: UnresolvedDepositIntent | null;
  missingLinkRecovery: MissingLinkRecovery | null;
  activeDeposit: Pick<YeuCauNapViResponse, "id" | "trangThai" | "urlThanhToan" | "hanThanhToan"> | null;
  generateKey: () => string;
  nowMs?: number;
}): ResolvedDepositSubmission | null {
  const {
    mode,
    unresolvedIntent,
    missingLinkRecovery,
    activeDeposit,
    generateKey,
    nowMs = Date.now(),
  } = params;

  if (mode.kind === "retry_unresolved") {
    if (!unresolvedIntent) return null;
    return {
      key: unresolvedIntent.key,
      soTienVnd: unresolvedIntent.soTienVnd,
      urlQuayLaiHienThi: unresolvedIntent.urlQuayLaiHienThi,
      reusedOldKey: true,
    };
  }

  if (mode.kind === "recover_missing_link") {
    if (!isRecoveryUsableForSession(missingLinkRecovery, activeDeposit, nowMs) || !missingLinkRecovery) {
      return null;
    }
    return {
      key: missingLinkRecovery.key,
      soTienVnd: missingLinkRecovery.soTienVnd,
      urlQuayLaiHienThi: missingLinkRecovery.urlQuayLaiHienThi,
      reusedOldKey: true,
    };
  }

  // `create_new`: luôn cấp khóa mới cho phiên mới (không bao giờ phát lại khóa phiên cũ đã hết hạn)
  return {
    key: generateKey(),
    soTienVnd: mode.soTienVnd,
    urlQuayLaiHienThi: mode.urlQuayLaiHienThi,
    reusedOldKey: false,
  };
}

export interface SyncRequestToken {
  generation: number;
  userId: string | undefined;
  depositId: string;
  controller: AbortController;
}

/**
 * Bộ kiểm soát vòng đời yêu cầu GET trạng thái phiên nạp:
 * - Hủy (abort) request cũ ngay khi đổi phiên, tạo phiên mới hoặc đổi tài khoản.
 * - Chặn phản hồi cũ (ví dụ `da_huy` của phiên A) ghi đè phiên mới B hoặc xóa nhầm sessionStorage của B.
 */
export class DepositSessionSyncGuard {
  private currentUserId: string | undefined;
  private currentDepositId: string | null = null;
  private generation = 0;
  private inFlight: AbortController | null = null;
  private inFlightDepositId: string | null = null;
  private creating = false;

  constructor(initialUserId?: string) {
    this.currentUserId = initialUserId;
  }

  getActiveDepositId(): string | null {
    return this.currentDepositId;
  }

  getCurrentUserId(): string | undefined {
    return this.currentUserId;
  }

  isCreatingSession(): boolean {
    return this.creating;
  }

  isSyncInFlight(depositId?: string): boolean {
    if (!this.inFlight || this.inFlight.signal.aborted) return false;
    if (depositId === undefined) return true;
    return this.inFlightDepositId === depositId;
  }

  abortInFlight(): void {
    if (this.inFlight) {
      this.inFlight.abort();
      this.inFlight = null;
    }
    this.inFlightDepositId = null;
  }

  setUserId(nextUserId: string | undefined): boolean {
    if (nextUserId === this.currentUserId) return false;
    this.abortInFlight();
    this.generation += 1;
    this.currentUserId = nextUserId;
    this.currentDepositId = null;
    this.creating = false;
    return true;
  }

  /**
   * Gọi ngay trước khi gửi POST tạo phiên mới: hủy mọi GET của phiên cũ và chặn
   * polling nền khởi chạy trong lúc POST đang chờ phản hồi.
   */
  beginCreate(): void {
    this.abortInFlight();
    this.generation += 1;
    this.creating = true;
    this.currentDepositId = null;
  }

  /**
   * Khôi phục lại sau khi POST tạo mới thất bại (không có phiên mới).
   */
  abortCreate(restoreDepositId: string | null): void {
    this.generation += 1;
    this.creating = false;
    this.currentDepositId = restoreDepositId;
  }

  /**
   * Gọi khi nhận được phiên mới B, chuyển sang phiên khác từ lịch sử,
   * hoặc chủ động reset form về trạng thái trống.
   */
  switchToSession(nextDepositId: string | null): void {
    this.abortInFlight();
    this.generation += 1;
    this.creating = false;
    this.currentDepositId = nextDepositId;
  }

  /**
   * Bắt đầu một lượt GET trạng thái cho `depositId`.
   * - Nếu đang tạo phiên mới hoặc đang theo dõi phiên khác thì từ chối (`null`).
   * - Nếu đã có sẵn một lượt GET đang chạy cho CHÍNH `depositId` này thì bỏ qua nhịp trùng (`null`)
   *   để tránh nhịp polling 5 giây hoặc cặp sự kiện `visibilitychange` + `focus` hủy ngang yêu cầu
   *   đang chờ phản hồi khi mạng chậm.
   */
  beginSync(depositId: string): SyncRequestToken | null {
    if (!depositId || this.creating) return null;
    if (this.currentDepositId !== null && this.currentDepositId !== depositId) {
      return null;
    }
    if (
      this.inFlight !== null &&
      !this.inFlight.signal.aborted &&
      this.inFlightDepositId === depositId
    ) {
      return null;
    }
    this.abortInFlight();
    this.generation += 1;
    const controller = new AbortController();
    this.inFlight = controller;
    this.inFlightDepositId = depositId;
    return {
      generation: this.generation,
      userId: this.currentUserId,
      depositId,
      controller,
    };
  }

  /**
   * Chỉ cho phép áp dụng kết quả GET vào UI và sessionStorage khi đúng tài khoản,
   * đúng thế hệ request, chưa bị hủy, không đang tạo phiên mới và vẫn khớp phiên đang theo dõi.
   */
  canApplySync(token: SyncRequestToken): boolean {
    if (this.creating) return false;
    if (token.controller.signal.aborted) return false;
    if (token.generation !== this.generation) return false;
    if (token.userId !== this.currentUserId) return false;
    if (
      this.currentDepositId !== null &&
      this.currentDepositId !== token.depositId
    ) {
      return false;
    }
    return true;
  }

  finishSync(token: SyncRequestToken): void {
    if (this.inFlight === token.controller) {
      this.inFlight = null;
      this.inFlightDepositId = null;
    }
  }

  /**
   * Kết thúc một lượt GET đã nhận phản hồi hợp lệ mà không bắn tín hiệu `abort`
   * lên chính `AbortController` vừa hoàn tất.
   */
  completeSync(token: SyncRequestToken, resolvedDepositId: string): void {
    this.finishSync(token);
    this.creating = false;
    this.currentDepositId = resolvedDepositId;
  }
}

export function parseDepositError(err: unknown): {
  status?: number;
  code?: string;
  message: string;
} {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  const fieldMsg = apiErr.truongLoi?.[0]?.thongDiep;
  if (apiErr.code === "CONG_THANH_TOAN_CHUA_CAU_HINH") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Cổng thanh toán hiện chưa được cấu hình trên máy chủ. Vui lòng thử lại sau.",
    };
  }
  if (apiErr.code === "XUNG_DOT_MA_Y_DINH") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Mã ý định nạp tiền đã được sử dụng cho số tiền khác. Hệ thống đã làm mới mã ý định.",
    };
  }
  return {
    status: apiErr.status,
    code: apiErr.code,
    message:
      fieldMsg ||
      apiErr.message ||
      "Chưa xác nhận được phản hồi từ máy chủ. Bạn có thể thử lại để kiểm tra hoặc khôi phục phiên nạp.",
  };
}
