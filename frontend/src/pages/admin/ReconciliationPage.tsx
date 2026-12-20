import { useSearchParams } from "react-router";
import { useCallback, useEffect, useRef, useState } from "react";
import { DieuChinhViModal } from "@/components/admin/DieuChinhViModal";
import { adminDoiSoatService } from "@/services/adminDoiSoatService";
import { toast } from "@/stores/useToastStore";
import type {
  ChiTietPhienDoiSoatResponse,
  DongSaiLechDoiSoatDto,
  PhienDoiSoatTomTatResponse,
  TrangPhienDoiSoatResponse,
  TrangThaiDoiSoat,
  TrangThaiNguonCong,
} from "@/types/adminFinance";
import type { ApiErrorResponse } from "@/types/api";

const KICH_THUOC_TRANG = 10;
const SO_NGAY_TOI_DA = 366;
const GHI_CHU_TOI_DA = 500;

const nhanLoaiSaiLech: Record<string, string> = {
  CONG_THU_CHUA_CONG_VI: "Cổng đã thu, ví chưa được cộng",
  VI_CONG_KHONG_CO_CONG: "Ví đã cộng, cổng không ghi nhận",
  CONG_LAP_MA_THU_TIEN: "Cổng lặp mã thu tiền",
  LECH_SO_TIEN: "Lệch số tiền",
  LECH_SO_DU_KY: "Lệch số dư kỳ",
  LECH_THOI_LUONG_GOI: "Lệch thời lượng gói",
  THIEU_NGUON_CONG: "Thiếu nguồn cổng thanh toán",
};

const nhanNguonCong: Record<TrangThaiNguonCong, string> = {
  SAN_SANG: "Nguồn cổng sẵn sàng",
  THIEU_NGUON: "Thiếu nguồn cổng",
  LOI_KET_NOI_CONG: "Lỗi kết nối cổng",
};

type BoLoc = "ALL" | TrangThaiDoiSoat;

function laLoiApi(e: unknown): e is ApiErrorResponse {
  return typeof e === "object" && e !== null && "message" in e;
}

function thongDiepLoi(e: unknown, macDinh: string): string {
  if (!laLoiApi(e)) return macDinh;
  return e.truongLoi?.[0]?.thongDiep || e.message || macDinh;
}

function ngayVn(d: Date): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Ho_Chi_Minh" }).format(d);
}

function homQuaVn(): string {
  return ngayVn(new Date(Date.now() - 24 * 60 * 60 * 1000));
}

function dinhDangGio(iso: string): string {
  return new Date(iso).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" });
}

function dinhDangVnd(v: number | null | undefined): string {
  if (v === null || v === undefined) return "—";
  return `${v.toLocaleString("vi-VN")} đ`;
}

function dinhDangChenhLech(v: number): string {
  return `${v > 0 ? "+" : ""}${v.toLocaleString("vi-VN")} đ`;
}

function kiemTraKy(tuNgay: string, denNgay: string, ghiChu: string): string | null {
  if (!tuNgay || !denNgay) return "Vui lòng chọn đủ từ ngày và đến ngày.";
  if (denNgay < tuNgay) return "Đến ngày phải từ ngày bắt đầu trở đi.";
  if (denNgay > ngayVn(new Date())) return "Không đối soát kỳ trong tương lai.";
  const soNgay =
    Math.round((Date.parse(denNgay) - Date.parse(tuNgay)) / (24 * 60 * 60 * 1000)) + 1;
  if (Number.isNaN(soNgay)) return "Định dạng ngày không hợp lệ.";
  if (soNgay > SO_NGAY_TOI_DA) return `Kỳ đối soát tối đa ${SO_NGAY_TOI_DA} ngày.`;
  if (ghiChu.trim().length > GHI_CHU_TOI_DA) return `Ghi chú tối đa ${GHI_CHU_TOI_DA} ký tự.`;
  return null;
}

function BadgeTrangThai({ trangThai }: { trangThai: TrangThaiDoiSoat }) {
  return trangThai === "khop_hoan_toan" ? (
    <span className="staff-badge green">Khớp hoàn toàn</span>
  ) : (
    <span className="staff-badge amber">Có sai lệch</span>
  );
}

function BadgeNguon({ trangThai }: { trangThai: TrangThaiNguonCong }) {
  const mau = trangThai === "SAN_SANG" ? "green" : "red";
  return <span className={`staff-badge ${mau}`}>{nhanNguonCong[trangThai] ?? trangThai}</span>;
}

export function ReconciliationPage() {
  const [params] = useSearchParams();
  const [boLoc, setBoLoc] = useState<BoLoc>(params.get("tab") === "co_sai_lech" ? "co_sai_lech" : "ALL");
  const [trang, setTrang] = useState(0);
  const [du, setDu] = useState<TrangPhienDoiSoatResponse | null>(null);
  const [dangTai, setDangTai] = useState(true);
  const [loiTai, setLoiTai] = useState<string | null>(null);
  const [lanTai, setLanTai] = useState(0);
  const idYeuCauDs = useRef(0);
  const [ganNhat, setGanNhat] = useState<PhienDoiSoatTomTatResponse | null>(null);
  const [dongDieuChinh, setDongDieuChinh] = useState<DongSaiLechDoiSoatDto | null>(null);

  // KPI "Phiên gần nhất" tải riêng, không phụ thuộc bộ lọc hay trang của bảng.
  useEffect(() => {
    let huy = false;
    adminDoiSoatService
      .layDanhSach({ trang: 0, kichThuoc: 1 })
      .then((r) => {
        if (!huy) setGanNhat(r.noiDung[0] ?? null);
      })
      .catch(() => {
        if (!huy) setGanNhat(null);
      });
    return () => {
      huy = true;
    };
  }, [lanTai]);

  // Modal chạy thủ công
  const [moChay, setMoChay] = useState(false);
  const [tuNgay, setTuNgay] = useState(homQuaVn);
  const [denNgay, setDenNgay] = useState(homQuaVn);
  const [ghiChu, setGhiChu] = useState("");
  const [loiForm, setLoiForm] = useState<string | null>(null);
  const [dangChay, setDangChay] = useState(false);

  // Chi tiết phiên
  const [chiTiet, setChiTiet] = useState<ChiTietPhienDoiSoatResponse | null>(null);
  const [dangTaiChiTiet, setDangTaiChiTiet] = useState(false);
  const [loiChiTiet, setLoiChiTiet] = useState<string | null>(null);
  const [dangXuat, setDangXuat] = useState(false);
  const idYeuCauCt = useRef(0);

  useEffect(() => {
    const id = ++idYeuCauDs.current;
    setDangTai(true);
    setLoiTai(null);
    adminDoiSoatService
      .layDanhSach({
        trangThai: boLoc === "ALL" ? undefined : boLoc,
        trang,
        kichThuoc: KICH_THUOC_TRANG,
      })
      .then((r) => {
        if (id === idYeuCauDs.current) setDu(r);
      })
      .catch((e) => {
        if (id === idYeuCauDs.current) {
          setDu(null);
          setLoiTai(thongDiepLoi(e, "Không tải được danh sách phiên đối soát."));
        }
      })
      .finally(() => {
        if (id === idYeuCauDs.current) setDangTai(false);
      });
  }, [boLoc, trang, lanTai]);

  const taiLai = useCallback(() => setLanTai((n) => n + 1), []);

  const doiBoLoc = (b: BoLoc) => {
    setBoLoc(b);
    setTrang(0);
  };

  const moChiTiet = (phien: PhienDoiSoatTomTatResponse) => {
    const id = ++idYeuCauCt.current;
    setChiTiet(null);
    setLoiChiTiet(null);
    setDangTaiChiTiet(true);
    adminDoiSoatService
      .layChiTiet(phien.id)
      .then((r) => {
        if (id === idYeuCauCt.current) setChiTiet(r);
      })
      .catch((e) => {
        if (id === idYeuCauCt.current) {
          setLoiChiTiet(thongDiepLoi(e, "Không tải được chi tiết phiên đối soát."));
        }
      })
      .finally(() => {
        if (id === idYeuCauCt.current) setDangTaiChiTiet(false);
      });
  };

  const dongChiTiet = () => {
    idYeuCauCt.current++;
    setDongDieuChinh(null);
    setChiTiet(null);
    setLoiChiTiet(null);
    setDangTaiChiTiet(false);
  };

  const moFormChay = () => {
    setTuNgay(homQuaVn());
    setDenNgay(homQuaVn());
    setGhiChu("");
    setLoiForm(null);
    setMoChay(true);
  };

  const xacNhanChay = async () => {
    if (dangChay) return;
    const loi = kiemTraKy(tuNgay, denNgay, ghiChu);
    if (loi) {
      setLoiForm(loi);
      return;
    }
    setLoiForm(null);
    setDangChay(true);
    try {
      const { phien, phatLai } = await adminDoiSoatService.chayThuCong({
        tuNgay,
        denNgay,
        ghiChu,
      });
      setMoChay(false);
      toast.success(
        phatLai
          ? "Yêu cầu này đã được chạy trước đó, hiển thị lại kết quả cũ."
          : phien.trangThai === "khop_hoan_toan"
            ? "Đối soát xong: khớp hoàn toàn."
            : `Đối soát xong: phát hiện ${phien.danhSachSaiLech.length} dòng sai lệch.`,
        "Đã chạy đối soát"
      );
      doiBoLoc("ALL");
      taiLai();
      idYeuCauCt.current++;
      setChiTiet(phien);
      setLoiChiTiet(null);
      setDangTaiChiTiet(false);
    } catch (e) {
      setLoiForm(thongDiepLoi(e, "Không chạy được đối soát. Bấm lại để thử lại với cùng yêu cầu."));
    } finally {
      setDangChay(false);
    }
  };

  const xuat = async (format: "csv" | "json") => {
    if (!chiTiet || dangXuat) return;
    setDangXuat(true);
    try {
      await adminDoiSoatService.xuatNguon(chiTiet.id, format);
    } catch (e) {
      toast.error(thongDiepLoi(e, "Không xuất được nguồn cổng của phiên này."), "Xuất thất bại");
    } finally {
      setDangXuat(false);
    }
  };

  const danhSach = du?.noiDung ?? [];
  const tongSo = du?.tongSo ?? 0;
  const tongTrang = Math.max(1, Math.ceil(tongSo / KICH_THUOC_TRANG));
  const soCoSaiLech = danhSach.filter((p) => p.trangThai === "co_sai_lech").length;
  const modalMo = chiTiet !== null || dangTaiChiTiet || loiChiTiet !== null;

  return (
    <div>
      <div className="staff-page-header">
        <div className="staff-page-title-group">
          <h1>Đối soát giao dịch</h1>
          <p>
            Xem các phiên đối soát tự động 02:00 và thủ công giữa sổ ví nội bộ với nguồn thu tiền
            của cổng thanh toán, kiểm tra từng dòng sai lệch và xuất nguồn cổng làm chứng cứ.
          </p>
        </div>
        <div className="staff-header-actions">
          <button type="button" className="staff-btn staff-btn-outline" onClick={taiLai}>
            Tải lại
          </button>
          <button type="button" className="staff-btn staff-btn-dark" onClick={moFormChay}>
            + Chạy đối soát thủ công
          </button>
        </div>
      </div>

      <div className="staff-kpi-grid">
        <div className="staff-kpi-card">
          <div className="staff-kpi-top">
            <span className="staff-kpi-label">Phiên gần nhất</span>
            {ganNhat && <BadgeTrangThai trangThai={ganNhat.trangThai} />}
          </div>
          <div className="staff-kpi-value">
            {ganNhat ? dinhDangGio(ganNhat.mocChot) : "—"}
          </div>
          <div className="staff-kpi-sub">
            <span>
              {ganNhat
                ? ganNhat.loaiChay === "tu_dong_02h"
                  ? "Chạy tự động 02:00"
                  : "Chạy thủ công"
                : "Chưa có phiên nào"}
            </span>
          </div>
        </div>
        <div className="staff-kpi-card">
          <div className="staff-kpi-top">
            <span className="staff-kpi-label">Tổng số phiên</span>
          </div>
          <div className="staff-kpi-value">{tongSo}</div>
          <div className="staff-kpi-sub">
            <span>Theo bộ lọc đang chọn</span>
          </div>
        </div>
        <div className="staff-kpi-card">
          <div className="staff-kpi-top">
            <span className="staff-kpi-label">Phiên có sai lệch (trang này)</span>
            {soCoSaiLech > 0 && <span className="staff-badge amber">Cần xem</span>}
          </div>
          <div className="staff-kpi-value">{soCoSaiLech}</div>
          <div className="staff-kpi-sub">
            <span>Trên {danhSach.length} phiên đang hiển thị</span>
          </div>
        </div>
      </div>

      <div className="staff-subtabs">
        <button
          type="button"
          className={`staff-subtab-btn ${boLoc === "ALL" ? "active" : ""}`}
          onClick={() => doiBoLoc("ALL")}
        >
          Tất cả phiên
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${boLoc === "co_sai_lech" ? "active" : ""}`}
          onClick={() => doiBoLoc("co_sai_lech")}
        >
          Có sai lệch
        </button>
        <button
          type="button"
          className={`staff-subtab-btn ${boLoc === "khop_hoan_toan" ? "active" : ""}`}
          onClick={() => doiBoLoc("khop_hoan_toan")}
        >
          Khớp hoàn toàn
        </button>
      </div>

      <div className="staff-card">
        <div className="staff-card-header">
          <div>
            <h3 className="staff-card-title">Danh sách phiên đối soát</h3>
            <p className="staff-card-subtitle">
              Giờ hiển thị theo múi giờ Việt Nam (Asia/Ho_Chi_Minh)
            </p>
          </div>
        </div>

        <div className="staff-table-wrap" data-motion-panel={boLoc}>
          <table className="staff-table">
            <thead>
              <tr>
                <th>Mốc chốt</th>
                <th>Kỳ đối soát</th>
                <th>Loại chạy</th>
                <th>Nguồn cổng</th>
                <th>Số dòng lệch</th>
                <th>Kết quả</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {dangTai && (
                <tr>
                  <td colSpan={7}>Đang tải danh sách phiên đối soát…</td>
                </tr>
              )}
              {!dangTai && loiTai && (
                <tr>
                  <td colSpan={7} role="alert">
                    {loiTai}{" "}
                    <button type="button" className="staff-btn staff-btn-outline staff-btn-sm" onClick={taiLai}>
                      Thử lại
                    </button>
                  </td>
                </tr>
              )}
              {!dangTai && !loiTai && danhSach.length === 0 && (
                <tr>
                  <td colSpan={7}>Chưa có phiên đối soát nào.</td>
                </tr>
              )}
              {!dangTai &&
                !loiTai &&
                danhSach.map((p) => (
                  <tr key={p.id}>
                    <td style={{ fontWeight: 700 }}>{dinhDangGio(p.mocChot)}</td>
                    <td>
                      {dinhDangGio(p.tuLuc)}
                      <div style={{ fontSize: "0.75rem", color: "#64748b" }}>
                        đến {dinhDangGio(p.denLuc)}
                      </div>
                    </td>
                    <td>{p.loaiChay === "tu_dong_02h" ? "Tự động 02:00" : "Thủ công"}</td>
                    <td>
                      <BadgeNguon trangThai={p.trangThaiNguonCong} />
                      {p.laMoPhong && (
                        <div style={{ fontSize: "0.75rem", color: "#64748b" }}>[MÔ PHỎNG] Cổng mô phỏng</div>
                      )}
                    </td>
                    <td>{p.soDongSaiLech}</td>
                    <td>
                      <BadgeTrangThai trangThai={p.trangThai} />
                    </td>
                    <td>
                      <button
                        type="button"
                        className="staff-btn staff-btn-outline staff-btn-sm"
                        onClick={() => moChiTiet(p)}
                      >
                        Xem chi tiết
                      </button>
                    </td>
                  </tr>
                ))}
            </tbody>
          </table>
        </div>

        {tongSo > KICH_THUOC_TRANG && (
          <div className="staff-header-actions" style={{ padding: "0.75rem 1rem", justifyContent: "flex-end" }}>
            <button
              type="button"
              className="staff-btn staff-btn-outline staff-btn-sm"
              disabled={trang === 0 || dangTai}
              onClick={() => setTrang((t) => Math.max(0, t - 1))}
            >
              Trang trước
            </button>
            <span style={{ fontSize: "0.85rem" }}>
              Trang {trang + 1} / {tongTrang}
            </span>
            <button
              type="button"
              className="staff-btn staff-btn-outline staff-btn-sm"
              disabled={trang + 1 >= tongTrang || dangTai}
              onClick={() => setTrang((t) => t + 1)}
            >
              Trang sau
            </button>
          </div>
        )}
      </div>

      {moChay && (
        <div className="staff-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="recon-run-title">
          <div className="staff-modal">
            <div className="staff-modal-header">
              <h3 id="recon-run-title">Chạy đối soát thủ công</h3>
              <button
                type="button"
                className="staff-btn staff-btn-outline staff-btn-sm"
                disabled={dangChay}
                onClick={() => setMoChay(false)}
              >
                Đóng
              </button>
            </div>
            <div className="staff-modal-body">
              <div className="staff-filter-field">
                <label htmlFor="recon-from">Từ ngày *</label>
                <input
                  id="recon-from"
                  type="date"
                  className="staff-input"
                  value={tuNgay}
                  max={ngayVn(new Date())}
                  onChange={(e) => setTuNgay(e.target.value)}
                />
              </div>
              <div className="staff-filter-field">
                <label htmlFor="recon-to">Đến ngày *</label>
                <input
                  id="recon-to"
                  type="date"
                  className="staff-input"
                  value={denNgay}
                  max={ngayVn(new Date())}
                  onChange={(e) => setDenNgay(e.target.value)}
                />
              </div>
              <div className="staff-filter-field">
                <label htmlFor="recon-note">Ghi chú (tùy chọn, tối đa {GHI_CHU_TOI_DA} ký tự)</label>
                <textarea
                  id="recon-note"
                  rows={3}
                  className="staff-textarea"
                  value={ghiChu}
                  maxLength={GHI_CHU_TOI_DA}
                  onChange={(e) => setGhiChu(e.target.value)}
                />
              </div>
              <p style={{ fontSize: "0.8rem", color: "#64748b" }}>
                Kỳ tính theo ngày Việt Nam, tối đa {SO_NGAY_TOI_DA} ngày, không được ở tương lai.
              </p>
              {loiForm && (
                <p role="alert" style={{ color: "#b91c1c", fontWeight: 600 }}>
                  {loiForm}
                </p>
              )}
            </div>
            <div className="staff-modal-footer">
              <button
                type="button"
                className="staff-btn staff-btn-outline"
                disabled={dangChay}
                onClick={() => setMoChay(false)}
              >
                Hủy
              </button>
              <button
                type="button"
                className="staff-btn staff-btn-dark"
                disabled={dangChay}
                onClick={xacNhanChay}
              >
                {dangChay ? "Đang đối soát…" : "Chạy đối soát"}
              </button>
            </div>
          </div>
        </div>
      )}

      {modalMo && (
        <div className="staff-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="recon-detail-title">
          <div className="staff-modal" style={{ maxWidth: 960, width: "95%", maxHeight: "90vh", overflowY: "auto" }}>
            <div className="staff-modal-header">
              <h3 id="recon-detail-title">Chi tiết phiên đối soát</h3>
              <button type="button" className="staff-btn staff-btn-outline staff-btn-sm" onClick={dongChiTiet}>
                Đóng
              </button>
            </div>
            <div className="staff-modal-body">
              {dangTaiChiTiet && <p>Đang tải chi tiết…</p>}
              {loiChiTiet && <p role="alert" style={{ color: "#b91c1c" }}>{loiChiTiet}</p>}
              {chiTiet && (
                <>
                  <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 12 }}>
                    <BadgeTrangThai trangThai={chiTiet.trangThai} />
                    <BadgeNguon trangThai={chiTiet.trangThaiNguonCong} />
                    {chiTiet.laMoPhong && <span className="staff-badge slate">[MÔ PHỎNG] Cổng mô phỏng</span>}
                    <span className="staff-badge blue">
                      {chiTiet.loaiChay === "tu_dong_02h" ? "Tự động 02:00" : "Thủ công"}
                    </span>
                  </div>
                  <p style={{ fontSize: "0.85rem", color: "#475569" }}>
                    Kỳ: [{dinhDangGio(chiTiet.tuLuc)}, {dinhDangGio(chiTiet.denLuc)}) (không gồm mốc
                    cuối) · Mốc chốt: {dinhDangGio(chiTiet.mocChot)} · Nguồn: {chiTiet.maNguonCong}
                  </p>
                  {chiTiet.checksumNguonCong && (
                    <p style={{ fontSize: "0.78rem", color: "#475569", overflowWrap: "anywhere" }}>
                      Checksum nguồn cổng: <code>{chiTiet.checksumNguonCong}</code>
                    </p>
                  )}
                  {chiTiet.lyDoThieuNguon && (
                    <p role="alert" style={{ color: "#b45309", fontWeight: 600 }}>
                      Thiếu nguồn cổng: {chiTiet.lyDoThieuNguon}
                    </p>
                  )}

                  <div className="staff-table-wrap">
                    <table className="staff-table">
                      <tbody>
                        <tr><td>Tổng số dư đầu kỳ</td><td>{dinhDangVnd(chiTiet.tongSoDuDauKyVnd)}</td></tr>
                        <tr><td>Tổng nạp trong kỳ</td><td>{dinhDangVnd(chiTiet.tongNapTrongKyVnd)}</td></tr>
                        <tr><td>Tổng hoàn trong kỳ</td><td>{dinhDangVnd(chiTiet.tongHoanTrongKyVnd)}</td></tr>
                        <tr><td>Điều chỉnh ròng</td><td>{dinhDangVnd(chiTiet.tongDieuChinhRongVnd)}</td></tr>
                        <tr><td>Tổng mua gói trong kỳ</td><td>{dinhDangVnd(chiTiet.tongMuaGoiTrongKyVnd)}</td></tr>
                        <tr><td>Tổng số dư cuối kỳ</td><td>{dinhDangVnd(chiTiet.tongSoDuCuoiKyVnd)}</td></tr>
                        <tr>
                          <td>Tổng thu theo cổng</td>
                          <td>
                            {dinhDangVnd(chiTiet.tongThuCongVnd)}
                            {chiTiet.trangThaiNguonCong !== "SAN_SANG" && (
                              <span style={{ color: "#b45309" }}> (chưa xác minh: nguồn cổng không sẵn sàng)</span>
                            )}
                          </td>
                        </tr>
                      </tbody>
                    </table>
                  </div>

                  <h4 style={{ margin: "16px 0 8px" }}>
                    Dòng sai lệch ({chiTiet.danhSachSaiLech.length})
                  </h4>
                  {chiTiet.danhSachSaiLech.length === 0 ? (
                    <p>Không có sai lệch trong phiên này.</p>
                  ) : (
                    <div className="staff-table-wrap">
                      <table className="staff-table">
                        <thead>
                          <tr>
                            <th>Loại sai lệch</th>
                            <th>Mã yêu cầu nạp / Mã thu tiền cổng</th>
                            <th>Tài khoản</th>
                            <th>Giao dịch ví</th>
                            <th>Số tiền cổng</th>
                            <th>Số tiền nội bộ</th>
                            <th>Chênh lệch</th>
                            <th>Mô tả</th>
                            <th>Thao tác</th>
                          </tr>
                        </thead>
                        <tbody>
                          {chiTiet.danhSachSaiLech.map((d) => (
                            <tr key={d.id}>
                              <td>{nhanLoaiSaiLech[d.loaiSaiLech] ?? d.loaiSaiLech}</td>
                              <td>
                                <div>{d.maYeuCauNap ?? "—"}</div>
                                <div style={{ fontSize: "0.75rem", color: "#64748b" }}>
                                  {d.maThuTienCong ?? "—"}
                                </div>
                              </td>
                              <td style={{ fontSize: "0.75rem", overflowWrap: "anywhere" }}>
                                {d.taiKhoanId ?? "—"}
                              </td>
                              <td style={{ fontSize: "0.75rem", overflowWrap: "anywhere" }}>
                                {d.giaoDichViId ?? "—"}
                              </td>
                              <td>{dinhDangVnd(d.soTienCongVnd)}</td>
                              <td>{dinhDangVnd(d.soTienNoiBoVnd)}</td>
                              <td style={{ fontWeight: 700, color: "#d97706" }}>
                                {dinhDangChenhLech(d.chenhLechVnd)}
                              </td>
                              <td>{d.moTa}</td>
                              <td>
                                {d.taiKhoanId ? (
                                  <button
                                    type="button"
                                    className="staff-btn staff-btn-warning staff-btn-sm"
                                    onClick={() => setDongDieuChinh(d)}
                                  >
                                    Điều chỉnh ví
                                  </button>
                                ) : (
                                  "—"
                                )}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </>
              )}
            </div>
            <div className="staff-modal-footer">
              {chiTiet?.checksumNguonCong && (
                <>
                  <button
                    type="button"
                    className="staff-btn staff-btn-outline"
                    disabled={dangXuat}
                    onClick={() => xuat("csv")}
                  >
                    Xuất CSV
                  </button>
                  <button
                    type="button"
                    className="staff-btn staff-btn-outline"
                    disabled={dangXuat}
                    onClick={() => xuat("json")}
                  >
                    Xuất JSON
                  </button>
                </>
              )}
              <button type="button" className="staff-btn staff-btn-dark" onClick={dongChiTiet}>
                Đóng
              </button>
            </div>
          </div>
        </div>
      )}

      {dongDieuChinh?.taiKhoanId && chiTiet && (
        <DieuChinhViModal
          accountId={dongDieuChinh.taiKhoanId}
          defaultGiaoDichGocId={dongDieuChinh.giaoDichViId ?? undefined}
          defaultLaBuThietHai={false}
          defaultReason={`Điều chỉnh theo phiên đối soát ${chiTiet.id}, dòng sai lệch ${dongDieuChinh.id} (${nhanLoaiSaiLech[dongDieuChinh.loaiSaiLech] ?? dongDieuChinh.loaiSaiLech}).`}
          onClose={() => setDongDieuChinh(null)}
        />
      )}
    </div>
  );
}
