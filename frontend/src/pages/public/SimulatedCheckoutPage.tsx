import { useEffect, useState, type CSSProperties } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import api, { ensureCsrfToken } from "@/services/api";

type KetQua = "thanh_cong" | "that_bai" | "da_huy";

interface PhienMoPhong {
  maPhienCong: string;
  maYeuCauNap: string;
  soTienVnd: number;
  hanThanhToan: string;
  thoiGianMayChu: string;
  conHan: boolean;
  nhanHienThi: string;
}

const KET_QUA: { ma: KetQua; nhan: string; daXong: string; nen: string }[] = [
  { ma: "thanh_cong", nhan: "Thanh toán thành công", daXong: "Cổng mô phỏng đã báo thanh toán thành công.", nen: "#15803d" },
  { ma: "that_bai", nhan: "Thanh toán thất bại", daXong: "Cổng mô phỏng đã báo thanh toán thất bại.", nen: "#b91c1c" },
  { ma: "da_huy", nhan: "Hủy thanh toán", daXong: "Cổng mô phỏng đã báo người dùng hủy thanh toán.", nen: "#4b5563" },
];

const khung: CSSProperties = {
  maxWidth: 460,
  margin: "8vh auto",
  padding: "1.75rem",
  border: "1px solid #e5e7eb",
  borderRadius: 12,
  fontFamily: "system-ui, sans-serif",
  color: "#1f2937",
  background: "#ffffff",
};

// Lỗi đã được interceptor của `api` chuẩn hóa thành { status, code, message }.
function docLoi(err: unknown): string {
  const loi = (err ?? {}) as { status?: number; message?: string };
  if (loi.status === 404) {
    return "Không tìm thấy phiên thanh toán mô phỏng này, hoặc hệ thống không chạy cổng mô phỏng.";
  }
  return loi.message || "Không kết nối được máy chủ.";
}

/**
 * Trang thanh toán của cổng [MÔ PHỎNG]: đóng vai trang của cổng thanh toán để người demo chọn kết quả.
 * Không có tiền thật. Backend chỉ phục vụ trang này khi chạy cổng mô phỏng.
 */
export function SimulatedCheckoutPage() {
  const { maPhienCong = "" } = useParams();
  const [thamSo] = useSearchParams();
  const maYeuCauNap = thamSo.get("maYeuCauNap") ?? "";
  const goc = `/payments/mo-phong/phien/${encodeURIComponent(maPhienCong)}`;

  const [phien, setPhien] = useState<PhienMoPhong | null>(null);
  const [loi, setLoi] = useState<string | null>(null);
  const [dangGui, setDangGui] = useState(false);
  const [daXong, setDaXong] = useState<string | null>(null);

  useEffect(() => {
    let conDung = true;
    api
      .get<PhienMoPhong>(goc, { params: { maYeuCauNap } })
      .then((res) => conDung && setPhien(res.data))
      .catch((err: unknown) => conDung && setLoi(docLoi(err)));
    return () => {
      conDung = false;
    };
  }, [goc, maYeuCauNap]);

  const chon = async (ketQua: (typeof KET_QUA)[number]) => {
    if (dangGui) return;
    setDangGui(true);
    setLoi(null);
    try {
      await ensureCsrfToken();
      await api.post(`${goc}/ket-qua`, { maYeuCauNap, ketQua: ketQua.ma });
      setDaXong(ketQua.daXong);
    } catch (err) {
      setLoi(docLoi(err));
    } finally {
      setDangGui(false);
    }
  };

  return (
    <main style={khung}>
      <p style={{ margin: 0, fontWeight: 700, color: "#b45309" }}>[MÔ PHỎNG] Cổng thanh toán giả lập</p>
      <p style={{ marginTop: 4, color: "#6b7280", fontSize: 14 }}>
        Không có tiền thật. Chọn kết quả mà cổng thanh toán sẽ báo về hệ thống.
      </p>

      {phien && (
        <dl style={{ margin: "1.25rem 0", fontSize: 15 }}>
          <dt style={{ color: "#6b7280" }}>Số tiền</dt>
          <dd style={{ margin: "0 0 0.75rem", fontSize: 24, fontWeight: 700 }}>
            {phien.soTienVnd.toLocaleString("vi-VN")} đ
          </dd>
          <dt style={{ color: "#6b7280" }}>Mã yêu cầu nạp</dt>
          <dd style={{ margin: "0 0 0.75rem", wordBreak: "break-all" }}>{phien.maYeuCauNap}</dd>
          <dt style={{ color: "#6b7280" }}>Hạn thanh toán</dt>
          <dd style={{ margin: 0 }}>{new Date(phien.hanThanhToan).toLocaleTimeString("vi-VN")}</dd>
        </dl>
      )}

      {loi && (
        <p role="alert" style={{ color: "#b91c1c" }}>
          {loi}
        </p>
      )}

      {daXong ? (
        <p role="status" style={{ fontWeight: 600 }}>
          {daXong} Trang ví sẽ tự cập nhật trong vài giây.
        </p>
      ) : phien && !phien.conHan ? (
        <p role="status">Phiên thanh toán này đã hết hạn. Hãy tạo yêu cầu nạp mới ở trang ví.</p>
      ) : (
        phien && (
          <div style={{ display: "grid", gap: "0.6rem" }}>
            {KET_QUA.map((kq) => (
              <button
                key={kq.ma}
                type="button"
                disabled={dangGui}
                onClick={() => void chon(kq)}
                style={{
                  padding: "0.7rem 1rem",
                  border: 0,
                  borderRadius: 8,
                  color: "#ffffff",
                  background: kq.nen,
                  fontSize: 15,
                  fontWeight: 600,
                  cursor: dangGui ? "wait" : "pointer",
                  opacity: dangGui ? 0.6 : 1,
                }}
              >
                {kq.nhan}
              </button>
            ))}
          </div>
        )
      )}

      <p style={{ marginTop: "1.5rem", fontSize: 14 }}>
        <Link to="/vi-tien">Quay lại trang ví</Link>
      </p>
    </main>
  );
}
