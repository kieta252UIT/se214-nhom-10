import { useId, useRef, useState } from "react";
import { createLockRequest } from "@/services/reportService";
import type { ApiErrorResponse } from "@/types/api";

/** UC-14b: hiện khi chủ tin đủ điều kiện; phiếu chỉ được tạo sau khi KDV xác nhận gửi (AC-08.4). */
export function LockProposalForm({ accountId, tenTin }: { accountId: string; tenTin: string }) {
  const [reason, setReason] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState("");
  const reasonId = useId();
  const intent = useRef<{ reason: string; key: string } | null>(null);

  async function send() {
    const lyDo = reason.trim();
    if (!lyDo || sending) return;
    if (intent.current?.reason !== lyDo) {
      intent.current = { reason: lyDo, key: crypto.randomUUID() };
    }
    setError("");
    setSending(true);
    try {
      await createLockRequest({ taiKhoanBiDeXuatId: accountId, lyDo }, intent.current.key);
      setSent(true);
    } catch (ex) {
      setError((ex as Partial<ApiErrorResponse>).message || "Chưa gửi được đề xuất. Bạn có thể thử lại.");
    } finally {
      setSending(false);
      setConfirming(false);
    }
  }

  if (sent) {
    return <p role="status">Đã gửi đề xuất khóa. Phiếu đang chờ Quản trị viên quyết định.</p>;
  }

  return (
    <div style={{ display: "grid", gap: "8px" }}>
      <label htmlFor={reasonId} style={{ fontSize: "0.82rem", fontWeight: 600 }}>
        Lý do đề xuất khóa (bắt buộc)
      </label>
      <textarea
        id={reasonId}
        name="lock-proposal-reason"
        rows={2}
        maxLength={1000}
        className="staff-textarea"
        value={reason}
        disabled={sending}
        onChange={(e) => {
          setReason(e.target.value);
          setConfirming(false);
          setError("");
        }}
      />
      {error && <p role="alert" style={{ color: "#b91c1c", margin: 0 }}>{error}</p>}
      <div style={{ display: "flex", gap: "0.65rem", flexWrap: "wrap" }}>
        {confirming ? (
          <>
            <p style={{ width: "100%", margin: 0 }}>Đề xuất khóa chủ tin của «{tenTin}»?</p>
            <button type="button" className="staff-btn staff-btn-danger" disabled={sending} onClick={() => void send()}>
              {sending ? "Đang gửi…" : "Xác nhận gửi đề xuất"}
            </button>
            <button type="button" className="staff-btn staff-btn-outline" disabled={sending} onClick={() => setConfirming(false)}>
              Hủy
            </button>
          </>
        ) : (
          <button
            type="button"
            className="staff-btn staff-btn-outline"
            disabled={!reason.trim()}
            onClick={() => setConfirming(true)}
          >
            Gửi đề xuất khóa tài khoản
          </button>
        )}
      </div>
    </div>
  );
}
