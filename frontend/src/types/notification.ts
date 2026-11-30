export type NotificationKind =
  | "bao_cao_xac_nhan"
  | "bao_cao_bac_bo"
  | "bao_cao_dong_tin_xoa";

export interface ReportNotification {
  id: string;
  baoCaoId: string;
  loaiThongBao: NotificationKind;
  tieuDe: string;
  noiDung: string;
  daDoc: boolean;
  taoLuc: string;
}

export interface NotificationPage {
  noiDung: ReportNotification[];
  trang: number;
  kichThuoc: number;
  coTrangTiep: boolean;
}
