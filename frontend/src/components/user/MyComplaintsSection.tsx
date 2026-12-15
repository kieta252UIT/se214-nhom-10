import { useEffect, useState } from "react";
import {
  complaintImageContentUrl,
  complaintService,
} from "@/services/complaintService";
import { toast } from "@/stores/useToastStore";
import type { ApiErrorResponse } from "@/types/api";
import type {
  ChiTietKhieuNaiResponse,
  KhieuNaiItemResponse,
  TrangThaiKhieuNai,
} from "@/types/complaint";
import {
  canResubmitComplaint,
  type ComplaintSummaryForPending,
} from "@/utils/complaintResubmitState";

const PAGE_SIZE = 10;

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

function formatComplaintStatus(status: TrangThaiKhieuNai | string): string {
  switch (status) {
    case "cho_giai_quyet":
      return "Chờ giải quyết";
    case "da_chap_thuan":
      return "Đã chấp thuận";
    case "da_tu_choi":
      return "Đã từ chối";
    default:
      return status;
  }
}

function complaintStatusClass(status: TrangThaiKhieuNai | string): string {
  switch (status) {
    case "da_chap_thuan":
      return "success";
    case "cho_giai_quyet":
      return "pending";
    case "da_tu_choi":
      return "failed";
    default:
      return "";
  }
}

function errorText(err: unknown, fallback: string): string {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  return apiErr.message || fallback;
}

export interface MyComplaintsSectionProps {
  reloadSignal: number;
  pendingTransactionIds: Set<string>;
  initialDetailComplaintId?: string | null;
  onClearInitialDetail?: () => void;
  onRefreshPending?: () => void | Promise<void>;
  onComplaintsObserved?: (items: readonly ComplaintSummaryForPending[]) => void;
  onRequestResubmit: (
    complaint: KhieuNaiItemResponse | ChiTietKhieuNaiResponse
  ) => void;
}

/**
 * Khối "Khiếu nại của tôi" trên WalletPage: danh sách phiếu, chi tiết ảnh qua proxy,
 * lịch sử số tiền đã bù theo giao dịch gốc và thao tác gửi lại phiếu đã giải quyết (S3-07, AC-12.1..12.3).
 */
export function MyComplaintsSection({
  reloadSignal,
  pendingTransactionIds,
  initialDetailComplaintId,
  onClearInitialDetail,
  onRefreshPending,
  onComplaintsObserved,
  onRequestResubmit,
}: MyComplaintsSectionProps) {
  const [statusFilter, setStatusFilter] = useState<"ALL" | TrangThaiKhieuNai>(
    "ALL"
  );
  const [page, setPage] = useState<number>(0);
  const [items, setItems] = useState<KhieuNaiItemResponse[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [localRefresh, setLocalRefresh] = useState<number>(0);

  // Modal xem chi tiết phiếu & lịch sử bù
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [detail, setDetail] = useState<ChiTietKhieuNaiResponse | null>(null);
  const [isLoadingDetail, setIsLoadingDetail] = useState<boolean>(false);
  const [detailError, setDetailError] = useState<string | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);

  useEffect(() => {
    if (initialDetailComplaintId) {
      setSelectedId(initialDetailComplaintId);
      onClearInitialDetail?.();
    }
  }, [initialDetailComplaintId, onClearInitialDetail]);

  useEffect(() => {
    const controller = new AbortController();
    setIsLoading(true);
    setLoadError(null);

    complaintService
      .getMyComplaints(
        {
          trang: page,
          kichThuoc: PAGE_SIZE,
          trangThai: statusFilter === "ALL" ? undefined : statusFilter,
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
        onComplaintsObserved?.(res.noiDung);
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        setLoadError(errorText(err, "Không thể tải danh sách khiếu nại."));
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoading(false);
      });

    return () => controller.abort();
  }, [page, statusFilter, reloadSignal, localRefresh, onComplaintsObserved]);

  useEffect(() => {
    if (!selectedId) {
      setDetail(null);
      setDetailError(null);
      return;
    }
    const controller = new AbortController();
    setIsLoadingDetail(true);
    setDetailError(null);

    complaintService
      .getMyComplaintDetail(selectedId, controller.signal)
      .then((res) => {
        setDetail(res);
        onComplaintsObserved?.([res]);
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        const msg = errorText(err, "Không thể tải chi tiết phiếu khiếu nại.");
        setDetailError(msg);
        toast.error(msg, "Lỗi tải chi tiết phiếu");
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsLoadingDetail(false);
      });

    return () => controller.abort();
  }, [selectedId, reloadSignal, onComplaintsObserved]);

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const canResubmit = (
    item: Pick<KhieuNaiItemResponse, "trangThai" | "giaoDichGocId">
  ): boolean => canResubmitComplaint(item, pendingTransactionIds);

  return (
    <div className="wp-ledger-card">
      <div className="wp-ledger-header">
        <div>
          <h2>Khiếu nại giao dịch của tôi</h2>
          <p>
            Theo dõi trạng thái xử lý, tổng số tiền đã bồi hoàn trên từng giao
            dịch gốc và gửi lại khiếu nại khi có căn cứ mới
          </p>
        </div>
        <div className="wp-header-controls">
          <select
            aria-label="Lọc trạng thái khiếu nại"
            className="wp-filter-select"
            value={statusFilter}
            onChange={(e) => {
              setStatusFilter(e.target.value as "ALL" | TrangThaiKhieuNai);
              setPage(0);
            }}
          >
            <option value="ALL">Tất cả trạng thái</option>
            <option value="cho_giai_quyet">Chờ giải quyết</option>
            <option value="da_chap_thuan">Đã chấp thuận</option>
            <option value="da_tu_choi">Đã từ chối</option>
          </select>
          <button
            type="button"
            className="wp-refresh-btn"
            disabled={isLoading}
            onClick={() => {
              setLocalRefresh((n) => n + 1);
              void onRefreshPending?.();
            }}
          >
            {isLoading ? "Đang tải..." : "Làm mới"}
          </button>
        </div>
      </div>

      <div className="wp-complaint-scope-note">
        Để gửi khiếu nại mới, hãy chọn nút <strong>Khiếu nại</strong> ngay trên
        dòng giao dịch tương ứng ở tab <strong>Sổ giao dịch ví</strong>. Kháng cáo
        mở khóa tài khoản thực hiện qua email hỗ trợ ngoài hệ thống.
      </div>

      {loadError && (
        <div className="wp-error-box" role="alert">
          {loadError}
        </div>
      )}

      {!isLoading && !loadError && items.length === 0 ? (
        <div className="mp-empty-state">
          Bạn chưa có phiếu khiếu nại giao dịch nào phù hợp với bộ lọc hiện tại.
        </div>
      ) : (
        <div className="wp-ledger-table-wrap">
          <table className="wp-ledger-table">
            <thead>
              <tr>
                <th>Phiếu &amp; Giao dịch gốc</th>
                <th>Lý do &amp; Ảnh</th>
                <th>Lịch sử bồi hoàn</th>
                <th>Trạng thái</th>
                <th>Thời điểm</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => {
                const allowResubmit = canResubmit(item);
                return (
                  <tr key={item.id}>
                    <td>
                      <div>
                        <code>{item.id.slice(0, 8)}...</code>
                        {item.phieuTruocId && (
                          <span className="wp-resubmit-tag">Gửi lại</span>
                        )}
                      </div>
                      <div className="wp-cell-sub">
                        GD gốc: {item.loaiGiaoDichGoc} (
                        {formatVnd(item.soTienGiaoDichGocVnd)})
                      </div>
                    </td>
                    <td className="wp-note-cell">
                      <div>{item.lyDo}</div>
                      <div className="wp-cell-sub">
                        {item.soLuongAnh} ảnh bằng chứng
                      </div>
                    </td>
                    <td>
                      <div>
                        Phiếu này:{" "}
                        <strong>{formatVnd(item.soTienDaBuPhieuNayVnd)}</strong>
                      </div>
                      <div className="wp-cell-sub">
                        Tổng đã bù GD gốc:{" "}
                        <strong>
                          {formatVnd(item.tongDaBuGiaoDichGocVnd)}
                        </strong>
                      </div>
                    </td>
                    <td>
                      <span
                        className={`wp-status-tag ${complaintStatusClass(item.trangThai)}`}
                      >
                        {formatComplaintStatus(item.trangThai)}
                      </span>
                    </td>
                    <td>
                      <div>Gửi: {formatDateTimeVi(item.taoLuc)}</div>
                      {item.quyetDinhLuc && (
                        <div className="wp-cell-sub">
                          Xử lý: {formatDateTimeVi(item.quyetDinhLuc)}
                        </div>
                      )}
                    </td>
                    <td>
                      <div className="wp-row-actions">
                        <button
                          type="button"
                          className="wp-table-action-btn"
                          onClick={() => setSelectedId(item.id)}
                        >
                          Xem chi tiết
                        </button>
                        {item.trangThai !== "cho_giai_quyet" && (
                          <button
                            type="button"
                            className="wp-table-action-btn primary"
                            disabled={!allowResubmit}
                            title={
                              allowResubmit
                                ? "Gửi lại khiếu nại kèm căn cứ/bằng chứng mới"
                                : "Giao dịch gốc này đang có một phiếu chờ giải quyết"
                            }
                            onClick={() => onRequestResubmit(item)}
                          >
                            Gửi lại
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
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
            Trang {page + 1} / {totalPages} ({total} phiếu)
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

      {/* Modal chi tiết phiếu khiếu nại & lịch sử bù */}
      {selectedId && (
        <div
          className="mp-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="complaint-detail-title"
        >
          <div className="mp-boost-modal wp-complaint-detail-modal">
            <div className="mp-boost-header">
              <div>
                <h3 id="complaint-detail-title">
                  Chi tiết phiếu khiếu nại &amp; Lịch sử bồi hoàn
                </h3>
                <p>Mã phiếu: {selectedId}</p>
              </div>
              <button
                type="button"
                className="mp-boost-close"
                aria-label="Đóng chi tiết khiếu nại"
                onClick={() => {
                  setSelectedId(null);
                  setPreviewUrl(null);
                }}
              >
                ✕
              </button>
            </div>

            {isLoadingDetail ? (
              <p className="wp-loading-inline">
                Đang tải chi tiết phiếu khiếu nại từ máy chủ...
              </p>
            ) : detailError ? (
              <div className="wp-error-box" role="alert">
                {detailError}
              </div>
            ) : detail ? (
              <div className="wp-complaint-detail-body">
                <div className="wp-compensation-grid">
                  <div className="wp-comp-box">
                    <span>Thiệt hại xác minh tối đa</span>
                    <strong>{formatVnd(detail.thietHaiXacMinhToiDaVnd)}</strong>
                  </div>
                  <div className="wp-comp-box">
                    <span>Tổng đã bù (GD gốc)</span>
                    <strong className="ok">
                      {formatVnd(detail.tongDaBuGiaoDichGocVnd)}
                    </strong>
                  </div>
                  <div className="wp-comp-box">
                    <span>Phần thiệt hại chưa bù</span>
                    <strong className="warn">
                      {formatVnd(detail.phanThietHaiChuaBuVnd)}
                    </strong>
                  </div>
                  <div className="wp-comp-box">
                    <span>Bồi hoàn phiếu này</span>
                    <strong>{formatVnd(detail.soTienDaBuPhieuNayVnd)}</strong>
                  </div>
                </div>

                <div className="wp-summary-box">
                  <div className="wp-summary-row">
                    <span>Trạng thái:</span>
                    <span
                      className={`wp-status-tag ${complaintStatusClass(detail.trangThai)}`}
                    >
                      {formatComplaintStatus(detail.trangThai)}
                    </span>
                  </div>
                  <div className="wp-summary-row">
                    <span>Giao dịch gốc:</span>
                    <code>{detail.giaoDichGocId}</code>
                  </div>
                  <div className="wp-summary-row">
                    <span>Loại &amp; số tiền giao dịch gốc:</span>
                    <strong>
                      {detail.loaiGiaoDichGoc} —{" "}
                      {formatVnd(detail.soTienGiaoDichGocVnd)}
                    </strong>
                  </div>
                  {detail.phieuTruocId && (
                    <div className="wp-summary-row">
                      <span>Liên kết phiếu trước:</span>
                      <code>{detail.phieuTruocId}</code>
                    </div>
                  )}
                  <div className="wp-summary-row">
                    <span>Thời điểm gửi:</span>
                    <strong>{formatDateTimeVi(detail.taoLuc)}</strong>
                  </div>
                  {detail.quyetDinhLuc && (
                    <div className="wp-summary-row">
                      <span>Thời điểm giải quyết:</span>
                      <strong>{formatDateTimeVi(detail.quyetDinhLuc)}</strong>
                    </div>
                  )}
                </div>

                <div className="wp-detail-block">
                  <h4>Lý do khiếu nại</h4>
                  <p>{detail.lyDo}</p>
                </div>

                {detail.canCuBoSung && (
                  <div className="wp-detail-block">
                    <h4>Căn cứ bổ sung mới</h4>
                    <p>{detail.canCuBoSung}</p>
                  </div>
                )}

                {detail.lyDoQuyetDinh && (
                  <div className="wp-detail-block decision">
                    <h4>Phản hồi / Lý do quyết định của Quản trị viên</h4>
                    <p>{detail.lyDoQuyetDinh}</p>
                  </div>
                )}

                <div className="wp-detail-block">
                  <h4>Ảnh bằng chứng ({detail.anhBangChung.length})</h4>
                  {detail.anhBangChung.length === 0 ? (
                    <p className="wp-cell-sub">Không có ảnh bằng chứng.</p>
                  ) : (
                    <ul className="wp-evidence-grid">
                      {detail.anhBangChung.map((img, idx) => {
                        const src = complaintImageContentUrl(
                          img.id,
                          img.urlNoiDung
                        );
                        return (
                          <li key={img.id} className="wp-evidence-item">
                            <button
                              type="button"
                              className="wp-evidence-thumb-btn"
                              onClick={() => setPreviewUrl(src)}
                              title="Bấm để xem phóng to"
                            >
                              <img
                                src={src}
                                alt={`Bằng chứng ${idx + 1}: ${img.tenTepGoc}`}
                              />
                            </button>
                            <div className="wp-evidence-meta">
                              <span title={img.tenTepGoc}>{img.tenTepGoc}</span>
                            </div>
                          </li>
                        );
                      })}
                    </ul>
                  )}
                </div>

                <div className="wp-detail-block">
                  <h4>
                    Lịch sử các phiếu liên quan cùng giao dịch gốc (
                    {detail.lichSuPhieuLienQuan.length})
                  </h4>
                  {detail.lichSuPhieuLienQuan.length === 0 ? (
                    <p className="wp-cell-sub">
                      Chưa có phiếu trước đó trên giao dịch gốc này.
                    </p>
                  ) : (
                    <ul className="wp-history-list">
                      {detail.lichSuPhieuLienQuan.map((hist) => (
                        <li key={hist.id} className="wp-history-item">
                          <div className="wp-history-item-top">
                            <code>{hist.id.slice(0, 8)}...</code>
                            <span
                              className={`wp-status-tag ${complaintStatusClass(hist.trangThai)}`}
                            >
                              {formatComplaintStatus(hist.trangThai)}
                            </span>
                            <strong>
                              Bù: {formatVnd(hist.soTienDaBuPhieuNayVnd)}
                            </strong>
                          </div>
                          <div className="wp-history-item-body">{hist.lyDo}</div>
                          {hist.lyDoQuyetDinh && (
                            <div className="wp-cell-sub">
                              Quyết định QTV: {hist.lyDoQuyetDinh}
                            </div>
                          )}
                          <div className="wp-cell-sub">
                            Gửi lúc {formatDateTimeVi(hist.taoLuc)}
                            {hist.quyetDinhLuc
                              ? ` • Xử lý lúc ${formatDateTimeVi(hist.quyetDinhLuc)}`
                              : ""}
                          </div>
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                <div className="mp-confirm-actions">
                  {detail.trangThai !== "cho_giai_quyet" &&
                    canResubmit(detail) && (
                      <button
                        type="button"
                        className="mp-primary-btn"
                        onClick={() => {
                          const targetComplaint = detail;
                          setSelectedId(null);
                          onRequestResubmit(targetComplaint);
                        }}
                      >
                        Gửi lại khiếu nại với căn cứ mới
                      </button>
                    )}
                  <button
                    type="button"
                    className="mp-confirm-cancel"
                    onClick={() => setSelectedId(null)}
                  >
                    Đóng
                  </button>
                </div>
              </div>
            ) : null}
          </div>
        </div>
      )}

      {/* Lightbox xem phóng to ảnh bằng chứng */}
      {previewUrl && (
        <div
          className="mp-modal-backdrop wp-lightbox-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label="Xem phóng to ảnh bằng chứng"
          onClick={() => setPreviewUrl(null)}
        >
          <div
            className="wp-lightbox-box"
            onClick={(e) => e.stopPropagation()}
          >
            <img src={previewUrl} alt="Ảnh bằng chứng phóng to" />
            <button
              type="button"
              className="mp-confirm-cancel"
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
