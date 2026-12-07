import { useCallback, useEffect, useRef, useState } from "react";
import { toast } from "@/stores/useToastStore";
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

/**
 * Key idempotency gắn với payload đã gửi. Cùng payload -> giữ key; payload đổi -> key mới.
 * Lần trước chưa rõ kết quả (không phải 4xx) mà payload đổi -> checkFirst: phải tải lại trạng thái trước khi gửi.
 */
function useIdemIntent() {
  const ref = useRef<{ key: string; payload: string; rejected: boolean } | null>(null);
  return {
    reset: () => {
      ref.current = null;
    },
    prepare: (payload: string) => {
      const prev = ref.current;
      const same = !!prev && !prev.rejected && prev.payload === payload;
      return {
        key: same ? prev.key : generateIdempotencyKey(),
        checkFirst: !!prev && !prev.rejected && prev.payload !== payload,
      };
    },
    sent: (key: string, payload: string) => {
      ref.current = { key, payload, rejected: false };
    },
    failed: (err: unknown) => {
      const status = (err as { status?: number } | null)?.status;
      if (ref.current && status !== undefined && status >= 400 && status < 500) ref.current.rejected = true;
    },
  };
}

export function UserManagementPage() {
  const [tab, setTab] = useState<Tab>("ALL");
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

  const [submitting, setSubmitting] = useState(false);
  const editIntent = useIdemIntent();
  const unlockIntent = useIdemIntent();
  const decisionIntent = useIdemIntent();

  // Trả về key để gửi, hoặc null nếu lần gửi trước đã được áp dụng (đã đóng modal, không gửi lại).
  const prepareSend = async (
    intent: ReturnType<typeof useIdemIntent>,
    payload: string,
    isApplied: () => Promise<boolean>,
    close: () => void
  ): Promise<string | null> => {
    const { key, checkFirst } = intent.prepare(payload);
    if (checkFirst && (await isApplied())) {
      intent.reset();
      close();
      toast.info("Thao tác trước đó đã được áp dụng, không cần gửi lại.", "Đã áp dụng");
      reload();
      return null;
    }
    intent.sent(key, payload);
    return key;
  };

  const findAccount = async (acc: TaiKhoanQuanTri) =>
    (await layDanhSachTaiKhoan({ tuKhoa: acc.email, kichThuoc: PAGE_SIZE })).noiDung.find((a) => a.id === acc.id);

  // Phiếu đã rời khỏi hàng chờ (duyệt/từ chối) nếu không còn trong danh sách cho_admin.
  const isRequestDecided = async (id: string) => {
    for (let trang = 0; ; trang++) {
      const res = await layDanhSachYeuCauKhoa({ trangThai: "cho_admin", trang, kichThuoc: PAGE_SIZE });
      if (res.noiDung.some((r) => r.id === id)) return false;
      if ((trang + 1) * PAGE_SIZE >= res.tongSo) return true;
    }
  };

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

  const openEdit = (acc: TaiKhoanQuanTri) => {
    editIntent.reset();
    setEditingAccount(acc);
    setEditName(acc.hoTen);
    setEditPhone(acc.soDienThoai ?? "");
    setEditRole(acc.vaiTro);
    setEditError(null);
  };

  const handleSaveEdit = async () => {
    if (!editingAccount || submitting) return;
    const body: CapNhatTaiKhoanBody = {};
    if (editName.trim() !== editingAccount.hoTen) body.hoTen = editName.trim();
    if (editPhone.trim() !== (editingAccount.soDienThoai ?? "")) body.soDienThoai = editPhone.trim();
    if (editRole !== editingAccount.vaiTro) body.vaiTro = editRole;
    if (Object.keys(body).length === 0) {
      setEditError("Chưa có thay đổi nào để lưu.");
      return;
    }
    if (body.hoTen === "") {
      setEditError("Họ tên không được để trống.");
      return;
    }
    setSubmitting(true);
    setEditError(null);
    try {
      const key = await prepareSend(
        editIntent,
        JSON.stringify(body),
        async () => {
          const cur = await findAccount(editingAccount);
          return (
            !!cur &&
            (body.hoTen === undefined || cur.hoTen === body.hoTen) &&
            (body.soDienThoai === undefined || (cur.soDienThoai ?? "") === body.soDienThoai) &&
            (body.vaiTro === undefined || cur.vaiTro === body.vaiTro)
          );
        },
        () => setEditingAccount(null)
      );
      if (!key) return;
      await capNhatTaiKhoan(editingAccount.id, body, key);
      toast.success(`Đã cập nhật tài khoản ${editingAccount.email}.`, "Cập nhật tài khoản");
      setEditingAccount(null);
      reload();
    } catch (err) {
      editIntent.failed(err);
      const msg = errorMessage(err);
      setEditError(msg);
      toast.error(msg, "Cập nhật thất bại");
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmUnlock = async () => {
    if (!unlockTarget || submitting) return;
    if (!unlockReason.trim() || !unlockEmailRef.trim()) {
      setUnlockError("Vui lòng nhập đầy đủ lý do mở khóa và căn cứ email kháng cáo.");
      return;
    }
    setSubmitting(true);
    setUnlockError(null);
    const body = { lyDo: unlockReason.trim(), canCuEmail: unlockEmailRef.trim() };
    try {
      const key = await prepareSend(
        unlockIntent,
        JSON.stringify(body),
        async () => {
          const cur = await findAccount(unlockTarget);
          return !!cur && cur.trangThai !== "bi_khoa";
        },
        () => {
          setUnlockTarget(null);
          setUnlockReason("");
          setUnlockEmailRef("");
        }
      );
      if (!key) return;
      await moKhoaTaiKhoan(unlockTarget.id, body, key);
      toast.success(
        `Đã mở khóa tài khoản ${unlockTarget.email}. Người dùng có thể đăng nhập trở lại.`,
        "Đã mở khóa tài khoản"
      );
      setUnlockTarget(null);
      setUnlockReason("");
      setUnlockEmailRef("");
      reload();
    } catch (err) {
      unlockIntent.failed(err);
      const msg = errorMessage(err);
      setUnlockError(msg);
      toast.error(msg, "Mở khóa thất bại");
    } finally {
      setSubmitting(false);
    }
  };

  const handleConfirmDecision = async () => {
    if (!decisionTarget || submitting) return;
    if (!decisionReason.trim()) {
      setDecisionError("Vui lòng nhập lý do quyết định.");
      return;
    }
    setSubmitting(true);
    setDecisionError(null);
    const body = { quyetDinh: decisionTarget.decision, lyDo: decisionReason.trim() };
    try {
      const key = await prepareSend(
        decisionIntent,
        JSON.stringify(body),
        () => isRequestDecided(decisionTarget.request.id),
        () => {
          setDecisionTarget(null);
          setDecisionReason("");
        }
      );
      if (!key) return;
      await quyetDinhYeuCauKhoa(decisionTarget.request.id, body, key);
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
      decisionIntent.failed(err);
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
            Tra cứu danh sách tài khoản, cập nhật hồ sơ và vai trò, xử lý phiếu đề xuất khóa từ Kiểm duyệt viên và mở khóa tài khoản.
          </p>
        </div>
      </div>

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
        Tài khoản chỉ bị khóa thông qua việc chấp thuận phiếu đề xuất khóa của Kiểm duyệt viên. Chức năng tạo tài khoản
        chưa khả dụng trong sprint này.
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
                          onClick={() => {
                            decisionIntent.reset();
                            setDecisionTarget({ request: req, decision: "chap_thuan" });
                            setDecisionReason("");
                            setDecisionError(null);
                          }}
                        >
                          Chấp thuận khóa
                        </button>
                        <button
                          type="button"
                          className="staff-btn staff-btn-outline staff-btn-sm"
                          disabled={submitting}
                          onClick={() => {
                            decisionIntent.reset();
                            setDecisionTarget({ request: req, decision: "tu_choi" });
                            setDecisionReason("");
                            setDecisionError(null);
                          }}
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
                        {acc.trangThai === "bi_khoa" && (
                          <button
                            type="button"
                            className="staff-btn staff-btn-success staff-btn-sm"
                            disabled={submitting}
                            onClick={() => {
                              unlockIntent.reset();
                              setUnlockTarget(acc);
                              setUnlockReason("");
                              setUnlockEmailRef("");
                              setUnlockError(null);
                            }}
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
                onClick={() => setEditingAccount(null)}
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
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => setEditingAccount(null)}
              >
                Hủy
              </button>
              <button
                type="button"
                className="staff-btn staff-btn-dark"
                disabled={submitting}
                onClick={() => void handleSaveEdit()}
              >
                {submitting ? "Đang lưu..." : "Lưu cập nhật"}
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
                onClick={() => setUnlockTarget(null)}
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
                  placeholder="Ví dụ: Email kháng cáo ngày 18/11 từ user@example.com, tiêu đề..."
                  value={unlockEmailRef}
                  onChange={(e) => setUnlockEmailRef(e.target.value)}
                />
              </div>
              {unlockError && <div style={{ color: "#dc2626", fontSize: "0.82rem" }}>{unlockError}</div>}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => setUnlockTarget(null)}
              >
                Hủy
              </button>
              <button
                type="button"
                className="staff-btn staff-btn-success"
                disabled={submitting}
                onClick={() => void handleConfirmUnlock()}
              >
                {submitting ? "Đang xử lý..." : "Xác nhận Mở khóa"}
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
                onClick={() => setDecisionTarget(null)}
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
                  placeholder="Nhập lý do quyết định để lưu vào nhật ký hệ thống..."
                  value={decisionReason}
                  onChange={(e) => setDecisionReason(e.target.value)}
                />
              </div>
              {decisionError && <div style={{ color: "#dc2626", fontSize: "0.82rem" }}>{decisionError}</div>}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={submitting}
                onClick={() => setDecisionTarget(null)}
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
                  : decisionTarget.decision === "chap_thuan"
                    ? "Xác nhận Khóa tài khoản"
                    : "Xác nhận Từ chối"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
