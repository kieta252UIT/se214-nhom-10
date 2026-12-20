import { useSearchParams } from "react-router";
import { useCallback, useEffect, useState } from "react";
import { TaoTaiKhoanModal } from "@/components/admin/TaoTaiKhoanModal";
import { DieuChinhViModal } from "@/components/admin/DieuChinhViModal";
import { toast } from "@/stores/useToastStore";
import { listPendingWalletAdjustIntents } from "@/utils/adminWalletAdjustIntent";
import { useAuthStore } from "@/stores/useAuthStore";
import {
  capNhatTaiKhoan,
  generateIdempotencyKey,
  layDanhSachTaiKhoan,
  layDanhSachYeuCauKhoa,
  moKhoaTaiKhoan,
  quyetDinhYeuCauKhoa,
} from "@/services/adminService";
import type {
  CapNhatTaiKhoanBody,
  TaiKhoanQuanTri,
  TrangThaiYeuCauKhoa,
  VaiTroTaiKhoan,
  YeuCauKhoaTaiKhoan,
} from "@/types/admin";

const PAGE_SIZE = 20;

type Tab = "ALL" | "PROPOSED_LOCK" | "LOCKED";

const requestStatusLabel: Record<TrangThaiYeuCauKhoa, string> = {
  cho_admin: "Chờ quyết định",
  da_duyet: "Đã chấp thuận",
  bi_tu_choi: "Đã từ chối",
};

function errorMessage(err: unknown): string {
  if (err && typeof err === "object" && "message" in err) {
    const m = (err as { message?: unknown }).message;
    if (typeof m === "string" && m) return m;
  }
  return "Đã có lỗi xảy ra. Vui lòng thử lại.";
}

function formatTime(value: string | null): string {
  if (!value) return "—";
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? value : d.toLocaleString("vi-VN");
}

const IDEM_PREFIX = "se214.admin.idem.";
type IdemKind = "edit" | "unlock" | "decision";

/** Ý định chờ của quản trị viên trong tab này (sống qua lần đăng nhập lại sau 401). */
function listPendingIntents(userId: string | undefined) {
  if (!userId) return [];
  const out: { kind: IdemKind; targetId: string; snapshot: unknown }[] = [];
  for (let i = 0; i < sessionStorage.length; i++) {
    const k = sessionStorage.key(i);
    const parts = k?.startsWith(IDEM_PREFIX) ? k.slice(IDEM_PREFIX.length).split(".") : [];
    if (parts.length !== 3 || parts[1] !== userId) continue;
    try {
      out.push({ kind: parts[0] as IdemKind, targetId: parts[2], snapshot: JSON.parse(sessionStorage.getItem(k!)!).snapshot });
    } catch {
      sessionStorage.removeItem(k!);
    }
  }
  return out;
}

/**
 * Một ý định ghi: key idempotency + body đã gửi.
 * Lần gửi chưa rõ kết quả -> giữ nguyên cả key lẫn body, form bị khóa; "Gửi lại" phát lại đúng request đó
 * (bỏ qua dữ liệu đang hiển thị), backend trả replay nếu đã áp dụng.
 * Chỉ mở khóa form khi chắc chắn chưa áp dụng: 4xx của lần gửi đầu, hoặc 409 nghiệp vụ (sau bước tra replay) của lần gửi lại.
 * Lỗi CSRF bị chặn trước bước tra replay nên không chứng minh gì: luôn giữ nguyên.
 * Ý định chờ lưu trong sessionStorage theo khóa riêng (loại, quản trị viên, đối tượng) kèm snapshot đối tượng,
 * để mở lại được sau khi đăng nhập lại kể cả khi đối tượng đã rời danh sách. Chủ động đóng modal = bỏ ý định đó.
 */
function useIdemIntent<T>(kind: IdemKind, userId: string | undefined) {
  type Req = { key: string; body: T };
  const [pending, setPending] = useState<Req | null>(null);
  const [target, setTarget] = useState<{ id: string; snapshot: unknown } | null>(null);
  const storeKey = (targetId: string) => `${IDEM_PREFIX}${kind}.${userId}.${targetId}`;
  const save = (req: Req | null) => {
    setPending(req);
    if (!userId || !target) return;
    if (req) sessionStorage.setItem(storeKey(target.id), JSON.stringify({ ...req, snapshot: target.snapshot }));
    else sessionStorage.removeItem(storeKey(target.id));
  };
  return {
    pending: pending !== null,
    /** Mở modal cho đối tượng; trả body đã lưu nếu còn ý định chờ của chính quản trị viên này với đối tượng này. */
    open: (targetId: string, snapshot: unknown): T | null => {
      setTarget({ id: targetId, snapshot });
      if (userId) {
        try {
          const saved = JSON.parse(sessionStorage.getItem(storeKey(targetId)) ?? "null");
          if (saved) {
            setPending({ key: saved.key, body: saved.body });
            return saved.body as T;
          }
        } catch {
          sessionStorage.removeItem(storeKey(targetId));
        }
      }
      setPending(null);
      return null;
    },
    reset: () => save(null),
    take: (build: () => T | null) => {
      if (pending) return pending;
      const body = build();
      return body === null ? null : { key: generateIdempotencyKey(), body };
    },
    failed: (req: Req, err: unknown) => {
      const { status, code } = (err ?? {}) as { status?: number; code?: string };
      const csrf = code === "CSRF_KHONG_HOP_LE" || code === "CSRF_INVALID";
      const retry = pending?.key === req.key;
      const notApplied = !csrf && status !== undefined && (retry ? status === 409 : status >= 400 && status < 500);
      save(notApplied ? null : req);
    },
  };
}

export function UserManagementPage() {
  const [params] = useSearchParams();
  const [tab, setTab] = useState<Tab>(params.get("tab") === "de-xuat" ? "PROPOSED_LOCK" : "ALL");
  const [roleFilter, setRoleFilter] = useState<"ALL" | VaiTroTaiKhoan>("ALL");
  const [statusFilter, setStatusFilter] = useState<"ALL" | "hoat_dong" | "bi_khoa">("ALL");
  const [searchInput, setSearchInput] = useState("");
  const [searchQuery, setSearchQuery] = useState("");
  const [page, setPage] = useState(0);
  const [reloadTick, setReloadTick] = useState(0);
  // Truy vấn đã tải thành công dữ liệu đang hiển thị; khác truy vấn hiện tại thì ẩn dữ liệu.
  const [loadedKey, setLoadedKey] = useState<string | null>(null);

  const [accounts, setAccounts] = useState<TaiKhoanQuanTri[]>([]);
  const [accountsTotal, setAccountsTotal] = useState(0);
  const [requests, setRequests] = useState<YeuCauKhoaTaiKhoan[]>([]);
  const [requestsTotal, setRequestsTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [creating, setCreating] = useState(false);

  // Modal sửa hồ sơ / vai trò
  const [editingAccount, setEditingAccount] = useState<TaiKhoanQuanTri | null>(null);
  const [editName, setEditName] = useState("");
  const [editPhone, setEditPhone] = useState("");
  const [editRole, setEditRole] = useState<VaiTroTaiKhoan>("nguoi_dung");
  const [editError, setEditError] = useState<string | null>(null);

  // Modal mở khóa
  const [unlockTarget, setUnlockTarget] = useState<TaiKhoanQuanTri | null>(null);
  const [unlockReason, setUnlockReason] = useState("");
  const [unlockEmailRef, setUnlockEmailRef] = useState("");
  const [unlockError, setUnlockError] = useState<string | null>(null);

  // Modal quyết định phiếu đề xuất khóa
  const [decisionTarget, setDecisionTarget] = useState<{
    request: YeuCauKhoaTaiKhoan;
    decision: "chap_thuan" | "tu_choi";
  } | null>(null);
  const [decisionReason, setDecisionReason] = useState("");
  const [decisionError, setDecisionError] = useState<string | null>(null);

  // Modal điều chỉnh ví tài khoản Người dùng (UC-24, S3-08)
  const [adjustWalletTarget, setAdjustWalletTarget] = useState<{
    id: string;
    email: string;
    hoTen: string;
  } | null>(null);
  const [pendingWalletTick, setPendingWalletTick] = useState(0);

  const [submitting, setSubmitting] = useState(false);
  const userId = useAuthStore((state) => state.user?.id);
  const editIntent = useIdemIntent<CapNhatTaiKhoanBody>("edit", userId);
  const unlockIntent = useIdemIntent<{ lyDo: string; canCuEmail: string }>("unlock", userId);
  const decisionIntent = useIdemIntent<{ quyetDinh: "chap_thuan" | "tu_choi"; lyDo: string }>("decision", userId);

  // Debounce tìm kiếm
  useEffect(() => {
    const t = setTimeout(() => {
      setSearchQuery(searchInput.trim());
      setPage(0);
    }, 400);
    return () => clearTimeout(t);
  }, [searchInput]);

  const reload = useCallback(() => setReloadTick((n) => n + 1), []);

  const queryKey = `${tab}|${page}|${searchQuery}|${roleFilter}|${statusFilter}`;

  // Tải dữ liệu theo tab / bộ lọc / trang
  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setLoadError(null);

    const run = async () => {
      try {
        if (tab === "PROPOSED_LOCK") {
          const res = await layDanhSachYeuCauKhoa({
            trangThai: "cho_admin",
            trang: page,
            kichThuoc: PAGE_SIZE,
          });
          if (cancelled) return;
          const last = Math.max(0, Math.ceil(res.tongSo / PAGE_SIZE) - 1);
          if (page > last) {
            setPage(last); // trang hiện tại không còn dữ liệu: lùi về trang cuối hợp lệ rồi tải lại
            return;
          }
          setRequests(res.noiDung);
          setRequestsTotal(res.tongSo);
          setLoadedKey(queryKey);
        } else {
          const res = await layDanhSachTaiKhoan({
            tuKhoa: searchQuery || undefined,
            vaiTro: roleFilter === "ALL" ? undefined : roleFilter,
            trangThai: tab === "LOCKED" ? "bi_khoa" : statusFilter === "ALL" ? undefined : statusFilter,
            trang: page,
            kichThuoc: PAGE_SIZE,
          });
          if (cancelled) return;
          const last = Math.max(0, Math.ceil(res.tongSo / PAGE_SIZE) - 1);
          if (page > last) {
            setPage(last); // trang hiện tại không còn dữ liệu: lùi về trang cuối hợp lệ rồi tải lại
            return;
          }
          setAccounts(res.noiDung);
          setAccountsTotal(res.tongSo);
          setLoadedKey(queryKey);
        }
      } catch (err) {
        if (cancelled) return;
        setLoadedKey(null);
        setLoadError(errorMessage(err));
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    void run();
    return () => {
      cancelled = true;
    };
  }, [tab, page, searchQuery, roleFilter, statusFilter, reloadTick, queryKey]);

  const changeTab = (next: Tab) => {
    setTab(next);
    setPage(0);
  };

  const ready = loadedKey === queryKey;
  const shownAccounts = ready ? accounts : [];
  const shownRequests = ready ? requests : [];
  const total = !ready ? 0 : tab === "PROPOSED_LOCK" ? requestsTotal : accountsTotal;
  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const openUnlock = (acc: TaiKhoanQuanTri) => {
    const saved = unlockIntent.open(acc.id, acc);
    setUnlockTarget(acc);
    setUnlockReason(saved?.lyDo ?? "");
    setUnlockEmailRef(saved?.canCuEmail ?? "");
    setUnlockError(null);
  };

  const openDecision = (req: YeuCauKhoaTaiKhoan, decision: "chap_thuan" | "tu_choi") => {
    const saved = decisionIntent.open(req.id, req);
    setDecisionTarget({ request: req, decision: saved?.quyetDinh ?? decision });
    setDecisionReason(saved?.lyDo ?? "");
    setDecisionError(null);
  };

  const pendingIntents = listPendingIntents(userId);
  const pendingWalletIntents = pendingWalletTick >= 0 ? listPendingWalletAdjustIntents(userId) : [];

  const openEdit = (acc: TaiKhoanQuanTri) => {
    const saved = editIntent.open(acc.id, acc);
    setEditingAccount(acc);
    setEditName(saved?.hoTen ?? acc.hoTen);
    setEditPhone(saved?.soDienThoai ?? acc.soDienThoai ?? "");
    setEditRole(saved?.vaiTro ?? acc.vaiTro);
    setEditError(null);
  };

  const handleSaveEdit = async () => {
    if (!editingAccount || submitting) return;
    const req = editIntent.take(() => {
      const body: CapNhatTaiKhoanBody = {};
      if (editName.trim() !== editingAccount.hoTen) body.hoTen = editName.trim();
      if (editPhone.trim() !== (editingAccount.soDienThoai ?? "")) body.soDienThoai = editPhone.trim();
      if (editRole !== editingAccount.vaiTro) body.vaiTro = editRole;
      if (Object.keys(body).length === 0) {
        setEditError("Chưa có thay đổi nào để lưu.");
        return null;
      }
      if (body.hoTen === "") {
        setEditError("Họ tên không được để trống.");
        return null;
      }
      return body;
    });
    if (!req) return;
    setSubmitting(true);
    setEditError(null);
    try {
      await capNhatTaiKhoan(editingAccount.id, req.body, req.key);
      editIntent.reset();
      toast.success(`Đã cập nhật tài khoản ${editingAccount.email}.`, "Cập nhật tài khoản");
      setEditingAccount(null);
      reload();
    } catch (err) {
      editIntent.failed(req, err);
      reload();
      const msg = errorMessage(err);
      setEditError(msg);
      toast.error(msg, "Cập nhật thất bại");
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmUnlock = async () => {
    if (!unlockTarget || submitting) return;
    const req = unlockIntent.take(() => {
      if (!unlockReason.trim() || !unlockEmailRef.trim()) {
        setUnlockError("Vui lòng nhập đầy đủ lý do mở khóa và căn cứ email kháng cáo.");
        return null;
      }
      const body = { lyDo: unlockReason.trim(), canCuEmail: unlockEmailRef.trim() };
      return body;
    });
    if (!req) return;
    setSubmitting(true);
    setUnlockError(null);
    try {
      await moKhoaTaiKhoan(unlockTarget.id, req.body, req.key);
      unlockIntent.reset();
      toast.success(
        `Đã mở khóa tài khoản ${unlockTarget.email}. Người dùng có thể đăng nhập trở lại.`,
        "Đã mở khóa tài khoản"
      );
      setUnlockTarget(null);
      setUnlockReason("");
      setUnlockEmailRef("");
      reload();
    } catch (err) {
      unlockIntent.failed(req, err);
      reload();
      const msg = errorMessage(err);
      setUnlockError(msg);
      toast.error(msg, "Mở khóa thất bại");
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmDecision = async () => {
    if (!decisionTarget || submitting) return;
    const req = decisionIntent.take(() => {
      if (!decisionReason.trim()) {
        setDecisionError("Vui lòng nhập lý do quyết định.");
        return null;
      }
      const body = { quyetDinh: decisionTarget.decision, lyDo: decisionReason.trim() };
      return body;
    });
    if (!req) return;
    setSubmitting(true);
    setDecisionError(null);
    try {
      await quyetDinhYeuCauKhoa(decisionTarget.request.id, req.body, req.key);
      decisionIntent.reset();
      if (decisionTarget.decision === "chap_thuan") {
        toast.warning(
          `Đã khóa tài khoản ${decisionTarget.request.taiKhoanBiDeXuat.email} và thu hồi các phiên đăng nhập.`,
          "Đã chấp thuận đề xuất khóa"
        );
      } else {
        toast.success("Đã từ chối phiếu đề xuất khóa.", "Đã từ chối đề xuất");
      }
      setDecisionTarget(null);
      setDecisionReason("");
      reload();
    } catch (err) {
      decisionIntent.failed(req, err);
      reload();
      const msg = errorMessage(err);
      setDecisionError(msg);
      toast.error(msg, "Xử lý phiếu thất bại");
    } finally {
      setSubmitting(false);
    }
  };

  const renderRoleBadge = (role: VaiTroTaiKhoan) => {
    if (role === "quan_tri_vien") return <span className="staff-badge blue">Quản trị viên</span>;
    if (role === "kiem_duyet_vien") return <span className="staff-badge green">Kiểm duyệt viên</span>;
    return <span className="staff-badge slate">Người dùng</span>;
  };

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Quản lý Tài khoản & Phân quyền</h1>
          <p>
            Tạo tài khoản, phân quyền và xử lý đề xuất khóa từ kiểm duyệt viên.
          </p>
        </div>
        <button type="button" className="staff-btn staff-btn-primary" onClick={() => setCreating(true)}>
          <span aria-hidden="true">＋</span> Tạo tài khoản
        </button>
      </div>

      {creating && userId && (
        <TaoTaiKhoanModal
          userId={userId}
          onClose={() => setCreating(false)}
          onCreated={(account, resendNeeded) => {
            setCreating(false);
            changeTab("ALL");
            setRoleFilter("ALL");
            setStatusFilter("ALL");
            const keyword = account.email.slice(0, 100);
            setSearchInput(keyword);
            setSearchQuery(keyword);
            reload();
            if (resendNeeded) {
              toast.warning("Tài khoản đã được tạo. Chủ tài khoản cần yêu cầu gửi lại email tại trang xác minh.", "Chưa gửi được email");
            } else {
              toast.success(`Đã tạo tài khoản ${account.email}. Chủ tài khoản cần xác minh email trước khi đăng nhập.`);
            }
          }}
        />
      )}

      <div
        style={{
          backgroundColor: "#f8fafc",
          border: "1px solid #e2e8f0",
          borderRadius: "8px",
          padding: "0.75rem 1rem",
          fontSize: "0.82rem",
          color: "#475569",
          marginBottom: "1rem",
        }}
      >
        Tài khoản chỉ bị khóa thông qua việc chấp thuận phiếu đề xuất khóa của Kiểm duyệt viên.
      </div>

      <div className="staff-subtabs">
        <button
          type="button"
          className={`staff-subtab-btn ${tab === "ALL" ? "active" : ""}`}
          onClick={() => changeTab("ALL")}
        >
          Tất cả tài khoản
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${tab === "PROPOSED_LOCK" ? "active" : ""}`}
          onClick={() => changeTab("PROPOSED_LOCK")}
        >
          Phiếu đề xuất khóa
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${tab === "LOCKED" ? "active" : ""}`}
          onClick={() => changeTab("LOCKED")}
        >
          Tài khoản đang bị khóa
        </button>
      </div>

      {tab !== "PROPOSED_LOCK" && (
        <div className="staff-filter-bar">
          <div className="staff-filter-field" style={{ flex: 2 }}>
            <label htmlFor="acc-search">Tìm theo Email, Họ tên hoặc Số điện thoại</label>
            <input
              id="acc-search"
              maxLength={100}
              type="text"
              className="staff-input"
              placeholder="Nhập email, tên hoặc số điện thoại..."
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
            />
          </div>

          <div className="staff-filter-field">
            <label htmlFor="acc-role-filter">Lọc theo vai trò</label>
            <select
              id="acc-role-filter"
              className="staff-select"
              value={roleFilter}
              onChange={(e) => {
                setRoleFilter(e.target.value as "ALL" | VaiTroTaiKhoan);
                setPage(0);
              }}
            >
              <option value="ALL">Tất cả vai trò</option>
              <option value="quan_tri_vien">Quản trị viên</option>
              <option value="kiem_duyet_vien">Kiểm duyệt viên</option>
              <option value="nguoi_dung">Người dùng</option>
            </select>
          </div>

          {tab === "ALL" && (
            <div className="staff-filter-field">
              <label htmlFor="acc-status-filter">Lọc theo trạng thái</label>
              <select
                id="acc-status-filter"
                className="staff-select"
                value={statusFilter}
                onChange={(e) => {
                  setStatusFilter(e.target.value as "ALL" | "hoat_dong" | "bi_khoa");
                  setPage(0);
                }}
              >
                <option value="ALL">Tất cả trạng thái</option>
                <option value="hoat_dong">Đang hoạt động</option>
                <option value="bi_khoa">Đã khóa</option>
              </select>
            </div>
          )}
        </div>
      )}

      {(pendingIntents.length > 0 || pendingWalletIntents.length > 0) && (
        <div className="staff-card" style={{ padding: "0.75rem 1rem", marginBottom: "1rem", borderColor: "#f59e0b" }}>
          <div style={{ fontSize: "0.85rem", color: "#b45309", marginBottom: "6px" }}>
            Thao tác chưa rõ kết quả. Mở lại và bấm "Gửi lại" để xác nhận (không áp dụng lần hai):
          </div>
          <div style={{ display: "flex", gap: "6px", flexWrap: "wrap" }}>
            {pendingIntents.map(({ kind, targetId, snapshot }) => {
              const acc = kind === "decision" ? (snapshot as YeuCauKhoaTaiKhoan).taiKhoanBiDeXuat : (snapshot as TaiKhoanQuanTri);
              const label = kind === "edit" ? "Cập nhật" : kind === "unlock" ? "Mở khóa" : "Quyết định phiếu khóa";
              return (
                <button
                  key={`${kind}.${targetId}`}
                  type="button"
                  className="staff-btn staff-btn-outline staff-btn-sm"
                  disabled={submitting}
                  onClick={() =>
                    kind === "edit"
                      ? openEdit(acc)
                      : kind === "unlock"
                        ? openUnlock(acc)
                        : openDecision(snapshot as YeuCauKhoaTaiKhoan, "chap_thuan")
                  }
                >
                  {label}: {acc.email}
                </button>
              );
            })}
            {pendingWalletIntents.map((intent) => (
              <button
                key={`walletAdjust.${intent.accountId}`}
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={submitting}
                onClick={() =>
                  setAdjustWalletTarget({
                    id: intent.accountId,
                    email: intent.accountEmail || intent.accountId,
                    hoTen: intent.accountName || "",
                  })
                }
              >
                Điều chỉnh ví: {intent.accountEmail || intent.accountId}
              </button>
            ))}
          </div>
        </div>
      )}

      <div className="staff-card">
        <div className="staff-card-header">
          <div>
            <h3 className="staff-card-title">
              {tab === "PROPOSED_LOCK" ? "Phiếu đề xuất khóa đang chờ quyết định" : "Danh sách tài khoản hệ thống"} ({total})
            </h3>
            <p className="staff-card-subtitle">
              Khi tài khoản bị khóa, toàn bộ các phiên đăng nhập đang mở của tài khoản đó sẽ bị thu hồi.
            </p>
          </div>
        </div>

        {loadError && (
          <div style={{ color: "#dc2626", padding: "0.75rem 1rem", fontSize: "0.85rem" }}>{loadError}</div>
        )}
        {loading && (
          <div style={{ color: "#64748b", padding: "0.75rem 1rem", fontSize: "0.85rem" }}>Đang tải dữ liệu...</div>
        )}

        <div className="staff-table-wrap">
          {tab === "PROPOSED_LOCK" ? (
            <table className="staff-table">
              <thead>
                <tr>
                  <th>Tài khoản bị đề xuất</th>
                  <th>Người đề xuất</th>
                  <th>Lý do đề xuất</th>
                  <th>Số tin vi phạm</th>
                  <th>Sự kiện vi phạm</th>
                  <th>Thời gian tạo</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {shownRequests.map((req) => (
                  <tr key={req.id}>
                    <td>
                      <div style={{ fontWeight: 700, color: "#0f172a" }}>{req.taiKhoanBiDeXuat.hoTen}</div>
                      <div style={{ fontSize: "0.78rem", color: "#475569" }}>{req.taiKhoanBiDeXuat.email}</div>
                    </td>
                    <td>{req.nguoiDeXuatHoTen ?? req.nguoiDeXuatId}</td>
                    <td style={{ maxWidth: "260px", fontSize: "0.82rem" }}>{req.lyDoDeXuat}</td>
                    <td>{req.canCu.soTinViPham}</td>
                    <td style={{ maxWidth: "260px", fontSize: "0.78rem" }}>
                      {req.canCu.suKienViPham.length === 0 ? (
                        <span style={{ color: "#94a3b8" }}>—</span>
                      ) : (
                        <ul style={{ margin: 0, paddingLeft: "1rem" }}>
                          {req.canCu.suKienViPham.map((ev) => (
                            <li key={ev.id}>
                              Tin {ev.tinId} · {formatTime(ev.thoiDiem)} · {ev.baoCaoIds.length} báo cáo
                              {req.canCu.suKienViPhamDaChon.includes(ev.id) ? " (đã chọn)" : ""}
                            </li>
                          ))}
                        </ul>
                      )}
                    </td>
                    <td>{formatTime(req.taoLuc)}</td>
                    <td>
                      <div style={{ display: "flex", gap: "6px", flexWrap: "wrap" }}>
                        <button
                          type="button"
                          className="staff-btn staff-btn-danger staff-btn-sm"
                          disabled={submitting}
                          onClick={() => openDecision(req, "chap_thuan")}
                        >
                          Chấp thuận khóa
                        </button>
                        <button
                          type="button"
                          className="staff-btn staff-btn-outline staff-btn-sm"
                          disabled={submitting}
                          onClick={() => openDecision(req, "tu_choi")}
                        >
                          Từ chối
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
                {!loading && !loadError && shownRequests.length === 0 && (
                  <tr>
                    <td colSpan={7} style={{ textAlign: "center", color: "#94a3b8" }}>
                      Không có phiếu đề xuất khóa nào đang chờ.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          ) : (
            <table className="staff-table">
              <thead>
                <tr>
                  <th>Họ tên & Email</th>
                  <th>Số điện thoại</th>
                  <th>Vai trò</th>
                  <th>Trạng thái</th>
                  <th>Email xác minh</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {shownAccounts.map((acc) => (
                  <tr key={acc.id}>
                    <td>
                      <div style={{ fontWeight: 700, color: "#0f172a" }}>{acc.hoTen}</div>
                      <div style={{ fontSize: "0.78rem", color: "#475569" }}>{acc.email}</div>
                    </td>
                    <td>{acc.soDienThoai ?? "—"}</td>
                    <td>{renderRoleBadge(acc.vaiTro)}</td>
                    <td>
                      {acc.trangThai === "hoat_dong" ? (
                        <span className="staff-badge green">Đang hoạt động</span>
                      ) : (
                        <span className="staff-badge red">Đã khóa</span>
                      )}
                    </td>
                    <td>{acc.emailDaXacMinh ? "Đã xác minh" : "Chưa xác minh"}</td>
                    <td>
                      <div style={{ display: "flex", gap: "6px", flexWrap: "wrap" }}>
                        <button
                          type="button"
                          className="staff-btn staff-btn-outline staff-btn-sm"
                          disabled={submitting}
                          onClick={() => openEdit(acc)}
                        >
                          Sửa / Phân quyền
                        </button>
                        {acc.vaiTro === "nguoi_dung" && (
                          <button
                            type="button"
                            className="staff-btn staff-btn-primary staff-btn-sm"
                            disabled={submitting}
                            onClick={() => setAdjustWalletTarget(acc)}
                          >
                            Điều chỉnh ví
                          </button>
                        )}
                        {acc.trangThai === "bi_khoa" && (
                          <button
                            type="button"
                            className="staff-btn staff-btn-success staff-btn-sm"
                            disabled={submitting}
                            onClick={() => openUnlock(acc)}
                          >
                            Mở khóa
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
                {!loading && !loadError && shownAccounts.length === 0 && (
                  <tr>
                    <td colSpan={6} style={{ textAlign: "center", color: "#94a3b8" }}>
                      Không tìm thấy tài khoản phù hợp.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          )}
        </div>

        <div style={{ display: "flex", gap: "8px", alignItems: "center", justifyContent: "flex-end", padding: "0.75rem 1rem" }}>
          <button
            type="button"
            className="staff-btn staff-btn-outline staff-btn-sm"
            disabled={loading || page === 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
          >
            Trang trước
          </button>
          <span style={{ fontSize: "0.82rem", color: "#475569" }}>
            Trang {page + 1} / {totalPages}
          </span>
          <button
            type="button"
            className="staff-btn staff-btn-outline staff-btn-sm"
            disabled={loading || page + 1 >= totalPages}
            onClick={() => setPage((p) => p + 1)}
          >
            Trang sau
          </button>
        </div>
      </div>

      {/* Modal Cập nhật thông tin & Đổi vai trò */}
      {editingAccount && (
        <div className="staff-modal-backdrop" role="dialog" aria-modal="true">
          <div className="staff-modal">
            <div className="staff-modal-header">
              <h3>Cập nhật & Phân quyền tài khoản</h3>
              <button
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={submitting}
                onClick={() => {
                  editIntent.reset();
                  setEditingAccount(null);
                }}
              >
                Đóng
              </button>
            </div>
            <div className="staff-modal-body">
              <div style={{ fontSize: "0.85rem", color: "#475569" }}>
                Đang chỉnh sửa tài khoản: <strong>{editingAccount.email}</strong>
              </div>
              <div className="staff-filter-field">
                <label htmlFor="edit-acc-name">Họ và tên</label>
                <input
                  id="edit-acc-name"
                  maxLength={100}
                  disabled={submitting || editIntent.pending}
                  type="text"
                  className="staff-input"
                  value={editName}
                  onChange={(e) => setEditName(e.target.value)}
                />
              </div>
              <div className="staff-filter-field">
                <label htmlFor="edit-acc-phone">Số điện thoại</label>
                <input
                  id="edit-acc-phone"
                  maxLength={32}
                  disabled={submitting || editIntent.pending}
                  type="text"
                  className="staff-input"
                  value={editPhone}
                  onChange={(e) => setEditPhone(e.target.value)}
                />
              </div>
              <div className="staff-filter-field">
                <label htmlFor="edit-acc-role">Vai trò hệ thống</label>
                <select
                  id="edit-acc-role"
                  disabled={submitting || editIntent.pending}
                  className="staff-select"
                  value={editRole}
                  onChange={(e) => setEditRole(e.target.value as VaiTroTaiKhoan)}
                >
                  <option value="nguoi_dung">Người dùng</option>
                  <option value="kiem_duyet_vien">Kiểm duyệt viên</option>
                  <option value="quan_tri_vien">Quản trị viên</option>
                </select>
              </div>
              {editError && <div style={{ color: "#dc2626", fontSize: "0.82rem" }}>{editError}</div>}
              {editIntent.pending && (
                <div style={{ color: "#b45309", fontSize: "0.82rem" }}>
                  Chưa rõ kết quả lần gửi trước. "Gửi lại" sẽ gửi đúng nội dung cũ; muốn đổi nội dung thì đóng và kiểm tra lại danh sách.
                </div>
              )}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => {
                  editIntent.reset();
                  setEditingAccount(null);
                }}
              >
                Hủy
              </button>
              <button
                type="button"
                className="staff-btn staff-btn-dark"
                disabled={submitting}
                onClick={() => void handleSaveEdit()}
              >
                {submitting ? "Đang lưu..." : editIntent.pending ? "Gửi lại" : "Lưu cập nhật"}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Mở khóa */}
      {unlockTarget && (
        <div className="staff-modal-backdrop" role="dialog" aria-modal="true">
          <div className="staff-modal">
            <div className="staff-modal-header">
              <h3>Mở khóa tài khoản</h3>
              <button
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={submitting}
                onClick={() => {
                  unlockIntent.reset();
                  setUnlockTarget(null);
                }}
              >
                Đóng
              </button>
            </div>
            <div className="staff-modal-body">
              <div
                style={{
                  backgroundColor: "#f8fafc",
                  padding: "0.85rem",
                  borderRadius: "8px",
                  border: "1px solid #e2e8f0",
                  fontSize: "0.85rem",
                }}
              >
                <div>
                  Tài khoản: <strong>{unlockTarget.hoTen}</strong> ({unlockTarget.email})
                </div>
                <div style={{ color: "#0369a1", marginTop: "4px" }}>
                  Kháng cáo được tiếp nhận qua email bên ngoài hệ thống. Vui lòng ghi lại tham chiếu email kháng cáo
                  (người gửi, ngày nhận, tiêu đề) làm căn cứ mở khóa.
                </div>
              </div>
              <div>
                <label
                  htmlFor="unlock-reason"
                  style={{ display: "block", fontSize: "0.82rem", fontWeight: 600, marginBottom: "6px" }}
                >
                  Lý do mở khóa *
                </label>
                <textarea
                  id="unlock-reason"
                  rows={3}
                  maxLength={1000}
                  className="staff-textarea"
                  disabled={submitting || unlockIntent.pending}
                  placeholder="Nhập lý do mở khóa để lưu vào nhật ký hệ thống..."
                  value={unlockReason}
                  onChange={(e) => setUnlockReason(e.target.value)}
                />
              </div>
              <div>
                <label
                  htmlFor="unlock-email-ref"
                  style={{ display: "block", fontSize: "0.82rem", fontWeight: 600, marginBottom: "6px" }}
                >
                  Căn cứ email kháng cáo *
                </label>
                <textarea
                  id="unlock-email-ref"
                  rows={3}
                  maxLength={1000}
                  className="staff-textarea"
                  disabled={submitting || unlockIntent.pending}
                  placeholder="Ví dụ: Email kháng cáo ngày 18/11 từ user@example.com, tiêu đề..."
                  value={unlockEmailRef}
                  onChange={(e) => setUnlockEmailRef(e.target.value)}
                />
              </div>
              {unlockError && <div style={{ color: "#dc2626", fontSize: "0.82rem" }}>{unlockError}</div>}
              {unlockIntent.pending && (
                <div style={{ color: "#b45309", fontSize: "0.82rem" }}>
                  Chưa rõ kết quả lần gửi trước. "Gửi lại" sẽ gửi đúng nội dung cũ; muốn đổi nội dung thì đóng và kiểm tra lại danh sách.
                </div>
              )}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => {
                  unlockIntent.reset();
                  setUnlockTarget(null);
                }}
              >
                Hủy
              </button>
              <button
                type="button"
                className="staff-btn staff-btn-success"
                disabled={submitting}
                onClick={() => void handleConfirmUnlock()}
              >
                {submitting ? "Đang xử lý..." : unlockIntent.pending ? "Gửi lại" : "Xác nhận Mở khóa"}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Quyết định phiếu đề xuất khóa */}
      {decisionTarget && (
        <div className="staff-modal-backdrop" role="dialog" aria-modal="true">
          <div className="staff-modal">
            <div className="staff-modal-header">
              <h3>
                {decisionTarget.decision === "chap_thuan"
                  ? "Chấp thuận khóa tài khoản"
                  : "Từ chối phiếu đề xuất khóa"}
              </h3>
              <button
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={submitting}
                onClick={() => {
                  decisionIntent.reset();
                  setDecisionTarget(null);
                }}
              >
                Đóng
              </button>
            </div>
            <div className="staff-modal-body">
              <div
                style={{
                  backgroundColor: "#f8fafc",
                  padding: "0.85rem",
                  borderRadius: "8px",
                  border: "1px solid #e2e8f0",
                  fontSize: "0.85rem",
                }}
              >
                <div>
                  Tài khoản: <strong>{decisionTarget.request.taiKhoanBiDeXuat.hoTen}</strong> (
                  {decisionTarget.request.taiKhoanBiDeXuat.email})
                </div>
                <div style={{ marginTop: "4px" }}>
                  Lý do đề xuất: {decisionTarget.request.lyDoDeXuat}
                </div>
                <div style={{ marginTop: "4px", color: "#64748b" }}>
                  Trạng thái phiếu: {requestStatusLabel[decisionTarget.request.trangThai]}
                </div>
                {decisionTarget.decision === "chap_thuan" && (
                  <div style={{ color: "#dc2626", marginTop: "4px", fontWeight: 600 }}>
                    Khi chấp thuận, tài khoản sẽ bị khóa và tự động đăng xuất khỏi tất cả các thiết bị đang mở.
                  </div>
                )}
              </div>
              <div>
                <label
                  htmlFor="decision-reason"
                  style={{ display: "block", fontSize: "0.82rem", fontWeight: 600, marginBottom: "6px" }}
                >
                  Lý do quyết định *
                </label>
                <textarea
                  id="decision-reason"
                  rows={4}
                  maxLength={1000}
                  className="staff-textarea"
                  disabled={submitting || decisionIntent.pending}
                  placeholder="Nhập lý do quyết định để lưu vào nhật ký hệ thống..."
                  value={decisionReason}
                  onChange={(e) => setDecisionReason(e.target.value)}
                />
              </div>
              {decisionError && <div style={{ color: "#dc2626", fontSize: "0.82rem" }}>{decisionError}</div>}
              {decisionIntent.pending && (
                <div style={{ color: "#b45309", fontSize: "0.82rem" }}>
                  Chưa rõ kết quả lần gửi trước. "Gửi lại" sẽ gửi đúng nội dung cũ; muốn đổi nội dung thì đóng và kiểm tra lại danh sách.
                </div>
              )}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => {
                  decisionIntent.reset();
                  setDecisionTarget(null);
                }}
              >
                Hủy
              </button>
              <button
                type="button"
                className={`staff-btn ${decisionTarget.decision === "chap_thuan" ? "staff-btn-danger" : "staff-btn-dark"}`}
                disabled={submitting}
                onClick={() => void handleConfirmDecision()}
              >
                {submitting
                  ? "Đang xử lý..."
                  : decisionIntent.pending
                  ? "Gửi lại"
                  : decisionTarget.decision === "chap_thuan"
                    ? "Xác nhận Khóa tài khoản"
                    : "Xác nhận Từ chối"}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Điều chỉnh ví tài khoản Người dùng (UC-24, S3-08) */}
      {adjustWalletTarget && (
        <DieuChinhViModal
          accountId={adjustWalletTarget.id}
          accountEmail={adjustWalletTarget.email}
          accountName={adjustWalletTarget.hoTen}
          onClose={() => setAdjustWalletTarget(null)}
          onPendingChange={() => setPendingWalletTick((n) => n + 1)}
        />
      )}
    </div>
  );
}
