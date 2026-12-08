import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** One notification. eventId is the show id, so /events/{eventId} opens it. */
export interface AppNotification {
  id: string;
  type: string; // COMMENT_REPLY, SAVED_EVENT_CHANGED, SAVED_EVENT_REMINDER or FOLLOWED_ORGANIZER_NEW_EVENT
  /** Fields a type does not use are absent. */
  payload: {
    eventId: string;
    commentId?: string; // COMMENT_REPLY
    replyId?: string; // COMMENT_REPLY
    official?: boolean; // COMMENT_REPLY
    title?: string;
    changes?: string[]; // SAVED_EVENT_CHANGED: DATE, TIME, PLACE, CANCELLED, HIDDEN
    startsAt?: string; // ISO instant, UTC; absent when HIDDEN
    previousStartsAt?: string; // only with DATE or TIME
    organizerId?: string; // FOLLOWED_ORGANIZER_NEW_EVENT
    organizerName?: string; // FOLLOWED_ORGANIZER_NEW_EVENT
  };
  replierName: string | null; // null once the replier deleted their account
  createdAt: string; // ISO instant, UTC
  read: boolean;
}

export interface NotificationPage {
  page: number; // zero-based
  size: number;
  totalElements: number;
  totalPages: number;
  items: AppNotification[];
}

/** The on/off switch per notification type, e.g. { COMMENT_REPLY: true, SAVED_EVENT_REMINDER: false }. */
export interface NotificationSwitches {
  enabled: Record<string, boolean>;
}

/** The signed-in member's in-app notifications. Members only: signed out is 401, an admin token 403. */
@Injectable({ providedIn: 'root' })
export class NotificationsApi {
  private readonly http = inject(HttpClient);

  /** Newest first. */
  list(page: number): Observable<NotificationPage> {
    return this.http.get<NotificationPage>('/api/me/notifications', { params: { page } });
  }

  unreadCount(): Observable<{ count: number }> {
    return this.http.get<{ count: number }>('/api/me/notifications/unread-count');
  }

  /** 204, also when it was read already. */
  markRead(id: string): Observable<void> {
    return this.http.post<void>(`/api/me/notifications/${encodeURIComponent(id)}/read`, null);
  }

  markAllRead(): Observable<void> {
    return this.http.post<void>('/api/me/notifications/read-all', null);
  }

  settings(): Observable<NotificationSwitches> {
    return this.http.get<NotificationSwitches>('/api/me/notification-settings');
  }

  /** Changes only the types sent; answers with every switch. */
  updateSettings(enabled: Record<string, boolean>): Observable<NotificationSwitches> {
    return this.http.put<NotificationSwitches>('/api/me/notification-settings', { enabled });
  }
}
