import { useSearchParams } from "react-router";
import { useCallback, useEffect, useRef, useState } from "react";
import { toast } from "@/stores/useToastStore";
import { LockProposalForm } from "@/components/kdv/LockProposalForm";
import type { ApiErrorResponse } from "@/types/api";
import {
  getModerationReportDetail,
  getModerationReports,
  moderationReportImageContentUrl,
  reportImageContentUrl,
  submitReportDecision,
} from "@/services/reportService";
import type {
  BaoCaoChoKdvResponse,
  KetLuanBaoCao,
  TomTatBaoCaoChoKdvResponse,
  TrangThaiBaoCaoKdv,
} from "@/types/report";

const statusLabels: Record<TrangThaiBaoCaoKdv, { text: string; badgeClass: string }> = {
  cho_xu_ly: { text: "Chờ xử lý", badgeClass: "amber" },
  da_xac_nhan: { text: "Đã gỡ do vi phạm", badgeClass: "red" },
  da_bac_bo: { text: "Đã bác bỏ", badgeClass: "slate" },
  da_dong: { text: "Đã đóng", badgeClass: "slate" },
};

function formatDateTime(iso?: string | null): string {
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

function getApiErrorMessage(err: unknown, fallback: string): string {
  return (err as Partial<ApiErrorResponse> | null)?.message || fallback;
}

const PAGE_SIZE = 50;

const INITIAL_PAGE_BY_STATUS: Record<TrangThaiBaoCaoKdv, number> = {
  cho_xu_ly: 0,
  da_xac_nhan: 0,
  da_bac_bo: 0,
  da_dong: 0,
};

export function ReportHandlingPage() {
  const [statusFilter, setStatusFilter] = useState<TrangThaiBaoCaoKdv>("cho_xu_ly");
  const [pageByStatus, setPageByStatus] = useState<Record<TrangThaiBaoCaoKdv, number>>(
    INITIAL_PAGE_BY_STATUS,
  );
  const [reports, setReports] = useState<TomTatBaoCaoChoKdvResponse[]>([]);
  const [totalCount, setTotalCount] = useState(0);
  const [loadingList, setLoadingList] = useState(true);

  const [params] = useSearchParams();
  const [selectedId, setSelectedId] = useState<string | null>(
    params.get("openId")?.trim() || null
  );
  // Giữ yêu cầu mở đích danh kể cả khi chi tiết lỗi trước lúc danh sách trả về.
  const linkedId = useRef(selectedId);
  const [detail, setDetail] = useState<BaoCaoChoKdvResponse | null>(null);
  const [detailEtag, setDetailEtag] = useState<string>("");
  const [loadingDetail, setLoadingDetail] = useState(false);

  const [decisionReason, setDecisionReason] = useState("");
  const [submitting, setSubmitting] = useState(false);
  // Giữ ở cấp trang: báo cáo vừa kết luận rời danh sách chờ nhưng lời nhắc vẫn phải còn.
  const [lockCandidate, setLockCandidate] = useState<{ id: string; tenTin: string } | null>(null);
  const [listRefresh, setListRefresh] = useState(0);
  const [detailRefresh, setDetailRefresh] = useState(0);

  const currentPage = pageByStatus[statusFilter] ?? 0;
  const totalPages = Math.max(1, Math.ceil(totalCount / PAGE_SIZE));

  const fetchReports = useCallback(
    async (status: TrangThaiBaoCaoKdv, targetPage: number, signal: AbortSignal) => {
      setLoadingList(true);
      try {
        let effectivePage = Math.max(0, targetPage);
        let page = await getModerationReports(status, effectivePage, PAGE_SIZE, signal);
        if (signal.aborted) return;

        if (page.noiDung.length === 0 && effectivePage > 0) {
          if (page.tongSo > 0) {
            effectivePage = Math.max(0, Math.ceil(page.tongSo / PAGE_SIZE) - 1);
            page = await getModerationReports(status, effectivePage, PAGE_SIZE, signal);
            if (signal.aborted) return;
          } else {
            effectivePage = 0;
          }
          setPageByStatus((prev) =>
            prev[status] === effectivePage ? prev : { ...prev, [status]: effectivePage },
          );
        }

        setReports(page.noiDung);
        setTotalCount(page.tongSo);
        if (linkedId.current) return;
        setSelectedId((prev) => {
          if (prev && page.noiDung.some((item) => item.id === prev)) {
            return prev;
          }
          return page.noiDung[0]?.id ?? null;
        });
      } catch (err) {
        if (signal.aborted) return;
        toast.error(
          getApiErrorMessage(err, "Không thể tải danh sách báo cáo vi phạm."),
          "Lỗi tải hàng chờ",
        );
        setReports([]);
        setTotalCount(0);
        if (!linkedId.current) setSelectedId(null);
      } finally {
        if (!signal.aborted) setLoadingList(false);
      }
    },
    [],
  );

  const fetchDetail = useCallback(async (reportId: string, signal: AbortSignal) => {
    setLoadingDetail(true);
    try {
      const { data, etag } = await getModerationReportDetail(reportId, signal);
      if (signal.aborted) return;
      if (data.id !== reportId) throw new Error("Mã báo cáo trả về không khớp với báo cáo đã chọn.");
      if (linkedId.current === reportId && data.trangThai !== "cho_xu_ly") {
        toast.info("Báo cáo này đã rời hàng chờ. Bạn có thể xem kết quả xử lý bên dưới.");
      }
      setDetail(data);
      setDetailEtag(etag);
      setDecisionReason(data.lyDoQuyetDinh ?? "");
    } catch (err) {
      if (signal.aborted) return;
      toast.error(
        getApiErrorMessage(err, "Không thể tải chi tiết báo cáo vi phạm."),
        "Lỗi tải chi tiết",
      );
      setDetail(null);
      setDetailEtag("");
      if (linkedId.current === reportId) setSelectedId(null);
    } finally {
      if (!signal.aborted) setLoadingDetail(false);
    }
  }, []);

  useEffect(() => {
    const request = new AbortController();
    void fetchReports(statusFilter, currentPage, request.signal);
    return () => request.abort();
  }, [fetchReports, statusFilter, currentPage, listRefresh]);

  const handlePageChange = (nextPage: number) => {
    const boundedPage = Math.max(0, Math.min(totalPages - 1, nextPage));
    if (boundedPage === currentPage || submitting || loadingList) {
      return;
    }
    linkedId.current = null;
    setSelectedId(null);
    setLoadingList(true);
    setPageByStatus((prev) => ({ ...prev, [statusFilter]: boundedPage }));
  };

  useEffect(() => {
    setDecisionReason("");
    if (!selectedId) {
      setDetail(null);
      setDetailEtag("");
      setLoadingDetail(false);
      return;
    }
    const request = new AbortController();
    void fetchDetail(selectedId, request.signal);
    return () => request.abort();
  }, [fetchDetail, selectedId, detailRefresh]);

  const handleDecision = async (ketLuan: KetLuanBaoCao) => {
    if (submitting || !detail || detail.id !== selectedId || detail.trangThai !== "cho_xu_ly") return;
    const trimmedReason = decisionReason.trim();
    if (!trimmedReason) {
      toast.error("Vui lòng nhập lý do kết luận báo cáo.", "Thiếu lý do quyết định");
      return;
    }
    const phienBanId = detail.phienBanDaDuyetId || detail.phienBanThamChieuId;
    if (!phienBanId) {
      toast.error("Thiếu mã phiên bản đã duyệt của tin để đối chiếu.", "Dữ liệu không hợp lệ");
      return;
    }

    setSubmitting(true);
    try {
      const result = await submitReportDecision(
        detail.id,
        {
          phienBanDaDuyetDaXemId: phienBanId,
          ketLuan,
          lyDo: trimmedReason,
        },
        { ifMatch: detailEtag || detail.phienBanCapNhatTin },
      );

      linkedId.current = null;
      if (result.coTheDeXuatKhoa) {
        setLockCandidate({ id: detail.chuTinId, tenTin: detail.phienBanDaDuyetGanNhat?.tieuDe || detail.tinId });
      }

      if (result.trangThaiBaoCao === "da_dong") {
        toast.info(
          "Tin đăng đã được chủ tin xóa trước đó. Báo cáo đã tự động đóng.",
          "Báo cáo đã đóng",
        );
      } else if (result.trangThaiBaoCao === "da_xac_nhan") {
        toast.success(
          result.coTheDeXuatKhoa
            ? "Đã gỡ tin vi phạm. Chủ tin đã đủ điều kiện để đề xuất khóa tài khoản."
            : "Đã xác nhận vi phạm và gỡ tin khỏi trang công khai.",
          "Đã gỡ tin vi phạm",
        );
      } else {
        toast.info("Đã bác bỏ báo cáo. Tin đăng được giữ nguyên hiển thị.", "Đã bác bỏ báo cáo");
      }

      setListRefresh((value) => value + 1);
      setDetailRefresh((value) => value + 1);
    } catch (err) {
      const maLoi = (err as Partial<ApiErrorResponse> | null)?.code;
      if (maLoi === "PHIEN_BAN_CU") {
        toast.warning(
          "Tin đăng vừa có phiên bản duyệt mới. Hệ thống đang tải lại hồ sơ mới nhất.",
          "Phiên bản tin đã thay đổi",
        );
        setDetailRefresh((value) => value + 1);
      } else if (maLoi === "BAO_CAO_DA_XU_LY") {
        toast.warning(
          "Báo cáo này đã được kiểm duyệt viên khác xử lý trước đó.",
          "Báo cáo đã xử lý",
        );
        setListRefresh((value) => value + 1);
        setDetailRefresh((value) => value + 1);
      } else {
        toast.error(
          getApiErrorMessage(err, "Không thể gửi quyết định xử lý báo cáo."),
          "Lỗi xử lý báo cáo",
        );
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Xử lý báo cáo vi phạm</h1>
          <p>
            Xác minh báo cáo phản ánh từ người dùng theo đúng phiên bản đã duyệt gần nhất và gỡ tin vi phạm quy chuẩn.
          </p>
        </div>
      </div>

      {lockCandidate && (
        <div
          role="status"
          style={{
            backgroundColor: "#f5f3ff",
            border: "1px solid #ddd6fe",
            borderRadius: "8px",
            padding: "0.85rem",
            marginBottom: "1rem",
            fontSize: "0.84rem",
            color: "#5b21b6",
          }}
        >
          Chủ tin của «{lockCandidate.tenTin}» đã đủ điều kiện đề xuất khóa tài khoản theo chính sách vi phạm.
          <LockProposalForm key={lockCandidate.id} accountId={lockCandidate.id} tenTin={lockCandidate.tenTin} />
        </div>
      )}

      <div className="staff-subtabs">
        {(["cho_xu_ly", "da_xac_nhan", "da_bac_bo", "da_dong"] as TrangThaiBaoCaoKdv[]).map((tab) => (
          <button
            key={tab}
            type="button"
            className={`staff-subtab-btn ${statusFilter === tab ? "active" : ""}`}
            disabled={submitting}
            onClick={() => {
              if (tab === statusFilter) return;
              linkedId.current = null;
              setSelectedId(null);
              setLoadingList(true);
              setStatusFilter(tab);
            }}
          >
            {statusLabels[tab].text}
            {statusFilter === tab && !loadingList ? ` (${totalCount})` : ""}
          </button>
        ))}
      </div>

      <div className="staff-split-grid">
        <div className="staff-card">
          <div className="staff-card-header">
            <div>
              <h3 className="staff-card-title">Danh sách báo cáo vi phạm</h3>
              <p className="staff-card-subtitle">Chọn một báo cáo để xem bằng chứng và thực hiện xử lý</p>
            </div>
          </div>

          <div className="staff-table-wrap" data-motion-panel={statusFilter}>
            {loadingList ? (
              <div style={{ padding: "1.25rem", color: "#64748b", fontSize: "0.9rem" }}>
                Đang tải danh sách báo cáo...
              </div>
            ) : reports.length === 0 ? (
              <div style={{ padding: "1.25rem", color: "#64748b", fontSize: "0.9rem" }}>
                Không có báo cáo nào ở trạng thái {statusLabels[statusFilter].text.toLowerCase()}.
              </div>
            ) : (
              <table className="staff-table">
                <thead>
                  <tr>
                    <th>Mã BC / Tin</th>
                    <th>Lý do & Thời điểm</th>
                    <th>Trạng thái</th>
                  </tr>
                </thead>
                <tbody>
                  {reports.map((r) => {
                    const badge = statusLabels[r.trangThai] ?? statusLabels.cho_xu_ly;
                    return (
                      <tr
                        key={r.id}
                        className={selectedId === r.id ? "selected-row" : ""}
                        onClick={() => {
                          if (submitting) return;
                          linkedId.current = null;
                          setSelectedId(r.id);
                        }}
                        style={{ cursor: "pointer" }}
                      >
                        <td>
                          <div style={{ fontWeight: 700 }}>{r.id.slice(0, 8)}</div>
                          <div style={{ fontSize: "0.78rem", color: "#0f3d32", fontWeight: 600 }}>
                            {r.tieuDeTin || r.tinId.slice(0, 8)}
                          </div>
                        </td>
                        <td>
                          <div style={{ fontWeight: 600, color: "#0f172a" }}>{r.lyDo}</div>
                          <div style={{ fontSize: "0.78rem", color: "#64748b" }}>
                            Gửi lúc: {formatDateTime(r.guiLuc)}
                          </div>
                        </td>
                        <td>
                          <span className={`staff-badge ${badge.badgeClass}`}>{badge.text}</span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            )}
          </div>

          {!loadingList && totalCount > 0 && (() => {
            const startIdx = currentPage * PAGE_SIZE + 1;
            const endIdx = Math.min(totalCount, currentPage * PAGE_SIZE + reports.length);
            const visiblePages = Array.from({ length: totalPages }, (_, idx) => idx).filter(
              (idx) => idx === 0 || idx === totalPages - 1 || Math.abs(idx - currentPage) <= 2,
            );

            return (
              <div
                style={{
                  display: "flex",
                  justifyContent: "space-between",
                  alignItems: "center",
                  flexWrap: "wrap",
                  gap: "0.75rem",
                  padding: "0.9rem 1.25rem",
                  borderTop: "1px solid #e2e8f0",
                  backgroundColor: "#f8fafc",
                }}
              >
                <div style={{ fontSize: "0.82rem", color: "#475569" }}>
                  Hiển thị <strong>{startIdx}–{endIdx}</strong> / <strong>{totalCount}</strong> báo cáo (Trang{" "}
                  <strong>{currentPage + 1}</strong> / <strong>{totalPages}</strong>)
                </div>

                <div style={{ display: "flex", alignItems: "center", gap: "0.35rem", flexWrap: "wrap" }}>
                  <button
                    type="button"
                    className="staff-btn staff-btn-outline staff-btn-sm"
                    disabled={currentPage <= 0 || submitting || loadingList}
                    onClick={() => handlePageChange(currentPage - 1)}
                  >
                    ‹ Trang trước
                  </button>

                  {visiblePages.map((pageIdx, pos) => {
                    const prevPageIdx = pos > 0 ? visiblePages[pos - 1] : null;
                    const hasGap = prevPageIdx !== null && pageIdx - prevPageIdx > 1;
                    return (
                      <span key={pageIdx} style={{ display: "inline-flex", alignItems: "center", gap: "0.35rem" }}>
                        {hasGap && (
                          <span style={{ color: "#64748b", fontSize: "0.82rem", padding: "0 2px" }}>…</span>
                        )}
                        <button
                          type="button"
                          className={`staff-btn staff-btn-sm ${
                            pageIdx === currentPage ? "staff-btn-primary" : "staff-btn-outline"
                          }`}
                          style={
                            pageIdx === currentPage
                              ? { backgroundColor: "#14775d", minWidth: "32px" }
                              : { minWidth: "32px" }
                          }
                          disabled={submitting || loadingList}
                          onClick={() => handlePageChange(pageIdx)}
                        >
                          {pageIdx + 1}
                        </button>
                      </span>
                    );
                  })}

                  <button
                    type="button"
                    className="staff-btn staff-btn-outline staff-btn-sm"
                    disabled={currentPage + 1 >= totalPages || submitting || loadingList}
                    onClick={() => handlePageChange(currentPage + 1)}
                  >
                    Trang sau ›
                  </button>
                </div>
              </div>
            );
          })()}
        </div>

        <div className="staff-card">
          {selectedId && (loadingDetail || (detail && detail.id !== selectedId)) ? (
            <div style={{ padding: "1.25rem", color: "#64748b", fontSize: "0.9rem" }}>
              Đang tải chi tiết báo cáo...
            </div>
          ) : selectedId && detail ? (
            <>
              <div className="staff-card-header">
                <div>
                  <span style={{ fontSize: "0.75rem", fontWeight: 700, color: "#dc2626" }}>
                    HỒ SƠ BÁO CÁO VI PHẠM • {detail.id}
                  </span>
                  <h3 className="staff-card-title" style={{ marginTop: "4px" }}>
                    {detail.phienBanDaDuyetGanNhat?.tieuDe || `Tin ${detail.tinId}`}
                  </h3>
                </div>
              </div>

              <div style={{ padding: "1.25rem", display: "flex", flexDirection: "column", gap: "1rem" }}>
                <div
                  style={{
                    backgroundColor: "#f8fafc",
                    border: "1px solid #e2e8f0",
                    borderRadius: "8px",
                    padding: "0.9rem",
                    display: "grid",
                    gridTemplateColumns: "repeat(2, minmax(0, 1fr))",
                    gap: "0.75rem",
                    fontSize: "0.84rem",
                  }}
                >
                  <div>
                    <div style={{ color: "#64748b", fontSize: "0.75rem" }}>Mã tin bị báo cáo</div>
                    <div style={{ fontWeight: 700, color: "#0f3d32" }}>{detail.tinId}</div>
                  </div>
                  <div>
                    <div style={{ color: "#64748b", fontSize: "0.75rem" }}>Trạng thái tin hiện tại</div>
                    <div style={{ fontWeight: 600 }}>{detail.trangThaiTin}</div>
                  </div>
                  <div>
                    <div style={{ color: "#64748b", fontSize: "0.75rem" }}>Thời điểm gửi báo cáo</div>
                    <div style={{ fontWeight: 600 }}>{formatDateTime(detail.guiLuc)}</div>
                  </div>
                  <div>
                    <div style={{ color: "#64748b", fontSize: "0.75rem" }}>Phiên bản đã duyệt tham chiếu</div>
                    <div style={{ fontWeight: 600 }}>
                      {detail.phienBanDaDuyetId ? detail.phienBanDaDuyetId.slice(0, 8) : "Không có"}
                    </div>
                  </div>
                </div>

                <div>
                  <div style={{ fontSize: "0.8rem", fontWeight: 700, color: "#334155", marginBottom: "4px" }}>
                    Nội dung phản ánh từ người báo cáo
                  </div>
                  <div
                    style={{
                      backgroundColor: "#fffbeb",
                      border: "1px solid #fde68a",
                      borderRadius: "8px",
                      padding: "0.85rem",
                      fontSize: "0.86rem",
                      color: "#78350f",
                      lineHeight: 1.5,
                    }}
                  >
                    <strong>[{detail.lyDo}]:</strong> {detail.moTa || "Không có mô tả bổ sung."}
                  </div>
                </div>

                {detail.anhBangChung.length > 0 && (
                  <div>
                    <div style={{ fontSize: "0.8rem", fontWeight: 700, color: "#334155", marginBottom: "6px" }}>
                      Ảnh bằng chứng ({detail.anhBangChung.length})
                    </div>
                    <div style={{ display: "flex", gap: "0.5rem", flexWrap: "wrap" }}>
                      {detail.anhBangChung.map((img) => (
                        <img
                          key={img.id}
                          src={reportImageContentUrl(img.id)}
                          alt={`Bằng chứng ${img.thuTu}`}
                          style={{
                            width: "96px",
                            height: "72px",
                            objectFit: "cover",
                            borderRadius: "6px",
                            border: "1px solid #cbd5e1",
                          }}
                        />
                      ))}
                    </div>
                  </div>
                )}

                {detail.phienBanDaDuyetGanNhat && (
                  <div>
                    <div style={{ fontSize: "0.8rem", fontWeight: 700, color: "#334155", marginBottom: "6px" }}>
                      Phiên bản đã duyệt gần nhất của tin
                    </div>
                    <div
                      style={{
                        backgroundColor: "#f8fafc",
                        border: "1px solid #e2e8f0",
                        borderRadius: "8px",
                        padding: "0.85rem",
                        fontSize: "0.84rem",
                        color: "#334155",
                      }}
                    >
                      <div><strong>Địa chỉ:</strong> {detail.phienBanDaDuyetGanNhat.diaChi}</div>
                      <div style={{ marginTop: "4px" }}>{detail.phienBanDaDuyetGanNhat.moTa}</div>
                      {detail.phienBanDaDuyetGanNhat.anh.length > 0 && (
                        <div style={{ display: "flex", gap: "0.5rem", flexWrap: "wrap", marginTop: "8px" }}>
                          {detail.phienBanDaDuyetGanNhat.anh.map((img) => (
                            <img
                              key={img.id}
                              src={moderationReportImageContentUrl(detail.id, img.id)}
                              alt={`Ảnh tin đã duyệt ${img.thuTu}`}
                              style={{
                                width: "96px",
                                height: "72px",
                                objectFit: "cover",
                                borderRadius: "6px",
                                border: "1px solid #cbd5e1",
                              }}
                            />
                          ))}
                        </div>
                      )}
                    </div>
                  </div>
                )}

                {detail.trangThai === "da_xac_nhan" && detail.chuTinId !== lockCandidate?.id && (
                  <details style={{ fontSize: "0.84rem" }}>
                    <summary style={{ cursor: "pointer", fontWeight: 600 }}>Đề xuất khóa tài khoản chủ tin</summary>
                    <LockProposalForm key={detail.chuTinId} accountId={detail.chuTinId}
                      tenTin={detail.phienBanDaDuyetGanNhat?.tieuDe || detail.tinId} />
                  </details>
                )}

                {detail.trangThai === "cho_xu_ly" ? (
                  <>
                    <div>
                      <label
                        htmlFor="report-decision-reason"
                        style={{ display: "block", fontSize: "0.82rem", fontWeight: 600, marginBottom: "6px" }}
                      >
                        Lý do kết luận (bắt buộc) *
                      </label>
                      <textarea
                        id="report-decision-reason"
                        rows={3}
                        className="staff-textarea"
                        value={decisionReason}
                        onChange={(e) => setDecisionReason(e.target.value)}
                        placeholder="Nhập lý do gỡ tin vi phạm hoặc lý do bác bỏ báo cáo..."
                      />
                    </div>

                    <div style={{ display: "flex", gap: "0.65rem", flexWrap: "wrap" }}>
                      <button
                        type="button"
                        className="staff-btn staff-btn-danger"
                        disabled={submitting}
                        onClick={() => void handleDecision("xac_nhan_vi_pham")}
                      >
                        Gỡ tin vi phạm
                      </button>

                      <button
                        type="button"
                        className="staff-btn staff-btn-outline"
                        disabled={submitting}
                        onClick={() => void handleDecision("bac_bo")}
                      >
                        Bác bỏ báo cáo
                      </button>
                    </div>
                  </>
                ) : (
                  <div
                    style={{
                      backgroundColor: "#f1f5f9",
                      borderRadius: "8px",
                      padding: "0.85rem",
                      fontSize: "0.84rem",
                      color: "#334155",
                    }}
                  >
                    <strong>Kết quả xử lý:</strong> {statusLabels[detail.trangThai]?.text}
                    {detail.lyDoQuyetDinh ? ` — ${detail.lyDoQuyetDinh}` : ""}
                    {detail.lyDoDong ? ` (${detail.lyDoDong})` : ""}
                  </div>
                )}
              </div>
            </>
          ) : (
            <div style={{ padding: "1.25rem", color: "#64748b", fontSize: "0.9rem" }}>
              Chọn một báo cáo ở cột bên trái để xem chi tiết.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
