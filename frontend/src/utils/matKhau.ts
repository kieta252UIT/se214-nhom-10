// Quy tắc mật khẩu theo AUTH-13, khớp với backend: từ 8 ký tự Unicode, tối đa 72 byte UTF-8,
// không toàn khoảng trắng. Không bắt chữ hoa hay chữ số.
export const duSoKyTu = (matKhau: string) => [...matKhau].length >= 8;

export const khongQuaDai = (matKhau: string) => new TextEncoder().encode(matKhau).length <= 72;

export const khongToanKhoangTrang = (matKhau: string) => matKhau.trim().length > 0;

export const matKhauHopLe = (matKhau: string) =>
  duSoKyTu(matKhau) && khongQuaDai(matKhau) && khongToanKhoangTrang(matKhau);

export const LOI_MAT_KHAU =
  "Mật khẩu cần từ 8 ký tự, tối đa 72 byte UTF-8 và không được toàn khoảng trắng.";
