import { useEffect, useRef, useState, type FormEvent } from "react";
import { generateIdempotencyKey, taoTaiKhoan } from "@/services/adminService";
import type { TaiKhoanQuanTri, VaiTroTaiKhoan } from "@/types/admin";
import type { ApiErrorResponse } from "@/types/api";
import { LOI_MAT_KHAU, matKhauHopLe } from "@/utils/matKhau";
import "./tao-tai-khoan.css";

interface Props {
  userId: string;
  onClose: () => void;
  onCreated: (account: TaiKhoanQuanTri, resendNeeded: boolean) => void;
}

const roles: Record<VaiTroTaiKhoan, string> = {
  nguoi_dung: "Người dùng",
  kiem_duyet_vien: "Kiểm duyệt viên",
  quan_tri_vien: "Quản trị viên",
};

export function TaoTaiKhoanModal({ userId, onClose, onCreated }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [role, setRole] = useState<VaiTroTaiKhoan>("nguoi_dung");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef(new Map<string, string>());

  useEffect(() => {
    const node = dialog.current!;
    node.showModal();
    return () => node.close();
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) ?? "");
    const email = value("email").trim().toLowerCase();
    const hoTen = value("hoTen").trim();
    const soDienThoai = value("soDienThoai").trim() || undefined;
    const matKhau = value("matKhau");
    if (!hoTen) return setError("Vui lòng nhập họ tên.");
    if (soDienThoai && /\s/.test(soDienThoai)) return setError("Số điện thoại không được chứa khoảng trắng.");
    if (!matKhauHopLe(matKhau)) return setError(LOI_MAT_KHAU);
    if (matKhau !== value("confirm")) return setError("Hai mật khẩu chưa khớp.");

    // Chỉ giữ mã yêu cầu qua lần tải lại trang. Không lưu mật khẩu hay bản sao biểu mẫu.
    const slot = `se214.create-account.${userId}.${email}`;
    let key = pending.current.get(slot) ?? generateIdempotencyKey();
    try {
      key = sessionStorage.getItem(slot) || key;
      sessionStorage.setItem(slot, key);
    } catch { /* Nếu trình duyệt chặn bộ nhớ, giữ mã trong modal. */ }
    pending.current.set(slot, key);
    const clear = () => {
      pending.current.delete(slot);
      try { sessionStorage.removeItem(slot); } catch { /* Không có bộ nhớ phiên. */ }
    };

    setBusy(true);
    setError("");
    try {
      const result = await taoTaiKhoan({ email, hoTen, soDienThoai, vaiTro: role, matKhau }, key);
      clear();
      onCreated(result.account, result.resendNeeded);
    } catch (err) {
      const apiError = err as ApiErrorResponse;
      if (apiError.status === 400 || apiError.code === "EMAIL_DA_TON_TAI") clear();
      if (apiError.code === "XUNG_DOT_MA_Y_DINH") {
        setError("Email này có yêu cầu trước đó. Hãy nhập lại đúng thông tin ban đầu để tiếp tục.");
      } else if (apiError.code === "EMAIL_DA_TON_TAI") {
        setError("Email này đã được đăng ký. Hãy kiểm tra tài khoản hiện có.");
      } else if (apiError.status >= 500 || apiError.code === "NETWORK_ERROR") {
        setError("Chưa xác nhận được kết quả. Giữ nguyên thông tin và thử lại sau 30 giây.");
      } else {
        setError(apiError.truongLoi?.[0]?.thongDiep || apiError.message || "Không thể tạo tài khoản.");
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <dialog className="staff-modal create-account" ref={dialog} aria-labelledby="create-account-title"
      onCancel={event => { event.preventDefault(); if (!busy) onClose(); }}>
      <form onSubmit={submit} autoComplete="off">
        <div className="staff-modal-header">
          <h3 id="create-account-title">Tạo tài khoản</h3>
          <button type="button" aria-label="Đóng" className="staff-btn staff-btn-outline" disabled={busy} onClick={onClose}>×</button>
        </div>
        <fieldset disabled={busy} className="staff-modal-body">
          <label>Họ và tên
            <input className="staff-input" name="hoTen" required maxLength={100} placeholder="Nhập họ và tên" />
          </label>
          <label>Email
            <input className="staff-input" name="email" required type="email" maxLength={254} placeholder="name@example.com" />
          </label>
          <div className="create-account-pair">
            <label>Số điện thoại (tùy chọn)
              <input className="staff-input" type="tel" name="soDienThoai" maxLength={32} />
            </label>
            <label>Vai trò
              <select className="staff-select" value={role} onChange={e => setRole(e.target.value as VaiTroTaiKhoan)}>
                {Object.entries(roles).map(([id, label]) => <option key={id} value={id}>{label}</option>)}
              </select>
            </label>
          </div>
          {role === "quan_tri_vien" && (
            <label className="create-admin-confirm">
              <input type="checkbox" required /> Tôi xác nhận cấp quyền quản trị tài khoản và tài chính.
            </label>
          )}
          <div className="create-account-pair">
            <label>Mật khẩu ban đầu
              <input className="staff-input" type="password" autoComplete="new-password" name="matKhau" required
                aria-describedby="create-password-hint" />
            </label>
            <label>Nhập lại mật khẩu
              <input className="staff-input" type="password" autoComplete="new-password" name="confirm" required />
            </label>
          </div>
          <small id="create-password-hint">Từ 8 ký tự, tối đa 72 byte UTF-8.</small>
          <p>Chủ tài khoản cần xác minh email trước khi đăng nhập. Hãy chuyển mật khẩu ban đầu qua kênh riêng và đề nghị họ đổi mật khẩu ngay.</p>
          {error && <p role="alert">{error}</p>}
        </fieldset>
        <div className="staff-modal-footer">
          <button type="button" className="staff-btn staff-btn-outline" onClick={onClose} disabled={busy}>Hủy</button>
          <button type="submit" className="staff-btn staff-btn-primary" disabled={busy}>
            {busy ? "Đang tạo…" : "Tạo tài khoản"}
          </button>
        </div>
      </form>
    </dialog>
  );
}
