const TEN_UNG_DUNG = "HomeFinder";

/** Tên hiển thị trên tab theo đường dẫn trong routes/index.tsx. Trang nội bộ dùng đúng tên trên menu. */
const TEN_TRANG: Record<string, string> = {
  "/tim-kiem": "Tìm kiếm bất động sản",
  "/quan-ly-tin": "Quản lý tin đăng",
  "/dang-tin": "Đăng tin",
  "/tin-da-luu": "Tin đã lưu",
  "/vi-tien": "Ví tiền",
  "/thong-tin-ca-nhan": "Thông tin cá nhân",
  "/doi-mat-khau": "Đổi mật khẩu",
  "/dang-nhap": "Đăng nhập",
  "/dang-ky": "Đăng ký",
  "/staff/login": "Đăng nhập nội bộ",
  "/xac-minh-email": "Xác minh email",
  "/auth/verify-email": "Xác minh email",
  "/quen-mat-khau": "Quên mật khẩu",
  "/dat-lai-mat-khau": "Đặt lại mật khẩu",
  "/auth/reset-password": "Đặt lại mật khẩu",
  "/kdv": "Tổng quan công việc",
  "/kdv/dashboard": "Tổng quan công việc",
  "/kdv/tham-dinh": "Thẩm định tin đăng",
  "/kdv/bao-cao": "Báo cáo & Đề xuất khóa",
  "/kdv/thong-tin-ca-nhan": "Thông tin cá nhân",
  "/kdv/doi-mat-khau": "Đổi mật khẩu",
  "/admin": "Tổng quan vận hành",
  "/admin/dashboard": "Tổng quan vận hành",
  "/admin/thong-ke": "Thống kê & Phân tích",
  "/admin/tai-khoan": "Quản lý tài khoản",
  "/admin/doi-soat": "Đối soát & Điều chỉnh ví",
  "/admin/khieu-nai": "Giải quyết khiếu nại",
  "/admin/giam-sat": "Giám sát vận hành",
  "/admin/thong-tin-ca-nhan": "Thông tin cá nhân",
  "/admin/doi-mat-khau": "Đổi mật khẩu",
  "/403": "Không có quyền truy cập",
};

export function layTieuDeTrang(pathname: string): string {
  const duongDan = pathname.replace(/\/+$/, "").toLowerCase();
  if (duongDan === "") return `${TEN_UNG_DUNG} - Mua bán, cho thuê bất động sản`;
  let ten = TEN_TRANG[duongDan];
  if (!ten && /^\/tin-dang\/[^/]+$/.test(duongDan)) ten = "Chi tiết tin đăng";
  if (!ten && /^\/mo-phong-cong-thanh-toan\/pay\/[^/]+$/.test(duongDan)) ten = "[MÔ PHỎNG] Thanh toán";
  return `${ten ?? "Không tìm thấy trang"} | ${TEN_UNG_DUNG}`;
}
