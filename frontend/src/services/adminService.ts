import api from "@/services/api";
import type {
  CapNhatTaiKhoanBody,
  KetQuaQuyetDinhYeuCauKhoa,
  LayDanhSachTaiKhoanParams,
  LayDanhSachYeuCauKhoaParams,
  MoKhoaTaiKhoanBody,
  QuyetDinhYeuCauKhoaBody,
  TaiKhoanQuanTri,
  TrangKetQua,
  YeuCauKhoaTaiKhoan,
} from "@/types/admin";

function generateIdempotencyKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `adm-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`;
}

const idempotencyKeys = new Map<string, string>();

/** Cùng ý định (signature) -> dùng lại key khi thử lại; ý định đổi -> key mới. */
function getOrCreateKey(signature: string, explicitKey?: string): string {
  if (explicitKey) {
    idempotencyKeys.set(signature, explicitKey);
    return explicitKey;
  }
  const existing = idempotencyKeys.get(signature);
  if (existing) return existing;
  const created = generateIdempotencyKey();
  idempotencyKeys.set(signature, created);
  return created;
}

function releaseKey(key: string): void {
  for (const [sig, k] of idempotencyKeys) {
    if (k === key) idempotencyKeys.delete(sig);
  }
}

export async function layDanhSachTaiKhoan(
  params: LayDanhSachTaiKhoanParams
): Promise<TrangKetQua<TaiKhoanQuanTri>> {
  const response = await api.get<TrangKetQua<TaiKhoanQuanTri>>("/admin/accounts", {
    params,
  });
  return response.data;
}

export async function capNhatTaiKhoan(
  accountId: string,
  body: CapNhatTaiKhoanBody,
  idempotencyKey?: string
): Promise<TaiKhoanQuanTri> {
  // Chỉ gửi các khóa được phép
  const cleanBody: CapNhatTaiKhoanBody = {};
  if (body.hoTen !== undefined) cleanBody.hoTen = body.hoTen;
  if (body.soDienThoai !== undefined) cleanBody.soDienThoai = body.soDienThoai;
  if (body.vaiTro !== undefined) cleanBody.vaiTro = body.vaiTro;
  const key = getOrCreateKey(
    JSON.stringify({ op: "update", accountId, cleanBody }),
    idempotencyKey
  );
  const response = await api.patch<TaiKhoanQuanTri>(
    `/admin/accounts/${accountId}`,
    cleanBody,
    { headers: { "Idempotency-Key": key } }
  );
  // Thành công: bỏ key để lần thao tác giống hệt về sau là ý định mới (lỗi mạng mới giữ key để thử lại)
  releaseKey(key);
  return response.data;
}

export async function moKhoaTaiKhoan(
  accountId: string,
  body: MoKhoaTaiKhoanBody,
  idempotencyKey?: string
): Promise<TaiKhoanQuanTri> {
  const cleanBody = { lyDo: body.lyDo, canCuEmail: body.canCuEmail };
  const key = getOrCreateKey(
    JSON.stringify({ op: "unlock", accountId, cleanBody }),
    idempotencyKey
  );
  const response = await api.post<TaiKhoanQuanTri>(
    `/admin/accounts/${accountId}/unlock`,
    cleanBody,
    { headers: { "Idempotency-Key": key } }
  );
  // Thành công: bỏ key để lần thao tác giống hệt về sau là ý định mới (lỗi mạng mới giữ key để thử lại)
  releaseKey(key);
  return response.data;
}

export async function layDanhSachYeuCauKhoa(
  params: LayDanhSachYeuCauKhoaParams
): Promise<TrangKetQua<YeuCauKhoaTaiKhoan>> {
  const response = await api.get<TrangKetQua<YeuCauKhoaTaiKhoan>>(
    "/admin/lock-requests",
    { params }
  );
  return response.data;
}

export async function quyetDinhYeuCauKhoa(
  requestId: string,
  body: QuyetDinhYeuCauKhoaBody,
  idempotencyKey?: string
): Promise<KetQuaQuyetDinhYeuCauKhoa> {
  const cleanBody = { quyetDinh: body.quyetDinh, lyDo: body.lyDo };
  const key = getOrCreateKey(
    JSON.stringify({ op: "decision", requestId, cleanBody }),
    idempotencyKey
  );
  const response = await api.post<KetQuaQuyetDinhYeuCauKhoa>(
    `/admin/lock-requests/${requestId}/decision`,
    cleanBody,
    { headers: { "Idempotency-Key": key } }
  );
  // Thành công: bỏ key để lần thao tác giống hệt về sau là ý định mới (lỗi mạng mới giữ key để thử lại)
  releaseKey(key);
  return response.data;
}
