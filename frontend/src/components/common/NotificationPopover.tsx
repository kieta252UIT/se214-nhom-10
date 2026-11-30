import { useEffect, useState } from "react";
import { getNotifications } from "@/services/notificationService";
import { toast } from "@/stores/useToastStore";
import type { ApiErrorResponse } from "@/types/api";
import type { NotificationKind, ReportNotification } from "@/types/notification";

const labels: Record<NotificationKind, string> = {
  bao_cao_xac_nhan: "Xác nhận vi phạm và gỡ tin",
  bao_cao_bac_bo: "Báo cáo bị bác bỏ",
  bao_cao_dong_tin_xoa: "Báo cáo đóng do chủ tin đã xóa tin",
};

const dateTime = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "medium",
  timeStyle: "short",
});

export function NotificationPopover() {
  const [request, setRequest] = useState({ trang: 0 });
  const [notifications, setNotifications] = useState<ReportNotification[]>([]);
  const [hasNext, setHasNext] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    getNotifications(request.trang, controller.signal)
      .then(page => {
        if (controller.signal.aborted) return;
        setNotifications(current => {
          if (page.trang === 0) return page.noiDung;
          const knownIds = new Set(current.map(item => item.id));
          return [...current, ...page.noiDung.filter(item => !knownIds.has(item.id))];
        });
        setHasNext(page.coTrangTiep);
      })
      .catch((failure: Partial<ApiErrorResponse>) => {
        if (failure.status === 401) {
          toast.error("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để xem thông báo.");
        }
        if (!controller.signal.aborted) {
          setError(failure.status === 401
            ? "Phiên đăng nhập đã hết hạn."
            : "Không tải được thông báo. Vui lòng thử lại.");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [request]);

  function load(trang: number) {
    setError("");
    setLoading(true);
    setRequest({ trang });
  }

  return (
    <div className="hf-notif-popover" role="region" aria-label="Danh sách thông báo" aria-busy={loading}>
      <div className="hf-notif-header">Thông báo</div>
      {notifications.length > 0 && (
        <ul className="hf-notif-list">
          {notifications.map(item => (
            <li key={item.id} className="hf-notif-item">
              <span>{labels[item.loaiThongBao]}</span>
              <strong>{item.tieuDe}</strong>
              <p>{item.noiDung}</p>
              <time dateTime={item.taoLuc}>{dateTime.format(new Date(item.taoLuc))}</time>
            </li>
          ))}
        </ul>
      )}
      {loading && <div className="hf-notif-empty" role="status">Đang tải thông báo…</div>}
      {error && (
        <div className="hf-notif-empty">
          <p role="alert">{error}</p>
          <button type="button" onClick={() => load(request.trang)}>Thử lại</button>
        </div>
      )}
      {!loading && !error && notifications.length === 0 && (
        <div className="hf-notif-empty">Hiện chưa có thông báo mới.</div>
      )}
      {!loading && !error && hasNext && (
        <div className="hf-notif-empty">
          <button type="button" onClick={() => load(request.trang + 1)}>Xem thêm</button>
        </div>
      )}
    </div>
  );
}
