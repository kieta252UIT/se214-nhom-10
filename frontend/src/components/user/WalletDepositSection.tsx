import {
  useEffect,
  useMemo,
  useRef,
  useState,
  type MutableRefObject,
} from "react";
import {
  generateDepositIntentKey,
  walletService,
} from "@/services/walletService";
import { toast } from "@/stores/useToastStore";
import type {
  TrangThaiGiaoDichVi,
  YeuCauNapViResponse,
} from "@/types/wallet";
import {
  clearStoredActiveDepositIdIfMatches,
  DepositSessionSyncGuard,
  isRecoveryUsableForSession,
  isSafeCheckoutUrl,
  parseDepositError,
  readUnresolvedDepositIntent,
  resolveDepositSubmission,
  walletServerClock,
  writeMissingLinkRecovery,
  writeStoredActiveDepositId,
  writeUnresolvedDepositIntent,
  type MissingLinkRecovery,
  type UnresolvedDepositIntent,
} from "@/utils/walletDepositState";

const QUICK_AMOUNTS = [50_000, 100_000, 200_000, 500_000, 1_000_000, 2_000_000];
const MIN_DEPOSIT_VND = 10_000;
const MAX_DEPOSIT_VND = 10_000_000;
const DEPOSIT_STEP_VND = 10_000;
const DEPOSIT_PAGE_SIZE = 10;

function formatVnd(amount?: number | string | null): string {
  const num = Number(amount ?? 0);
  if (Number.isNaN(num)) return "0 VNĐ";
  return `${num.toLocaleString("vi-VN")} VNĐ`;
}

function formatDateTimeVi(iso?: string | null): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  }).format(d);
}

function formatCountdown(remainingSeconds: number): string {
  const safe = Math.max(0, Math.floor(remainingSeconds));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  return `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`;
}

function formatDepositStatus(status: TrangThaiGiaoDichVi | string): string {
  switch (status) {
    case "cho_thanh_toan":
      return "Chờ thanh toán";
    case "thanh_cong":
      return "Thành công";
    case "that_bai":
      return "Thất bại";
    case "da_huy":
      return "Đã hủy";
    default:
      return status;
  }
}

function depositStatusClass(status: TrangThaiGiaoDichVi | string): string {
  switch (status) {
    case "thanh_cong":
      return "success";
    case "cho_thanh_toan":
      return "pending";
    case "that_bai":
    case "da_huy":
      return "failed";
    default:
      return "";
  }
}

export interface WalletDepositFormProps {
  userId?: string;
  activeDeposit: YeuCauNapViResponse | null;
  missingLinkRecovery: MissingLinkRecovery | null;
  syncGuardRef: MutableRefObject<DepositSessionSyncGuard>;
  isCheckingStatus: boolean;
  syncError: string | null;
  onActiveDepositChange: (deposit: YeuCauNapViResponse | null) => void;
  onMissingLinkRecoveryChange: (recovery: MissingLinkRecovery | null) => void;
  onCheckStatus: (depositId: string) => void;
  onClearSyncError: () => void;
  onDepositConfirmed: () => void;
  onHistoryMutated: () => void;
}

/**
 * Khối tạo yêu cầu nạp ví + hiển thị đồng hồ đếm ngược 5 phút đồng bộ theo giờ server (S3-05, UC-10).
 * Vòng lặp polling nằm ở WalletPage để vẫn chạy nền kể cả khi người dùng chuyển sang tab "Mua gói".
 */
export function WalletDepositForm({
  userId,
  activeDeposit,
  missingLinkRecovery,
  syncGuardRef,
  isCheckingStatus,
  syncError,
  onActiveDepositChange,
  onMissingLinkRecoveryChange,
  onCheckStatus,
  onClearSyncError,
  onDepositConfirmed,
  onHistoryMutated,
}: WalletDepositFormProps) {
  const [amountInput, setAmountInput] = useState<string>("100000");
  const [unresolvedIntent, setUnresolvedIntent] =
    useState<UnresolvedDepositIntent | null>(() =>
      readUnresolvedDepositIntent(userId)
    );
  const [isSubmitting, setIsSubmitting] = useState<boolean>(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  useEffect(() => {
    setUnresolvedIntent(readUnresolvedDepositIntent(userId));
    setFormError(null);
  }, [userId]);

  const isPendingPayment = activeDeposit?.trangThai === "cho_thanh_toan";

  // Đồng hồ đếm ngược 1 giây/lần khi phiên đang chờ thanh toán (tính theo giờ server qua walletServerClock)
  useEffect(() => {
    if (!isPendingPayment) return;
    setNowMs(Date.now());
    const timer = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => window.clearInterval(timer);
  }, [isPendingPayment]);

  const serverNowMs = walletServerClock.getServerNowMs(nowMs);
  const remainingSeconds = activeDeposit?.hanThanhToan
    ? walletServerClock.getRemainingSeconds(activeDeposit.hanThanhToan, nowMs)
    : 0;
  const isExpiredOnServerClock = isPendingPayment && remainingSeconds <= 0;

  // Khi phiên hết hạn theo giờ server -> tự dọn khóa khôi phục link của phiên cũ
  useEffect(() => {
    if (!activeDeposit || !isExpiredOnServerClock) return;
    if (missingLinkRecovery?.depositId === activeDeposit.id) {
      writeMissingLinkRecovery(userId, null);
      onMissingLinkRecoveryChange(null);
    }
  }, [
    activeDeposit,
    isExpiredOnServerClock,
    missingLinkRecovery?.depositId,
    onMissingLinkRecoveryChange,
    userId,
  ]);

  const validateAmount = (
    raw: string
  ): { value: number | null; error: string | null } => {
    const compact = raw.replace(/\s+/g, "").trim();
    const isPlainInteger = /^\d+$/.test(compact);
    const isGroupedVnd = /^\d{1,3}(\.\d{3})+$/.test(compact);
    if (!compact || (!isPlainInteger && !isGroupedVnd)) {
      return {
        value: null,
        error:
          "Vui lòng nhập số tiền nạp là số nguyên dương (VNĐ), không chứa số thập phân hay ký tự lạ.",
      };
    }
    const digitsOnly = isGroupedVnd ? compact.replace(/\./g, "") : compact;
    const parsed = Number(digitsOnly);
    if (!Number.isSafeInteger(parsed) || parsed < MIN_DEPOSIT_VND) {
      return {
        value: null,
        error: "Số tiền nạp tối thiểu là 10.000 VNĐ.",
      };
    }
    if (parsed > MAX_DEPOSIT_VND) {
      return {
        value: null,
        error: "Số tiền nạp tối đa mỗi lần là 10.000.000 VNĐ.",
      };
    }
    if (parsed % DEPOSIT_STEP_VND !== 0) {
      return {
        value: null,
        error:
          "Số tiền nạp phải là bội số của 10.000 VNĐ (ví dụ: 50.000, 100.000).",
      };
    }
    return { value: parsed, error: null };
  };

  const handleSubmitDeposit = async (
    kind: "create_new" | "retry_unresolved" | "recover_missing_link"
  ) => {
    if (isSubmitting) return;
    setFormError(null);
    onClearSyncError();

    const submitUserId = userId;
    const currentServerNow = walletServerClock.getServerNowMs();
    let resolved;

    if (kind === "create_new") {
      if (unresolvedIntent) {
        setFormError(
          'Đang có yêu cầu nạp trước đó chưa rõ phản hồi. Hãy bấm "Gửi lại cùng mã ý định" để khôi phục hoặc "Hủy ý định cũ" trước khi tạo mới.'
        );
        return;
      }
      const { value, error } = validateAmount(amountInput);
      if (error || value === null) {
        setFormError(error);
        return;
      }
      resolved = resolveDepositSubmission({
        mode: {
          kind: "create_new",
          soTienVnd: value,
          urlQuayLaiHienThi: `${window.location.origin}/vi-tien`,
        },
        unresolvedIntent: null,
        missingLinkRecovery: null,
        activeDeposit,
        generateKey: generateDepositIntentKey,
        nowMs: currentServerNow,
      });
    } else if (kind === "retry_unresolved") {
      resolved = resolveDepositSubmission({
        mode: { kind: "retry_unresolved" },
        unresolvedIntent,
        missingLinkRecovery: null,
        activeDeposit,
        generateKey: generateDepositIntentKey,
        nowMs: currentServerNow,
      });
    } else {
      resolved = resolveDepositSubmission({
        mode: { kind: "recover_missing_link" },
        unresolvedIntent: null,
        missingLinkRecovery,
        activeDeposit,
        generateKey: generateDepositIntentKey,
        nowMs: currentServerNow,
      });
    }

    if (!resolved) {
      setFormError(
        "Phiên cần khôi phục đã hết hạn hoặc không còn hợp lệ. Vui lòng tạo yêu cầu nạp mới."
      );
      return;
    }

    // Hủy mọi yêu cầu GET của phiên cũ và chặn polling nền ngay trước khi gửi POST phiên mới
    const previousDepositId = activeDeposit?.id ?? null;
    if (kind === "create_new") {
      syncGuardRef.current.beginCreate();
      writeMissingLinkRecovery(submitUserId, null);
      onMissingLinkRecoveryChange(null);
    }

    const intentRecord: UnresolvedDepositIntent = {
      key: resolved.key,
      soTienVnd: resolved.soTienVnd,
      urlQuayLaiHienThi: resolved.urlQuayLaiHienThi,
      createdAtMs: Date.now(),
    };

    if (kind !== "recover_missing_link") {
      setUnresolvedIntent(intentRecord);
      writeUnresolvedDepositIntent(submitUserId, intentRecord);
    }

    setIsSubmitting(true);
    try {
      const res = await walletService.createDeposit(
        {
          soTienVnd: resolved.soTienVnd,
          urlQuayLaiHienThi: resolved.urlQuayLaiHienThi,
        },
        resolved.key
      );

      if (syncGuardRef.current.getCurrentUserId() !== submitUserId) {
        return;
      }

      // Đã nhận phản hồi rõ ràng -> xóa unresolved POST intent và khóa guard sang phiên mới B
      writeUnresolvedDepositIntent(submitUserId, null);
      setUnresolvedIntent(null);
      syncGuardRef.current.switchToSession(res.id);
      setNowMs(Date.now());
      onActiveDepositChange(res);
      onHistoryMutated();

      if (res.trangThai === "cho_thanh_toan") {
        writeStoredActiveDepositId(submitUserId, res.id);
        if (!res.urlThanhToan && !walletServerClock.isExpired(res.hanThanhToan)) {
          const recovery: MissingLinkRecovery = {
            depositId: res.id,
            key: resolved.key,
            soTienVnd: res.soTienVnd,
            urlQuayLaiHienThi: resolved.urlQuayLaiHienThi,
            hanThanhToan: res.hanThanhToan,
          };
          writeMissingLinkRecovery(submitUserId, recovery);
          onMissingLinkRecoveryChange(recovery);
        } else {
          writeMissingLinkRecovery(submitUserId, null);
          onMissingLinkRecoveryChange(null);
        }
        toast.info(
          `Đã tạo phiên nạp ${formatVnd(res.soTienVnd)}. Vui lòng hoàn tất trong 5 phút.`,
          res.laMoPhong ? "Phiên nạp [MÔ PHỎNG]" : "Tạo yêu cầu nạp ví"
        );
      } else if (res.trangThai === "thanh_cong") {
        clearStoredActiveDepositIdIfMatches(submitUserId, res.id);
        writeMissingLinkRecovery(submitUserId, null);
        onMissingLinkRecoveryChange(null);
        onDepositConfirmed();
      } else {
        clearStoredActiveDepositIdIfMatches(submitUserId, res.id);
        writeMissingLinkRecovery(submitUserId, null);
        onMissingLinkRecoveryChange(null);
      }
    } catch (err) {
      if (syncGuardRef.current.getCurrentUserId() !== submitUserId) {
        return;
      }
      if (kind === "create_new") {
        syncGuardRef.current.abortCreate(previousDepositId);
      }
      const parsed = parseDepositError(err);
      const isCsrf =
        parsed.code === "CSRF_KHONG_HOP_LE" || parsed.code === "CSRF_INVALID";
      if (
        !isCsrf &&
        parsed.status !== undefined &&
        parsed.status >= 400 &&
        parsed.status < 500
      ) {
        if (kind !== "recover_missing_link") {
          writeUnresolvedDepositIntent(submitUserId, null);
          setUnresolvedIntent(null);
        }
      }
      setFormError(parsed.message);
      toast.error(parsed.message, parsed.code || "Không thể tạo yêu cầu nạp");
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleStartNewDeposit = () => {
    syncGuardRef.current.switchToSession(null);
    writeUnresolvedDepositIntent(userId, null);
    writeMissingLinkRecovery(userId, null);
    writeStoredActiveDepositId(userId, null);
    setUnresolvedIntent(null);
    onMissingLinkRecoveryChange(null);
    onActiveDepositChange(null);
    setFormError(null);
    onClearSyncError();
  };

  const numericPreview = useMemo(() => {
    const { value } = validateAmount(amountInput);
    return value;
  }, [amountInput]);

  const canRecoverMissingLink = isRecoveryUsableForSession(
    missingLinkRecovery,
    activeDeposit,
    serverNowMs
  );
  const displayedError = formError || syncError;

  return (
    <div className="wp-deposit-wrap">
      <h2>Nạp tiền vào ví điện tử</h2>

      {/* Khối theo dõi phiên nạp đang hoạt động */}
      {activeDeposit && (
        <div
          className={`wp-deposit-session ${depositStatusClass(activeDeposit.trangThai)}`}
          role="region"
          aria-label="Trạng thái phiên nạp ví"
        >
          <div className="wp-deposit-session-top">
            <div>
              <div className="wp-deposit-session-code">
                Mã yêu cầu: <code>{activeDeposit.maYeuCauNap}</code>
              </div>
              <div className="wp-deposit-session-amount">
                {formatVnd(activeDeposit.soTienVnd)}
              </div>
            </div>
            <div className="wp-deposit-badges">
              {activeDeposit.laMoPhong && (
                <span className="wp-sim-badge">
                  {activeDeposit.nhanHienThi?.includes("[MÔ PHỎNG]")
                    ? activeDeposit.nhanHienThi
                    : `[MÔ PHỎNG] ${activeDeposit.nhanHienThi || "Cổng thử nghiệm"}`}
                </span>
              )}
              <span
                className={`wp-status-tag ${depositStatusClass(activeDeposit.trangThai)}`}
              >
                {formatDepositStatus(activeDeposit.trangThai)}
              </span>
              {activeDeposit.thanhToanQuaHan && (
                <span className="wp-overdue-badge">Thanh toán quá hạn</span>
              )}
            </div>
          </div>

          {isPendingPayment && (
            <div className="wp-countdown-box">
              <div>
                <div className="wp-countdown-label">
                  {isExpiredOnServerClock
                    ? "Phiên thanh toán đã hết hạn 5 phút"
                    : "Thời gian còn lại để hoàn tất thanh toán"}
                </div>
                <div className="wp-countdown-sub">
                  Hạn thanh toán (đồng bộ giờ server):{" "}
                  <strong>{formatDateTimeVi(activeDeposit.hanThanhToan)}</strong>
                </div>
              </div>
              <div
                className={`wp-countdown-timer ${isExpiredOnServerClock ? "expired" : remainingSeconds <= 60 ? "urgent" : ""}`}
                aria-live="polite"
              >
                {formatCountdown(remainingSeconds)}
              </div>
            </div>
          )}

          <div className="wp-deposit-meta-grid">
            <div>
              <span>Thời điểm tạo:</span>
              <strong>{formatDateTimeVi(activeDeposit.taoLuc)}</strong>
            </div>
            <div>
              <span>Hạn thanh toán:</span>
              <strong>{formatDateTimeVi(activeDeposit.hanThanhToan)}</strong>
            </div>
            {activeDeposit.maThuTienCong && (
              <div>
                <span>Mã thu tiền cổng:</span>
                <code>{activeDeposit.maThuTienCong}</code>
              </div>
            )}
            {activeDeposit.thoiDiemThanhToanTaiCong && (
              <div>
                <span>Thanh toán tại cổng lúc:</span>
                <strong>
                  {formatDateTimeVi(activeDeposit.thoiDiemThanhToanTaiCong)}
                </strong>
              </div>
            )}
            {activeDeposit.thoiDiemGhiNhan && (
              <div>
                <span>Ghi sổ ví lúc:</span>
                <strong>{formatDateTimeVi(activeDeposit.thoiDiemGhiNhan)}</strong>
              </div>
            )}
            {activeDeposit.lyDoDongPhien && (
              <div className="wp-deposit-meta-full">
                <span>Lý do đóng phiên:</span>
                <strong>{activeDeposit.lyDoDongPhien}</strong>
              </div>
            )}
          </div>

          {activeDeposit.thanhToanQuaHan && (
            <div className="wp-overdue-note">
              Khoản thanh toán này được cổng xác nhận sau mốc hạn 5 phút. Hệ thống
              đã xác minh nguồn cổng và cộng tiền vào ví đúng 1 lần kèm dấu quá hạn.
            </div>
          )}

          {isExpiredOnServerClock && (
            <div className="wp-deposit-warn-box">
              Đã quá hạn 5 phút — liên kết thanh toán của phiên này đã đóng trên
              giao diện. Nếu bạn đã chuyển tiền thành công, hệ thống vẫn tự xác
              minh và cộng ví đúng 1 lần. Bạn có thể bấm kiểm tra lại hoặc tạo yêu
              cầu nạp mới bên dưới (sẽ dùng mã ý định mới).
            </div>
          )}

          {isPendingPayment &&
            !isExpiredOnServerClock &&
            !activeDeposit.urlThanhToan && (
              <div className="wp-deposit-warn-box">
                Chưa nhận được liên kết thanh toán từ cổng. Bạn có thể bấm{" "}
                <strong>Khôi phục liên kết</strong> (dùng lại đúng mã ý định của
                phiên này, không tạo trùng yêu cầu) hoặc kiểm tra lại trạng thái.
              </div>
            )}

          <div className="wp-deposit-session-actions">
            {isPendingPayment &&
              !isExpiredOnServerClock &&
              isSafeCheckoutUrl(activeDeposit.urlThanhToan) && (
                <a
                  href={activeDeposit.urlThanhToan!}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="mp-primary-btn"
                >
                  Mở trang thanh toán
                </a>
              )}

            {canRecoverMissingLink && (
              <button
                type="button"
                className="mp-primary-btn"
                disabled={isSubmitting}
                onClick={() => void handleSubmitDeposit("recover_missing_link")}
              >
                {isSubmitting ? "Đang khôi phục..." : "Khôi phục liên kết"}
              </button>
            )}

            <button
              type="button"
              className="mp-secondary-btn"
              disabled={isCheckingStatus}
              onClick={() => onCheckStatus(activeDeposit.id)}
            >
              {isCheckingStatus
                ? "Đang kiểm tra..."
                : "Kiểm tra trạng thái từ server"}
            </button>

            {(!isPendingPayment || isExpiredOnServerClock) && (
              <button
                type="button"
                className="wp-refresh-btn"
                onClick={handleStartNewDeposit}
              >
                Tạo yêu cầu nạp mới
              </button>
            )}
          </div>
        </div>
      )}

      {/* Biểu mẫu tạo yêu cầu nạp mới (ẩn khi đang có phiên còn hạn chờ thanh toán) */}
      {(!activeDeposit || !isPendingPayment || isExpiredOnServerClock) && (
        <div className="wp-deposit-form">
          <div className="wp-field">
            <label>Chọn nhanh mệnh giá nạp</label>
            <div className="wp-quick-amounts">
              {QUICK_AMOUNTS.map((amt) => {
                const selected = numericPreview === amt;
                return (
                  <button
                    key={amt}
                    type="button"
                    className={`wp-quick-amount-btn ${selected ? "selected" : ""}`}
                    disabled={isSubmitting || unresolvedIntent !== null}
                    onClick={() => {
                      setAmountInput(String(amt));
                      setFormError(null);
                    }}
                  >
                    {amt.toLocaleString("vi-VN")} đ
                  </button>
                );
              })}
            </div>
          </div>

          <div className="wp-field">
            <label htmlFor="wp-deposit-amount">
              Hoặc nhập số tiền nạp (VNĐ)
            </label>
            <input
              id="wp-deposit-amount"
              type="text"
              inputMode="numeric"
              className="wp-text-input"
              placeholder="Ví dụ: 100000"
              value={amountInput}
              disabled={isSubmitting || unresolvedIntent !== null}
              onChange={(e) => {
                setAmountInput(e.target.value);
                setFormError(null);
              }}
            />
            <p className="wp-field-hint">
              Từ <strong>10.000 VNĐ</strong> đến{" "}
              <strong>10.000.000 VNĐ</strong> mỗi lần, chia hết cho{" "}
              <strong>10.000 VNĐ</strong>. Số dư ví không giới hạn trần.
            </p>
          </div>

          {unresolvedIntent && (
            <div className="wp-deposit-warn-box">
              Lần gửi nạp{" "}
              <strong>{formatVnd(unresolvedIntent.soTienVnd)}</strong> chưa rõ
              phản hồi từ máy chủ. Bấm <strong>Gửi lại cùng mã ý định</strong>{" "}
              để khôi phục phiên mà không tạo yêu cầu trùng.
              <div className="wp-inline-actions">
                <button
                  type="button"
                  className="mp-secondary-btn"
                  disabled={isSubmitting}
                  onClick={() => void handleSubmitDeposit("retry_unresolved")}
                >
                  {isSubmitting
                    ? "Đang khôi phục..."
                    : "Gửi lại cùng mã ý định"}
                </button>
                <button
                  type="button"
                  className="wp-refresh-btn"
                  disabled={isSubmitting}
                  onClick={() => {
                    writeUnresolvedDepositIntent(userId, null);
                    setUnresolvedIntent(null);
                    setFormError(null);
                  }}
                >
                  Hủy ý định cũ
                </button>
              </div>
            </div>
          )}

          {displayedError && (
            <div className="wp-error-box" role="alert">
              {displayedError}
            </div>
          )}

          <div className="wp-deposit-security-note">
            Trạng thái nạp tiền và số dư luôn được xác minh từ máy chủ qua
            callback cổng thanh toán, không dựa vào đường dẫn quay về trên trình
            duyệt.
          </div>

          <div className="wp-purchase-actions">
            <button
              type="button"
              className="mp-primary-btn"
              disabled={isSubmitting || unresolvedIntent !== null}
              onClick={() => void handleSubmitDeposit("create_new")}
            >
              {isSubmitting
                ? "Đang tạo yêu cầu nạp..."
                : numericPreview
                  ? `Tạo yêu cầu nạp (${formatVnd(numericPreview)})`
                  : "Tạo yêu cầu nạp ví"}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

export interface WalletDepositHistoryProps {
  userId?: string;
  reloadSignal: number;
  onDepositRefreshed: (
    latest: YeuCauNapViResponse,
    previousStatus: TrangThaiGiaoDichVi | null,
    requestUserId?: string
  ) => void;
}

/**
 * Bảng Lịch sử yêu cầu nạp ví (GET /api/me/wallet/deposits), tách riêng khỏi Sổ giao dịch ví.
 * Bấm "Kiểm tra" chỉ cập nhật dòng trong bảng & khung xem chi tiết lịch sử, không ghi đè phiên đang chờ ở đầu trang.
 */
export function WalletDepositHistory({
  userId,
  reloadSignal,
  onDepositRefreshed,
}: WalletDepositHistoryProps) {
  const [statusFilter, setStatusFilter] = useState<"ALL" | TrangThaiGiaoDichVi>(
    "ALL"
  );
  const [page, setPage] = useState<number>(0);
  const [items, setItems] = useState<YeuCauNapViResponse[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [checkingId, setCheckingId] = useState<string | null>(null);
  const [inspectedDeposit, setInspectedDeposit] =
    useState<YeuCauNapViResponse | null>(null);
  const [localRefresh, setLocalRefresh] = useState<number>(0);

  const currentUserIdRef = useRef<string | undefined>(userId);
  const refreshOneControllerRef = useRef<AbortController | null>(null);

  useEffect(() => {
    currentUserIdRef.current = userId;
    if (refreshOneControllerRef.current) {
      refreshOneControllerRef.current.abort();
      refreshOneControllerRef.current = null;
    }
    setInspectedDeposit(null);
    setCheckingId(null);
    setPage(0);
  }, [userId]);

  useEffect(() => {
    return () => {
      if (refreshOneControllerRef.current) {
        refreshOneControllerRef.current.abort();
        refreshOneControllerRef.current = null;
      }
    };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setLoadError(null);

    walletService
      .getDeposits(
        {
          trang: page,
          kichThuoc: DEPOSIT_PAGE_SIZE,
          trangThai: statusFilter === "ALL" ? undefined : statusFilter,
        },
        controller.signal
      )
      .then((res) => {
        const lastPage = Math.max(
          0,
          Math.ceil(res.tongSo / DEPOSIT_PAGE_SIZE) - 1
        );
        if (page > lastPage) {
          setPage(lastPage);
          return;
        }
        setItems(res.noiDung);
        setTotal(res.tongSo);
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const parsed = parseDepositError(err);
        setLoadError(parsed.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoading(false);
      });

    return () => controller.abort();
  }, [userId, page, statusFilter, reloadSignal, localRefresh]);

  const handleRefreshOne = async (row: YeuCauNapViResponse) => {
    if (refreshOneControllerRef.current) {
      refreshOneControllerRef.current.abort();
    }
    const controller = new AbortController();
    refreshOneControllerRef.current = controller;
    const requestUserId = userId;

    setCheckingId(row.id);
    const previousStatus = row.trangThai;
    try {
      const latest = await walletService.getDepositDetail(
        row.id,
        controller.signal
      );
      if (
        controller.signal.aborted ||
        currentUserIdRef.current !== requestUserId
      ) {
        return;
      }
      setItems((prev) =>
        prev.map((item) => (item.id === latest.id ? latest : item))
      );
      setInspectedDeposit(latest);
      onDepositRefreshed(latest, previousStatus, requestUserId);
      toast.info(
        `Trạng thái thật từ máy chủ: ${formatDepositStatus(latest.trangThai)}${latest.thanhToanQuaHan ? " (Thanh toán quá hạn)" : ""}.`,
        "Đã đồng bộ trạng thái"
      );
    } catch (err) {
      if (
        controller.signal.aborted ||
        currentUserIdRef.current !== requestUserId
      ) {
        return;
      }
      const parsed = parseDepositError(err);
      toast.error(parsed.message, "Lỗi kiểm tra trạng thái");
    } finally {
      if (refreshOneControllerRef.current === controller) {
        refreshOneControllerRef.current = null;
        setCheckingId(null);
      }
    }
  };

  const totalPages = Math.max(1, Math.ceil(total / DEPOSIT_PAGE_SIZE));

  return (
    <div className="wp-ledger-card">
      <div className="wp-ledger-header">
        <div>
          <h2>Lịch sử yêu cầu nạp ví</h2>
          <p>
            Theo dõi từng yêu cầu nạp (hạn 5 phút), trạng thái thật từ máy chủ và
            dấu thanh toán quá hạn nếu có
          </p>
        </div>
        <div className="wp-header-controls">
          <select
            aria-label="Lọc trạng thái yêu cầu nạp"
            className="wp-filter-select"
            value={statusFilter}
            onChange={(e) => {
              setStatusFilter(e.target.value as "ALL" | TrangThaiGiaoDichVi);
              setPage(0);
            }}
          >
            <option value="ALL">Tất cả trạng thái</option>
            <option value="cho_thanh_toan">Chờ thanh toán</option>
            <option value="thanh_cong">Thành công</option>
            <option value="da_huy">Đã hủy</option>
            <option value="that_bai">Thất bại</option>
          </select>
          <button
            type="button"
            className="wp-refresh-btn"
            disabled={isLoading}
            onClick={() => setLocalRefresh((n) => n + 1)}
          >
            {isLoading ? "Đang tải..." : "Làm mới"}
          </button>
        </div>
      </div>

      {/* Khung xem chi tiết dòng vừa kiểm tra (tách biệt hoàn toàn khỏi phiên đang chờ ở đầu trang) */}
      {inspectedDeposit && (
        <div
          className="wp-history-inspect-box"
          role="region"
          aria-label="Chi tiết yêu cầu nạp vừa kiểm tra"
        >
          <div className="wp-history-inspect-header">
            <strong>
              Chi tiết yêu cầu vừa kiểm tra: <code>{inspectedDeposit.maYeuCauNap}</code>
            </strong>
            <div className="wp-deposit-badges">
              {inspectedDeposit.laMoPhong && (
                <span className="wp-sim-badge">[MÔ PHỎNG]</span>
              )}
              <span
                className={`wp-status-tag ${depositStatusClass(inspectedDeposit.trangThai)}`}
              >
                {formatDepositStatus(inspectedDeposit.trangThai)}
              </span>
              {inspectedDeposit.thanhToanQuaHan && (
                <span className="wp-overdue-badge">Thanh toán quá hạn</span>
              )}
              <button
                type="button"
                className="wp-refresh-btn"
                onClick={() => setInspectedDeposit(null)}
              >
                Ẩn
              </button>
            </div>
          </div>
          <div className="wp-deposit-meta-grid" style={{ marginBottom: 0 }}>
            <div>
              <span>Số tiền:</span>
              <strong>{formatVnd(inspectedDeposit.soTienVnd)}</strong>
            </div>
            <div>
              <span>Hạn thanh toán:</span>
              <strong>{formatDateTimeVi(inspectedDeposit.hanThanhToan)}</strong>
            </div>
            {inspectedDeposit.maThuTienCong && (
              <div>
                <span>Mã thu tiền cổng:</span>
                <code>{inspectedDeposit.maThuTienCong}</code>
              </div>
            )}
            {inspectedDeposit.thoiDiemThanhToanTaiCong && (
              <div>
                <span>Thanh toán tại cổng lúc:</span>
                <strong>
                  {formatDateTimeVi(inspectedDeposit.thoiDiemThanhToanTaiCong)}
                </strong>
              </div>
            )}
            {inspectedDeposit.thoiDiemGhiNhan && (
              <div>
                <span>Ghi sổ ví lúc:</span>
                <strong>{formatDateTimeVi(inspectedDeposit.thoiDiemGhiNhan)}</strong>
              </div>
            )}
            {inspectedDeposit.lyDoDongPhien && (
              <div className="wp-deposit-meta-full">
                <span>Lý do đóng phiên:</span>
                <strong>{inspectedDeposit.lyDoDongPhien}</strong>
              </div>
            )}
          </div>
        </div>
      )}

      {loadError && (
        <div className="wp-error-box" role="alert">
          {loadError}
        </div>
      )}

      {!isLoading && !loadError && items.length === 0 ? (
        <div className="mp-empty-state">
          Chưa có yêu cầu nạp ví nào phù hợp với bộ lọc hiện tại.
        </div>
      ) : (
        <div className="wp-ledger-table-wrap">
          <table className="wp-ledger-table">
            <thead>
              <tr>
                <th>Mã yêu cầu</th>
                <th>Số tiền</th>
                <th>Trạng thái thật</th>
                <th>Thời gian / Hạn</th>
                <th>Ghi chú / Mã thu</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr key={item.id}>
                  <td>
                    <code>{item.maYeuCauNap}</code>
                    {item.laMoPhong && (
                      <div className="wp-cell-sub">
                        <span className="wp-sim-badge">[MÔ PHỎNG]</span>
                      </div>
                    )}
                  </td>
                  <td>
                    <strong>{formatVnd(item.soTienVnd)}</strong>
                  </td>
                  <td>
                    <div className="wp-status-stack">
                      <span
                        className={`wp-status-tag ${depositStatusClass(item.trangThai)}`}
                      >
                        {formatDepositStatus(item.trangThai)}
                      </span>
                      {item.thanhToanQuaHan && (
                        <span className="wp-overdue-badge">
                          Thanh toán quá hạn
                        </span>
                      )}
                    </div>
                  </td>
                  <td>
                    <div>Tạo: {formatDateTimeVi(item.taoLuc)}</div>
                    <div className="wp-cell-sub">
                      Hạn: {formatDateTimeVi(item.hanThanhToan)}
                    </div>
                    {item.thoiDiemGhiNhan && (
                      <div className="wp-cell-sub">
                        Ghi sổ: {formatDateTimeVi(item.thoiDiemGhiNhan)}
                      </div>
                    )}
                  </td>
                  <td className="wp-note-cell">
                    {item.maThuTienCong && (
                      <div>
                        Mã thu: <code>{item.maThuTienCong}</code>
                      </div>
                    )}
                    {item.lyDoDongPhien ? (
                      <div className="wp-cell-sub">{item.lyDoDongPhien}</div>
                    ) : (
                      !item.maThuTienCong && "—"
                    )}
                  </td>
                  <td>
                    <button
                      type="button"
                      className="wp-table-action-btn"
                      disabled={checkingId === item.id}
                      onClick={() => void handleRefreshOne(item)}
                    >
                      {checkingId === item.id ? "Đang kiểm..." : "Kiểm tra"}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {total > 0 && (
        <div className="wp-pagination">
          <button
            type="button"
            className="wp-refresh-btn"
            disabled={isLoading || page === 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
          >
            Trang trước
          </button>
          <span className="wp-pagination-info">
            Trang {page + 1} / {totalPages} ({total} yêu cầu)
          </span>
          <button
            type="button"
            className="wp-refresh-btn"
            disabled={isLoading || page + 1 >= totalPages}
            onClick={() => setPage((p) => p + 1)}
          >
            Trang sau
          </button>
        </div>
      )}
    </div>
  );
}
