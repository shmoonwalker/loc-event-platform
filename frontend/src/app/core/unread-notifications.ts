import { DOCUMENT } from '@angular/common';
import { Injectable, computed, inject, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import {
  EMPTY,
  Subject,
  catchError,
  filter,
  fromEvent,
  interval,
  merge,
  startWith,
  switchMap,
} from 'rxjs';
import { AuthSession } from './auth-session';
import { NotificationsApi } from './notifications-api';

const POLL_MS = 60_000;

/**
 * The signed-in member's unread notification count, shared by the header bell and the notifications page.
 * Loaded when a member account starts, then every minute and on coming back to the tab, but only while the
 * tab is visible. The admin account and visitors get no requests and a count of 0.
 */
@Injectable({ providedIn: 'root' })
export class UnreadNotifications {
  private readonly api = inject(NotificationsApi);
  private readonly session = inject(AuthSession);
  private readonly document = inject(DOCUMENT);
  private readonly refreshes = new Subject<void>();

  readonly count = signal(0);

  /** The member's id, so another account signing in reloads the count; null for visitors and the admin. */
  private readonly memberId = computed(() => {
    const user = this.session.currentUser();
    return user && !this.session.isAdmin() ? user.id : null;
  });

  constructor() {
    const visible = () => this.document.visibilityState === 'visible';
    toObservable(this.memberId)
      .pipe(
        switchMap((id) => {
          this.count.set(0);
          if (!id) return EMPTY;
          return merge(
            merge(interval(POLL_MS), fromEvent(this.document, 'visibilitychange')).pipe(
              startWith(undefined),
              filter(visible),
            ),
            this.refreshes,
          ).pipe(
            // A failed count keeps the last one; the next tick tries again.
            switchMap(() => this.api.unreadCount().pipe(catchError(() => EMPTY))),
          );
        }),
      )
      .subscribe(({ count }) => this.count.set(count));
  }

  /** Asks the server again, e.g. after marking notifications read. */
  refresh(): void {
    this.refreshes.next();
  }
}
