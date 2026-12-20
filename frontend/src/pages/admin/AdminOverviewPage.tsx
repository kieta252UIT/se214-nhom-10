import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { useAuth } from "@/hooks/useAuth";
import { layDanhSachYeuCauKhoa } from "@/services/adminService";
import { layDanhSachKhieuNaiQuanTri } from "@/services/adminFinanceService";
import { adminDoiSoatService } from "@/services/adminDoiSoatService";
import { layGiamSatHeThong } from "@/services/adminThongKeService";
import { dinhDangGio, trangThaiDichVu } from "@/utils/adminStatistics";

const locksUrl = "/admin/tai-khoan?tab=de-xuat";
const complaintsUrl = "/admin/khieu-nai?tab=cho_giai_quyet";
const reconciliationUrl = "/admin/doi-soat?tab=co_sai_lech";

export function AdminOverviewPage() {
  const { user } = useAuth();
  const locks = useQuery({
    queryKey: ["locks", user?.id],
    queryFn: () => layDanhSachYeuCauKhoa({ trangThai: "cho_admin", trang: 0, kichThuoc: 3 }),
  });
  const complaints = useQuery({
    queryKey: ["complaints", user?.id],
    queryFn: ({ signal }) => layDanhSachKhieuNaiQuanTri({
      trangThai: "cho_giai_quyet", trang: 0, kichThuoc: 3,
    }, signal),
  });
  const reconciliations = useQuery({
    queryKey: ["reconciliations", user?.id],
    queryFn: () => adminDoiSoatService.layDanhSach({ trangThai: "co_sai_lech", trang: 0, kichThuoc: 3 }),
  });
  const monitoring = useQuery({
    queryKey: ["monitoring", user?.id],
    queryFn: ({ signal }) => layGiamSatHeThong(signal),
  });
  const sources = [locks, complaints, reconciliations, monitoring];
  const busy = sources.some(source => source.isFetching);
  const cards = [
    { title: "Đề xuất khóa chờ duyệt", to: locksUrl, source: locks,
      value: locks.data?.tongSo, note: "Từ kiểm duyệt viên" },
    { title: "Khiếu nại chờ giải quyết", to: complaintsUrl, source: complaints,
      value: complaints.data?.tongSo, note: "Giao dịch ví và gói đẩy tin" },
    { title: "Phiên đối soát có sai lệch", to: reconciliationUrl, source: reconciliations,
      value: reconciliations.data?.tongSo, note: "Tất cả các kỳ đối soát" },
    { title: "Trạng thái dịch vụ", to: "/admin/giam-sat", source: monitoring,
      value: monitoring.data && trangThaiDichVu(monitoring.data.trangThaiDichVu),
      note: monitoring.data && `Tỷ lệ lỗi API ${monitoring.data.tyLeLoiApiPhanTram}%` },
  ];
  const rows = [
    ...(locks.data?.noiDung ?? []).map(item => ({
      id: item.id, type: "Đề xuất khóa", color: "purple", to: locksUrl, action: "Xem đề xuất",
      subject: item.taiKhoanBiDeXuat.email, detail: item.lyDoDeXuat, time: item.taoLuc,
    })),
    ...(complaints.data?.noiDung ?? []).map(item => ({
      id: item.id, type: "Khiếu nại", color: "red", to: complaintsUrl + "&openId=" + item.id,
      action: "Xem phiếu", subject: item.emailNguoiGui || item.nguoiGuiId,
      detail: item.lyDo, time: item.taoLuc,
    })),
    ...(reconciliations.data?.noiDung ?? []).map(item => ({
      id: item.id, type: "Đối soát", color: "amber", to: reconciliationUrl, action: "Xem các phiên",
      subject: item.maNguonCong + (item.laMoPhong ? " (mô phỏng)" : ""),
      detail: `${item.soDongSaiLech} dòng sai lệch · ${item.loaiChay === "tu_dong_02h" ? "Tự động" : "Thủ công"}`,
      time: item.taoLuc,
    })),
  ].sort((a, b) => Date.parse(b.time) - Date.parse(a.time));

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Tổng quan vận hành</h1>
          <p>Xin chào <strong>{user?.hoTen || user?.email}</strong>. Theo dõi các yêu cầu chờ quyết định và kết quả đối soát.</p>
        </div>
        <div className="staff-header-actions">
          <button type="button" className="staff-btn staff-btn-outline" disabled={busy}
            onClick={() => sources.forEach(source => void source.refetch())}>
            {busy ? "Đang tải…" : "Làm mới số liệu"}
          </button>
          <Link to="/admin/thong-ke" className="staff-btn staff-btn-dark">Thống kê theo kỳ →</Link>
        </div>
      </div>
      <div className="staff-kpi-grid" aria-live="polite">
        {cards.map(({ title, to, source, value, note }) => (
          <Link key={to} className="staff-kpi-card" to={to}>
            <span className="staff-kpi-label">{title}</span>
            <strong className="staff-kpi-value">{value ?? (source.isPending ? "…" : "—")}</strong>
            <span className="staff-kpi-sub">{source.isError ? "Không tải được dữ liệu mới" : note}</span>
          </Link>
        ))}
      </div>
      <section className="staff-card">
        <div className="staff-card-header">
          <div>
            <h2 className="staff-card-title">Hồ sơ cần xem xét</h2>
            <p className="staff-card-subtitle">Tối đa 3 hồ sơ mỗi nhóm, sắp xếp theo thời điểm tạo.</p>
          </div>
        </div>
        {[locks, complaints, reconciliations].some(source => source.isError) &&
          <p className="staff-data-message" role="alert">Chưa cập nhật được đầy đủ các nhóm. Hãy thử làm mới số liệu.</p>}
        {rows.length > 0 ? (
          <div className="staff-table-wrap">
            <table className="staff-table">
              <thead><tr><th>Phân loại</th><th>Đối tượng</th><th>Nội dung</th><th>Thời điểm</th><th>Thao tác</th></tr></thead>
              <tbody>
                {rows.map(row => (
                  <tr key={row.id}>
                    <td><span className={`staff-badge ${row.color}`}>{row.type}</span></td>
                    <td>{row.subject}<div className="staff-card-subtitle">{row.id.slice(0, 8).toUpperCase()}</div></td>
                    <td className="staff-summary-text">{row.detail}</td>
                    <td>{dinhDangGio(row.time)}</td>
                    <td><Link className="staff-btn staff-btn-dark staff-btn-sm" to={row.to}>{row.action}</Link></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : busy ? <p className="staff-data-message">Đang tải hồ sơ…</p> :
          locks.isSuccess && complaints.isSuccess && reconciliations.isSuccess &&
            <p className="staff-data-message">Chưa có hồ sơ cần xem xét.</p>}
      </section>
    </div>
  );
}
