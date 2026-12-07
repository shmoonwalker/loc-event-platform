import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { CurrentUser } from '../../core/auth-api';
import { AuthSession } from '../../core/auth-session';
import { AppNotification, NotificationPage } from '../../core/notifications-api';
import { NotificationsPage } from './notifications-page';

@Component({ template: 'Event' })
class EventStub {}

const UNREAD = '/api/me/notifications/unread-count';
const LIST = '/api/me/notifications?page=0';

const USER: CurrentUser = {
  id: 'member-id',
  email: 'shadi@example.com',
  displayName: 'Shadi',
  role: 'USER',
  avatarUrl: '/avatars/sun.svg',
  avatarPreset: 'SUN',
  bio: null,
  interests: [],
};

const notification = (over: Partial<AppNotification>): AppNotification => ({
  id: 'n1',
  type: 'COMMENT_REPLY',
  payload: { eventId: 'e1', commentId: 'c1', replyId: 'r1', official: false },
  replierName: 'Bram',
  createdAt: '2026-10-10T18:30:00Z',
  read: false,
  ...over,
});

const pageOf = (items: AppNotification[], over: Partial<NotificationPage> = {}) => ({
  page: 0,
  size: 20,
  totalElements: items.length,
  totalPages: items.length ? 1 : 0,
  items,
  ...over,
});

const inbox = pageOf([
  notification({}),
  notification({
    id: 'n2',
    payload: { eventId: 'e2', commentId: 'c2', replyId: 'r2', official: true },
    replierName: 'Loc team',
    read: true,
  }),
  notification({ id: 'n3', replierName: null, read: true }),
  notification({ id: 'n4', type: 'SOMETHING_NEW', read: true }),
]);

/** Signed in as a member, on the notifications page; the header is left out. */
async function open(list = inbox, unread = 1) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([
        { path: 'me/notifications', component: NotificationsPage },
        { path: 'events/:id', component: EventStub },
      ]),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(AuthSession).start('token').subscribe();
  http.expectOne('/api/auth/me').flush(USER);
  const harness = await RouterTestingHarness.create('/me/notifications');
  http.expectOne(LIST).flush(list);
  http.expectOne(UNREAD).flush({ count: unread });
  await harness.fixture.whenStable();

  const el = harness.routeNativeElement!;
  const items = () => [...el.querySelectorAll('ul[role="list"] > li')];
  const button = (label: string, within: ParentNode = el) =>
    [...within.querySelectorAll('button')].find((b) => b.textContent?.trim() === label);
  const settle = () => harness.fixture.whenStable();
  return { harness, http, el, items, button, settle };
}

describe('NotificationsPage', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('lists the notifications with who replied, when, and a link to the reply', async () => {
    const { el, items } = await open();
    const [first, official, deleted, unknown] = items();

    expect(el.querySelector('h1')?.textContent).toContain('Notifications');
    expect(first.textContent).toContain('Bram replied to your comment');
    expect(first.querySelector('time')?.getAttribute('datetime')).toBe('2026-10-10T18:30:00Z');
    expect(first.querySelector('time')?.textContent).toContain('Sat, 10 Oct 2026, 20:30');
    expect(first.querySelector('a')?.getAttribute('href')).toBe('/events/e1#comment-r1');
    expect(official.textContent).toContain('Loc team replied officially to your comment');
    expect(official.querySelector('a')?.getAttribute('href')).toBe('/events/e2#comment-r2');
    expect(deleted.textContent).toContain('A deleted member replied to your comment');
    expect(unknown.textContent).toContain('New notification');
  });

  it('shows saved event changes, reminders and new events with their own text and a link to the event', async () => {
    const changed = (id: string, changes: string[], over = {}) =>
      notification({
        id,
        type: 'SAVED_EVENT_CHANGED',
        payload: { eventId: id, title: 'Jazz Night', changes, ...over },
        replierName: null,
        read: true,
      });
    const { items } = await open(
      pageOf([
        changed('moved', ['DATE', 'TIME'], {
          startsAt: '2026-10-10T18:30:00Z',
          previousStartsAt: '2026-10-09T18:00:00Z',
        }),
        changed('place', ['PLACE'], { startsAt: '2026-10-10T18:30:00Z' }),
        changed('both', ['TIME', 'PLACE'], { startsAt: '2026-10-10T18:30:00Z' }),
        changed('cancelled', ['CANCELLED'], { startsAt: '2026-10-10T18:30:00Z' }),
        changed('hidden', ['HIDDEN']),
        notification({
          id: 'reminder',
          type: 'SAVED_EVENT_REMINDER',
          payload: { eventId: 'e5', title: 'Jazz Night', startsAt: '2026-10-10T18:30:00Z' },
          replierName: null,
        }),
        notification({
          id: 'new',
          type: 'FOLLOWED_ORGANIZER_NEW_EVENT',
          payload: {
            eventId: 'e6',
            title: 'Jazz Night',
            startsAt: '2026-10-10T18:30:00Z',
            organizerId: 'o1',
            organizerName: 'Paradiso',
          },
          replierName: null,
        }),
      ]),
    );
    const text = items().map((li) => li.querySelector('a')?.textContent?.replace(/\s+/g, ' '));
    const links = items().map((li) => li.querySelector('a')?.getAttribute('href'));

    expect(text[0]).toContain(
      'Jazz Night moved to Sat, 10 Oct 2026, 20:30 (was Fri, 9 Oct 2026, 20:00)',
    );
    expect(text[1]).toContain('Jazz Night has a new location');
    expect(text[2]).toContain('Jazz Night moved to Sat, 10 Oct 2026, 20:30 and has a new location');
    expect(text[3]).toContain('Jazz Night was cancelled');
    expect(text[4]).toContain('Jazz Night is no longer available');
    expect(text[5]).toContain('Jazz Night starts tomorrow at 20:30');
    expect(text[6]).toContain('Paradiso has a new event: Jazz Night');
    expect(links).toEqual([
      '/events/moved',
      '/events/place',
      '/events/both',
      '/events/cancelled',
      '/events/hidden',
      '/events/e5',
      '/events/e6',
    ]);
  });

  it('opening a new kind marks it read and opens the event page without a fragment', async () => {
    const { http, items, settle } = await open(
      pageOf([
        notification({
          id: 'n9',
          type: 'SAVED_EVENT_REMINDER',
          payload: { eventId: 'e9', title: 'Jazz Night', startsAt: '2026-10-10T18:30:00Z' },
          replierName: null,
        }),
      ]),
    );
    items()[0].querySelector('a')!.click();

    http
      .expectOne('/api/me/notifications/n9/read')
      .flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne(UNREAD).flush({ count: 0 });
    await settle();

    expect(TestBed.inject(Router).url).toBe('/events/e9');
  });

  it('marks unread ones with a visible word, not only colour', async () => {
    const { el, items, button } = await open();
    const [unread, read] = items();

    expect(unread.querySelector('a')?.textContent).toContain('New');
    expect(button('Mark as read', unread)).toBeDefined();
    expect(read.querySelector('a')?.textContent).not.toContain('New');
    expect(button('Mark as read', read)).toBeUndefined();
    expect(el.querySelector('[aria-live="polite"]')?.textContent).toContain('1 unread.');
  });

  it('opening an unread one marks it read, refreshes the count and opens the event', async () => {
    const { http, items, settle } = await open();
    items()[0].querySelector('a')!.click();

    const req = http.expectOne('/api/me/notifications/n1/read');
    expect(req.request.method).toBe('POST');
    req.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne(UNREAD).flush({ count: 0 });
    await settle();

    expect(TestBed.inject(Router).url).toBe('/events/e1#comment-r1');
  });

  it('opening a read one only opens the event', async () => {
    const { http, items, settle } = await open();
    items()[1].querySelector('a')!.click();
    await settle();

    http.expectNone('/api/me/notifications/n2/read');
    expect(TestBed.inject(Router).url).toBe('/events/e2#comment-r2');
  });

  it('marks one read in place', async () => {
    const { http, el, items, button, settle } = await open();
    button('Mark as read', items()[0])!.click();

    http
      .expectOne('/api/me/notifications/n1/read')
      .flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne(UNREAD).flush({ count: 0 });
    await settle();

    expect(items()[0].querySelector('a')?.textContent).not.toContain('New');
    expect(button('Mark as read')).toBeUndefined();
    expect(button('Mark all as read')).toBeUndefined();
    expect(el.querySelector('[aria-live="polite"]')?.textContent?.trim()).toBe('');
  });

  it('marks all read and shows it', async () => {
    const list = pageOf([notification({}), notification({ id: 'n2' })]);
    const { http, items, button, settle } = await open(list, 2);
    button('Mark all as read')!.click();

    const req = http.expectOne('/api/me/notifications/read-all');
    expect(req.request.method).toBe('POST');
    req.flush(null, { status: 204, statusText: 'No Content' });
    http.expectOne(UNREAD).flush({ count: 0 });
    await settle();

    expect(items().every((li) => !li.querySelector('a')?.textContent?.includes('New'))).toBe(true);
    expect(button('Mark all as read')).toBeUndefined();
  });

  it('says so when marking read fails, and keeps the item unread', async () => {
    const { http, el, items, button, settle } = await open();
    button('Mark all as read')!.click();
    http
      .expectOne('/api/me/notifications/read-all')
      .flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      "We couldn't mark your notifications as read.",
    );
    expect(items()[0].querySelector('a')?.textContent).toContain('New');
  });

  it('pages through older notifications', async () => {
    const { harness, http, el, items, settle } = await open(
      pageOf([notification({})], { totalElements: 21, totalPages: 2 }),
    );
    el.querySelector<HTMLButtonElement>('button[aria-label="Page 2"]')!.click();
    harness.detectChanges();
    http.expectOne('/api/me/notifications?page=1').flush(
      pageOf([notification({ id: 'old', replierName: 'Eva' })], {
        page: 1,
        totalElements: 21,
        totalPages: 2,
      }),
    );
    await settle();

    expect(items()[0].textContent).toContain('Eva replied to your comment');
  });

  it('shows an empty state', async () => {
    const { el } = await open(pageOf([]), 0);
    expect(el.textContent).toContain('No notifications yet');
    expect(el.querySelector('ul[role="list"]')).toBeNull();
  });

  it('shows the error state and tries again', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'me/notifications', component: NotificationsPage }]),
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/me/notifications');
    http.expectOne(LIST).flush(null, { status: 500, statusText: 'Server Error' });
    await harness.fixture.whenStable();
    const el = harness.routeNativeElement!;

    expect(el.querySelector('[role="alert"]')?.textContent).toContain(
      "We couldn't load your notifications.",
    );
    el.querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
    harness.detectChanges();
    http.expectOne(LIST).flush(pageOf([]));
    await harness.fixture.whenStable();
    expect(el.textContent).toContain('No notifications yet');
  });

  it('is for signed-in members: a visitor goes to the login page', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter(routes)],
    });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/me/notifications');
    http.expectOne('/api/cities').flush([]);
    await harness.fixture.whenStable();

    expect(TestBed.inject(Router).url).toBe('/login?returnUrl=%2Fme%2Fnotifications');
  });
});
