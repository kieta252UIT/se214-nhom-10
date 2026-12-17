import { useCallback, useState } from "react";
import { Link } from "react-router";
import { BangThongKe, ChiSo, KetQuaThongKe } from "@/components/admin/ThongKe";
import { layThongKeDoanhThuVaNapVi, layThongKeTinVaViPham } from "@/services/adminThongKeService";
import type {
  KyThongKe,
  ThongKeDoanhThuResponse,
  ThongKeTinVaViPhamResponse,
} from "@/types/adminFinance";
import {
  chiSoDoanhThu,
  dinhDangGio,
  dinhDangVnd,
  khongCoGiaoDich,
  khongCoTinVaBaoCao,
  kiemTraKy,
  kyMacDinh,
} from "@/utils/adminStatistics";

const nhanBaoCao = new Map([
  ["cho_xu_ly", "Chờ xử lý"],
  ["da_xac_nhan", "Đã xác nhận"],
  ["da_bac_bo", "Đã bác bỏ"],
  ["da_dong", "Đã đóng"],
]);

function KyBaoCao({ tuNgay, denNgay }: KyThongKe) {
  return (
    <p className="stat-period">
      Từ {tuNgay.split("-").reverse().join("/")} đến {denNgay.split("-").reverse().join("/")} · Giờ Việt Nam
    </p>
  );
}

function DoanhThu(data: ThongKeDoanhThuResponse) {
  const { chuoiTheoKy, truyVetBoiHoanLienQuanGoi } = data;
  if (khongCoGiaoDich(data)) {
    return <p className="staff-card stat-message" role="status">Không có giao dịch trong kỳ này.</p>;
  }
  const tong = chiSoDoanhThu(data);

  return (
    <>
      <KyBaoCao tuNgay={data.tuNgay} denNgay={data.denNgay} />
      <div className="staff-kpi-grid">
        {tong.map((item) => <ChiSo key={item.nhan} {...item} />)}
      </div>

      <BangThongKe
        tieuDe="Doanh thu gói và tiền nạp ví theo kỳ"
        cot={["Kỳ", ...tong.map((item) => item.nhan)]}
        rong={chuoiTheoKy.length ? undefined : "Không có dữ liệu chi tiết theo kỳ."}
      >
        {chuoiTheoKy.map((row) => (
          <tr key={row.ky}>
            <td>{row.ky}</td>
            {chiSoDoanhThu(row).map((item) => <td key={item.nhan}>{item.giaTri}</td>)}
          </tr>
        ))}
      </BangThongKe>

      <p className="stat-period">
        Tiền mua gói tính theo thời điểm mua. Bồi hoàn tính theo thời điểm ghi nhận, kể cả khi mua ở kỳ trước.
      </p>
      <BangThongKe
        tieuDe="Truy vết bồi hoàn liên quan gói"
        cot={["Kỳ mua và bồi hoàn", "Số tiền bồi hoàn", "Mua gốc", "Ghi nhận bồi hoàn",
          "Mã lần mua gốc", "Mã giao dịch mua gốc", "Mã giao dịch bồi hoàn"]}
        rong={truyVetBoiHoanLienQuanGoi.length ? undefined : "Không có bồi hoàn liên quan gói trong kỳ."}
      >
        {truyVetBoiHoanLienQuanGoi.map((row) => (
          <tr key={row.giaoDichBoiHoanId}>
            <td>
              {row.khacKyMuaVaBoiHoan
                ? <span className="staff-badge amber">Khác kỳ</span>
                : "Cùng kỳ"}
            </td>
            <td>{dinhDangVnd(row.soTienBoiHoanVnd)}</td>
            <td>{dinhDangGio(row.thoiDiemMuaGoc)}</td>
            <td>{dinhDangGio(row.thoiDiemGhiNhanBoiHoan)}</td>
            <td>{row.lanMuaGocId}</td>
            <td>{row.giaoDichMuaGocId ?? "—"}</td>
            <td>{row.giaoDichBoiHoanId}</td>
          </tr>
        ))}
      </BangThongKe>
    </>
  );
}

function TinVaViPham(data: ThongKeTinVaViPhamResponse) {
  if (khongCoTinVaBaoCao(data)) {
    return <p className="staff-card stat-message" role="status">Không có tin, quyết định hay báo cáo trong kỳ này.</p>;
  }
  const baoCao = Object.entries(data.baoCaoTheoTrangThai);
  return (
    <>
      <KyBaoCao tuNgay={data.tuNgay} denNgay={data.denNgay} />
      <div className="staff-kpi-grid">
        <ChiSo nhan="Tin mới" giaTri={data.soTinMoi.toLocaleString("vi-VN")} />
        <ChiSo nhan="Quyết định phê duyệt" giaTri={data.soQuyetDinhPheDuyet.toLocaleString("vi-VN")} />
        <ChiSo nhan="Quyết định từ chối" giaTri={data.soQuyetDinhTuChoi.toLocaleString("vi-VN")} />
        <ChiSo nhan="Tin vi phạm duy nhất" giaTri={data.soTinViPhamDuyNhat.toLocaleString("vi-VN")} />
      </div>
      <BangThongKe
        tieuDe="Báo cáo theo trạng thái"
        cot={["Trạng thái", "Số báo cáo"]}
        rong={baoCao.length ? undefined : "Không có báo cáo trong kỳ."}
      >
        {baoCao.map(([trangThai, soLuong]) => (
          <tr key={trangThai}>
            <td>{nhanBaoCao.get(trangThai) ?? trangThai}</td>
            <td>{soLuong.toLocaleString("vi-VN")}</td>
          </tr>
        ))}
      </BangThongKe>
    </>
  );
}

export function AdminDashboardPage() {
  const [doanhThu, setDoanhThu] = useState(true);
  const [ky, setKy] = useState(kyMacDinh);
  const [nhomTheo, setNhomTheo] = useState<"ngay" | "thang">("ngay");
  const loiKy = kiemTraKy(ky);

  const taiDoanhThu = useCallback(
    (signal: AbortSignal) => layThongKeDoanhThuVaNapVi({ ...ky, nhomTheo }, signal),
    [ky, nhomTheo]
  );
  const taiTin = useCallback(
    (signal: AbortSignal) => layThongKeTinVaViPham(ky, signal),
    [ky]
  );

  return (
    <div className="admin-statistics">
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Thống kê</h1>
          <p>Chọn khoảng ngày theo giờ Việt Nam để xem số liệu.</p>
        </div>
        <Link className="staff-btn staff-btn-outline" to="/admin/giam-sat">Giám sát vận hành →</Link>
      </div>

      <div className="staff-subtabs" role="group" aria-label="Loại thống kê">
        <button
          type="button"
          aria-pressed={doanhThu}
          className={`staff-subtab-btn ${doanhThu ? "active" : ""}`}
          onClick={() => setDoanhThu(true)}
        >
          Doanh thu và nạp ví
        </button>
        <button
          type="button"
          aria-pressed={!doanhThu}
          className={`staff-subtab-btn ${!doanhThu ? "active" : ""}`}
          onClick={() => setDoanhThu(false)}
        >
          Tin đăng và vi phạm
        </button>
      </div>
      <div className="staff-filter-bar">
        <div className="staff-filter-field">
          <label htmlFor="stat-from-date">Từ ngày</label>
          <input
            id="stat-from-date" type="date" className="staff-input" required
            value={ky.tuNgay} onChange={(e) => setKy({ ...ky, tuNgay: e.target.value })}
          />
        </div>
        <div className="staff-filter-field">
          <label htmlFor="stat-to-date">Đến ngày</label>
          <input
            id="stat-to-date" type="date" className="staff-input" required
            value={ky.denNgay} onChange={(e) => setKy({ ...ky, denNgay: e.target.value })}
          />
        </div>
        {doanhThu && (
          <div className="staff-filter-field">
            <label htmlFor="stat-group">Nhóm theo</label>
            <select
              id="stat-group" className="staff-select" value={nhomTheo}
              onChange={(e) => setNhomTheo(e.target.value === "thang" ? "thang" : "ngay")}
            >
              <option value="ngay">Ngày</option>
              <option value="thang">Tháng</option>
            </select>
          </div>
        )}
      </div>

      {loiKy ? (
        <p role="alert" className="staff-card stat-message">{loiKy}</p>
      ) : doanhThu ? (
        <KetQuaThongKe key={`${ky.tuNgay}/${ky.denNgay}/${nhomTheo}`} tai={taiDoanhThu}>
          {DoanhThu}
        </KetQuaThongKe>
      ) : (
        <KetQuaThongKe key={`${ky.tuNgay}/${ky.denNgay}/tin`} tai={taiTin}>
          {TinVaViPham}
        </KetQuaThongKe>
      )}
    </div>
  );
}
