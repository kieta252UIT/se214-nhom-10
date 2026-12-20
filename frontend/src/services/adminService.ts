import api from "@/services/api";
import type {
  CapNhatTaiKhoanBody,
  KetQuaQuyetDinhYeuCauKhoa,
  LayDanhSachTaiKhoanParams,
  LayDanhSachYeuCauKhoaParams,
  MoKhoaTaiKhoanBody,
  QuyetDinhYeuCauKhoaBody,
  TaiKhoanQuanTri,
  TaoTaiKhoanBody,
  TrangKetQua,
  YeuCauKhoaTaiKhoan,
} from "@/types/admin";

/** Page tạo key mỗi lần mở modal; thử lại trong cùng modal dùng lại key. */
export function generateIdempotencyKey(): string {
  return typeof crypto !== "undefined" && crypto.randomUUID
    ? crypto.randomUUID()
    : `adm-${Date.now()}-${Math.random().toString(36).slice(2, 11)}`;
}

export async function layDanhSachTaiKhoan(
  params: LayDanhSachTaiKhoanParams
): Promise<TrangKetQua<TaiKhoanQuanTri>> {
  const response = await api.get<TrangKetQua<TaiKhoanQuanTri>>("/admin/accounts", {
    params,
  });
  return response.data;
}

export async function taoTaiKhoan(body: TaoTaiKhoanBody, key: string) {
  const { email, hoTen, soDienThoai, vaiTro, matKhau } = body;
  const response = await api.post<TaiKhoanQuanTri>(
    "/admin/accounts",
    { email, hoTen, soDienThoai, vaiTro, matKhau },
    { headers: { "Idempotency-Key": key } }
  );
  return {
    account: response.data,
    resendNeeded: response.headers["x-verification-resend-needed"] === "true",
  };
}

export async function capNhatTaiKhoan(
  accountId: string,
  body: CapNhatTaiKhoanBody,
  idempotencyKey: string
): Promise<TaiKhoanQuanTri> {
  // Chỉ gửi các khóa được phép
  const cleanBody: CapNhatTaiKhoanBody = {};
  if (body.hoTen !== undefined) cleanBody.hoTen = body.hoTen;
  if (body.soDienThoai !== undefined) cleanBody.soDienThoai = body.soDienThoai;
  if (body.vaiTro !== undefined) cleanBody.vaiTro = body.vaiTro;
  const response = await api.patch<TaiKhoanQuanTri>(
    `/admin/accounts/${accountId}`,
    cleanBody,
    { headers: { "Idempotency-Key": idempotencyKey } }
  );
  return response.data;
}

export async function moKhoaTaiKhoan(
  accountId: string,
  body: MoKhoaTaiKhoanBody,
  idempotencyKey: string
): Promise<TaiKhoanQuanTri> {
  const cleanBody = { lyDo: body.lyDo, canCuEmail: body.canCuEmail };
  const response = await api.post<TaiKhoanQuanTri>(
    `/admin/accounts/${accountId}/unlock`,
    cleanBody,
    { headers: { "Idempotency-Key": idempotencyKey } }
  );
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
  idempotencyKey: string
): Promise<KetQuaQuyetDinhYeuCauKhoa> {
  const cleanBody = { quyetDinh: body.quyetDinh, lyDo: body.lyDo };
  const response = await api.post<KetQuaQuyetDinhYeuCauKhoa>(
    `/admin/lock-requests/${requestId}/decision`,
    cleanBody,
    { headers: { "Idempotency-Key": idempotencyKey } }
  );
  return response.data;
}
