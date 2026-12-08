import { Component, inject, linkedSignal, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { AppNotification, NotificationsApi } from '../../core/notifications-api';
import { valueOf } from '../../core/resource';
import { formatTime, formatWhen } from '../../core/time';
import { UnreadNotifications } from '../../core/unread-notifications';
import { ErrorState } from '../../shared/error-state/error-state';
import { Pagination } from '../../shared/pagination/pagination';

/**
 * The member's notifications, newest first. Opening one marks it read and goes to its event page,
 * at the reply for a comment reply.
 * Every read change also refreshes the unread count in the header.
 */
@Component({
  selector: 'app-notifications-page',
  imports: [RouterLink, ErrorState, Pagination],
  templateUrl: './notifications-page.html',
})
export class NotificationsPage {
  private readonly api = inject(NotificationsApi);
  protected readonly unread = inject(UnreadNotifications);

  /** Zero-based. */
  protected readonly page = signal(0);
  protected readonly notifications = rxResource({
    params: () => this.page(),
    stream: ({ params }) => this.api.list(params),
  });
  /** The loaded page, with the items marked read here since. */
  protected readonly result = linkedSignal(() => valueOf(this.notifications));
  protected readonly actionError = signal<string | null>(null);

  protected readonly when = (iso: string) => formatWhen(iso, iso);

  protected text(n: AppNotification): string {
    const { title, changes = [], startsAt = '', previousStartsAt } = n.payload;
    switch (n.type) {
      case 'COMMENT_REPLY': {
        const who = n.replierName ?? 'A deleted member';
        return `${who} replied${n.payload.official ? ' officially' : ''} to your comment`;
      }
      case 'SAVED_EVENT_REMINDER':
        return `${title} starts tomorrow at ${formatTime(startsAt)}`;
      case 'FOLLOWED_ORGANIZER_NEW_EVENT':
        return `${n.payload.organizerName} has a new event: ${title}`;
      case 'SAVED_EVENT_CHANGED': {
        if (changes.includes('HIDDEN')) return `${title} is no longer available`;
        if (changes.includes('CANCELLED')) return `${title} was cancelled`;
        const parts = [];
        if (changes.includes('DATE') || changes.includes('TIME')) {
          const was = previousStartsAt ? ` (was ${this.when(previousStartsAt)})` : '';
          parts.push(`moved to ${this.when(startsAt)}${was}`);
        }
        if (changes.includes('PLACE')) parts.push('has a new location');
        return `${title} ${parts.join(' and ') || 'has changed'}`;
      }
      default:
        return 'New notification';
    }
  }

  protected markRead(n: AppNotification): void {
    if (n.read) return;
    this.actionError.set(null);
    this.api.markRead(n.id).subscribe({
      next: () => {
        this.showRead((item) => item.id === n.id);
        this.unread.refresh();
      },
      error: () => this.actionError.set("We couldn't mark it as read. Try again."),
    });
  }

  protected markAllRead(): void {
    this.actionError.set(null);
    this.api.markAllRead().subscribe({
      next: () => {
        this.showRead(() => true);
        this.unread.refresh();
      },
      error: () => this.actionError.set("We couldn't mark your notifications as read. Try again."),
    });
  }

  private showRead(match: (n: AppNotification) => boolean): void {
    this.result.update(
      (p) => p && { ...p, items: p.items.map((n) => (match(n) ? { ...n, read: true } : n)) },
    );
  }
}
