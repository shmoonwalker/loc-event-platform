import { Component, inject, linkedSignal, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { NotificationsApi } from '../../core/notifications-api';
import { valueOf } from '../../core/resource';
import { ErrorState } from '../../shared/error-state/error-state';

/** The "Notifications" section of the account settings: one switch per type, saved on every click. */
@Component({
  selector: 'app-notification-settings',
  imports: [ErrorState],
  template: `
    <section aria-labelledby="notifications-title" class="flex max-w-md flex-col gap-5">
      <div>
        <h2 id="notifications-title" class="display text-3xl">Notifications</h2>
        <p class="mt-1 text-muted">Choose what shows up under the bell. Loc sends no emails.</p>
      </div>

      @if (settings.error()) {
        <app-error-state
          message="We couldn't load your notification settings. Check your connection and try again."
          (action)="settings.reload()"
        />
      } @else if (enabled(); as on) {
        @for (t of types; track t.type) {
          <button
            type="button"
            role="switch"
            class="group flex min-h-14 items-center justify-between gap-3 rounded-[14px] border border-line bg-panel px-4 text-[15px] font-semibold aria-checked:border-blush aria-checked:bg-blush-soft"
            [attr.aria-checked]="on[t.type] ?? false"
            (click)="toggle(t.type, !on[t.type])"
          >
            {{ t.label }}
            <span
              class="relative h-6.5 w-11 rounded-full bg-muted transition-colors group-aria-checked:bg-blush after:absolute after:top-[3px] after:left-[3px] after:size-5 after:rounded-full after:bg-white after:shadow-sm after:transition-[left] group-aria-checked:after:left-[21px]"
              aria-hidden="true"
            ></span>
          </button>
        }
        @if (status() === 'saved') {
          <p role="status" class="font-semibold">Saved.</p>
        } @else if (status() === 'error') {
          <p role="alert" class="text-sm text-danger">We couldn't save this change. Try again.</p>
        }
      } @else {
        <p class="text-muted" role="status">Loading notification settings…</p>
      }
    </section>
  `,
})
export class NotificationSettings {
  private readonly api = inject(NotificationsApi);

  protected readonly types = [{ type: 'COMMENT_REPLY', label: 'Replies to my comments' }];

  protected readonly settings = rxResource({ stream: () => this.api.settings() });
  /** The switches as the server last answered them. */
  protected readonly enabled = linkedSignal(() => valueOf(this.settings)?.enabled);
  protected readonly status = signal<'idle' | 'saving' | 'saved' | 'error'>('idle');

  /** Not disabled while saving, so keyboard focus stays on the switch; a click then waits for the answer. */
  protected toggle(type: string, on: boolean): void {
    if (this.status() === 'saving') return;
    this.status.set('saving');
    this.api.updateSettings({ [type]: on }).subscribe({
      next: (answer) => {
        this.enabled.set(answer.enabled);
        this.status.set('saved');
      },
      error: () => this.status.set('error'),
    });
  }
}
