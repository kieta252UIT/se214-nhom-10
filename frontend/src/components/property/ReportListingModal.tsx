import { useRef, useState, type ChangeEvent, type FormEvent } from "react";
import { reportImageContentUrl, submitListingReport, uploadReportImage } from "@/services/reportService";
import type { ApiErrorResponse } from "@/types/api";
import type { ListingReportPayload, ListingReportResult, ReportImage } from "@/types/report";
import "./report-listing-modal.css";

const MAX_IMAGES = 5;
const MAX_IMAGE_BYTES = 10_000_000;
const REASONS = ["Thông tin sai sự thật", "Tin trùng lặp hoặc spam", "Có dấu hiệu lừa đảo", "Nội dung không phù hợp", "Khác"];

function reportError(error: Partial<ApiErrorResponse>): string {
  if (error.code === "XUNG_DOT_MA_Y_DINH") {
    return "Mã gửi báo cáo đã được dùng cho nội dung khác.";
  }
  switch (error.status) {
    case 400: return error.truongLoi?.[0]?.thongDiep || error.message || "Dữ liệu hoặc ảnh bằng chứng không hợp lệ.";
    case 401: return "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.";
    case 403: return error.message || "Bạn không có quyền gửi báo cáo này.";
    case 404: return "Tin đăng không còn công khai hoặc không tồn tại.";
    case 409: return "Tin đang chờ kiểm duyệt lại. Bạn có thể gửi báo cáo khi tin được duyệt.";
    case 429: return "Bạn đã gửi đủ 5 báo cáo cho tin này trong 24 giờ qua.";
    default: return "Chưa xác nhận được kết quả. Bạn có thể thử lại.";
  }
}

export function ReportListingModal({ listingId, listingTitle, onOpen }: {
  listingId: string;
  listingTitle: string;
  onOpen: () => boolean;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const intentKeys = useRef(new Map<string, string>());
  const [reason, setReason] = useState("");
  const [description, setDescription] = useState("");
  const [images, setImages] = useState<ReportImage[]>([]);
  const [busy, setBusy] = useState<"upload" | "submit" | null>(null);
  const [error, setError] = useState("");
  const [result, setResult] = useState<ListingReportResult | null>(null);

  function open() {
    if (!onOpen()) return;
    if (result) setResult(null);
    dialog.current?.showModal();
  }

  async function upload(event: ChangeEvent<HTMLInputElement>) {
    const files = Array.from(event.currentTarget.files ?? []);
    event.currentTarget.value = "";
    if (busy || files.length === 0) return;
    if (files.length > MAX_IMAGES - images.length) {
      setError("Chỉ được đính kèm tối đa 5 ảnh.");
      return;
    }
    if (files.some(file => file.size < 1 || file.size > MAX_IMAGE_BYTES)) {
      setError("Mỗi ảnh phải có kích thước từ 1 đến 10.000.000 byte.");
      return;
    }
    setError("");
    setBusy("upload");
    try {
      for (const file of files) {
        const image = await uploadReportImage(file);
        setImages(current => [...current, image]);
      }
    } catch (ex) {
      setError(reportError(ex as Partial<ApiErrorResponse>));
    } finally {
      setBusy(null);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !reason) return;
    const payload: ListingReportPayload = {
      lyDo: reason,
      moTa: description.trim() || null,
      anhIds: images.map(image => image.id),
    };
    const fingerprint = JSON.stringify(payload);
    const key = intentKeys.current.get(fingerprint) ?? crypto.randomUUID();
    intentKeys.current.set(fingerprint, key);
    setError("");
    setBusy("submit");
    try {
      setResult(await submitListingReport(listingId, payload, key));
      setReason("");
      setDescription("");
      setImages([]);
      intentKeys.current.clear();
    } catch (ex) {
      const failure = ex as Partial<ApiErrorResponse>;
      const rejected = failure.code === "DU_LIEU_KHONG_HOP_LE"
        || failure.code === "KHONG_TIM_THAY"
        || failure.code === "TRANG_THAI_KHONG_HOP_LE"
        || failure.code === "VUOT_HAN_MUC_BAO_CAO";
      if (rejected) setImages([]);
      const message = reportError(failure);
      setError(rejected && images.length > 0 ? `${message} Hãy tải lại ảnh nếu gửi báo cáo sau.` : message);
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <button type="button" className="pdp-fav-action-btn report-trigger" onClick={open}>
        Báo cáo vi phạm
      </button>
      <dialog
        ref={dialog}
        className="report-dialog"
        aria-labelledby="report-dialog-title"
        onCancel={event => { if (busy) event.preventDefault(); }}
      >
        <div className="report-dialog-heading">
          <h2 id="report-dialog-title">Báo cáo vi phạm</h2>
          <button type="button" onClick={() => dialog.current?.close()} disabled={busy !== null} aria-label="Đóng">
            ×
          </button>
        </div>
        <p className="report-listing-title">{listingTitle}</p>
        {result ? (
          <div role="status">
            <p>Báo cáo của bạn đã được tiếp nhận.</p>
            <button type="button" className="report-submit" onClick={() => dialog.current?.close()}>Xong</button>
          </div>
        ) : (
          <form onSubmit={submit}>
            <label>
              Lý do
              <select required value={reason} disabled={busy !== null}
                onChange={event => { setReason(event.target.value); setError(""); }}>
                <option value="">Chọn lý do báo cáo</option>
                {REASONS.map(item => <option key={item}>{item}</option>)}
              </select>
            </label>
            <label>
              Mô tả (không bắt buộc)
              <textarea rows={3} maxLength={1000} value={description} disabled={busy !== null}
                onChange={event => { setDescription(event.target.value); setError(""); }} />
            </label>
            <label>
              Ảnh bằng chứng ({images.length}/{MAX_IMAGES})
              <input type="file" accept="image/jpeg,image/png,image/webp" multiple onChange={upload}
                disabled={busy !== null || images.length >= MAX_IMAGES} />
              <small>JPG, PNG hoặc WebP. Tối đa 10 MB mỗi ảnh.</small>
            </label>
            {images.length > 0 && (
              <ul className="report-previews">
                {images.map((image, index) => (
                  <li key={image.id}>
                    <img src={reportImageContentUrl(image.id)} alt={`Ảnh bằng chứng ${index + 1}`} />
                    <button type="button" disabled={busy !== null} aria-label={`Bỏ ảnh ${index + 1}`}
                      onClick={() => { setImages(items => items.filter(item => item.id !== image.id)); setError(""); }}>
                      Bỏ ảnh
                    </button>
                  </li>
                ))}
              </ul>
            )}
            {error && <p role="alert" className="report-error">{error}</p>}
            {busy === "upload" && <p role="status">Đang tải ảnh…</p>}
            <div className="report-actions">
              <button type="button" disabled={busy !== null} onClick={() => dialog.current?.close()}>Đóng</button>
              <button type="submit" className="report-submit" disabled={!reason || busy !== null}>
                {busy === "submit" ? "Đang gửi…" : "Gửi báo cáo"}
              </button>
            </div>
          </form>
        )}
      </dialog>
    </>
  );
}
