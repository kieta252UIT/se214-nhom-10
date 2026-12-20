import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { useAuth } from "@/hooks/useAuth";
import { moderationService } from "@/services/moderationService";
import { getModerationReports } from "@/services/reportService";
import {
  formatDienTichM2,
  formatGiaGocVaDonVi,
  formatLoaiBdsLabel,
} from "@/utils/priceFormatter";

function formatInstantVi(isoStr?: string | null): string {
  if (!isoStr) return "Đang cập nhật";
  const dt = new Date(isoStr);
  if (Number.isNaN(dt.getTime())) return isoStr;
  const dd = String(dt.getDate()).padStart(2, "0");
  const mm = String(dt.getMonth() + 1).padStart(2, "0");
  const yyyy = dt.getFullYear();
  const hh = String(dt.getHours()).padStart(2, "0");
  const min = String(dt.getMinutes()).padStart(2, "0");
  return `${dd}/${mm}/${yyyy} ${hh}:${min}`;
}

export function KdvDashboardPage() {
  const { user } = useAuth();
  const listings = useQuery({
    queryKey: ["moderation-listings", user?.id],
    queryFn: () => moderationService.getPendingListings(0, 8),
  });
  const reports = useQuery({
    queryKey: ["moderation-reports", user?.id],
    queryFn: ({ signal }) => getModerationReports("cho_xu_ly", 0, 8, signal),
  });
  const pendingListings = listings.data?.noiDung ?? [];
  const busy = listings.isFetching || reports.isFetching;
  const queues = [
    { title: "Tin đang chờ kiểm duyệt", to: "/kdv/tham-dinh", query: listings, action: "Mở hàng chờ thẩm định" },
    { title: "Báo cáo chờ xử lý", to: "/kdv/bao-cao", query: reports, action: "Mở danh sách báo cáo" },
  ];

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Bàn làm việc Kiểm duyệt viên</h1>
          <p>Xin chào <strong>{user?.hoTen || user?.email}</strong>. Theo dõi tin đăng và báo cáo vi phạm cần xử lý.</p>
        </div>
        <div className="staff-header-actions">
          <button type="button" className="staff-btn staff-btn-outline" disabled={busy}
            onClick={() => { void listings.refetch(); void reports.refetch(); }}>
            {busy ? "Đang tải…" : "Làm mới số liệu"}
          </button>
          <Link to="/kdv/tham-dinh?tab=lich-su" className="staff-btn staff-btn-dark">
            Lịch sử kiểm duyệt của tôi →
          </Link>
        </div>
      </div>

      <div className="staff-kpi-grid staff-queue-grid" aria-live="polite">
        {queues.map(({ title, to, query, action }) => (
          <Link key={to} to={to} className="staff-kpi-card">
            <span className="staff-kpi-label">{title}</span>
            <strong className="staff-kpi-value">{query.data?.tongSo ?? (query.isPending ? "…" : "—")}</strong>
            <span className="staff-kpi-sub">{query.isError ? "Không tải được dữ liệu mới" : action + " →"}</span>
          </Link>
        ))}
      </div>

      {/* Bảng 1: Hàng chờ thẩm định mới nhất từ API */}
      <div className="staff-card">
        <div className="staff-card-header">
          <div>
            <h3 className="staff-card-title">
              Hàng chờ thẩm định tin đăng
            </h3>
            <p className="staff-card-subtitle">
              Danh sách các tin đăng mới và tin chỉnh sửa đang chờ Kiểm duyệt
              viên xét duyệt từ hệ thống
            </p>
          </div>
          <Link
            to="/kdv/tham-dinh"
            className="staff-btn staff-btn-outline staff-btn-sm"
            style={{ textDecoration: "none" }}
          >
            Xem toàn bộ danh sách tin →
          </Link>
        </div>

        <div className="staff-table-wrap">
          {listings.isError ? <p className="staff-data-message" role="alert">Không tải được hàng chờ. Hãy thử làm mới.</p> : listings.isPending ? (
            <div style={{ padding: "28px", textAlign: "center", color: "#64748b" }}>
              Đang tải danh sách tin chờ kiểm duyệt...
            </div>
          ) : pendingListings.length > 0 ? (
            <table className="staff-table">
              <thead>
                <tr>
                  <th>Mã tin</th>
                  <th>Tiêu đề & Phân loại</th>
                  <th>Khu vực</th>
                  <th>Nguồn nộp</th>
                  <th>Mức giá & Diện tích</th>
                  <th>Ngày gửi</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {pendingListings.map((item) => {
                  const nd = item.noiDung;
                  const isResubmission = (nd?.soPhienBan ?? 1) > 1;
                  return (
                    <tr key={item.id}>
                      <td style={{ fontWeight: 700, color: "#0f3d32" }}>
                        {item.id.slice(0, 8).toUpperCase()}
                      </td>
                      <td>
                        <div style={{ fontWeight: 600, color: "#0f172a" }}>
                          {nd?.tieuDe}
                        </div>
                        <div style={{ fontSize: "0.78rem", color: "#64748b" }}>
                          {formatLoaiBdsLabel(nd?.loaiBds)}
                        </div>
                      </td>
                      <td>{nd?.khuVuc}</td>
                      <td>
                        <span
                          className={`staff-badge ${
                            isResubmission ? "blue" : "amber"
                          }`}
                        >
                          {isResubmission
                            ? `Tin nộp lại (Lần ${nd.soPhienBan})`
                            : "Tin đăng mới"}
                        </span>
                      </td>
                      <td>
                        <div style={{ fontWeight: 700, color: "#08775f" }}>
                          {formatGiaGocVaDonVi(nd?.giaGoc, nd?.donViGia)}
                        </div>
                        <div style={{ fontSize: "0.76rem", color: "#64748b" }}>
                          {formatDienTichM2(nd?.dienTichM2)}
                        </div>
                      </td>
                      <td style={{ color: "#64748b" }}>
                        {formatInstantVi(nd?.taoLuc || item.ngayDang)}
                      </td>
                      <td>
                        <Link
                          to={`/kdv/tham-dinh?openId=${encodeURIComponent(
                            item.id
                          )}`}
                          className="staff-btn staff-btn-primary staff-btn-sm"
                          style={{ textDecoration: "none" }}
                        >
                          Xem và thẩm định
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          ) : (
            <div style={{ padding: "32px 20px", textAlign: "center" }}>
              <p style={{ margin: "0 0 12px", color: "#475569", fontWeight: 600 }}>
                Hiện không có tin đăng nào đang ở trạng thái chờ kiểm duyệt.
              </p>
            </div>
          )}
        </div>
      </div>

      {/* Bảng 2: Báo cáo vi phạm cần ưu tiên */}
      <div className="staff-card">
        <div className="staff-card-header">
          <div>
            <h3 className="staff-card-title">
              Báo cáo vi phạm cần xử lý & Đề xuất khóa
            </h3>
            <p className="staff-card-subtitle">
              Kiểm tra bằng chứng phản ánh, gỡ tin vi phạm và gửi đề xuất khóa
              tài khoản lên Quản trị viên nếu tái phạm
            </p>
          </div>
          <Link
            to="/kdv/bao-cao"
            className="staff-btn staff-btn-outline staff-btn-sm"
            style={{ textDecoration: "none" }}
          >
            Mở trình xử lý báo cáo →
          </Link>
        </div>

        <div className="staff-table-wrap">
          {reports.isError ? (
            <p className="staff-data-message" role="alert">Không tải được báo cáo. Hãy thử làm mới.</p>
          ) : reports.isPending ? (
            <p className="staff-data-message">Đang tải báo cáo…</p>
          ) : reports.data.noiDung.length === 0 ? (
            <p className="staff-data-message">Không có báo cáo nào chờ xử lý.</p>
          ) : (
            <table className="staff-table">
              <thead>
                <tr><th>Mã báo cáo</th><th>Tin bị báo cáo</th><th>Lý do</th><th>Ngày gửi</th><th>Thao tác</th></tr>
              </thead>
              <tbody>
                {reports.data.noiDung.map(report => (
                  <tr key={report.id}>
                    <td>{report.id.slice(0, 8).toUpperCase()}</td>
                    <td className="staff-summary-text">{report.tieuDeTin || report.tinId}</td>
                    <td className="staff-summary-text">{report.lyDo}</td>
                    <td>{formatInstantVi(report.guiLuc)}</td>
                    <td>
                      <Link to={`/kdv/bao-cao?openId=${report.id}`} className="staff-btn staff-btn-outline staff-btn-sm">
                        Xem báo cáo
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </div>
    </div>
  );
}
