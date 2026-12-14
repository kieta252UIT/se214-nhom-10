import api from "@/services/api";
import type { NotificationPage } from "@/types/notification";

export async function getNotifications(trang: number, signal: AbortSignal): Promise<NotificationPage> {
  const response = await api.get<NotificationPage>("/me/notifications", {
    params: { trang, kichThuoc: 20 },
    signal,
  });
  return response.data;
}
