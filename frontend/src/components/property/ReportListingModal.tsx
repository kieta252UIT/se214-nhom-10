import { useRef, useState, type ChangeEvent, type FormEvent } from "react";
import { reportImageContentUrl, submitListingReport, uploadReportImage } from "@/services/reportService";
import type { ApiErrorResponse } from "@/types/api";
import type { ListingReportPayload, ListingReportResult, ReportImage } from "@/types/report";
import "./report-listing-modal.css";

const MAX_IMAGES = 5;
const MAX_IMAGE_BYTES = 10_000_000;
const REASONS = ["Thông tin sai sự thật", "Tin trùng lặp hoặc spam", "Có dấu hiệu lừa đảo", "Nội dung không phù hợp", "Khác"];

function FlagIcon() {
  return (
    <svg aria-hidden="true" width="19" height="19" viewBox="0 0 24 24" fill="none"
      stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
      <path d="M5 21V4c5-4 9 4 15 0v11c-6 4-10-4-15 0" />
    </svg>
  );
}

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
        <FlagIcon /> Báo cáo vi phạm
      </button>
      <dialog
        ref={dialog}
        className="report-dialog"
        aria-labelledby="report-dialog-title"
        onCancel={event => { if (busy) event.preventDefault(); }}
      >
        <div className="report-dialog-heading">
          <span className="report-mark"><FlagIcon /></span>
          <div>
            <h2 id="report-dialog-title">Báo cáo vi phạm</h2>
            <p className="report-listing-title">{listingTitle}</p>
          </div>
          <button type="button" onClick={() => dialog.current?.close()} disabled={busy !== null} aria-label="Đóng">
            ×
          </button>
        </div>
        {result ? (
          <div role="status" className="report-success">
            <h3>Đã nhận báo cáo của bạn</h3>
            <p>Kiểm duyệt viên sẽ xem xét nội dung và bằng chứng bạn đã gửi.</p>
            <button type="button" className="report-submit" onClick={() => dialog.current?.close()}>Xong</button>
          </div>
        ) : (
          <form onSubmit={submit}>
            <label>
              <span>Lý do báo cáo <span className="report-required">*</span></span>
              <select required value={reason} disabled={busy !== null}
                onChange={event => { setReason(event.target.value); setError(""); }}>
                <option value="">Chọn lý do báo cáo</option>
                {REASONS.map(item => <option key={item}>{item}</option>)}
              </select>
            </label>
            <label>
              <span className="report-field-heading">Mô tả thêm <small>{description.length}/1000</small></span>
              <textarea placeholder="Bạn nhận thấy thông tin nào không chính xác hoặc có dấu hiệu vi phạm?"
                rows={3} maxLength={1000} value={description} disabled={busy !== null}
                onChange={event => { setDescription(event.target.value); setError(""); }} />
            </label>
            <label>
              <span className="report-field-heading">Ảnh bằng chứng <small>{images.length}/{MAX_IMAGES} ảnh</small></span>
              <span className="report-file">
                <input type="file" accept="image/jpeg,image/png,image/webp" multiple onChange={upload}
                  disabled={busy !== null || images.length >= MAX_IMAGES} />
                <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none"
                  stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M12 16V3m-5 5 5-5 5 5M4 14v5a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5" />
                </svg>
                <span>{images.length >= MAX_IMAGES ? "Đã đủ 5 ảnh" : "Chọn ảnh từ thiết bị"}</span>
                <small>JPG, PNG hoặc WebP · Tối đa 10 MB mỗi ảnh</small>
              </span>
            </label>
            {images.length > 0 && (
              <ul className="report-previews">
                {images.map((image, index) => (
                  <li key={image.id}>
                    <img src={reportImageContentUrl(image.id)} alt={`Ảnh bằng chứng ${index + 1}`} />
                    <button type="button" disabled={busy !== null} aria-label={`Bỏ ảnh ${index + 1}`}
                      onClick={() => { setImages(items => items.filter(item => item.id !== image.id)); setError(""); }}>
                      ×
                    </button>
                  </li>
                ))}
              </ul>
            )}
            {error && <p role="alert" className="report-error">{error}</p>}
            {busy === "upload" && <p role="status">Đang tải ảnh…</p>}
            <div className="report-actions">
              <button type="button" disabled={busy !== null} onClick={() => dialog.current?.close()}>Hủy</button>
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
