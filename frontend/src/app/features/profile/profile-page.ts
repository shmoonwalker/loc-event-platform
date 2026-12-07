import { Component, computed, effect, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { EventsApi } from '../../core/events-api';
import { EMPTY_FILTERS, filtersToParams } from '../../core/filters';
import { ProfileApi } from '../../core/profile-api';
import { errorStatus, valueOf } from '../../core/resource';
import { amsterdamDate, formatMonth } from '../../core/time';
import { ErrorState } from '../../shared/error-state/error-state';
import { NotFoundState } from '../../shared/not-found-state/not-found-state';

/** A member's public profile: avatar, name, member since, bio and interests. Open to everyone. */
@Component({
  selector: 'app-profile-page',
  imports: [ErrorState, NotFoundState, RouterLink],
  templateUrl: './profile-page.html',
})
export class ProfilePage {
  private readonly api = inject(ProfileApi);
  private readonly events = inject(EventsApi);
  private readonly title = inject(Title);

  /** The :id route parameter: the account id. */
  readonly id = input.required<string>();

  protected readonly profile = rxResource({
    params: () => this.id(),
    stream: ({ params }) => this.api.publicProfile(params),
  });
  protected readonly user = computed(() => valueOf(this.profile));
  // Deleted and unknown accounts both answer 404; a malformed id (400) never existed either.
  protected readonly notFound = computed(() => [400, 404].includes(errorStatus(this.profile) ?? 0));

  /** Tag labels, as the event filters show them; the raw value until they load. */
  private readonly options = rxResource({ stream: () => this.events.filterOptions() });
  protected tagLabel(value: string): string {
    return valueOf(this.options)?.tags.find((t) => t.value === value)?.label ?? value;
  }
  protected tagParams(value: string) {
    return filtersToParams({ ...EMPTY_FILTERS, tags: [value] }, amsterdamDate());
  }
  protected readonly formatMonth = formatMonth;

  constructor() {
    effect(() => {
      const u = this.user();
      if (u) this.title.setTitle(`${u.displayName} – Loc`);
      else if (this.notFound()) this.title.setTitle('User not found – Loc');
    });
  }
}
