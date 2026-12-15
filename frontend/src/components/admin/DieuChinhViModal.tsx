import { useEffect, useRef, useState, type FormEvent } from "react";
import {
  dieuChinhViQuanTri,
  generateAdminFinanceIntentKey,
  layLichSuDieuChinhVi,
} from "@/services/adminFinanceService";
import { useAuthStore } from "@/stores/useAuthStore";
import { toast } from "@/stores/useToastStore";
import type { ApiErrorResponse } from "@/types/api";
import type {
  DieuChinhViRequest,
  DieuChinhViResponse,
} from "@/types/adminFinance";
import { parsePositiveIntegerVnd } from "@/utils/adminComplaintDraft";
import {
  clearPendingWalletAdjustIntentIfKeyMatches,
  executePersistentWalletAdjustment,
  readPendingWalletAdjustIntent,
  type PendingWalletAdjustIntent,
} from "@/utils/adminWalletAdjustIntent";

const HISTORY_PAGE_SIZE = 10;
const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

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

function mapAdjustError(err: unknown): {
  status?: number;
  code?: string;
  message: string;
} {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  const fieldMsg = apiErr.truongLoi?.[0]?.thongDiep;
  if (apiErr.code === "SO_DU_KHONG_DU") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Số tiền trừ vượt quá số dư hiện tại của ví. Hệ thống chặn không cho ví âm (AC-14.1).",
    };
  }
  if (apiErr.code === "VUOT_THIET_HAI_CHUA_BU") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Số tiền cộng bù vượt quá phần thiệt hại chưa bù còn lại của giao dịch gốc (AC-14.3).",
    };
  }
  if (apiErr.code === "XUNG_DOT_MA_Y_DINH") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Idempotency-Key đã được dùng cho yêu cầu điều chỉnh khác.",
    };
  }
  return {
    status: apiErr.status,
    code: apiErr.code,
    message:
      fieldMsg ||
      apiErr.message ||
      "Chưa xác nhận được kết quả điều chỉnh ví. Khóa và nội dung đã được lưu an toàn — bạn có thể bấm Gửi lại để kiểm tra replay mà không ghi hai lần.",
  };
}

export interface DieuChinhViModalProps {
  accountId: string;
  accountEmail?: string | null;
  accountName?: string | null;
  defaultGiaoDichGocId?: string | null;
  defaultLaBuThietHai?: boolean;
  defaultReason?: string;
  onClose: () => void;
  onAdjusted?: (result: DieuChinhViResponse) => void;
  onPendingChange?: () => void;
}

type ModalTab = "adjust" | "history";

/**
 * Modal dùng chung cho Quản trị viên điều chỉnh số dư ví và xem lịch sử audit trước/sau (UC-24, AC-14.1..14.3).
 * Khóa Idempotency-Key + payload của yêu cầu chưa rõ kết quả được lưu bền ngoài modal trong sessionStorage
 * theo (adminUserId, accountId), bảo toàn xuyên qua lần đóng/mở lại modal để chống ghi bút toán lặp.
 */
export function DieuChinhViModal({
  accountId,
  accountEmail,
  accountName,
  defaultGiaoDichGocId,
  defaultLaBuThietHai = false,
  defaultReason = "",
  onClose,
  onAdjusted,
  onPendingChange,
}: DieuChinhViModalProps) {
  const adminUserId = useAuthStore((state) => state.user?.id);
  const [activeTab, setActiveTab] = useState<ModalTab>("adjust");

  const initialSaved = readPendingWalletAdjustIntent(adminUserId, accountId);

  // Form điều chỉnh ví (ưu tiên khôi phục chính xác payload đã lưu nếu còn yêu cầu chưa rõ kết quả)
  const [pendingReq, setPendingReq] =
    useState<PendingWalletAdjustIntent | null>(initialSaved);
  const [laBuThietHai, setLaBuThietHai] = useState<boolean>(() =>
    initialSaved
      ? Boolean(initialSaved.body.laBuThietHai)
      : Boolean(defaultLaBuThietHai && defaultGiaoDichGocId)
  );
  const [chieuBienDong, setChieuBienDong] = useState<"cong" | "tru">(() =>
    initialSaved ? initialSaved.body.chieuBienDong : "cong"
  );
  const [soTienInput, setSoTienInput] = useState<string>(() =>
    initialSaved ? String(initialSaved.body.soTienVnd) : ""
  );
  const [giaoDichGocId, setGiaoDichGocId] = useState<string>(() =>
    initialSaved
      ? (initialSaved.body.giaoDichGocId ?? "")
      : (defaultGiaoDichGocId ?? "")
  );
  const [lyDo, setLyDo] = useState<string>(() =>
    initialSaved ? initialSaved.body.lyDo : defaultReason
  );
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [lastResult, setLastResult] = useState<DieuChinhViResponse | null>(null);

  const mountedRef = useRef<boolean>(true);
  const activeScopeRef = useRef<string>(`${adminUserId ?? "current"}:${accountId}`);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  useEffect(() => {
    activeScopeRef.current = `${adminUserId ?? "current"}:${accountId}`;
  }, [adminUserId, accountId]);

  // Tab lịch sử điều chỉnh
  const [historyPage, setHistoryPage] = useState<number>(0);
  const [historyItems, setHistoryItems] = useState<DieuChinhViResponse[]>([]);
  const [historyTotal, setHistoryTotal] = useState<number>(0);
  const [historyLoading, setHistoryLoading] = useState<boolean>(false);
  const [historyError, setHistoryError] = useState<string | null>(null);
  const [historyReloadTick, setHistoryReloadTick] = useState<number>(0);

  // Khi đổi tài khoản đích hoặc adminUserId, nạp lại đúng yêu cầu chờ của cặp (adminUserId, accountId)
  useEffect(() => {
    const saved = readPendingWalletAdjustIntent(adminUserId, accountId);
    setPendingReq(saved);
    setFormError(null);
    setLastResult(null);
    if (saved) {
      setLaBuThietHai(Boolean(saved.body.laBuThietHai));
      setChieuBienDong(saved.body.chieuBienDong);
      setSoTienInput(String(saved.body.soTienVnd));
      setGiaoDichGocId(saved.body.giaoDichGocId ?? "");
      setLyDo(saved.body.lyDo);
    } else {
      setLaBuThietHai(Boolean(defaultLaBuThietHai && defaultGiaoDichGocId));
      setChieuBienDong("cong");
      setSoTienInput("");
      setGiaoDichGocId(defaultGiaoDichGocId ?? "");
      setLyDo(defaultReason);
    }
  }, [
    adminUserId,
    accountId,
    defaultGiaoDichGocId,
    defaultLaBuThietHai,
    defaultReason,
  ]);

  // Chuyển sang cộng bù thì cố định chiều cộng (AC-14.3, TS3-024)
  useEffect(() => {
    if (laBuThietHai) {
      setChieuBienDong("cong");
    }
  }, [laBuThietHai]);

  useEffect(() => {
    if (activeTab !== "history") return;
    const controller = new AbortController();
    setHistoryLoading(true);
    setHistoryError(null);

    layLichSuDieuChinhVi(
      accountId,
      { trang: historyPage, kichThuoc: HISTORY_PAGE_SIZE },
      controller.signal
    )
      .then((res) => {
        const lastPage = Math.max(
          0,
          Math.ceil(res.tongSo / HISTORY_PAGE_SIZE) - 1
        );
        if (historyPage > lastPage) {
          setHistoryPage(lastPage);
          return;
        }
        setHistoryItems(res.noiDung);
        setHistoryTotal(res.tongSo);
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const parsed = mapAdjustError(err);
        setHistoryError(parsed.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setHistoryLoading(false);
      });

    return () => controller.abort();
  }, [accountId, activeTab, historyPage, historyReloadTick]);

  const buildRequestPayload = (): DieuChinhViRequest | null => {
    const soTienVnd = parsePositiveIntegerVnd(soTienInput);
    if (soTienVnd === null) {
      setFormError(
        "Số tiền điều chỉnh phải là số nguyên dương (VNĐ, lớn hơn 0, không chứa số thập phân)."
      );
      return null;
    }

    const trimmedReason = lyDo.trim();
    if (trimmedReason.length < 5 || trimmedReason.length > 2000) {
      setFormError("Lý do điều chỉnh bắt buộc từ 5 đến 2.000 ký tự.");
      return null;
    }

    if (laBuThietHai) {
      const trimmedTxId = giaoDichGocId.trim();
      if (!UUID_PATTERN.test(trimmedTxId)) {
        setFormError(
          "Điều chỉnh cộng bù thiệt hại bắt buộc nhập mã giao dịch gốc hợp lệ (định dạng UUID)."
        );
        return null;
      }
      return {
        chieuBienDong: "cong",
        soTienVnd,
        lyDo: trimmedReason,
        laBuThietHai: true,
        giaoDichGocId: trimmedTxId,
      };
    }

    return {
      chieuBienDong,
      soTienVnd,
      lyDo: trimmedReason,
      laBuThietHai: false,
    };
  };

  const syncFormToPending = (intent: PendingWalletAdjustIntent) => {
    setLaBuThietHai(Boolean(intent.body.laBuThietHai));
    setChieuBienDong(intent.body.chieuBienDong);
    setSoTienInput(String(intent.body.soTienVnd));
    setGiaoDichGocId(intent.body.giaoDichGocId ?? "");
    setLyDo(intent.body.lyDo);
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (submitting) return;
    setFormError(null);
    setSubmitting(true);

    const requestScope = `${adminUserId ?? "current"}:${accountId}`;

    try {
      const outcome = await executePersistentWalletAdjustment({
        adminUserId,
        accountId,
        accountEmail,
        accountName,
        displayedPending: pendingReq,
        buildNewBody: buildRequestPayload,
        generateKey: () => generateAdminFinanceIntentKey("ADJ"),
        submitApi: dieuChinhViQuanTri,
      });

      if (!mountedRef.current || activeScopeRef.current !== requestScope) {
        onPendingChange?.();
        return;
      }

      if (outcome.status === "cancelled_invalid") {
        return;
      }

      if (outcome.status === "blocked_storage") {
        if (outcome.retainedPending) {
          setPendingReq(outcome.retainedPending);
          syncFormToPending(outcome.retainedPending);
          onPendingChange?.();
        }
        // Khi bị chặn do storage hết dung lượng / bị chặn quyền ghi -> retainedPending = null, giữ nguyên toàn bộ form
        setFormError(outcome.message);
        toast.error(outcome.message, "Chặn gửi để tránh ghi lặp");
        return;
      }

      if (outcome.status === "succeeded") {
        if (outcome.superseded) {
          const latestPending = readPendingWalletAdjustIntent(
            adminUserId,
            accountId
          );
          setPendingReq(latestPending);
          if (latestPending) {
            syncFormToPending(latestPending);
          }
          setHistoryReloadTick((n) => n + 1);
          onPendingChange?.();
          return;
        }
        setPendingReq(null);
        setLastResult(outcome.result);
        setSoTienInput("");
        setLyDo("");
        setHistoryReloadTick((n) => n + 1);
        onPendingChange?.();
        toast.success(
          `Đã ${outcome.result.chieuBienDong === "cong" ? "cộng" : "trừ"} ${formatVnd(outcome.result.soTienVnd)}. Số dư mới: ${formatVnd(outcome.result.soDuSauVnd)}.`,
          "Điều chỉnh ví thành công"
        );
        onAdjusted?.(outcome.result);
      } else {
        if (outcome.superseded) {
          setPendingReq(outcome.retainedPending);
          if (outcome.retainedPending) {
            syncFormToPending(outcome.retainedPending);
          }
          onPendingChange?.();
          return;
        }
        const parsed = mapAdjustError(outcome.error);
        setPendingReq(outcome.retainedPending);
        onPendingChange?.();
        setFormError(parsed.message);
        toast.error(parsed.message, parsed.code || "Điều chỉnh ví thất bại");
      }
    } finally {
      if (mountedRef.current && activeScopeRef.current === requestScope) {
        setSubmitting(false);
      }
    }
  };

  const handleDiscardPendingIntent = () => {
    if (pendingReq) {
      clearPendingWalletAdjustIntentIfKeyMatches(
        adminUserId,
        accountId,
        pendingReq.key
      );
    }
    const remaining = readPendingWalletAdjustIntent(adminUserId, accountId);
    setPendingReq(remaining);
    if (remaining) {
      syncFormToPending(remaining);
    }
    setFormError(null);
    onPendingChange?.();
  };

  const historyTotalPages = Math.max(
    1,
    Math.ceil(historyTotal / HISTORY_PAGE_SIZE)
  );

  return (
    <div
      className="staff-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="dieu-chinh-vi-modal-title"
    >
      <div className="staff-modal staff-modal-lg">
        <div className="staff-modal-header">
          <div>
            <h3 id="dieu-chinh-vi-modal-title">
              Điều chỉnh số dư ví (Quản trị viên)
            </h3>
            <div style={{ fontSize: "0.8rem", color: "#64748b", marginTop: "2px" }}>
              {accountName ? `${accountName} · ` : ""}
              {accountEmail || accountId}
            </div>
          </div>
          <button
            type="button"
            className="staff-btn staff-btn-outline staff-btn-sm"
            disabled={submitting}
            onClick={onClose}
          >
            Đóng
          </button>
        </div>

        <div className="staff-modal-body">
          <div className="staff-subtabs" style={{ marginBottom: "0.25rem" }}>
            <button
              type="button"
              className={`staff-subtab-btn ${activeTab === "adjust" ? "active" : ""}`}
              onClick={() => setActiveTab("adjust")}
            >
              Thực hiện điều chỉnh
            </button>
            <button
              type="button"
              className={`staff-subtab-btn ${activeTab === "history" ? "active" : ""}`}
              onClick={() => setActiveTab("history")}
            >
              Lịch sử điều chỉnh &amp; Audit
            </button>
          </div>

          {activeTab === "adjust" ? (
            <form
              id="admin-wallet-adjust-form"
              onSubmit={handleSubmit}
              style={{ display: "flex", flexDirection: "column", gap: "0.9rem" }}
            >
              {pendingReq && (
                <div className="adm-alert-warn" role="status">
                  <strong>Yêu cầu chưa rõ kết quả đã được khôi phục an toàn.</strong>{" "}
                  Đóng hộp thoại không làm mất mã ý định chống ghi lặp (
                  <code>{pendingReq.key.slice(0, 12)}...</code>). Bấm{" "}
                  <strong>Gửi lại (cùng mã ý định)</strong> để xác nhận replay mà
                  không ghi bút toán thứ hai, hoặc kiểm tra tab{" "}
                  <strong>Lịch sử điều chỉnh &amp; Audit</strong> trước khi chủ
                  động bỏ ý định cũ.
                </div>
              )}

              <div className="adm-radio-grid">
                <label
                  className={`adm-radio-card ${!laBuThietHai ? "selected" : ""}`}
                >
                  <input
                    type="radio"
                    name="adjust-mode"
                    checked={!laBuThietHai}
                    disabled={submitting || pendingReq !== null}
                    onChange={() => {
                      setLaBuThietHai(false);
                      setFormError(null);
                    }}
                  />
                  <div>
                    <strong>Điều chỉnh ví thông thường</strong>
                    <p>Cộng hoặc trừ số dư (không liên kết giao dịch gốc).</p>
                  </div>
                </label>

                <label
                  className={`adm-radio-card ${laBuThietHai ? "selected" : ""}`}
                >
                  <input
                    type="radio"
                    name="adjust-mode"
                    checked={laBuThietHai}
                    disabled={submitting || pendingReq !== null}
                    onChange={() => {
                      setLaBuThietHai(true);
                      setChieuBienDong("cong");
                      setFormError(null);
                    }}
                  />
                  <div>
                    <strong>Cộng bù thiệt hại (FR-13 / AC-14.3)</strong>
                    <p>
                      Cố định chiều Cộng, bắt buộc mã giao dịch gốc; tự tính vào
                      tổng đã bù của giao dịch đó.
                    </p>
                  </div>
                </label>
              </div>

              <div className="adm-form-two-col">
                <div className="staff-filter-field">
                  <label htmlFor="adm-adj-direction">Chiều biến động *</label>
                  <select
                    id="adm-adj-direction"
                    className="staff-select"
                    value={laBuThietHai ? "cong" : chieuBienDong}
                    disabled={submitting || pendingReq !== null || laBuThietHai}
                    onChange={(e) => {
                      setChieuBienDong(e.target.value as "cong" | "tru");
                      setFormError(null);
                    }}
                  >
                    <option value="cong">Cộng tiền vào ví (+)</option>
                    {!laBuThietHai && (
                      <option value="tru">
                        Trừ tiền khỏi ví (-) — không cho âm ví
                      </option>
                    )}
                  </select>
                </div>

                <div className="staff-filter-field">
                  <label htmlFor="adm-adj-amount">Số tiền điều chỉnh (VNĐ) *</label>
                  <input
                    id="adm-adj-amount"
                    type="text"
                    inputMode="numeric"
                    className="staff-input"
                    placeholder="Ví dụ: 49000 hoặc 179000"
                    value={soTienInput}
                    disabled={submitting || pendingReq !== null}
                    onChange={(e) => {
                      setSoTienInput(e.target.value);
                      setFormError(null);
                    }}
                  />
                  <span style={{ fontSize: "0.74rem", color: "#64748b" }}>
                    Số nguyên dương &gt; 0 (không áp bội số 10.000 VNĐ).
                  </span>
                </div>
              </div>

              {laBuThietHai && (
                <div className="staff-filter-field">
                  <label htmlFor="adm-adj-tx-id">
                    Mã giao dịch gốc thuộc ví này (UUID) *
                  </label>
                  <input
                    id="adm-adj-tx-id"
                    type="text"
                    className="staff-input"
                    placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
                    value={giaoDichGocId}
                    disabled={submitting || pendingReq !== null}
                    onChange={(e) => {
                      setGiaoDichGocId(e.target.value);
                      setFormError(null);
                    }}
                  />
                </div>
              )}

              <div className="staff-filter-field">
                <label htmlFor="adm-adj-reason">
                  Lý do điều chỉnh bắt buộc * (5 – 2.000 ký tự)
                </label>
                <textarea
                  id="adm-adj-reason"
                  rows={3}
                  maxLength={2000}
                  className="staff-textarea"
                  placeholder="Ghi rõ căn cứ đối soát, biên bản xác minh hoặc lý do điều chỉnh để lưu nhật ký kiểm toán..."
                  value={lyDo}
                  disabled={submitting || pendingReq !== null}
                  onChange={(e) => {
                    setLyDo(e.target.value);
                    setFormError(null);
                  }}
                />
                <span
                  style={{
                    fontSize: "0.74rem",
                    color: "#64748b",
                    textAlign: "right",
                  }}
                >
                  {lyDo.trim().length}/2000
                </span>
              </div>

              {formError && (
                <div className="adm-alert-error" role="alert">
                  {formError}
                </div>
              )}

              {lastResult && (
                <div className="adm-alert-success" role="status">
                  <div style={{ fontWeight: 700, marginBottom: "6px" }}>
                    ✓ Đã ghi nhận điều chỉnh ví &amp; nhật ký kiểm toán
                  </div>
                  <div className="adm-result-kv">
                    <span>Mã bút toán:</span>
                    <code>{lastResult.giaoDichId}</code>
                    <span>Biến động:</span>
                    <strong>
                      {lastResult.chieuBienDong === "cong" ? "+" : "-"}
                      {formatVnd(lastResult.soTienVnd)}
                    </strong>
                    <span>Số dư trước → sau:</span>
                    <strong>
                      {formatVnd(lastResult.soDuTruocVnd)} →{" "}
                      {formatVnd(lastResult.soDuSauVnd)}
                    </strong>
                    <span>Bù thiệt hại:</span>
                    <strong>
                      {lastResult.laBuThietHai
                        ? `Có (GD gốc: ${lastResult.giaoDichGocId})`
                        : "Không (điều chỉnh thường)"}
                    </strong>
                    <span>Thời điểm ghi nhận:</span>
                    <strong>{formatDateTimeVi(lastResult.thoiDiemGhiNhan)}</strong>
                  </div>
                </div>
              )}
            </form>
          ) : (
            <div style={{ display: "flex", flexDirection: "column", gap: "0.75rem" }}>
              <div
                style={{
                  display: "flex",
                  justifyContent: "space-between",
                  alignItems: "center",
                  gap: "8px",
                  flexWrap: "wrap",
                }}
              >
                <span style={{ fontSize: "0.82rem", color: "#475569" }}>
                  Tổng cộng <strong>{historyTotal}</strong> bút toán điều chỉnh
                </span>
                <button
                  type="button"
                  className="staff-btn staff-btn-outline staff-btn-sm"
                  disabled={historyLoading}
                  onClick={() => setHistoryReloadTick((n) => n + 1)}
                >
                  {historyLoading ? "Đang tải..." : "Làm mới"}
                </button>
              </div>

              {historyError && (
                <div className="adm-alert-error" role="alert">
                  {historyError}
                </div>
              )}

              <div className="staff-table-wrap">
                <table className="staff-table">
                  <thead>
                    <tr>
                      <th>Thời điểm</th>
                      <th>Biến động</th>
                      <th>Số dư trước → sau</th>
                      <th>Loại / Liên kết</th>
                      <th>Lý do</th>
                    </tr>
                  </thead>
                  <tbody>
                    {historyItems.map((row) => (
                      <tr key={row.giaoDichId}>
                        <td>{formatDateTimeVi(row.thoiDiemGhiNhan)}</td>
                        <td>
                          <span
                            className={`staff-badge ${row.chieuBienDong === "cong" ? "green" : "red"}`}
                          >
                            {row.chieuBienDong === "cong" ? "+" : "-"}
                            {formatVnd(row.soTienVnd)}
                          </span>
                        </td>
                        <td style={{ whiteSpace: "nowrap" }}>
                          {formatVnd(row.soDuTruocVnd)} →{" "}
                          <strong>{formatVnd(row.soDuSauVnd)}</strong>
                        </td>
                        <td>
                          {row.laBuThietHai ? (
                            <div>
                              <span className="staff-badge amber">Bù thiệt hại</span>
                              {row.giaoDichGocId && (
                                <div
                                  style={{
                                    fontSize: "0.72rem",
                                    color: "#64748b",
                                    marginTop: "3px",
                                  }}
                                >
                                  GD: <code>{row.giaoDichGocId.slice(0, 8)}...</code>
                                </div>
                              )}
                            </div>
                          ) : (
                            <span className="staff-badge slate">Thường</span>
                          )}
                        </td>
                        <td style={{ maxWidth: "240px", fontSize: "0.82rem" }}>
                          {row.lyDo}
                        </td>
                      </tr>
                    ))}
                    {!historyLoading && !historyError && historyItems.length === 0 && (
                      <tr>
                        <td
                          colSpan={5}
                          style={{ textAlign: "center", color: "#94a3b8" }}
                        >
                          Chưa có lịch sử điều chỉnh ví nào cho tài khoản này.
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>

              {historyTotal > 0 && (
                <div
                  style={{
                    display: "flex",
                    justifyContent: "flex-end",
                    alignItems: "center",
                    gap: "8px",
                  }}
                >
                  <button
                    type="button"
                    className="staff-btn staff-btn-outline staff-btn-sm"
                    disabled={historyLoading || historyPage === 0}
                    onClick={() => setHistoryPage((p) => Math.max(0, p - 1))}
                  >
                    Trang trước
                  </button>
                  <span style={{ fontSize: "0.8rem", color: "#475569" }}>
                    Trang {historyPage + 1} / {historyTotalPages}
                  </span>
                  <button
                    type="button"
                    className="staff-btn staff-btn-outline staff-btn-sm"
                    disabled={
                      historyLoading || historyPage + 1 >= historyTotalPages
                    }
                    onClick={() => setHistoryPage((p) => p + 1)}
                  >
                    Trang sau
                  </button>
                </div>
              )}
            </div>
          )}
        </div>

        <div className="staff-modal-footer">
          {activeTab === "adjust" && pendingReq && (
            <button
              type="button"
              className="staff-btn staff-btn-outline"
              disabled={submitting}
              onClick={handleDiscardPendingIntent}
            >
              Đã đối soát — Bỏ ý định cũ
            </button>
          )}
          <button
            type="button"
            className="staff-btn staff-btn-outline"
            disabled={submitting}
            onClick={onClose}
          >
            Đóng
          </button>
          {activeTab === "adjust" && (
            <button
              type="submit"
              form="admin-wallet-adjust-form"
              className="staff-btn staff-btn-primary"
              disabled={submitting}
            >
              {submitting
                ? "Đang ghi sổ..."
                : pendingReq
                  ? "Gửi lại (cùng mã ý định)"
                  : "Xác nhận điều chỉnh ví"}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
