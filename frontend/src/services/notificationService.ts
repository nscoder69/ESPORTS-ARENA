import API from './api';

export interface NotificationItem {
  id: string;
  title: string;
  message: string;
  createdAt: string;
  read?: boolean;
  isRead?: boolean;
}

export const isNotificationUnread = (n: NotificationItem): boolean => !n.read && !n.isRead;

export const getUserNotifications = async (): Promise<NotificationItem[]> => {
  const response = await API.get('/notifications');
  return response.data;
};

export const markNotificationAsRead = async (id: string) => {
  const response = await API.put(`/notifications/${id}/read`);
  return response.data;
};

export const markAllNotificationsAsRead = async () => {
  const response = await API.put('/notifications/read-all');
  return response.data;
};
