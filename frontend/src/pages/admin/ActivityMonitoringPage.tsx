import { Link } from "react-router";
import { BangThongKe, ChiSo, KetQuaThongKe } from "@/components/admin/ThongKe";
import { layGiamSatHeThong } from "@/services/adminThongKeService";
import type { GiamSatHeThongResponse } from "@/types/adminFinance";
import { chiSoDo, dinhDangGio, trangThaiDichVu } from "@/utils/adminStatistics";

function GiamSat(data: GiamSatHeThongResponse) {
  const phien = data.phienDoiSoatGanNhat;
  return (
    <>
      <p className="stat-period">Cập nhật lúc {dinhDangGio(data.capNhatLuc)} · Giờ Việt Nam</p>
      <div className="staff-kpi-grid">
        <ChiSo nhan="Trạng thái dịch vụ" giaTri={trangThaiDichVu(data.trangThaiDichVu)} />
        <ChiSo nhan="Tỷ lệ lỗi API" giaTri={chiSoDo(data.tyLeLoiApiPhanTram, "%")} />
        <ChiSo nhan="Tác vụ thất bại trong 24 giờ" giaTri={data.soJobThatBai24h.toLocaleString("vi-VN")} />
        <ChiSo nhan="Tuổi điểm gợi ý" giaTri={chiSoDo(data.tuoiDiemGoiYPhut, "phút")} />
      </div>
      <BangThongKe tieuDe="Thời gian phản hồi" cot={["Chức năng", "P95"]}>
        <tr><td>Tìm kiếm</td><td>{chiSoDo(data.p95TimKiemMs, "ms")}</td></tr>
        <tr><td>Gợi ý</td><td>{chiSoDo(data.p95GoiYMs, "ms")}</td></tr>
      </BangThongKe>
      <p className="stat-period">
        Tỷ lệ lỗi API (phản hồi 5xx) và P95 tính trong 60 phút gần nhất của máy chủ đang trả lời. Tuổi điểm gợi ý tính
        từ lần job tính điểm chạy thành công gần nhất.
      </p>
      <BangThongKe
        tieuDe="Phiên đối soát gần nhất"
        cot={["Tạo lúc", "Kết quả", "Số dòng sai lệch", "Nguồn cổng", "Từ lúc", "Đến lúc", "Mã phiên"]}
        rong={phien ? undefined : "Chưa có phiên đối soát."}
      >
        {phien && (
          <tr>
            <td>{dinhDangGio(phien.taoLuc)}</td>
            <td>{phien.trangThai === "khop_hoan_toan" ? "Khớp hoàn toàn" : "Có sai lệch"}</td>
            <td>{phien.soDongSaiLech.toLocaleString("vi-VN")}</td>
            <td>{phien.maNguonCong} {phien.laMoPhong && "(mô phỏng)"} · {phien.trangThaiNguonCong}</td>
            <td>{dinhDangGio(phien.tuLuc)}</td>
            <td>{dinhDangGio(phien.denLuc)}</td>
            <td>{phien.id}</td>
          </tr>
        )}
      </BangThongKe>
    </>
  );
}

export function ActivityMonitoringPage() {
  return (
    <div className="admin-statistics">
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Giám sát vận hành</h1>
        </div>
        <Link className="staff-btn staff-btn-outline" to="/admin/doi-soat">Xem các phiên đối soát →</Link>
      </div>
      <KetQuaThongKe tai={layGiamSatHeThong}>{GiamSat}</KetQuaThongKe>
    </div>
  );
}
