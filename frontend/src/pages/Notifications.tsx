import { useState, useEffect, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, Bell, CheckCheck, Check } from 'lucide-react';
import {
  type NotificationItem,
  isNotificationUnread,
  getUserNotifications,
  markNotificationAsRead,
  markAllNotificationsAsRead,
} from '../services/notificationService';
import LoadingSpinner from '../components/LoadingSpinner';
import Pagination from '../components/Pagination';
import { paginateItems } from '../utils/pagination';

export default function Notifications() {
  const navigate = useNavigate();
  const token = localStorage.getItem('token');

  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [filter, setFilter] = useState<'ALL' | 'UNREAD'>('ALL');
  const [page, setPage] = useState(1);

  const load = useCallback(async () => {
    if (!token) {
      setLoading(false);
      return;
    }
    try {
      const data = await getUserNotifications();
      setNotifications(Array.isArray(data) ? data : []);
    } catch (err) {
      console.error('Failed loading notifications', err);
    } finally {
      setLoading(false);
    }
  }, [token]);

  useEffect(() => {
    load();
    const handler = () => load();
    window.addEventListener('notificationsUpdated', handler);
    return () => window.removeEventListener('notificationsUpdated', handler);
  }, [load]);

  const handleMarkRead = async (id: string) => {
    setBusy(true);
    try {
      await markNotificationAsRead(id);
      await load();
      window.dispatchEvent(new CustomEvent('notificationsUpdated'));
    } catch (err) {
      console.error('Failed marking notification read', err);
    } finally {
      setBusy(false);
    }
  };

  const handleMarkAllRead = async () => {
    setBusy(true);
    try {
      await markAllNotificationsAsRead();
      await load();
      window.dispatchEvent(new CustomEvent('notificationsUpdated'));
    } catch (err) {
      console.error('Failed marking all notifications read', err);
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner fullScreen text="Loading Notifications..." />;

  if (!token) {
    return (
      <div className="max-w-3xl mx-auto px-4 sm:px-6 py-10 space-y-4">
        <button
          type="button"
          onClick={() => navigate('/')}
          className="text-xs font-bold text-textSecondary hover:text-white flex items-center gap-1.5 cursor-pointer"
        >
          <ArrowLeft size={14} /> Back
        </button>
        <div className="glass-panel p-8 text-center text-sm text-textSecondary">
          Please log in to view your notifications.
        </div>
      </div>
    );
  }

  const unreadCount = notifications.filter(isNotificationUnread).length;
  const filtered = filter === 'UNREAD' ? notifications.filter(isNotificationUnread) : notifications;
  const { slice, currentPage } = paginateItems(filtered, page, 15);

  return (
    <div className="max-w-4xl mx-auto px-4 sm:px-6 py-8 space-y-6">
      <div className="flex items-center justify-between gap-3">
        <button
          type="button"
          onClick={() => (window.history.length > 1 ? navigate(-1) : navigate('/'))}
          className="text-xs font-bold text-textSecondary hover:text-white flex items-center gap-1.5 cursor-pointer px-3 py-1.5 rounded-lg bg-elevated border border-borderColor hover:border-primary/40 transition-colors"
        >
          <ArrowLeft size={14} /> Back
        </button>

        {unreadCount > 0 && (
          <button
            type="button"
            disabled={busy}
            onClick={handleMarkAllRead}
            className="text-xs font-bold text-primary hover:brightness-110 flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-primary/10 border border-primary/30 cursor-pointer disabled:opacity-50"
          >
            <CheckCheck size={14} /> Mark all as read ({unreadCount})
          </button>
        )}
      </div>

      <div className="glass-panel p-5 sm:p-6 border border-borderColor space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-borderColor pb-3">
          <div className="flex items-center gap-2.5">
            <div className="p-2 rounded-xl bg-primary/15 border border-primary/30 text-primary">
              <Bell size={18} />
            </div>
            <div>
              <h1 className="text-xl sm:text-2xl font-display font-bold text-white">All Notifications</h1>
              <p className="text-xs text-textSecondary">
                {notifications.length} total • {unreadCount} unread
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1.5 bg-elevated p-1 rounded-lg border border-borderColor">
            {(['ALL', 'UNREAD'] as const).map((tab) => (
              <button
                key={tab}
                type="button"
                onClick={() => {
                  setFilter(tab);
                  setPage(1);
                }}
                className={`px-3 py-1 rounded-md text-xs font-bold cursor-pointer transition-colors ${
                  filter === tab ? 'bg-primary text-black' : 'text-textSecondary hover:text-white'
                }`}
              >
                {tab === 'ALL' ? `All (${notifications.length})` : `Unread (${unreadCount})`}
              </button>
            ))}
          </div>
        </div>

        {filtered.length === 0 ? (
          <div className="py-12 text-center text-sm text-textSecondary">
            {filter === 'UNREAD' ? 'No unread notifications.' : 'No notifications yet.'}
          </div>
        ) : (
          <div className="space-y-2.5">
            {slice.map((n) => {
              const unread = isNotificationUnread(n);
              return (
                <div
                  key={n.id}
                  className={`p-4 rounded-xl border transition-colors flex flex-col sm:flex-row sm:items-start justify-between gap-3 ${
                    unread
                      ? 'bg-card border-primary/40 border-l-4 border-l-primary shadow-fire-sm'
                      : 'bg-surfaceHighlight/50 border-borderColor/60'
                  }`}
                >
                  <div className="space-y-1 min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className={`text-sm font-bold ${unread ? 'text-white' : 'text-textSecondary'}`}>
                        {n.title}
                      </h3>
                      {unread && (
                        <span className="px-1.5 py-0.5 rounded bg-primary/20 text-primary text-[10px] font-extrabold uppercase">
                          New
                        </span>
                      )}
                    </div>
                    <p className="text-xs text-textSecondary leading-relaxed whitespace-pre-wrap">{n.message}</p>
                    <p className="text-[11px] text-textSecondary/70">{new Date(n.createdAt).toLocaleString()}</p>
                  </div>

                  {unread && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => handleMarkRead(n.id)}
                      className="self-start shrink-0 px-2.5 py-1 rounded-md bg-elevated border border-borderColor hover:border-primary/50 text-[11px] font-bold text-primary flex items-center gap-1 cursor-pointer disabled:opacity-50"
                    >
                      <Check size={12} /> Mark read
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        )}

        <Pagination
          currentPage={currentPage}
          totalItems={filtered.length}
          pageSize={15}
          onPageChange={setPage}
        />
      </div>
    </div>
  );
}
