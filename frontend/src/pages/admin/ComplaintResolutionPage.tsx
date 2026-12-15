import { useCallback, useEffect, useState, type FormEvent } from "react";
import { DieuChinhViModal } from "@/components/admin/DieuChinhViModal";
import {
  adminComplaintImageContentUrl,
  generateAdminFinanceIntentKey,
  layChiTietKhieuNaiQuanTri,
  layDanhSachKhieuNaiQuanTri,
  quyetDinhKhieuNaiQuanTri,
} from "@/services/adminFinanceService";
import { toast } from "@/stores/useToastStore";
import type { ApiErrorResponse } from "@/types/api";
import type {
  KetQuaQuyetDinhKhieuNaiResponse,
  QuyetDinhKhieuNaiRequest,
} from "@/types/adminFinance";
import type {
  ChiTietKhieuNaiResponse,
  KhieuNaiItemResponse,
  TrangThaiKhieuNai,
} from "@/types/complaint";

const PAGE_SIZE = 15;

type FilterTab = "ALL" | TrangThaiKhieuNai;

interface PendingDecisionReq {
  complaintId: string;
  key: string;
  body: QuyetDinhKhieuNaiRequest;
}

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

function parsePositiveIntegerVnd(raw: string): number | null {
  const compact = raw.replace(/\s+/g, "").trim();
  const isPlain = /^\d+$/.test(compact);
  const isGrouped = /^\d{1,3}(\.\d{3})+$/.test(compact);
  if (!compact || (!isPlain && !isGrouped)) return null;
  const parsed = Number(isGrouped ? compact.replace(/\./g, "") : compact);
  if (!Number.isSafeInteger(parsed) || parsed <= 0) return null;
  return parsed;
}

function mapDecisionError(err: unknown): {
  status?: number;
  code?: string;
  message: string;
} {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  const fieldMsg = apiErr.truongLoi?.[0]?.thongDiep;
  if (apiErr.code === "VUOT_THIET_HAI_CHUA_BU") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Số tiền bồi hoàn vượt phần thiệt hại chưa bù còn lại. Hệ thống đã tải lại số liệu mới nhất từ máy chủ.",
    };
  }
  if (apiErr.code === "PHIEU_DA_XU_LY") {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Phiếu khiếu nại này đã được giải quyết trước đó. Danh sách và chi tiết đã được tải lại.",
    };
  }
  if (apiErr.code === "KHONG_DU_QUYEN" || apiErr.status === 403) {
    return {
      status: apiErr.status,
      code: apiErr.code,
      message:
        apiErr.message ||
        "Bạn không có quyền Quản trị viên để thực hiện thao tác này.",
    };
  }
  return {
    status: apiErr.status,
    code: apiErr.code,
    message:
      fieldMsg ||
      apiErr.message ||
      "Chưa xác nhận được kết quả từ máy chủ. Bạn có thể bấm Gửi lại để đảm bảo an toàn idempotency.",
  };
}

function renderStatusBadge(status: TrangThaiKhieuNai) {
  if (status === "cho_giai_quyet") {
    return <span className="staff-badge amber">Chờ giải quyết</span>;
  }
  if (status === "da_chap_thuan") {
    return <span className="staff-badge green">Đã chấp thuận</span>;
  }
  return <span className="staff-badge red">Đã từ chối</span>;
}

/**
 * Trang Quản trị viên giải quyết khiếu nại & bồi hoàn (UC-23, S3-08, AC-13.3..13.4).
 * Toàn bộ dữ liệu đọc/ghi từ API thực phía server, hiển thị đầy đủ phần thiệt hại đã bù trước đó.
 */
export function ComplaintResolutionPage() {
  const [filterStatus, setFilterStatus] = useState<FilterTab>("ALL");
  const [searchInput, setSearchInput] = useState<string>("");
  const [searchQuery, setSearchQuery] = useState<string>("");
  const [page, setPage] = useState<number>(0);
  const [reloadTick, setReloadTick] = useState<number>(0);

  // Danh sách phiếu
  const [items, setItems] = useState<KhieuNaiItemResponse[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [listLoading, setListLoading] = useState<boolean>(false);
  const [listError, setListError] = useState<string | null>(null);

  // Chi tiết phiếu đang chọn
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [detail, setDetail] = useState<ChiTietKhieuNaiResponse | null>(null);
  const [detailLoading, setDetailLoading] = useState<boolean>(false);
  const [detailError, setDetailError] = useState<string | null>(null);
  const [detailReloadTick, setDetailReloadTick] = useState<number>(0);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);

  // Form ra quyết định
  const [decisionMode, setDecisionMode] = useState<
    "da_chap_thuan" | "da_tu_choi"
  >("da_chap_thuan");
  const [refundAmountInput, setRefundAmountInput] = useState<string>("");
  const [decisionReason, setDecisionReason] = useState<string>("");
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [decisionError, setDecisionError] = useState<string | null>(null);
  const [pendingDecision, setPendingDecision] =
    useState<PendingDecisionReq | null>(null);
  const [lastDecisionResult, setLastDecisionResult] =
    useState<KetQuaQuyetDinhKhieuNaiResponse | null>(null);

  // Modal điều chỉnh ví nhanh cho chủ phiếu
  const [adjustModalOpen, setAdjustModalOpen] = useState<boolean>(false);

  // Debounce từ khóa tìm kiếm
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setSearchQuery(searchInput.trim());
      setPage(0);
    }, 400);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const reloadAll = useCallback(() => {
    setReloadTick((n) => n + 1);
    setDetailReloadTick((n) => n + 1);
  }, []);

  // Tải danh sách phiếu khiếu nại từ server (GET /api/admin/complaints)
  useEffect(() => {
    const controller = new AbortController();
    setListLoading(true);
    setListError(null);

    layDanhSachKhieuNaiQuanTri(
      {
        trang: page,
        kichThuoc: PAGE_SIZE,
        trangThai: filterStatus === "ALL" ? undefined : filterStatus,
        tuKhoa: searchQuery || undefined,
      },
      controller.signal
    )
      .then((res) => {
        const lastPage = Math.max(0, Math.ceil(res.tongSo / PAGE_SIZE) - 1);
        if (page > lastPage) {
          setPage(lastPage);
          return;
        }
        setItems(res.noiDung);
        setTotal(res.tongSo);
        setSelectedId((prev) => {
          if (prev && res.noiDung.some((x) => x.id === prev)) return prev;
          return res.noiDung[0]?.id ?? null;
        });
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const parsed = mapDecisionError(err);
        setItems([]);
        setTotal(0);
        setListError(parsed.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setListLoading(false);
      });

    return () => controller.abort();
  }, [page, filterStatus, searchQuery, reloadTick]);

  // Tải chi tiết phiếu đang chọn (GET /api/admin/complaints/{complaintId})
  useEffect(() => {
    if (!selectedId) {
      setDetail(null);
      setDetailError(null);
      return;
    }
    const controller = new AbortController();
    setDetailLoading(true);
    setDetailError(null);

    layChiTietKhieuNaiQuanTri(selectedId, controller.signal)
      .then((res) => {
        setDetail(res);
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const parsed = mapDecisionError(err);
        setDetail(null);
        setDetailError(parsed.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setDetailLoading(false);
      });

    return () => controller.abort();
  }, [selectedId, detailReloadTick]);

  const handleSelectComplaint = (complaintId: string) => {
    if (complaintId === selectedId) return;
    setSelectedId(complaintId);
    setDecisionMode("da_chap_thuan");
    setRefundAmountInput("");
    setDecisionReason("");
    setDecisionError(null);
    setPendingDecision(null);
    setLastDecisionResult(null);
  };

  const buildDecisionBody = (): QuyetDinhKhieuNaiRequest | null => {
    if (!detail) return null;
    const trimmedReason = decisionReason.trim();
    if (trimmedReason.length < 5 || trimmedReason.length > 2000) {
      setDecisionError("Lý do quyết định bắt buộc từ 5 đến 2.000 ký tự.");
      return null;
    }

    if (decisionMode === "da_chap_thuan") {
      if (detail.phanThietHaiChuaBuVnd <= 0) {
        setDecisionError(
          "Giao dịch gốc này đã được bù đủ mức thiệt hại xác minh tối đa (phần chưa bù = 0 VNĐ)."
        );
        return null;
      }
      const amount = parsePositiveIntegerVnd(refundAmountInput);
      if (amount === null) {
        setDecisionError(
          "Số tiền bồi hoàn phải là số nguyên dương (VNĐ, lớn hơn 0, không chứa số thập phân)."
        );
        return null;
      }
      if (amount > detail.phanThietHaiChuaBuVnd) {
        setDecisionError(
          `Số tiền bồi hoàn (${formatVnd(amount)}) vượt quá phần thiệt hại chưa bù còn lại (${formatVnd(detail.phanThietHaiChuaBuVnd)}).`
        );
        return null;
      }
      return {
        quyetDinh: "da_chap_thuan",
        soTienBuVnd: amount,
        lyDo: trimmedReason,
      };
    }

    return {
      quyetDinh: "da_tu_choi",
      soTienBuVnd: null,
      lyDo: trimmedReason,
    };
  };

  const handleSubmitDecision = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!detail || submitting) return;
    setDecisionError(null);

    let req: PendingDecisionReq;
    if (pendingDecision && pendingDecision.complaintId === detail.id) {
      req = pendingDecision;
    } else {
      const body = buildDecisionBody();
      if (!body) return;
      req = {
        complaintId: detail.id,
        key: generateAdminFinanceIntentKey("CMPD"),
        body,
      };
    }

    setSubmitting(true);
    try {
      const result = await quyetDinhKhieuNaiQuanTri(
        req.complaintId,
        req.body,
        req.key
      );
      setPendingDecision(null);
      setLastDecisionResult(result);
      setRefundAmountInput("");
      setDecisionReason("");
      if (result.trangThai === "da_chap_thuan") {
        toast.success(
          `Đã chấp thuận bồi hoàn ${formatVnd(result.soTienDaBuPhieuNayVnd)}. Phần thiệt hại chưa bù còn lại: ${formatVnd(result.phanThietHaiChuaBuConLaiVnd)}.`,
          "Chấp thuận khiếu nại thành công"
        );
      } else {
        toast.info(
          "Đã ghi nhận từ chối phiếu khiếu nại cùng lý do phản hồi.",
          "Đã từ chối khiếu nại"
        );
      }
      reloadAll();
    } catch (err) {
      const parsed = mapDecisionError(err);
      const isCsrf =
        parsed.code === "CSRF_KHONG_HOP_LE" || parsed.code === "CSRF_INVALID";
      const isRetry =
        pendingDecision?.complaintId === req.complaintId &&
        pendingDecision?.key === req.key;
      const definitelyNotApplied =
        !isCsrf &&
        parsed.status !== undefined &&
        (isRetry
          ? parsed.status === 409
          : parsed.status >= 400 && parsed.status < 500);

      setPendingDecision(definitelyNotApplied ? null : req);
      setDecisionError(parsed.message);
      toast.error(parsed.message, parsed.code || "Xử lý phiếu thất bại");

      // Khi gặp xung đột trạng thái hoặc cạnh tranh mức đã bù (TS3-018, TS3-019) -> tải lại số liệu mới nhất
      if (
        parsed.status === 409 ||
        parsed.code === "VUOT_THIET_HAI_CHUA_BU" ||
        parsed.code === "PHIEU_DA_XU_LY"
      ) {
        reloadAll();
      }
    } finally {
      setSubmitting(false);
    }
  };

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const isPendingCurrent =
    pendingDecision !== null && pendingDecision.complaintId === detail?.id;

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Giải quyết khiếu nại &amp; Bồi hoàn</h1>
          <p>
            Thẩm tra phiếu khiếu nại giao dịch, xem ảnh bằng chứng qua proxy phân
            quyền, đối chiếu tổng thiệt hại đã bù trước đó và phê duyệt bồi hoàn
            hoặc điều chỉnh ví.
          </p>
        </div>
        <button
          type="button"
          className="staff-btn staff-btn-outline"
          disabled={listLoading}
          onClick={reloadAll}
        >
          {listLoading ? "Đang tải..." : "Làm mới dữ liệu"}
        </button>
      </div>

      <div className="staff-subtabs">
        <button
          type="button"
          className={`staff-subtab-btn ${filterStatus === "ALL" ? "active" : ""}`}
          onClick={() => {
            setFilterStatus("ALL");
            setPage(0);
          }}
        >
          Tất cả khiếu nại
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${filterStatus === "cho_giai_quyet" ? "active" : ""}`}
          onClick={() => {
            setFilterStatus("cho_giai_quyet");
            setPage(0);
          }}
        >
          Chờ giải quyết
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${filterStatus === "da_chap_thuan" ? "active" : ""}`}
          onClick={() => {
            setFilterStatus("da_chap_thuan");
            setPage(0);
          }}
        >
          Đã chấp thuận
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${filterStatus === "da_tu_choi" ? "active" : ""}`}
          onClick={() => {
            setFilterStatus("da_tu_choi");
            setPage(0);
          }}
        >
          Đã từ chối
        </button>
      </div>

      <div className="staff-filter-bar">
        <div className="staff-filter-field" style={{ flex: 2 }}>
          <label htmlFor="admin-complaint-search">
            Tìm kiếm theo mã phiếu, email người gửi hoặc lý do
          </label>
          <input
            id="admin-complaint-search"
            type="text"
            maxLength={120}
            className="staff-input"
            placeholder="Nhập từ khóa tìm kiếm..."
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
          />
        </div>
      </div>

      <div className="staff-split-grid">
        {/* Cột trái: Danh sách phiếu khiếu nại từ server */}
        <div className="staff-card">
          <div className="staff-card-header">
            <div>
              <h3 className="staff-card-title">
                Danh sách hồ sơ khiếu nại ({total})
              </h3>
              <p className="staff-card-subtitle">
                Chọn một hồ sơ để tải chi tiết, ảnh bằng chứng và hạn mức chưa bù
              </p>
            </div>
          </div>

          {listError && (
            <div style={{ padding: "0.75rem 1rem" }}>
              <div className="adm-alert-error" role="alert">
                {listError}
              </div>
            </div>
          )}

          {listLoading && (
            <div style={{ padding: "0.75rem 1rem", color: "#64748b", fontSize: "0.85rem" }}>
              Đang tải danh sách phiếu khiếu nại từ máy chủ...
            </div>
          )}

          <div className="staff-table-wrap">
            <table className="staff-table">
              <thead>
                <tr>
                  <th>Phiếu &amp; Người gửi</th>
                  <th>Giao dịch gốc</th>
                  <th>Đã bù (GD gốc)</th>
                  <th>Trạng thái</th>
                </tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr
                    key={item.id}
                    className={selectedId === item.id ? "selected-row" : ""}
                    style={{ cursor: "pointer" }}
                    onClick={() => handleSelectComplaint(item.id)}
                  >
                    <td>
                      <div style={{ display: "flex", alignItems: "center", gap: "6px", flexWrap: "wrap" }}>
                        <code style={{ fontWeight: 700 }}>{item.id.slice(0, 8)}...</code>
                        {item.phieuTruocId && (
                          <span className="staff-badge blue">Gửi lại</span>
                        )}
                      </div>
                      <div style={{ fontSize: "0.82rem", color: "#0f172a", marginTop: "3px" }}>
                        {item.emailNguoiGui || item.nguoiGuiId}
                      </div>
                      <div style={{ fontSize: "0.74rem", color: "#64748b" }}>
                        {item.soLuongAnh} ảnh • {formatDateTimeVi(item.taoLuc)}
                      </div>
                    </td>
                    <td>
                      <div style={{ fontWeight: 600 }}>{item.loaiGiaoDichGoc}</div>
                      <div style={{ fontSize: "0.8rem", color: "#0f3d32", fontWeight: 700 }}>
                        {formatVnd(item.soTienGiaoDichGocVnd)}
                      </div>
                    </td>
                    <td>
                      <div style={{ fontWeight: 700, color: "#047857" }}>
                        {formatVnd(item.tongDaBuGiaoDichGocVnd)}
                      </div>
                      {item.soTienDaBuPhieuNayVnd > 0 && (
                        <div style={{ fontSize: "0.74rem", color: "#64748b" }}>
                          Phiếu này: {formatVnd(item.soTienDaBuPhieuNayVnd)}
                        </div>
                      )}
                    </td>
                    <td>{renderStatusBadge(item.trangThai)}</td>
                  </tr>
                ))}
                {!listLoading && !listError && items.length === 0 && (
                  <tr>
                    <td
                      colSpan={4}
                      style={{ textAlign: "center", color: "#94a3b8" }}
                    >
                      Không có phiếu khiếu nại nào phù hợp.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>

          {total > 0 && (
            <div
              style={{
                display: "flex",
                gap: "8px",
                alignItems: "center",
                justifyContent: "flex-end",
                padding: "0.75rem 1rem",
              }}
            >
              <button
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={listLoading || page === 0}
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
                disabled={listLoading || page + 1 >= totalPages}
                onClick={() => setPage((p) => p + 1)}
              >
                Trang sau
              </button>
            </div>
          )}
        </div>

        {/* Cột phải: Chi tiết phiếu, ảnh bằng chứng & xử lý bồi hoàn */}
        <div className="staff-card">
          {!selectedId ? (
            <div style={{ padding: "1.5rem", color: "#64748b", fontSize: "0.88rem" }}>
              Chọn một phiếu khiếu nại ở danh sách bên trái để thẩm tra chi tiết.
            </div>
          ) : detailLoading ? (
            <div style={{ padding: "1.5rem", color: "#64748b", fontSize: "0.88rem" }}>
              Đang tải chi tiết phiếu khiếu nại từ máy chủ...
            </div>
          ) : detailError ? (
            <div style={{ padding: "1.25rem" }}>
              <div className="adm-alert-error" role="alert">
                {detailError}
              </div>
            </div>
          ) : detail ? (
            <>
              <div className="staff-card-header">
                <div>
                  <div
                    style={{
                      display: "flex",
                      alignItems: "center",
                      gap: "8px",
                      flexWrap: "wrap",
                    }}
                  >
                    <span
                      style={{
                        fontSize: "0.75rem",
                        fontWeight: 700,
                        color: "#475569",
                      }}
                    >
                      PHIẾU KHIẾU NẠI • <code>{detail.id}</code>
                    </span>
                    {renderStatusBadge(detail.trangThai)}
                    {detail.phieuTruocId && (
                      <span className="staff-badge blue">Gửi lại</span>
                    )}
                  </div>
                  <h3 className="staff-card-title" style={{ marginTop: "4px" }}>
                    {detail.emailNguoiGui || detail.nguoiGuiId}
                  </h3>
                </div>
                <button
                  type="button"
                  className="staff-btn staff-btn-outline staff-btn-sm"
                  onClick={() => setAdjustModalOpen(true)}
                >
                  Điều chỉnh ví người gửi
                </button>
              </div>

              <div
                style={{
                  padding: "1.25rem",
                  display: "flex",
                  flexDirection: "column",
                  gap: "1rem",
                }}
              >
                {/* 3 chỉ số thiệt hại & đã bù (AC-13.3) */}
                <div className="adm-comp-metrics">
                  <div className="adm-comp-metric">
                    <span>Thiệt hại xác minh tối đa</span>
                    <strong>{formatVnd(detail.thietHaiXacMinhToiDaVnd)}</strong>
                  </div>
                  <div className="adm-comp-metric">
                    <span>Đã bù trước đó (GD gốc)</span>
                    <strong className="ok">
                      {formatVnd(detail.tongDaBuGiaoDichGocVnd)}
                    </strong>
                    <small>Gồm phiếu cũ &amp; điều chỉnh bù</small>
                  </div>
                  <div className="adm-comp-metric">
                    <span>Phần thiệt hại chưa bù</span>
                    <strong className="warn">
                      {formatVnd(detail.phanThietHaiChuaBuVnd)}
                    </strong>
                    <small>Giới hạn tối đa cho lần bù này</small>
                  </div>
                </div>

                {/* Thông tin giao dịch gốc */}
                <div className="adm-meta-card">
                  <div>
                    <span className="adm-meta-label">Mã tài khoản người gửi</span>
                    <code>{detail.nguoiGuiId}</code>
                  </div>
                  <div>
                    <span className="adm-meta-label">Mã giao dịch gốc</span>
                    <code>{detail.giaoDichGocId}</code>
                  </div>
                  <div>
                    <span className="adm-meta-label">Loại &amp; số tiền GD gốc</span>
                    <strong>
                      {detail.loaiGiaoDichGoc} —{" "}
                      {formatVnd(detail.soTienGiaoDichGocVnd)}
                    </strong>
                  </div>
                  <div>
                    <span className="adm-meta-label">Thời điểm gửi</span>
                    <strong>{formatDateTimeVi(detail.taoLuc)}</strong>
                  </div>
                  {detail.phieuTruocId && (
                    <div style={{ gridColumn: "1 / -1" }}>
                      <span className="adm-meta-label">Liên kết phiếu trước</span>
                      <code>{detail.phieuTruocId}</code>
                    </div>
                  )}
                </div>

                {/* Nội dung giải trình & căn cứ bổ sung */}
                <div>
                  <div className="adm-section-label">
                    Lý do khiếu nại từ người dùng
                  </div>
                  <div className="adm-content-box">{detail.lyDo}</div>
                </div>

                {detail.canCuBoSung && (
                  <div>
                    <div className="adm-section-label">
                      Căn cứ / bằng chứng bổ sung mới (AC-12.2)
                    </div>
                    <div className="adm-content-box highlight">
                      {detail.canCuBoSung}
                    </div>
                  </div>
                )}

                {/* Ảnh bằng chứng qua proxy phân quyền */}
                <div>
                  <div className="adm-section-label">
                    Ảnh bằng chứng ({detail.anhBangChung.length}) — tải qua proxy
                    phân quyền
                  </div>
                  {detail.anhBangChung.length === 0 ? (
                    <div style={{ fontSize: "0.82rem", color: "#64748b" }}>
                      Không có ảnh bằng chứng đính kèm.
                    </div>
                  ) : (
                    <ul className="adm-evidence-grid">
                      {detail.anhBangChung.map((img, idx) => {
                        const src = adminComplaintImageContentUrl(
                          img.id,
                          img.urlNoiDung
                        );
                        return (
                          <li key={img.id} className="adm-evidence-card">
                            <button
                              type="button"
                              className="adm-evidence-btn"
                              onClick={() => setPreviewUrl(src)}
                              title="Bấm để xem phóng to"
                            >
                              <img
                                src={src}
                                alt={`Ảnh bằng chứng ${idx + 1}: ${img.tenTepGoc}`}
                              />
                            </button>
                            <div className="adm-evidence-caption" title={img.tenTepGoc}>
                              {img.tenTepGoc}
                            </div>
                          </li>
                        );
                      })}
                    </ul>
                  )}
                </div>

                {/* Lịch sử các phiếu liên quan cùng giao dịch gốc */}
                <div>
                  <div className="adm-section-label">
                    Lịch sử phiếu liên quan cùng giao dịch gốc (
                    {detail.lichSuPhieuLienQuan.length})
                  </div>
                  {detail.lichSuPhieuLienQuan.length === 0 ? (
                    <div style={{ fontSize: "0.82rem", color: "#64748b" }}>
                      Chưa có phiếu trước đó cho giao dịch gốc này.
                    </div>
                  ) : (
                    <ul className="adm-history-list">
                      {detail.lichSuPhieuLienQuan.map((hist) => (
                        <li key={hist.id} className="adm-history-row">
                          <div className="adm-history-top">
                            <button
                              type="button"
                              className="adm-link-btn"
                              onClick={() => handleSelectComplaint(hist.id)}
                            >
                              <code>{hist.id.slice(0, 8)}...</code>
                            </button>
                            {renderStatusBadge(hist.trangThai)}
                            <strong>
                              Đã bù: {formatVnd(hist.soTienDaBuPhieuNayVnd)}
                            </strong>
                          </div>
                          <div style={{ fontSize: "0.82rem", color: "#334155" }}>
                            {hist.lyDo}
                          </div>
                          {hist.lyDoQuyetDinh && (
                            <div style={{ fontSize: "0.78rem", color: "#475569" }}>
                              Phản hồi QTV: {hist.lyDoQuyetDinh}
                            </div>
                          )}
                          <div style={{ fontSize: "0.74rem", color: "#64748b" }}>
                            Gửi: {formatDateTimeVi(hist.taoLuc)}
                            {hist.quyetDinhLuc
                              ? ` • Xử lý: ${formatDateTimeVi(hist.quyetDinhLuc)}`
                              : ""}
                          </div>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                {/* Kết quả đã xử lý HOẶC Form ra quyết định */}
                {detail.trangThai !== "cho_giai_quyet" ? (
                  <div className="adm-alert-success">
                    <div style={{ fontWeight: 700, marginBottom: "6px" }}>
                      Hồ sơ đã được giải quyết
                    </div>
                    <div className="adm-result-kv">
                      <span>Trạng thái cuối:</span>
                      <strong>
                        {detail.trangThai === "da_chap_thuan"
                          ? "Đã chấp thuận & Bồi hoàn"
                          : "Đã từ chối"}
                      </strong>
                      <span>Bồi hoàn phiếu này:</span>
                      <strong>{formatVnd(detail.soTienDaBuPhieuNayVnd)}</strong>
                      <span>Thời điểm quyết định:</span>
                      <strong>{formatDateTimeVi(detail.quyetDinhLuc)}</strong>
                      <span>Lý do quyết định:</span>
                      <span>{detail.lyDoQuyetDinh || "—"}</span>
                    </div>
                  </div>
                ) : (
                  <form
                    onSubmit={handleSubmitDecision}
                    className="adm-decision-form"
                  >
                    <div className="adm-section-label">
                      Ra quyết định giải quyết khiếu nại
                    </div>

                    <div className="adm-radio-grid">
                      <label
                        className={`adm-radio-card ${decisionMode === "da_chap_thuan" ? "selected" : ""}`}
                      >
                        <input
                          type="radio"
                          name="complaint-decision"
                          checked={decisionMode === "da_chap_thuan"}
                          disabled={submitting || isPendingCurrent}
                          onChange={() => {
                            setDecisionMode("da_chap_thuan");
                            setDecisionError(null);
                          }}
                        />
                        <div>
                          <strong>Chấp thuận &amp; Bồi hoàn</strong>
                          <p>
                            Cộng tiền vào ví (≤ {formatVnd(detail.phanThietHaiChuaBuVnd)}).
                            Không làm giảm thời hạn gói (AC-13.4).
                          </p>
                        </div>
                      </label>

                      <label
                        className={`adm-radio-card ${decisionMode === "da_tu_choi" ? "selected" : ""}`}
                      >
                        <input
                          type="radio"
                          name="complaint-decision"
                          checked={decisionMode === "da_tu_choi"}
                          disabled={submitting || isPendingCurrent}
                          onChange={() => {
                            setDecisionMode("da_tu_choi");
                            setDecisionError(null);
                          }}
                        />
                        <div>
                          <strong>Từ chối khiếu nại</strong>
                          <p>Không thay đổi số dư ví, lưu lý do phản hồi.</p>
                        </div>
                      </label>
                    </div>

                    {decisionMode === "da_chap_thuan" && (
                      <div className="staff-filter-field">
                        <div
                          style={{
                            display: "flex",
                            justifyContent: "space-between",
                            alignItems: "center",
                            gap: "8px",
                          }}
                        >
                          <label htmlFor="adm-complaint-refund">
                            Số tiền bồi hoàn (VNĐ) *
                          </label>
                          {detail.phanThietHaiChuaBuVnd > 0 && (
                            <button
                              type="button"
                              className="adm-link-btn"
                              disabled={submitting || isPendingCurrent}
                              onClick={() => {
                                setRefundAmountInput(
                                  String(detail.phanThietHaiChuaBuVnd)
                                );
                                setDecisionError(null);
                              }}
                            >
                              Điền tối đa ({formatVnd(detail.phanThietHaiChuaBuVnd)})
                            </button>
                          )}
                        </div>
                        <input
                          id="adm-complaint-refund"
                          type="text"
                          inputMode="numeric"
                          className="staff-input"
                          placeholder="Nhập số tiền bồi hoàn nguyên dương (không áp bội 10.000)"
                          value={refundAmountInput}
                          disabled={
                            submitting ||
                            isPendingCurrent ||
                            detail.phanThietHaiChuaBuVnd <= 0
                          }
                          onChange={(e) => {
                            setRefundAmountInput(e.target.value);
                            setDecisionError(null);
                          }}
                        />
                      </div>
                    )}

                    <div className="staff-filter-field">
                      <label htmlFor="complaint-resolution-note">
                        Lý do &amp; Kết luận của Quản trị viên * (5 – 2.000 ký tự)
                      </label>
                      <textarea
                        id="complaint-resolution-note"
                        rows={3}
                        maxLength={2000}
                        className="staff-textarea"
                        placeholder="Nhập kết quả xác minh giao dịch, mức bồi hoàn hoặc lý do từ chối..."
                        value={decisionReason}
                        disabled={submitting || isPendingCurrent}
                        onChange={(e) => {
                          setDecisionReason(e.target.value);
                          setDecisionError(null);
                        }}
                      />
                    </div>

                    {decisionError && (
                      <div className="adm-alert-error" role="alert">
                        {decisionError}
                      </div>
                    )}

                    {isPendingCurrent && (
                      <div className="adm-alert-warn" role="status">
                        Chưa rõ kết quả lần gửi trước. Bấm{" "}
                        <strong>Gửi lại quyết định</strong> để phát lại đúng mã
                        ý định (không cộng lặp tiền), hoặc tải lại phiếu để kiểm
                        tra.
                      </div>
                    )}

                    <div style={{ display: "flex", gap: "0.65rem", flexWrap: "wrap" }}>
                      {isPendingCurrent && (
                        <button
                          type="button"
                          className="staff-btn staff-btn-outline"
                          disabled={submitting}
                          onClick={() => {
                            setPendingDecision(null);
                            setDecisionError(null);
                            reloadAll();
                          }}
                        >
                          Hủy ý định &amp; Tải lại
                        </button>
                      )}
                      <button
                        type="submit"
                        className={`staff-btn ${decisionMode === "da_chap_thuan" ? "staff-btn-success" : "staff-btn-danger"}`}
                        style={{ flex: 1 }}
                        disabled={
                          submitting ||
                          (decisionMode === "da_chap_thuan" &&
                            detail.phanThietHaiChuaBuVnd <= 0 &&
                            !isPendingCurrent)
                        }
                      >
                        {submitting
                          ? "Đang ghi nhận quyết định..."
                          : isPendingCurrent
                            ? "Gửi lại quyết định (cùng mã ý định)"
                            : decisionMode === "da_chap_thuan"
                              ? "✓ Xác nhận Chấp thuận & Bồi hoàn"
                              : "✕ Xác nhận Từ chối khiếu nại"}
                      </button>
                    </div>
                  </form>
                )}

                {lastDecisionResult &&
                  lastDecisionResult.phieuId === detail.id && (
                    <div className="adm-alert-success" role="status">
                      <div style={{ fontWeight: 700, marginBottom: "6px" }}>
                        ✓ Kết quả giao dịch vừa ghi nhận
                      </div>
                      <div className="adm-result-kv">
                        <span>Bồi hoàn phiếu này:</span>
                        <strong>
                          {formatVnd(lastDecisionResult.soTienDaBuPhieuNayVnd)}
                        </strong>
                        <span>Tổng đã bù GD gốc:</span>
                        <strong>
                          {formatVnd(lastDecisionResult.tongDaBuGiaoDichGocVnd)}
                        </strong>
                        <span>Phần chưa bù còn lại:</span>
                        <strong>
                          {formatVnd(
                            lastDecisionResult.phanThietHaiChuaBuConLaiVnd
                          )}
                        </strong>
                        {lastDecisionResult.giaoDichHoanTienId && (
                          <>
                            <span>Bút toán hoàn tiền:</span>
                            <code>{lastDecisionResult.giaoDichHoanTienId}</code>
                          </>
                        )}
                        {lastDecisionResult.soDuViSauBuVnd != null && (
                          <>
                            <span>Số dư ví sau bù:</span>
                            <strong>
                              {formatVnd(lastDecisionResult.soDuViSauBuVnd)}
                            </strong>
                          </>
                        )}
                      </div>
                    </div>
                  )}
              </div>
            </>
          ) : null}
        </div>
      </div>

      {/* Modal điều chỉnh ví nhanh cho người gửi phiếu khiếu nại */}
      {adjustModalOpen && detail && (
        <DieuChinhViModal
          accountId={detail.nguoiGuiId}
          accountEmail={detail.emailNguoiGui}
          defaultGiaoDichGocId={detail.giaoDichGocId}
          defaultLaBuThietHai
          onClose={() => setAdjustModalOpen(false)}
          onAdjusted={() => {
            reloadAll();
          }}
        />
      )}

      {/* Lightbox phóng to ảnh bằng chứng */}
      {previewUrl && (
        <div
          className="staff-modal-backdrop adm-lightbox-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label="Xem phóng to ảnh bằng chứng"
          onClick={() => setPreviewUrl(null)}
        >
          <div
            className="adm-lightbox-box"
            onClick={(e) => e.stopPropagation()}
          >
            <img src={previewUrl} alt="Ảnh bằng chứng phóng to" />
            <button
              type="button"
              className="staff-btn staff-btn-outline"
              onClick={() => setPreviewUrl(null)}
            >
              Đóng ảnh
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
