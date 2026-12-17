import { useEffect, useRef, useState, type ChangeEvent, type FormEvent } from "react";
import {
  complaintImageContentUrl,
  complaintService,
  generateComplaintIntentKey,
} from "@/services/complaintService";
import { toast } from "@/stores/useToastStore";
import type { ApiErrorResponse } from "@/types/api";
import type {
  AnhBangChungKhieuNaiResponse,
  ChiTietKhieuNaiResponse,
  GuiKhieuNaiRequest,
  KhieuNaiItemResponse,
} from "@/types/complaint";
import type { GiaoDichViItemDto } from "@/types/wallet";
import { ContentHashedUploadKeyStore } from "@/utils/fileContentHash";

const MAX_IMAGES = 5;
const MAX_IMAGE_BYTES = 10_000_000;
const ALLOWED_MIME_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

function formatVnd(amount?: number | string | null): string {
  const num = Number(amount ?? 0);
  if (Number.isNaN(num)) return "0 VNĐ";
  return `${num.toLocaleString("vi-VN")} VNĐ`;
}

function formatBytes(bytes: number): string {
  if (bytes >= 1_000_000) return `${(bytes / 1_000_000).toFixed(2)} MB`;
  if (bytes >= 1_000) return `${Math.round(bytes / 1_000)} KB`;
  return `${bytes} B`;
}

function mapComplaintError(err: unknown): {
  code?: string;
  status?: number;
  message: string;
} {
  const apiErr = (err ?? {}) as Partial<ApiErrorResponse>;
  const fieldMsg = apiErr.truongLoi?.[0]?.thongDiep;
  if (apiErr.code === "DA_CO_PHIEU_CHO_GIAI_QUYET") {
    return {
      code: apiErr.code,
      status: apiErr.status,
      message:
        apiErr.message ||
        "Giao dịch này đang có một phiếu khiếu nại chờ giải quyết. Không thể gửi thêm phiếu trùng.",
    };
  }
  if (apiErr.code === "XUNG_DOT_MA_Y_DINH") {
    return {
      code: apiErr.code,
      status: apiErr.status,
      message:
        apiErr.message ||
        "Mã ý định đã được sử dụng cho nội dung hoặc tệp khác. Vui lòng thử gửi lại.",
    };
  }
  if (apiErr.status === 413 || apiErr.code === "NOI_DUNG_QUA_LON") {
    return {
      code: apiErr.code,
      status: apiErr.status,
      message: "Tệp ảnh bằng chứng vượt quá giới hạn 10.000.000 byte (10 MB).",
    };
  }
  return {
    code: apiErr.code,
    status: apiErr.status,
    message:
      fieldMsg ||
      apiErr.message ||
      "Không thể xử lý yêu cầu khiếu nại. Bạn có thể kiểm tra lại thông tin và thử lại.",
  };
}

export type ComplaintModalTarget =
  | {
      mode: "create";
      transaction: GiaoDichViItemDto;
    }
  | {
      mode: "resubmit";
      previousComplaint: KhieuNaiItemResponse | ChiTietKhieuNaiResponse;
    };

export interface ComplaintSubmitModalProps {
  target: ComplaintModalTarget | null;
  onClose: () => void;
  onSubmitted: (created: ChiTietKhieuNaiResponse) => void;
}

/**
 * Modal gửi khiếu nại mới hoặc gửi lại phiếu đã giải quyết kèm 1–5 ảnh bằng chứng (S3-07, UC-12, AC-12.1..12.3).
 */
export function ComplaintSubmitModal({
  target,
  onClose,
  onSubmitted,
}: ComplaintSubmitModalProps) {
  const [lyDo, setLyDo] = useState<string>("");
  const [canCuBoSung, setCanCuBoSung] = useState<string>("");
  const [images, setImages] = useState<AnhBangChungKhieuNaiResponse[]>([]);
  const [busy, setBusy] = useState<"upload" | "submit" | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [imageReloadHint, setImageReloadHint] = useState<boolean>(false);

  // Giữ Idempotency-Key theo chữ ký nội dung/SHA-256 byte tệp để retry an toàn (TS3-016)
  const submitKeysRef = useRef<Map<string, string>>(new Map());
  const uploadKeyStoreRef = useRef<ContentHashedUploadKeyStore>(
    new ContentHashedUploadKeyStore(() => generateComplaintIntentKey("CIMG"))
  );
  const imageHashByIdRef = useRef<Map<string, string>>(new Map());

  const targetKey =
    target?.mode === "create"
      ? `create:${target.transaction.id}`
      : target?.mode === "resubmit"
        ? `resubmit:${target.previousComplaint.id}`
        : "";

  useEffect(() => {
    if (!target) return;
    setLyDo("");
    setCanCuBoSung("");
    setImages([]);
    setBusy(null);
    setErrorMessage(null);
    setImageReloadHint(false);
    submitKeysRef.current.clear();
    uploadKeyStoreRef.current.clear();
    imageHashByIdRef.current.clear();
  }, [target, targetKey]);

  if (!target) return null;

  const isResubmit = target.mode === "resubmit";
  const giaoDichGocId = isResubmit
    ? target.previousComplaint.giaoDichGocId
    : target.transaction.id;

  const handleFileSelect = async (event: ChangeEvent<HTMLInputElement>) => {
    const selectedFiles = Array.from(event.currentTarget.files ?? []);
    event.currentTarget.value = "";
    if (busy || selectedFiles.length === 0) return;

    if (selectedFiles.length > MAX_IMAGES - images.length) {
      setErrorMessage(`Chỉ được đính kèm tối đa ${MAX_IMAGES} ảnh bằng chứng.`);
      return;
    }

    for (const file of selectedFiles) {
      if (file.size < 1 || file.size > MAX_IMAGE_BYTES) {
        setErrorMessage(
          `Tệp "${file.name}" không hợp lệ: kích thước phải từ 1 đến 10.000.000 byte (10 MB).`
        );
        return;
      }
      if (file.type && !ALLOWED_MIME_TYPES.has(file.type)) {
        setErrorMessage(
          `Tệp "${file.name}" không đúng định dạng. Chỉ chấp nhận ảnh JPG, PNG hoặc WebP.`
        );
        return;
      }
    }

    setErrorMessage(null);
    setImageReloadHint(false);
    setBusy("upload");

    try {
      for (const file of selectedFiles) {
        const { contentHash, idempotencyKey } =
          await uploadKeyStoreRef.current.resolveKeyForFile(file);

        try {
          const uploaded = await complaintService.uploadComplaintImage(
            file,
            idempotencyKey
          );
          imageHashByIdRef.current.set(uploaded.id, contentHash);
          setImages((prev) => {
            if (prev.some((x) => x.id === uploaded.id)) return prev;
            return [...prev, uploaded];
          });
        } catch (err) {
          const parsed = mapComplaintError(err);
          // Nếu lỗi định dạng / dung lượng / xung đột khóa -> xóa khóa hash cũ để lần chọn tiếp không dính lại
          if (
            parsed.status !== undefined &&
            parsed.status >= 400 &&
            parsed.status < 500 &&
            parsed.code !== "CSRF_KHONG_HOP_LE" &&
            parsed.code !== "CSRF_INVALID"
          ) {
            uploadKeyStoreRef.current.releaseHash(contentHash);
          }
          setErrorMessage(parsed.message);
          return;
        }
      }
    } finally {
      setBusy(null);
    }
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (busy) return;

    const trimmedReason = lyDo.trim();
    if (trimmedReason.length < 10 || trimmedReason.length > 2000) {
      setErrorMessage("Lý do khiếu nại phải có từ 10 đến 2.000 ký tự.");
      return;
    }

    const trimmedEvidence = canCuBoSung.trim();
    if (isResubmit) {
      if (trimmedEvidence.length < 1 || trimmedEvidence.length > 2000) {
        setErrorMessage(
          "Khi gửi lại phiếu đã giải quyết, bắt buộc nhập căn cứ/bằng chứng mới (không để trống)."
        );
        return;
      }
    }

    if (images.length < 1 || images.length > MAX_IMAGES) {
      setErrorMessage("Vui lòng đính kèm từ 1 đến 5 ảnh bằng chứng hợp lệ.");
      return;
    }

    const payload: GuiKhieuNaiRequest = isResubmit
      ? {
          giaoDichGocId,
          lyDo: trimmedReason,
          anhBangChungIds: images.map((img) => img.id),
          phieuTruocId: target.previousComplaint.id,
          canCuBoSung: trimmedEvidence,
        }
      : {
          giaoDichGocId,
          lyDo: trimmedReason,
          anhBangChungIds: images.map((img) => img.id),
        };

    const fingerprint = JSON.stringify(payload);
    const idemKey =
      submitKeysRef.current.get(fingerprint) ??
      generateComplaintIntentKey("CMP");
    submitKeysRef.current.set(fingerprint, idemKey);

    setErrorMessage(null);
    setImageReloadHint(false);
    setBusy("submit");

    try {
      const created = await complaintService.createComplaint(payload, idemKey);
      toast.success(
        isResubmit
          ? "Đã gửi lại phiếu khiếu nại kèm căn cứ mới tới Quản trị viên."
          : "Đã gửi phiếu khiếu nại giao dịch tới Quản trị viên.",
        "Gửi khiếu nại thành công"
      );
      onSubmitted(created);
      onClose();
    } catch (err) {
      const parsed = mapComplaintError(err);
      const isCsrf =
        parsed.code === "CSRF_KHONG_HOP_LE" || parsed.code === "CSRF_INVALID";
      if (
        !isCsrf &&
        parsed.status !== undefined &&
        parsed.status >= 400 &&
        parsed.status < 500
      ) {
        submitKeysRef.current.delete(fingerprint);
      }
      const maybeExpiredImage =
        parsed.code === "DU_LIEU_KHONG_HOP_LE" ||
        parsed.message.toLowerCase().includes("ảnh") ||
        parsed.message.toLowerCase().includes("hết hạn");
      if (maybeExpiredImage && images.length > 0) {
        setImageReloadHint(true);
      }
      setErrorMessage(parsed.message);
      toast.error(parsed.message, parsed.code || "Gửi khiếu nại thất bại");
    } finally {
      setBusy(null);
    }
  };

  return (
    <div
      className="mp-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="complaint-modal-title"
    >
      <div className="mp-boost-modal wp-complaint-modal">
        <div className="mp-boost-header">
          <div>
            <h3 id="complaint-modal-title">
              {isResubmit
                ? "Gửi lại khiếu nại giao dịch"
                : "Gửi khiếu nại giao dịch ví"}
            </h3>
            <p>
              Đính kèm 1–5 ảnh bằng chứng (JPG, PNG, WebP, tối đa 10 MB/ảnh).
              Ảnh được bảo vệ qua proxy theo quyền tài khoản.
            </p>
          </div>
          <button
            type="button"
            className="mp-boost-close"
            aria-label="Đóng hộp thoại khiếu nại"
            disabled={busy !== null}
            onClick={onClose}
          >
            ✕
          </button>
        </div>

        <div className="wp-complaint-scope-note">
          <strong>Lưu ý:</strong> Chức năng này chỉ áp dụng cho khiếu nại giao
          dịch ví/gói. Kháng cáo mở khóa tài khoản không đi qua biểu mẫu này (vui
          lòng gửi qua email hỗ trợ ngoài hệ thống).
        </div>

        {/* Tóm tắt giao dịch gốc & phiếu trước nếu gửi lại */}
        <div className="wp-summary-box">
          <div className="wp-summary-row">
            <span>Mã giao dịch gốc:</span>
            <code>{giaoDichGocId}</code>
          </div>
          {isResubmit ? (
            <>
              <div className="wp-summary-row">
                <span>Phiếu trước liên kết:</span>
                <code>{target.previousComplaint.id}</code>
              </div>
              <div className="wp-summary-row">
                <span>Số tiền giao dịch gốc:</span>
                <strong>
                  {formatVnd(target.previousComplaint.soTienGiaoDichGocVnd)}
                </strong>
              </div>
              <div className="wp-summary-row">
                <span>Tổng đã bù trước đó (giữ nguyên lịch sử):</span>
                <strong>
                  {formatVnd(target.previousComplaint.tongDaBuGiaoDichGocVnd)}
                </strong>
              </div>
            </>
          ) : (
            <>
              <div className="wp-summary-row">
                <span>Loại giao dịch:</span>
                <strong>{target.transaction.loai}</strong>
              </div>
              <div className="wp-summary-row">
                <span>Số tiền giao dịch:</span>
                <strong>{formatVnd(target.transaction.soTien)}</strong>
              </div>
            </>
          )}
        </div>

        <form onSubmit={handleSubmit}>
          {isResubmit && (
            <div className="wp-field">
              <label htmlFor="wp-complaint-new-evidence">
                Căn cứ / bằng chứng bổ sung mới *
              </label>
              <textarea
                id="wp-complaint-new-evidence"
                rows={3}
                maxLength={2000}
                className="wp-textarea"
                placeholder="Mô tả rõ thông tin, sao kê hoặc bằng chứng mới so với phiếu trước..."
                value={canCuBoSung}
                disabled={busy !== null}
                onChange={(e) => {
                  setCanCuBoSung(e.target.value);
                  setErrorMessage(null);
                }}
              />
              <span className="wp-char-count">{canCuBoSung.trim().length}/2000</span>
            </div>
          )}

          <div className="wp-field">
            <label htmlFor="wp-complaint-reason">
              Lý do khiếu nại chi tiết * (10 – 2.000 ký tự)
            </label>
            <textarea
              id="wp-complaint-reason"
              rows={4}
              maxLength={2000}
              className="wp-textarea"
              placeholder="Trình bày rõ sự cố giao dịch, thời điểm phát sinh và yêu cầu xác minh..."
              value={lyDo}
              disabled={busy !== null}
              onChange={(e) => {
                setLyDo(e.target.value);
                setErrorMessage(null);
              }}
            />
            <span className="wp-char-count">{lyDo.trim().length}/2000</span>
          </div>

          <div className="wp-field">
            <label htmlFor="wp-complaint-files">
              Ảnh bằng chứng bắt buộc * ({images.length}/{MAX_IMAGES})
            </label>
            <input
              id="wp-complaint-files"
              type="file"
              accept="image/jpeg,image/png,image/webp"
              multiple
              className="wp-file-input"
              disabled={busy !== null || images.length >= MAX_IMAGES}
              onChange={(e) => void handleFileSelect(e)}
            />
            <p className="wp-field-hint">
              Bắt buộc 1–5 ảnh thật (JPG, PNG hoặc WebP), mỗi ảnh tối đa 10 MB.
            </p>
          </div>

          {busy === "upload" && (
            <p className="wp-loading-inline" role="status">
              Đang tải ảnh bằng chứng lên máy chủ...
            </p>
          )}

          {images.length > 0 && (
            <ul className="wp-evidence-grid">
              {images.map((img, idx) => (
                <li key={img.id} className="wp-evidence-item">
                  <img
                    src={complaintImageContentUrl(img.id, img.urlNoiDung)}
                    alt={`Ảnh bằng chứng ${idx + 1}: ${img.tenTepGoc}`}
                  />
                  <div className="wp-evidence-meta">
                    <span title={img.tenTepGoc}>{img.tenTepGoc}</span>
                    <small>{formatBytes(img.kichThuocByte)}</small>
                  </div>
                  <button
                    type="button"
                    className="wp-evidence-remove"
                    disabled={busy !== null}
                    onClick={() => {
                      const hash = imageHashByIdRef.current.get(img.id);
                      if (hash) {
                        uploadKeyStoreRef.current.releaseHash(hash);
                        imageHashByIdRef.current.delete(img.id);
                      }
                      setImages((prev) => prev.filter((x) => x.id !== img.id));
                      setErrorMessage(null);
                      setImageReloadHint(false);
                    }}
                  >
                    Gỡ ảnh
                  </button>
                </li>
              ))}
            </ul>
          )}

          {imageReloadHint && (
            <div className="wp-deposit-warn-box">
              Nếu ảnh tạm đã hết hạn hoặc bị từ chối bởi máy chủ, hãy gỡ ảnh cũ
              và tải lại ảnh mới (nội dung văn bản đã nhập vẫn được giữ nguyên).
            </div>
          )}

          {errorMessage && (
            <div className="wp-error-box" role="alert">
              {errorMessage}
            </div>
          )}

          <div className="mp-confirm-actions">
            <button
              type="button"
              className="mp-confirm-cancel"
              disabled={busy !== null}
              onClick={onClose}
            >
              Đóng
            </button>
            <button
              type="submit"
              className="mp-primary-btn"
              disabled={busy !== null}
            >
              {busy === "submit"
                ? "Đang gửi phiếu..."
                : isResubmit
                  ? "Xác nhận gửi lại khiếu nại"
                  : "Gửi khiếu nại"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
