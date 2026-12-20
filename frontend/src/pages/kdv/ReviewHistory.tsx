import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { useAuth } from "@/hooks/useAuth";
import { moderationService } from "@/services/moderationService";
import "./review-history.css";

type ReviewHistoryProps = {
  listingId?: string;
  versionId?: string;
  pending?: boolean;
};

const dateTime = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "medium", timeZone: "Asia/Ho_Chi_Minh",
});

export function ReviewHistory({ listingId, versionId, pending }: ReviewHistoryProps) {
  const { user } = useAuth();
  const [page, setPage] = useState(0);
  const history = useQuery({
    queryKey: ["review-history", user?.id, listingId, versionId, pending, page],
    queryFn: ({ signal }) => moderationService.getReviewHistory(page, listingId, signal),
    retry: false,
    gcTime: 0,
  });
  const { data } = history;
  const stale = listingId && data && (data.phienBanHienTaiId !== versionId || !!data.chuTin !== pending);

  return (
    <section className="staff-card review-history" aria-busy={history.isFetching}>
      <div className="staff-card-header">
        <div>
          <h3 className="staff-card-title">Lịch sử kiểm duyệt</h3>
          <p className="staff-card-subtitle">{listingId
            ? "Các quyết định đã lưu theo từng phiên bản của tin."
            : "Các tin bạn đã phê duyệt hoặc từ chối, mới nhất trước."}</p>
        </div>
        <button type="button" className="staff-btn staff-btn-outline staff-btn-sm"
          disabled={history.isFetching} onClick={() => void history.refetch()}>
          {history.isFetching ? "Đang tải…" : "Làm mới"}
        </button>
      </div>
      {history.isError ? (
        <p role="alert" className="staff-data-message">Không tải được hồ sơ kiểm duyệt. Hãy làm mới để thử lại.</p>
      ) : stale ? (
        <p role="alert" className="staff-data-message">Tin đã thay đổi. Hãy quay lại hàng chờ và mở phiên bản mới nhất.</p>
      ) : data && <>
        {data.chuTin && (
          <dl className="review-owner">
            <div><dt>Chủ tin</dt><dd>{data.chuTin.hoTen || "Chưa cập nhật họ tên"}</dd></div>
            <div><dt>Số điện thoại</dt><dd>{data.chuTin.soDienThoai || "Chưa cung cấp"}</dd></div>
          </dl>
        )}
        {data.noiDung.length === 0 && (
          <p className="staff-data-message">{listingId
            ? "Tin này chưa có quyết định kiểm duyệt."
            : "Bạn chưa có quyết định kiểm duyệt nào."}</p>
        )}
        <ol className="review-events" data-motion-panel={page}>
          {data.noiDung.map(event => {
            const approved = event.ketQua === "da_duyet";
            return (
              <li key={event.phienBanId}>
                <div className="review-event-meta">
                  <span className={`staff-badge ${approved ? "green" : "red"}`}>
                    {approved ? "Đã phê duyệt" : "Đã từ chối"}
                  </span>
                  <strong>Phiên bản {event.soPhienBan}</strong>
                  <time dateTime={event.thoiDiemQuyetDinh}>{dateTime.format(new Date(event.thoiDiemQuyetDinh))}</time>
                </div>
                <h4>{event.tieuDe}</h4>
                <div className="review-event-meta">
                  {listingId ? <span>Người duyệt · {event.nguoiDuyet || "Chưa cập nhật họ tên"}</span>
                    : <span>Mã tin · {event.tinId}</span>}
                </div>
                {event.lyDoTuChoi && <p><strong>Lý do từ chối</strong> · {event.lyDoTuChoi}</p>}
              </li>
            );
          })}
        </ol>
      </>}
      {(page > 0 || data?.coTrangSau) && !stale && (
        <div className="review-pagination">
          <button type="button" className="staff-btn staff-btn-outline staff-btn-sm"
            disabled={page === 0 || history.isFetching} onClick={() => setPage(p => p - 1)}>Trang trước</button>
          <span>Trang {page + 1}</span>
          <button type="button" className="staff-btn staff-btn-outline staff-btn-sm"
            disabled={!data?.coTrangSau || history.isFetching} onClick={() => setPage(p => p + 1)}>Trang sau</button>
        </div>
      )}
    </section>
  );
}
