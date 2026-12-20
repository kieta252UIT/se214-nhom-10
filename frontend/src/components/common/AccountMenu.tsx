import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "@/hooks/useAuth";
import { toast } from "@/stores/useToastStore";

function UserProfileIcon() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <circle cx="12" cy="8" r="4" />
      <path d="M5.5 21a6.5 6.5 0 0 1 13 0" />
    </svg>
  );
}

function SavedHeartIcon() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M20.8 8.5c0 5.5-8.8 10.4-8.8 10.4S3.2 14 3.2 8.5A4.3 4.3 0 0 1 11 6l1 1.2L13 6a4.3 4.3 0 0 1 7.8 2.5Z" />
    </svg>
  );
}

function WalletMenuIcon() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <rect x="2.5" y="5.5" width="19" height="14" rx="2.5" />
      <path d="M16 12.5h5.5" />
      <circle cx="16.5" cy="12.5" r="1" fill="currentColor" />
      <path d="M6 5.5V4.2A1.7 1.7 0 0 1 7.7 2.5h9.6" />
    </svg>
  );
}

function KeyPasswordIcon() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <circle cx="7.5" cy="15.5" r="5.5" />
      <path d="m21 2-9.6 9.6" />
      <path d="m15.5 7.5 3 3L22 7l-3-3" />
    </svg>
  );
}

function LogoutMenuIcon() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" />
      <polyline points="16 17 21 12 16 7" />
      <line x1="21" y1="12" x2="9" y2="12" />
    </svg>
  );
}

export function AccountMenu({ close }: { close: () => void }) {
  const { user, isAdmin, isKdv, logout } = useAuth();
  const prefix = isAdmin ? "/admin" : isKdv ? "/kdv" : "";
  const navigate = useNavigate();
  const dialog = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const element = dialog.current;
    return () => element?.close();
  }, []);

  async function confirmLogout() {
    if (busy) return;
    setBusy(true);
    try {
      await logout();
      toast.info("Bạn đã đăng xuất khỏi tài khoản.", "Đăng xuất thành công");
      navigate(prefix ? "/staff/login" : "/", { replace: true });
    } finally {
      setBusy(false);
      close();
    }
  }

  return (
    <>
      <div className="hf-user-menu" aria-label="Tùy chọn tài khoản" role="group">
        {!prefix && <div className="hf-user-menu-header"><strong>{user?.hoTen || user?.email}</strong></div>}
        <Link to={`${prefix}/thong-tin-ca-nhan`} className="hf-user-menu-item" onClick={close}>
          <UserProfileIcon /> Thông tin cá nhân
        </Link>
        {!prefix && <>
          <Link to="/tin-da-luu" className="hf-user-menu-item" onClick={close}>
            <SavedHeartIcon /> Tin đã lưu
          </Link>
          <Link to="/vi-tien" className="hf-user-menu-item" onClick={close}>
            <WalletMenuIcon /> Ví điện tử
          </Link>
        </>}
        <Link to={`${prefix}/doi-mat-khau`} className="hf-user-menu-item" onClick={close}>
          <KeyPasswordIcon /> Đổi mật khẩu
        </Link>
        <button type="button" className="hf-user-menu-item logout" onClick={() => dialog.current?.showModal()}>
          <LogoutMenuIcon /> Đăng xuất
        </button>
      </div>
      <dialog ref={dialog} className="hf-confirm-modal" aria-labelledby="hf-logout-dialog-title"
        onCancel={event => { if (busy) event.preventDefault(); }} onClose={close}>
        <h3 id="hf-logout-dialog-title">Xác nhận đăng xuất</h3>
        <p>Bạn có chắc chắn muốn đăng xuất khỏi tài khoản <strong>{user?.hoTen || user?.email}</strong> không?</p>
        <div className="hf-confirm-actions">
          <button type="button" className="hf-confirm-cancel" disabled={busy} onClick={() => dialog.current?.close()}>
            Hủy
          </button>
          <button type="button" className="hf-confirm-logout" disabled={busy} onClick={confirmLogout}>
            {busy ? "Đang đăng xuất…" : "Đăng xuất"}
          </button>
        </div>
      </dialog>
    </>
  );
}
