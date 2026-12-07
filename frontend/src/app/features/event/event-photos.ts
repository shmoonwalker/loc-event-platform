import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthSession } from '../../core/auth-session';
import { EventPhoto, PhotoPage, PhotoReportReason, PhotosApi } from '../../core/photos-api';
import { valueOf } from '../../core/resource';
import { ErrorState } from '../../shared/error-state/error-state';
import { IconComponent } from '../../shared/icon/icon';

/** How many approved photos show before "See all photos". */
export const PHOTO_PREVIEW = 6;

/**
 * The photo album of an event or of an organizer. Approved photos are public and come from every
 * event of the organizer; a photo of another event names and links that event. On an event page a
 * member adds and deletes their own photos in a separate list (a new upload is waiting, and is not
 * mixed into the public grid). Picture URLs are the ones the API returned. The admin account does
 * not add or report photos; it reviews them in the admin panel.
 */
@Component({
  selector: 'app-event-photos',
  imports: [ReactiveFormsModule, RouterLink, ErrorState, IconComponent],
  templateUrl: './event-photos.html',
})
export class EventPhotos {
  private readonly api = inject(PhotosApi);
  private readonly fb = inject(NonNullableFormBuilder);
  protected readonly session = inject(AuthSession);

  /** Set one of the two: the event page passes its event, the organizer page its organizer. */
  readonly eventId = input<string>();
  readonly organizerId = input<string>();

  protected readonly reportReasons: { value: PhotoReportReason; label: string }[] = [
    { value: 'WRONG_INFORMATION', label: 'Wrong information' },
    { value: 'SPAM', label: 'Spam' },
    { value: 'INAPPROPRIATE', label: 'Inappropriate' },
    { value: 'OTHER', label: 'Other' },
  ];

  private readonly source = computed(() => this.eventId() ?? this.organizerId());

  /** The first page of the album. */
  protected readonly publicPhotos = rxResource({
    params: () => this.source(),
    stream: () => this.fetch(0),
  });
  /** Signed in and not the admin account. */
  protected readonly member = computed(() => this.session.loggedIn() && !this.session.isAdmin());
  /** Photos are added to one event, so only an event page offers it. */
  protected readonly canAdd = computed(() => this.member() && !!this.eventId());

  /** Signing in loads the member's own photos; signing out leaves this idle. */
  protected readonly ownPhotos = rxResource({
    params: () => (this.canAdd() ? this.eventId() : undefined),
    stream: ({ params }) => this.api.mine(params),
  });

  /** The last page loaded, for its number and the totals. */
  protected readonly lastPage = linkedSignal(() => valueOf(this.publicPhotos));
  protected readonly hasMore = computed(() => {
    const last = this.lastPage();
    return !!last && last.page + 1 < last.totalPages;
  });
  /** Every page loaded so far, minus a photo deleted here since it loaded. */
  protected readonly photos = linkedSignal(() => valueOf(this.publicPhotos)?.items);
  /** The member's photos, plus one just uploaded and minus one just deleted. */
  protected readonly own = linkedSignal(() => valueOf(this.ownPhotos));
  private readonly ownIds = computed(() => new Set((this.own() ?? []).map((photo) => photo.id)));

  /** Approved photos that are not the current member's, so their own stay in the list above. */
  protected readonly grid = computed(() => {
    const list = this.photos();
    if (!list) return undefined;
    if (!this.member() || !this.ownPhotos.hasValue()) return list;
    const mine = this.ownIds();
    return list.filter((photo) => !mine.has(photo.id));
  });

  protected readonly preview = PHOTO_PREVIEW;
  /** The album shows the first few photos until someone asks for all; collapsed again for another album. */
  protected readonly expanded = linkedSignal({ source: this.source, computation: () => false });
  protected readonly shown = computed(() => {
    const list = this.grid();
    return list && !this.expanded() ? list.slice(0, PHOTO_PREVIEW) : list;
  });

  protected readonly loadingMore = signal(false);
  protected readonly loadMoreError = signal(false);
  protected readonly uploading = signal(false);
  protected readonly uploadError = signal<string | null>(null);
  protected readonly confirmingDelete = signal<string | null>(null);
  protected readonly deleting = signal(false);
  protected readonly deleteError = signal<string | null>(null);
  protected readonly viewing = signal<EventPhoto | null>(null);
  protected readonly reporting = signal<EventPhoto | null>(null);
  protected readonly sendingReport = signal(false);
  protected readonly reportError = signal<string | null>(null);
  protected readonly reported = signal(false);

  protected readonly reportForm = this.fb.group({
    reason: this.fb.control<PhotoReportReason | ''>('', Validators.required),
    details: this.fb.control('', Validators.maxLength(1000)),
  });

  /** On an event page a report is only offered once we know the photo is not the member's. */
  protected canReport(photo: EventPhoto): boolean {
    if (!this.member() || this.ownIds().has(photo.id)) return false;
    return !this.eventId() || this.ownPhotos.hasValue();
  }

  /** Photos of the current event need no label; every other one names its event. */
  protected otherEvent(photo: EventPhoto): boolean {
    return photo.eventId !== this.eventId();
  }

  private fetch(page: number) {
    const eventId = this.eventId();
    return eventId
      ? this.api.list(eventId, page)
      : this.api.listForOrganizer(this.organizerId() ?? '', page);
  }

  /** Appends the next page; a photo already shown is not repeated. */
  protected loadMore(): void {
    const last = this.lastPage();
    if (!last || this.loadingMore()) return;
    this.loadingMore.set(true);
    this.loadMoreError.set(false);
    this.fetch(last.page + 1)
      .pipe(finalize(() => this.loadingMore.set(false)))
      .subscribe({
        next: (next: PhotoPage) => {
          this.photos.update((list) => {
            const seen = new Set((list ?? []).map((photo) => photo.id));
            return [...(list ?? []), ...next.items.filter((photo) => !seen.has(photo.id))];
          });
          this.lastPage.set(next);
        },
        error: () => this.loadMoreError.set(true),
      });
  }

  protected addPhoto(input: HTMLInputElement): void {
    const file = input.files?.[0];
    input.value = '';
    const eventId = this.eventId();
    if (!file || !eventId || this.uploading()) return;
    this.uploading.set(true);
    this.uploadError.set(null);
    this.api
      .upload(eventId, file)
      .pipe(finalize(() => this.uploading.set(false)))
      .subscribe({
        next: (photo) => {
          this.own.update((list) => [
            photo,
            ...(list ?? []).filter((item) => item.id !== photo.id),
          ]);
        },
        error: (err: HttpErrorResponse) => this.uploadError.set(uploadErrorText(err)),
      });
  }

  protected view(photo: EventPhoto, dialog: HTMLDialogElement): void {
    this.viewing.set(photo);
    if (!dialog.open) dialog.showModal();
  }

  protected askDelete(id: string): void {
    this.confirmingDelete.set(id);
    this.deleteError.set(null);
  }

  protected remove(id: string): void {
    const eventId = this.eventId();
    if (!eventId || this.deleting()) return;
    this.deleting.set(true);
    this.deleteError.set(null);
    this.api
      .delete(eventId, id)
      .pipe(finalize(() => this.deleting.set(false)))
      .subscribe({
        next: () => {
          this.own.update((list) => (list ?? []).filter((item) => item.id !== id));
          if (this.photos()?.some((item) => item.id === id)) {
            this.photos.update((list) => (list ?? []).filter((item) => item.id !== id));
            this.lastPage.update(
              (last) => last && { ...last, totalElements: last.totalElements - 1 },
            );
          }
          this.confirmingDelete.set(null);
        },
        error: () =>
          this.deleteError.set(
            "We couldn't delete your photo. Check your connection and try again.",
          ),
      });
  }

  protected openReport(photo: EventPhoto, dialog: HTMLDialogElement): void {
    this.reporting.set(photo);
    this.reportError.set(null);
    this.reported.set(false);
    this.reportForm.reset();
    if (!dialog.open) dialog.showModal();
  }

  protected sendReport(dialog: HTMLDialogElement): void {
    const photo = this.reporting();
    if (this.reportForm.invalid) {
      this.reportForm.markAllAsTouched();
      return;
    }
    if (!photo || this.sendingReport() || this.ownIds().has(photo.id)) return;
    const { reason, details } = this.reportForm.getRawValue();
    if (!reason) return;
    this.sendingReport.set(true);
    this.reportError.set(null);
    this.api
      .report(photo.eventId, photo.id, { reason, details: details.trim() })
      .pipe(finalize(() => this.sendingReport.set(false)))
      .subscribe({
        next: () => {
          this.reported.set(true);
          this.reporting.set(null);
          this.reportForm.reset();
          dialog.close();
        },
        error: (err: HttpErrorResponse) => this.reportError.set(reportErrorText(err)),
      });
  }

  /** The API's answer, else the first thing wrong with the form once it was submitted. */
  protected reportProblem(): string | null {
    if (this.reportError()) return this.reportError();
    const reason = this.reportForm.controls.reason;
    if (reason.touched && reason.invalid) return 'Please choose a reason.';
    const details = this.reportForm.controls.details;
    if (details.touched && details.hasError('maxlength')) return 'Use at most 1000 characters.';
    return null;
  }
}

const tooMany = (err: HttpErrorResponse) =>
  `Too many attempts. Try again in ${err.headers.get('Retry-After') ?? '60'} seconds.`;

function uploadErrorText(err: HttpErrorResponse): string {
  switch (err.status) {
    case 400:
      return typeof err.error?.detail === 'string'
        ? err.error.detail
        : 'Choose a JPEG, PNG or WebP image.';
    case 413:
      return 'The picture must be 10 MB or smaller.';
    case 409:
      return 'You can add up to 10 photos for this event.';
    case 429:
      return tooMany(err);
    default:
      return "We couldn't upload your photo. Check your connection and try again.";
  }
}

function reportErrorText(err: HttpErrorResponse): string {
  switch (err.status) {
    case 400:
      return typeof err.error?.detail === 'string' ? err.error.detail : 'Please choose a reason.';
    case 404:
      return 'This photo is no longer available.';
    case 429:
      return tooMany(err);
    default:
      return "We couldn't send your report. Check your connection and try again.";
  }
}
