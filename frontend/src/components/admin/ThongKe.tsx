import { useEffect, useState, type ReactNode } from "react";
import { taiThongKe, type TrangThaiTai } from "@/utils/adminStatistics";
import "./thong-ke.css";

interface KetQuaProps<T> {
  tai: (signal: AbortSignal) => Promise<T>;
  children: (data: T) => ReactNode;
}

export function KetQuaThongKe<T>({ tai, children }: KetQuaProps<T>) {
  const [ketQua, setKetQua] = useState<TrangThaiTai<T>>({ trangThai: "dangTai" });
  const [lanTai, setLanTai] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    void taiThongKe(tai, controller.signal, setKetQua);
    return () => controller.abort();
  }, [tai, lanTai]);

  if (ketQua.trangThai === "dangTai") {
    return <p className="staff-card stat-message" role="status">Đang tải dữ liệu…</p>;
  }
  if (ketQua.trangThai === "loi") {
    return (
      <div className="staff-card stat-message" role="alert">
        {ketQua.thongDiep}
        {ketQua.thuLai && (
          <button type="button" className="staff-btn staff-btn-dark" onClick={() => setLanTai((n) => n + 1)}>
            Thử lại
          </button>
        )}
      </div>
    );
  }
  return children(ketQua.duLieu);
}

export function ChiSo({ nhan, giaTri }: { nhan: string; giaTri: string }) {
  return (
    <div className="staff-kpi-card">
      <span className="staff-kpi-label">{nhan}</span>
      <strong className="staff-kpi-value">{giaTri}</strong>
    </div>
  );
}

interface BangProps {
  tieuDe: string;
  cot: string[];
  children: ReactNode;
  rong?: string;
}

export function BangThongKe({ tieuDe, cot, children, rong }: BangProps) {
  return (
    <section className="staff-card">
      <div className="staff-card-header">
        <h2 className="staff-card-title">{tieuDe}</h2>
      </div>
      {rong ? (
        <p className="stat-message">{rong}</p>
      ) : (
        <div className="staff-table-wrap" role="region" aria-label={tieuDe} tabIndex={0}>
          <table className="staff-table" aria-label={tieuDe}>
            <thead>
              <tr>{cot.map((nhan) => <th scope="col" key={nhan}>{nhan}</th>)}</tr>
            </thead>
            <tbody>{children}</tbody>
          </table>
        </div>
      )}
    </section>
  );
}
