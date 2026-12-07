import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CurrentUser } from './auth-api';
import { AuthSession } from './auth-session';
import { UnreadNotifications } from './unread-notifications';

const UNREAD = '/api/me/notifications/unread-count';

const account = (id: string, role: CurrentUser['role']): CurrentUser => ({
  id,
  email: `${id}@example.com`,
  displayName: id,
  role,
  avatarUrl: '/avatars/sun.svg',
  avatarPreset: 'SUN',
  bio: null,
  interests: [],
});

let visibility: DocumentVisibilityState = 'visible';

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const session = TestBed.inject(AuthSession);
  const http = TestBed.inject(HttpTestingController);
  const unread = TestBed.inject(UnreadNotifications);
  const signIn = (user: CurrentUser) => {
    session.start('token').subscribe();
    http.expectOne('/api/auth/me').flush(user);
    TestBed.tick();
  };
  const becomeVisible = (state: DocumentVisibilityState) => {
    visibility = state;
    document.dispatchEvent(new Event('visibilitychange'));
  };
  return { session, http, unread, signIn, becomeVisible };
}

describe('UnreadNotifications', () => {
  beforeEach(() => {
    visibility = 'visible';
    vi.spyOn(document, 'visibilityState', 'get').mockImplementation(() => visibility);
    vi.useFakeTimers();
  });
  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('loads the count when a member signs in', () => {
    const { http, unread, signIn } = setup();
    signIn(account('member', 'USER'));
    http.expectOne(UNREAD).flush({ count: 3 });
    expect(unread.count()).toBe(3);
  });

  it('asks nothing for a visitor or the admin account', () => {
    const { http, unread, signIn } = setup();
    TestBed.tick();
    signIn(account('admin', 'ADMIN'));
    vi.advanceTimersByTime(120_000);
    http.expectNone(UNREAD);
    expect(unread.count()).toBe(0);
  });

  it('asks again every minute while the tab is visible, and not while it is hidden', () => {
    const { http, unread, signIn, becomeVisible } = setup();
    signIn(account('member', 'USER'));
    http.expectOne(UNREAD).flush({ count: 1 });

    vi.advanceTimersByTime(60_000);
    http.expectOne(UNREAD).flush({ count: 2 });
    expect(unread.count()).toBe(2);

    becomeVisible('hidden');
    vi.advanceTimersByTime(180_000);
    http.expectNone(UNREAD);

    becomeVisible('visible');
    http.expectOne(UNREAD).flush({ count: 5 });
    expect(unread.count()).toBe(5);
  });

  it('asks again on refresh, and keeps the last count when a request fails', () => {
    const { http, unread, signIn } = setup();
    signIn(account('member', 'USER'));
    http.expectOne(UNREAD).flush({ count: 4 });

    unread.refresh();
    http.expectOne(UNREAD).flush(null, { status: 500, statusText: 'Server Error' });
    expect(unread.count()).toBe(4);

    unread.refresh();
    http.expectOne(UNREAD).flush({ count: 0 });
    expect(unread.count()).toBe(0);
  });

  it('stops and goes back to 0 when the session ends', () => {
    const { session, http, unread, signIn } = setup();
    signIn(account('member', 'USER'));
    http.expectOne(UNREAD).flush({ count: 2 });

    session.end();
    TestBed.tick();
    vi.advanceTimersByTime(120_000);
    http.expectNone(UNREAD);
    expect(unread.count()).toBe(0);
  });

  it('loads the count again for another member', () => {
    const { http, unread, signIn } = setup();
    signIn(account('first', 'USER'));
    http.expectOne(UNREAD).flush({ count: 2 });

    signIn(account('second', 'USER'));
    http.expectOne(UNREAD).flush({ count: 7 });
    expect(unread.count()).toBe(7);
  });
});
