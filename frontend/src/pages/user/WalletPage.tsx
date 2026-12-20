import { availableBoostPackages } from "@/utils/boostQuote";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link } from "react-router";
import {
  ComplaintSubmitModal,
  type ComplaintModalTarget,
} from "@/components/user/ComplaintSubmitModal";
import { MyComplaintsSection } from "@/components/user/MyComplaintsSection";
import {
  WalletDepositForm,
  WalletDepositHistory,
} from "@/components/user/WalletDepositSection";
import { useAuth } from "@/hooks/useAuth";
import { complaintService } from "@/services/complaintService";
import { listingService } from "@/services/listingService";
import {
  generatePurchaseIntentKey,
  walletService,
} from "@/services/walletService";
import { toast } from "@/stores/useToastStore";
import type { MyListingItem } from "@/types/listing";
import type {
  GiaoDichViItemDto,
  KetQuaMuaGoiResponse,
  ThongTinMuaGoiResponse,
  TrangThaiGiaoDichVi,
  ViDienTuResponse,
  YeuCauNapViResponse,
} from "@/types/wallet";
import {
  buildPendingComplaintByTxId,
  reconcilePendingComplaintMapWithObserved,
  type ComplaintSummaryForPending,
} from "@/utils/complaintResubmitState";
import {
  clearStoredActiveDepositIdIfMatches,
  DepositSessionSyncGuard,
  parseDepositError,
  readMissingLinkRecovery,
  readStoredActiveDepositId,
  shouldPromoteHistoryDepositToActive,
  walletServerClock,
  writeMissingLinkRecovery,
  writeStoredActiveDepositId,
  type MissingLinkRecovery,
} from "@/utils/walletDepositState";
import "./manage-property.css";

type TopActionTab = "deposit" | "boost";
type BottomHistoryTab = "ledger" | "deposits" | "complaints";

const DEPOSIT_POLL_INTERVAL_MS = 5_000;
const DEPOSIT_POST_EXPIRY_GRACE_MS = 60_000;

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
  }).format(d);
}

function formatRemainingDurationVi(
  thoiLuongConLaiGiay?: number | null,
  hetHanLuc?: string | null
): string {
  let totalSec =
    typeof thoiLuongConLaiGiay === "number" && thoiLuongConLaiGiay > 0
      ? thoiLuongConLaiGiay
      : 0;
  if (!totalSec && hetHanLuc) {
    const diffMs = new Date(hetHanLuc).getTime() - Date.now();
    if (diffMs > 0) {
      totalSec = Math.floor(diffMs / 1000);
    }
  }
  if (totalSec <= 0) return "Sắp hết hạn";
  const days = Math.floor(totalSec / 86400);
  const hours = Math.floor((totalSec % 86400) / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  if (days > 0) {
    return hours > 0 ? `Còn ${days} ngày ${hours} giờ` : `Còn ${days} ngày`;
  }
  if (hours > 0) {
    return minutes > 0 ? `Còn ${hours} giờ ${minutes} phút` : `Còn ${hours} giờ`;
  }
  return `Còn ${Math.max(1, minutes)} phút`;
}

function formatLoaiGiaoDichVi(loai: string): string {
  switch (loai) {
    case "mua_goi":
      return "Mua gói đẩy tin VIP";
    case "khoi_tao_thu_nghiem":
      return "Khởi tạo số dư thử nghiệm";
    case "nap_tien":
      return "Nạp tiền vào ví";
    case "hoan_tien":
    case "boi_hoan":
      return "Bồi hoàn giao dịch";
    case "dieu_chinh_admin":
    case "dieu_chinh":
      return "Điều chỉnh số dư (QTV)";
    default:
      return loai;
  }
}

function formatTrangThaiGiaoDich(trangThai: string): string {
  switch (trangThai) {
    case "thanh_cong":
      return "Thành công";
    case "cho_thanh_toan":
      return "Chờ thanh toán";
    case "that_bai":
      return "Thất bại";
    case "da_huy":
      return "Đã hủy";
    default:
      return trangThai;
  }
}

export function WalletPage() {
  const { isAuthenticated, user } = useAuth();
  const userId = user?.id;

  const [topTab, setTopTab] = useState<TopActionTab>("deposit");
  const [bottomTab, setBottomTab] = useState<BottomHistoryTab>("ledger");

  const [wallet, setWallet] = useState<ViDienTuResponse | null>(null);
  const [approvedListings, setApprovedListings] = useState<MyListingItem[]>([]);
  const [isLoadingWallet, setIsLoadingWallet] = useState<boolean>(true);
  const [selectedListingId, setSelectedListingId] = useState<string>("");
  const [quote, setQuote] = useState<ThongTinMuaGoiResponse | null>(null);
  const [isLoadingQuote, setIsLoadingQuote] = useState<boolean>(false);
  const [selectedPackageCode, setSelectedPackageCode] =
    useState<string>("GOI_7_NGAY");
  const [agreeAccumulate, setAgreeAccumulate] = useState<boolean>(false);
  const [intentKey, setIntentKey] = useState<string>(() =>
    generatePurchaseIntentKey()
  );
  const [isPurchasing, setIsPurchasing] = useState<boolean>(false);
  const [purchaseResult, setPurchaseResult] =
    useState<KetQuaMuaGoiResponse | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  // Sprint 3: Nạp ví (S3-05) — quản lý phiên & polling ở cấp WalletPage để không dừng khi đổi tab
  const [activeDeposit, setActiveDeposit] =
    useState<YeuCauNapViResponse | null>(null);
  const activeDepositRef = useRef<YeuCauNapViResponse | null>(null);
  const [missingLinkRecovery, setMissingLinkRecovery] =
    useState<MissingLinkRecovery | null>(() => readMissingLinkRecovery(userId));
  const depositSyncGuardRef = useRef<DepositSessionSyncGuard>(
    new DepositSessionSyncGuard(userId)
  );
  const lastConfirmedDepositIdRef = useRef<string | null>(null);
  const expiryCheckedDepositIdRef = useRef<string | null>(null);
  const handleDepositConfirmedRef = useRef<() => void>(() => {});
  const [isCheckingDeposit, setIsCheckingDeposit] = useState<boolean>(false);
  const [depositSyncError, setDepositSyncError] = useState<string | null>(null);
  const [depositReloadSignal, setDepositReloadSignal] = useState<number>(0);

  // Sprint 3: Khiếu nại giao dịch (S3-07)
  const [complaintsReloadSignal, setComplaintsReloadSignal] =
    useState<number>(0);
  const [pendingComplaintByTxId, setPendingComplaintByTxId] = useState<
    Record<string, string>
  >({});
  const pendingComplaintByTxIdRef = useRef<Record<string, string>>({});
  const [complaintModalTarget, setComplaintModalTarget] =
    useState<ComplaintModalTarget | null>(null);
  const [inspectComplaintId, setInspectComplaintId] = useState<string | null>(
    null
  );

  useEffect(() => {
    activeDepositRef.current = activeDeposit;
  }, [activeDeposit]);

  useEffect(() => {
    pendingComplaintByTxIdRef.current = pendingComplaintByTxId;
  }, [pendingComplaintByTxId]);

  useEffect(() => {
    const guard = depositSyncGuardRef.current;
    return () => {
      guard.abortInFlight();
    };
  }, []);

  // Đổi tài khoản -> hủy request GET cũ và xóa state phiên nạp cũ
  useEffect(() => {
    const changed = depositSyncGuardRef.current.setUserId(userId);
    if (changed) {
      setActiveDeposit(null);
      activeDepositRef.current = null;
      lastConfirmedDepositIdRef.current = null;
      expiryCheckedDepositIdRef.current = null;
      setDepositSyncError(null);
      setIsCheckingDeposit(false);
    }
    setMissingLinkRecovery(readMissingLinkRecovery(userId));
  }, [userId]);

  const loadPendingComplaintsMap = useCallback(async () => {
    if (!isAuthenticated) return;
    try {
      const res = await complaintService.getMyComplaints({
        trangThai: "cho_giai_quyet",
        trang: 0,
        kichThuoc: 100,
      });
      const nextMap = buildPendingComplaintByTxId(res.noiDung);
      pendingComplaintByTxIdRef.current = nextMap;
      setPendingComplaintByTxId(nextMap);
    } catch {
      // Giữ trạng thái hiện tại nếu backend khiếu nại chưa khả dụng
    }
  }, [isAuthenticated]);

  const handleComplaintsObserved = useCallback(
    (observedItems: readonly ComplaintSummaryForPending[]) => {
      const reconciled = reconcilePendingComplaintMapWithObserved(
        pendingComplaintByTxIdRef.current,
        observedItems
      );
      if (reconciled.changed) {
        pendingComplaintByTxIdRef.current = reconciled.nextMap;
        setPendingComplaintByTxId(reconciled.nextMap);
      }
      if (reconciled.needsServerRefresh) {
        void loadPendingComplaintsMap();
      }
    },
    [loadPendingComplaintsMap]
  );

  const [listingsError, setListingsError] = useState(false);
  const [quoteReload, setQuoteReload] = useState(0);
  const loadWalletAndListings = useCallback(async () => {
    if (!isAuthenticated) return;
    setIsLoadingWallet(true);
    try {
      const [walletResult, listingsResult] = await Promise.allSettled([
        walletService.getMyWallet(),
        listingService.fetchMyListings(),
      ]);

      setListingsError(listingsResult.status === "rejected");
      if (listingsResult.status === "fulfilled") {
        const approved = listingsResult.value.filter(
          (item) => item.status === "approved"
        );
        setApprovedListings(approved);
        setSelectedListingId((prev) => {
          if (prev && approved.some((x) => x.id === prev)) return prev;
          return approved[0]?.id || "";
        });
      }

      if (walletResult.status === "fulfilled") {
        setWallet(walletResult.value);
      } else {
        setWallet(null);
        const apiErr = walletResult.reason as { message?: string };
        toast.error(
          apiErr?.message || "Không thể tải thông tin ví điện tử.",
          "Lỗi tải ví"
        );
      }
    } finally {
      setIsLoadingWallet(false);
    }
  }, [isAuthenticated]);

  useEffect(() => {
    void loadWalletAndListings();
    void loadPendingComplaintsMap();
  }, [loadWalletAndListings, loadPendingComplaintsMap]);

  // Lấy báo giá gói đẩy tin mỗi khi đổi tin đăng được chọn
  useEffect(() => {
    if (!selectedListingId) {
      setQuote(null);
      return;
    }
    let cancelled = false;
    setIsLoadingQuote(true);
    setErrorMessage(null);
    walletService
      .getBoostQuote(selectedListingId)
      .then((res) => {
        if (cancelled) return;
        setQuote(res);
        setAgreeAccumulate(false);
        setIntentKey(generatePurchaseIntentKey());
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        const apiErr = err as { message?: string };
        setQuote(null);
        setErrorMessage(
          apiErr.message || "Không thể lấy báo giá gói đẩy tin cho tin này."
        );
      })
      .finally(() => {
        if (!cancelled) setIsLoadingQuote(false);
      });
    return () => {
      cancelled = true;
    };
  }, [selectedListingId, quoteReload]);

  const handleDepositConfirmed = useCallback(() => {
    void loadWalletAndListings();
    setQuoteReload((n) => n + 1);
  }, [loadWalletAndListings]);

  useEffect(() => {
    handleDepositConfirmedRef.current = handleDepositConfirmed;
  }, [handleDepositConfirmed]);

  const handleDepositHistoryMutated = useCallback(() => {
    setDepositReloadSignal((n) => n + 1);
  }, []);

  const syncActiveDepositFromServer = useCallback(
    async (depositId: string, silent = false) => {
      if (!depositId) return;
      const token = depositSyncGuardRef.current.beginSync(depositId);
      if (!token) return;

      if (!silent) {
        setIsCheckingDeposit(true);
        setDepositSyncError(null);
      }
      try {
        const latest = await walletService.getDepositDetail(
          depositId,
          token.controller.signal
        );
        if (!depositSyncGuardRef.current.canApplySync(token)) {
          return;
        }

        const prev = activeDepositRef.current;
        const prevStatus = prev && prev.id === latest.id ? prev.trangThai : null;

        depositSyncGuardRef.current.completeSync(token, latest.id);
        setActiveDeposit(latest);
        activeDepositRef.current = latest;

        if (latest.trangThai === "thanh_cong") {
          clearStoredActiveDepositIdIfMatches(token.userId, latest.id);
          if (readMissingLinkRecovery(token.userId)?.depositId === latest.id) {
            writeMissingLinkRecovery(token.userId, null);
            setMissingLinkRecovery(null);
          }
          // Chỉ bắn toast và làm mới ví khi phiên thực sự chuyển sang thành công (tránh lặp khi bấm kiểm tra lại đơn cũ)
          if (
            prevStatus !== "thanh_cong" &&
            lastConfirmedDepositIdRef.current !== latest.id
          ) {
            lastConfirmedDepositIdRef.current = latest.id;
            toast.success(
              latest.thanhToanQuaHan
                ? `Đã xác minh khoản nạp ${formatVnd(latest.soTienVnd)} (thanh toán quá hạn) và cộng vào ví.`
                : `Nạp ${formatVnd(latest.soTienVnd)} vào ví thành công!`,
              "Nạp tiền thành công"
            );
            handleDepositConfirmedRef.current();
            handleDepositHistoryMutated();
          }
        } else if (
          latest.trangThai === "da_huy" ||
          latest.trangThai === "that_bai"
        ) {
          clearStoredActiveDepositIdIfMatches(token.userId, latest.id);
          if (readMissingLinkRecovery(token.userId)?.depositId === latest.id) {
            writeMissingLinkRecovery(token.userId, null);
            setMissingLinkRecovery(null);
          }
          if (prevStatus !== latest.trangThai) {
            handleDepositHistoryMutated();
          }
        } else if (latest.urlThanhToan) {
          if (readMissingLinkRecovery(token.userId)?.depositId === latest.id) {
            writeMissingLinkRecovery(token.userId, null);
            setMissingLinkRecovery(null);
          }
        }
      } catch (err) {
        if (!depositSyncGuardRef.current.canApplySync(token)) {
          return;
        }
        if (!silent) {
          const parsed = parseDepositError(err);
          setDepositSyncError(parsed.message);
          toast.error(parsed.message, "Không thể kiểm tra trạng thái nạp");
        }
      } finally {
        depositSyncGuardRef.current.finishSync(token);
        if (!silent) setIsCheckingDeposit(false);
      }
    },
    [handleDepositHistoryMutated]
  );

  // Khi vào trang /vi-tien (kể cả vừa quay về từ cổng thanh toán), tự khôi phục phiên nạp từ sessionStorage
  useEffect(() => {
    if (!isAuthenticated) return;
    const storedId = readStoredActiveDepositId(userId);
    if (storedId && !activeDepositRef.current) {
      void syncActiveDepositFromServer(storedId, true);
    }
  }, [isAuthenticated, syncActiveDepositFromServer, userId]);

  // Polling nền phiên nạp đang chờ ngay ở cấp WalletPage (không bị dừng khi chuyển sang tab "Mua gói")
  // và tự dọn interval khi quá hạn 60 giây theo giờ server.
  // Phụ thuộc vào các trường nguyên thủy (id, trạng thái, hạn) để tránh reset interval hoặc gọi lặp vô hạn mỗi lần poll cập nhật object mới.
  const activeDepositId = activeDeposit?.id ?? null;
  const activeDepositStatus = activeDeposit?.trangThai ?? null;
  const activeDepositDeadline = activeDeposit?.hanThanhToan ?? null;

  useEffect(() => {
    if (!activeDepositId || activeDepositStatus !== "cho_thanh_toan") {
      return;
    }
    const targetDepositId = activeDepositId;
    const deadlineMs = activeDepositDeadline
      ? new Date(activeDepositDeadline).getTime()
      : Number.NaN;
    let pollId: number | null = null;
    let expiryTimeoutId: number | null = null;

    const stopPolling = () => {
      if (pollId !== null) {
        window.clearInterval(pollId);
        pollId = null;
      }
    };

    const serverNow = walletServerClock.getServerNowMs();
    if (!Number.isNaN(deadlineMs)) {
      const msUntilExpiry = deadlineMs - serverNow;
      if (msUntilExpiry > 0) {
        expiryTimeoutId = window.setTimeout(() => {
          if (expiryCheckedDepositIdRef.current !== targetDepositId) {
            expiryCheckedDepositIdRef.current = targetDepositId;
            void syncActiveDepositFromServer(targetDepositId, true);
          }
        }, msUntilExpiry + 250);
      } else if (
        serverNow - deadlineMs <= DEPOSIT_POST_EXPIRY_GRACE_MS &&
        expiryCheckedDepositIdRef.current !== targetDepositId
      ) {
        expiryCheckedDepositIdRef.current = targetDepositId;
        void syncActiveDepositFromServer(targetDepositId, true);
      }
    }

    if (
      Number.isNaN(deadlineMs) ||
      serverNow - deadlineMs <= DEPOSIT_POST_EXPIRY_GRACE_MS
    ) {
      pollId = window.setInterval(() => {
        if (
          !Number.isNaN(deadlineMs) &&
          walletServerClock.getServerNowMs() - deadlineMs >
            DEPOSIT_POST_EXPIRY_GRACE_MS
        ) {
          stopPolling();
          return;
        }
        void syncActiveDepositFromServer(targetDepositId, true);
      }, DEPOSIT_POLL_INTERVAL_MS);
    }

    const handleVisible = () => {
      if (document.visibilityState === "visible") {
        void syncActiveDepositFromServer(targetDepositId, true);
      }
    };
    document.addEventListener("visibilitychange", handleVisible);
    window.addEventListener("focus", handleVisible);

    return () => {
      stopPolling();
      if (expiryTimeoutId !== null) {
        window.clearTimeout(expiryTimeoutId);
      }
      document.removeEventListener("visibilitychange", handleVisible);
      window.removeEventListener("focus", handleVisible);
    };
  }, [
    activeDepositId,
    activeDepositStatus,
    activeDepositDeadline,
    syncActiveDepositFromServer,
  ]);

  const handleHistoryDepositRefreshed = useCallback(
    (
      latest: YeuCauNapViResponse,
      previousStatus: TrangThaiGiaoDichVi | null,
      requestUserId?: string
    ) => {
      // Bỏ qua phản hồi đến muộn sau khi đã đổi tài khoản
      if (
        requestUserId !== undefined &&
        depositSyncGuardRef.current.getCurrentUserId() !== requestUserId
      ) {
        return;
      }
      // Nếu đơn này vừa chuyển sang thành công -> đồng bộ lại số dư & báo giá gói
      if (latest.trangThai === "thanh_cong" && previousStatus !== "thanh_cong") {
        lastConfirmedDepositIdRef.current = latest.id;
        handleDepositConfirmedRef.current();
      }
      // Không chen ngang lúc đang gửi POST tạo phiên mới; chỉ promote khi còn hạn theo giờ server
      const isCreating = depositSyncGuardRef.current.isCreatingSession();
      if (
        !isCreating &&
        shouldPromoteHistoryDepositToActive({
          currentActive: activeDepositRef.current,
          inspected: latest,
          serverNowMs: walletServerClock.getServerNowMs(),
          isCreatingSession: isCreating,
        })
      ) {
        depositSyncGuardRef.current.switchToSession(latest.id);
        setActiveDeposit(latest);
        activeDepositRef.current = latest;
        if (latest.trangThai === "cho_thanh_toan") {
          writeStoredActiveDepositId(userId, latest.id);
        } else {
          clearStoredActiveDepositIdIfMatches(userId, latest.id);
        }
      }
    },
    [userId]
  );

  const packages = availableBoostPackages(quote, selectedListingId);
  const selectedPackage = packages.find((p) => p.maGoi === selectedPackageCode) ?? packages[0];

  const currentBalance = Number(
    wallet?.soDuVnd ?? quote?.soDuHienTaiVnd ?? 0
  );
  const hasActivePackage = Boolean(
    quote?.canXacNhanCongDon || quote?.goiHienTai?.coGoi
  );
  const insufficientBalance =
    selectedPackage && currentBalance < Number(selectedPackage.giaVnd);

  const pendingTransactionIds = useMemo(
    () => new Set(Object.keys(pendingComplaintByTxId)),
    [pendingComplaintByTxId]
  );

  const handleSelectPackage = (maGoi: string) => {
    setSelectedPackageCode(maGoi);
    setPurchaseResult(null);
    setErrorMessage(null);
    setIntentKey(generatePurchaseIntentKey());
  };

  const handleConfirmPurchase = async () => {
    if (!selectedListingId || !selectedPackage) return;
    if (hasActivePackage && !agreeAccumulate) {
      setErrorMessage(
        "Tin đang có gói còn hiệu lực. Vui lòng tích xác nhận đồng ý cộng dồn thời lượng trước khi mua."
      );
      return;
    }
    setIsPurchasing(true);
    setErrorMessage(null);
    try {
      const res = await walletService.purchaseBoostPackage(
        selectedListingId,
        {
          maGoi: selectedPackage.maGoi,
          maYDinh: intentKey,
          dongYCongDon: agreeAccumulate,
        },
        intentKey
      );
      setPurchaseResult(res);
      toast.success(
        res.thongDiep || "Đã kích hoạt gói đẩy tin thành công!",
        "Mua gói thành công"
      );
      const [updatedWallet, updatedQuote] = await Promise.allSettled([
        walletService.getMyWallet(),
        walletService.getBoostQuote(selectedListingId),
      ]);
      setWallet(updatedWallet.status === "fulfilled" ? updatedWallet.value : null);
      setQuote(updatedQuote.status === "fulfilled" ? updatedQuote.value : null);
      if (updatedWallet.status === "rejected" || updatedQuote.status === "rejected") {
        toast.warning("Đã mua gói. Hãy làm mới để cập nhật số dư và thời hạn.", "Chưa đồng bộ đủ dữ liệu");
      }
      setAgreeAccumulate(false);
      setIntentKey(generatePurchaseIntentKey());
    } catch (err: unknown) {
      const apiErr = err as { code?: string; message?: string };
      setErrorMessage(
        apiErr.message || "Không thể thực hiện giao dịch mua gói đẩy tin."
      );
      toast.error(
        apiErr.message || "Giao dịch mua gói không thành công.",
        apiErr.code || "Lỗi giao dịch"
      );
    } finally {
      setIsPurchasing(false);
    }
  };

  const handleClearInspectComplaint = useCallback(() => {
    setInspectComplaintId(null);
  }, []);

  const handleClearDepositSyncError = useCallback(() => {
    setDepositSyncError(null);
  }, []);

  const transactions: GiaoDichViItemDto[] = wallet?.giaoDichGanDay ?? [];

  return (
    <section className="spp-container">
      <div className="spp-header">
        <div>
          <p className="sp-eyebrow">Tài chính cá nhân</p>
          <h1>Ví điện tử &amp; Gói đẩy tin</h1>
          <p>
            Nạp tiền vào ví, chọn mua hoặc cộng dồn gói đẩy tin tài trợ, đối
            chiếu sổ giao dịch và gửi khiếu nại giao dịch.
          </p>
        </div>
        <Link to="/quan-ly-tin" className="mp-new-listing-btn">
          Quản lý tin của tôi
        </Link>
      </div>

      {/* Khu vực 1: Thẻ số dư ví & Thao tác Nạp ví / Mua gói */}
      <div className="wp-top-grid">
        <div className="wp-balance-card">
          <div className="wp-balance-header">
            <span className="wp-balance-badge">Số dư khả dụng</span>
            <button
              type="button"
              className="wp-refresh-btn"
              onClick={() => {
                void loadWalletAndListings();
                setQuoteReload((n) => n + 1);
                void loadPendingComplaintsMap();
                setDepositReloadSignal((n) => n + 1);
                setComplaintsReloadSignal((n) => n + 1);
              }}
              disabled={isLoadingWallet || isPurchasing}
            >
              {isLoadingWallet ? "Đang tải..." : "Làm mới"}
            </button>
          </div>
          <div className="wp-balance-amount">
            {isLoadingWallet ? "..." : wallet ? formatVnd(wallet.soDuVnd) : "Chưa tải được"}
          </div>
          <p className="wp-balance-sub">
            Cập nhật lần cuối: {formatDateTimeVi(wallet?.capNhatLuc)}
          </p>

          <div className="wp-balance-quick-actions">
            <button
              type="button"
              className={
                topTab === "deposit" ? "mp-primary-btn" : "mp-secondary-btn"
              }
              onClick={() => setTopTab("deposit")}
            >
              Nạp tiền vào ví
            </button>
            <button
              type="button"
              className={
                topTab === "boost" ? "mp-primary-btn" : "mp-secondary-btn"
              }
              onClick={() => setTopTab("boost")}
            >
              Mua gói đẩy tin
            </button>
          </div>

          <div className="wp-q16-note">
            Mọi giao dịch nạp tiền, mua gói, bồi hoàn và điều chỉnh ví đều được
            ghi sổ minh bạch theo thời điểm xác nhận trên máy chủ.
          </div>
        </div>

        <div className="wp-purchase-card">
          <div className="wp-mode-tabs" role="tablist" aria-label="Thao tác ví">
            <button
              type="button"
              role="tab"
              aria-selected={topTab === "deposit"}
              className={`wp-mode-tab ${topTab === "deposit" ? "active" : ""}`}
              onClick={() => setTopTab("deposit")}
            >
              Nạp tiền vào ví
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={topTab === "boost"}
              className={`wp-mode-tab ${topTab === "boost" ? "active" : ""}`}
              onClick={() => setTopTab("boost")}
            >
              Đăng ký / Cộng dồn Gói Đẩy Tin
            </button>
          </div>

          {topTab === "deposit" ? (
            <WalletDepositForm
              userId={userId}
              activeDeposit={activeDeposit}
              missingLinkRecovery={missingLinkRecovery}
              syncGuardRef={depositSyncGuardRef}
              isCheckingStatus={isCheckingDeposit}
              syncError={depositSyncError}
              onActiveDepositChange={(next) => {
                setActiveDeposit(next);
                activeDepositRef.current = next;
              }}
              onMissingLinkRecoveryChange={setMissingLinkRecovery}
              onCheckStatus={(id) => void syncActiveDepositFromServer(id, false)}
              onClearSyncError={handleClearDepositSyncError}
              onDepositConfirmed={handleDepositConfirmed}
              onHistoryMutated={handleDepositHistoryMutated}
            />
          ) : (
            <div className="wp-boost-panel">
              <h2>Đăng ký / Cộng dồn Gói Đẩy Tin</h2>

              {listingsError ? (
                <p role="alert">Không tải được danh sách tin. Hãy bấm Làm mới để thử lại.</p>
              ) : approvedListings.length === 0 ? (
                <div className="wp-empty-listings">
                  <p>
                    Bạn hiện chưa có tin đăng nào ở trạng thái{" "}
                    <strong>Đã duyệt</strong> để kích hoạt gói đẩy tin.
                  </p>
                  <Link to="/quan-ly-tin" className="mp-secondary-btn">
                    Đến trang Quản lý tin đăng
                  </Link>
                </div>
              ) : (
                <>
                  <div className="wp-field">
                    <label htmlFor="wp-select-listing">
                      1. Chọn tin đăng đã duyệt
                    </label>
                    <select
                      id="wp-select-listing"
                      disabled={isPurchasing}
                      value={selectedListingId}
                      onChange={(e) => {
                        setSelectedListingId(e.target.value);
                        setPurchaseResult(null);
                      }}
                    >
                      {approvedListings.map((item) => (
                        <option key={item.id} value={item.id}>
                          {item.title} — {item.price}
                        </option>
                      ))}
                    </select>
                  </div>

                  {isLoadingQuote ? (
                    <p className="wp-loading-inline">
                      Đang tải báo giá gói và kiểm tra trạng thái gói hiện tại...
                    </p>
                  ) : !selectedPackage ? (
                    <p className="wp-loading-inline" role="status">
                      {errorMessage || "Hiện không có gói đẩy tin khả dụng cho tin này."}
                    </p>
                  ) : (
                    <>
                      {hasActivePackage && quote?.goiHienTai && (
                        <div className="wp-active-pkg-banner">
                          <strong>★ Đang đẩy tin • </strong>
                          <strong>
                            {formatRemainingDurationVi(
                              quote.goiHienTai.thoiLuongConLaiGiay,
                              quote.goiHienTai.hetHanLuc
                            )}
                          </strong>{" "}
                          (đến{" "}
                          <span>
                            {formatDateTimeVi(quote.goiHienTai.hetHanLuc)}
                          </span>
                          ). Nếu mua thêm, thời lượng gói mới sẽ được{" "}
                          <strong>cộng dồn trực tiếp</strong> vào hạn hiện tại.
                        </div>
                      )}

                      <div className="wp-field">
                        <label>2. Chọn gói đẩy tin</label>
                        <div className="wp-pkg-options">
                          {packages.map((pkg) => {
                            const active = pkg.maGoi === selectedPackage.maGoi;
                            return (
                              <button
                                key={pkg.maGoi}
                                disabled={isPurchasing}
                                type="button"
                                className={`wp-pkg-option ${active ? "selected" : ""}`}
                                onClick={() => handleSelectPackage(pkg.maGoi)}
                              >
                                <div className="wp-pkg-title">{pkg.tenGoi}</div>
                                <div className="wp-pkg-price">
                                  {formatVnd(pkg.giaVnd)}
                                </div>
                                <div className="wp-pkg-days">
                                  Thời lượng: +{pkg.thoiLuongNgay} ngày tài trợ
                                  VIP
                                </div>
                              </button>
                            );
                          })}
                        </div>
                      </div>

                      <div className="wp-summary-box">
                        <div className="wp-summary-row">
                          <span>Số dư ví hiện tại:</span>
                          <strong>{formatVnd(currentBalance)}</strong>
                        </div>
                        <div className="wp-summary-row">
                          <span>Chi phí gói ({selectedPackage?.tenGoi}):</span>
                          <strong className="wp-price-minus">
                            -{formatVnd(selectedPackage?.giaVnd)}
                          </strong>
                        </div>
                        <div className="wp-summary-row total">
                          <span>Số dư dự kiến sau thanh toán:</span>
                          <strong
                            style={{
                              color: insufficientBalance
                                ? "#dc2626"
                                : "#0d9c8d",
                            }}
                          >
                            {insufficientBalance
                              ? "Số dư không đủ"
                              : formatVnd(
                                  currentBalance -
                                    Number(selectedPackage?.giaVnd ?? 0)
                                )}
                          </strong>
                        </div>
                      </div>

                      {hasActivePackage && (
                        <label className="wp-accumulate-check">
                          <input
                            type="checkbox"
                            checked={agreeAccumulate}
                            onChange={(e) =>
                              setAgreeAccumulate(e.target.checked)
                            }
                          />
                          <span>
                            Tôi xác nhận đồng ý{" "}
                            <strong>
                              cộng dồn thêm {selectedPackage?.thoiLuongNgay} ngày
                            </strong>{" "}
                            vào gói đang còn hiệu lực của tin đăng này.
                          </span>
                        </label>
                      )}

                      {errorMessage && (
                        <div className="wp-error-box" role="alert">
                          {errorMessage}
                        </div>
                      )}

                      <div className="wp-purchase-actions">
                        <button
                          type="button"
                          className="mp-primary-btn"
                          disabled={
                            isPurchasing ||
                            insufficientBalance ||
                            (hasActivePackage && !agreeAccumulate)
                          }
                          onClick={() => void handleConfirmPurchase()}
                        >
                          {isPurchasing
                            ? "Đang xử lý giao dịch..."
                            : hasActivePackage
                              ? `Xác nhận mua & Cộng dồn (${formatVnd(selectedPackage?.giaVnd)})`
                              : `Xác nhận mua gói (${formatVnd(selectedPackage?.giaVnd)})`}
                        </button>
                      </div>

                      {purchaseResult && (
                        <div className="wp-result-box" role="status">
                          <h3>✓ Kết quả giao dịch mua gói</h3>
                          <p>{purchaseResult.thongDiep}</p>
                          <ul>
                            <li>
                              <span>Mã giao dịch ví:</span>
                              <code>{purchaseResult.maGiaoDich}</code>
                            </li>
                            <li>
                              <span>Trạng thái gói:</span>
                              <strong>
                                {purchaseResult.goi?.trangThai ===
                                "dang_hoat_dong"
                                  ? "Đang hoạt động (Khu vực Được tài trợ)"
                                  : purchaseResult.goi?.trangThai}
                              </strong>
                            </li>
                            <li>
                              <span>Hiệu lực đến:</span>
                              <strong>
                                {formatDateTimeVi(
                                  purchaseResult.goi?.hetHanLuc
                                )}
                              </strong>
                            </li>
                            <li>
                              <span>Số dư ví còn lại:</span>
                              <strong>
                                {formatVnd(purchaseResult.soDuConLaiVnd)}
                              </strong>
                            </li>
                          </ul>
                        </div>
                      )}
                    </>
                  )}
                </>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Khu vực 2: Điều hướng 3 bảng Lịch sử (Sổ giao dịch / Yêu cầu nạp / Khiếu nại của tôi) */}
      <div
        className="wp-section-tabs"
        role="tablist"
        aria-label="Lịch sử tài chính ví"
      >
        <button
          type="button"
          role="tab"
          aria-selected={bottomTab === "ledger"}
          className={`wp-section-tab ${bottomTab === "ledger" ? "active" : ""}`}
          onClick={() => setBottomTab("ledger")}
        >
          Sổ giao dịch ví {wallet && `(${transactions.length})`}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={bottomTab === "deposits"}
          className={`wp-section-tab ${bottomTab === "deposits" ? "active" : ""}`}
          onClick={() => setBottomTab("deposits")}
        >
          Lịch sử yêu cầu nạp ví
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={bottomTab === "complaints"}
          className={`wp-section-tab ${bottomTab === "complaints" ? "active" : ""}`}
          onClick={() => setBottomTab("complaints")}
        >
          Khiếu nại của tôi
          {pendingTransactionIds.size > 0 && (
            <span className="wp-tab-pill">{pendingTransactionIds.size}</span>
          )}
        </button>
      </div>

      {bottomTab === "ledger" && (
        <div className="wp-ledger-card">
          <div className="wp-ledger-header">
            <div>
              <h2>Sổ Giao Dịch Ví (Transaction Ledger)</h2>
              <p>
                Mọi biến động cộng/trừ đều được ghi sổ nguyên tử cùng số dư ví.
                Chọn nút <strong>Khiếu nại</strong> nếu cần đối chiếu giao dịch.
              </p>
            </div>
            <span className="wp-ledger-count">
              {wallet && `${transactions.length} bút toán`}
            </span>
          </div>

          {!wallet ? (
            <div className="mp-empty-state" role="status">
              {isLoadingWallet ? "Đang tải sổ giao dịch…" : "Không tải được sổ giao dịch. Hãy bấm Làm mới để thử lại."}
            </div>
          ) : transactions.length === 0 ? (
            <div className="mp-empty-state">
              Chưa có giao dịch nào được ghi nhận trong sổ giao dịch ví của bạn.
            </div>
          ) : (
            <div className="wp-ledger-table-wrap">
              <table className="wp-ledger-table">
                <thead>
                  <tr>
                    <th>Thời điểm</th>
                    <th>Loại giao dịch</th>
                    <th>Biến động</th>
                    <th>Số dư sau</th>
                    <th>Trạng thái</th>
                    <th>Ghi chú</th>
                    <th>Khiếu nại</th>
                  </tr>
                </thead>
                <tbody>
                  {transactions.map((gd) => {
                    const isPlus = gd.chieuBienDong === "cong";
                    const pendingId = pendingComplaintByTxId[gd.id];
                    return (
                      <tr key={gd.id}>
                        <td>{formatDateTimeVi(gd.thoiDiemGhiNhan)}</td>
                        <td>
                          <strong>{formatLoaiGiaoDichVi(gd.loai)}</strong>
                        </td>
                        <td>
                          <span
                            className={`wp-amount-pill ${isPlus ? "plus" : "minus"}`}
                          >
                            {isPlus ? "+" : "-"}
                            {formatVnd(gd.soTien)}
                          </span>
                        </td>
                        <td>
                          <strong>{formatVnd(gd.soDuSau)}</strong>
                        </td>
                        <td>
                          <span className="wp-status-tag">
                            {formatTrangThaiGiaoDich(gd.trangThai)}
                          </span>
                        </td>
                        <td className="wp-note-cell">{gd.ghiChu || "—"}</td>
                        <td>
                          {pendingId ? (
                            <button
                              type="button"
                              className="wp-table-action-btn pending"
                              onClick={() => {
                                setBottomTab("complaints");
                                setInspectComplaintId(pendingId);
                              }}
                            >
                              Đang chờ • Xem phiếu
                            </button>
                          ) : (
                            <button
                              type="button"
                              className="wp-table-action-btn"
                              onClick={() =>
                                setComplaintModalTarget({
                                  mode: "create",
                                  transaction: gd,
                                })
                              }
                            >
                              Khiếu nại
                            </button>
                          )}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {bottomTab === "deposits" && (
        <WalletDepositHistory
          userId={userId}
          reloadSignal={depositReloadSignal}
          onDepositRefreshed={handleHistoryDepositRefreshed}
        />
      )}

      {bottomTab === "complaints" && (
        <MyComplaintsSection
          reloadSignal={complaintsReloadSignal}
          pendingTransactionIds={pendingTransactionIds}
          initialDetailComplaintId={inspectComplaintId}
          onClearInitialDetail={handleClearInspectComplaint}
          onRefreshPending={loadPendingComplaintsMap}
          onComplaintsObserved={handleComplaintsObserved}
          onRequestResubmit={(complaint) =>
            setComplaintModalTarget({
              mode: "resubmit",
              previousComplaint: complaint,
            })
          }
        />
      )}

      <ComplaintSubmitModal
        target={complaintModalTarget}
        onClose={() => setComplaintModalTarget(null)}
        onSubmitted={(created) => {
          setPendingComplaintByTxId((prev) => ({
            ...prev,
            [created.giaoDichGocId]: created.id,
          }));
          setComplaintsReloadSignal((n) => n + 1);
          setBottomTab("complaints");
          setInspectComplaintId(created.id);
        }}
      />
    </section>
  );
}
