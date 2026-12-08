import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../../app.routes';
import { CurrentUser } from '../../core/auth-api';
import { authInterceptor } from '../../core/auth-interceptor';
import { AuthSession } from '../../core/auth-session';
import { DeleteAccount } from './delete-account';
import { NotificationSettings } from './notification-settings';
import { ProfileSettings } from './profile-settings';
import { SecuritySettings } from './security-settings';
import { SettingsPage } from './settings-page';

@Component({ template: 'Home' })
class HomeStub {}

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

const WRONG_PASSWORD = { title: 'Invalid credentials', detail: 'Invalid email or password' };

/** Signed in, with the real interceptor, so a wrong password shows it does not start a refresh. */
async function open(url = '/me/settings/security') {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideRouter([
        {
          path: 'me/settings',
          component: SettingsPage,
          children: [
            { path: '', pathMatch: 'full', redirectTo: 'profile' },
            { path: 'profile', component: ProfileSettings },
            { path: 'security', component: SecuritySettings },
            { path: 'notifications', component: NotificationSettings },
            { path: 'account', component: DeleteAccount },
          ],
        },
        { path: '', component: HomeStub },
      ]),
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const session = TestBed.inject(AuthSession);
  session.start('token').subscribe();
  http.expectOne('/api/auth/me').flush(USER);
  const harness = await RouterTestingHarness.create(url);
  const el = harness.routeNativeElement!;

  const section = (title: string) =>
    [...el.querySelectorAll('section')].find(
      (s) => s.querySelector('h2')?.textContent?.trim() === title,
    )!;
  const type = (selector: string, value: string) => {
    const input = el.querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };
  const submit = async (title: string) => {
    section(title).querySelector('form')!.dispatchEvent(new Event('submit'));
    await harness.fixture.whenStable();
  };
  const settle = () => harness.fixture.whenStable();
  return { harness, http, session, el, section, type, submit, settle };
}

describe('SettingsPage', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('lists the sections as links, opens Profile first and marks the current one', async () => {
    const { harness, http, el } = await open('/me/settings');
    http.expectOne('/api/events/filter-options').flush({ tags: [] });
    const link = (label: string) =>
      [...el.querySelectorAll('nav a')].find((a) => a.textContent?.trim() === label)!;

    expect(el.querySelector('h1')?.textContent).toContain('Account settings');
    expect(TestBed.inject(Router).url).toBe('/me/settings/profile');
    expect(link('Profile').getAttribute('aria-current')).toBe('page');
    expect(link('Sign-in & security').getAttribute('href')).toBe('/me/settings/security');
    expect(link('Account').getAttribute('href')).toBe('/me/settings/account');
    expect(el.querySelector('#displayName')).not.toBeNull();

    (link('Sign-in & security') as HTMLAnchorElement).click();
    await harness.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/me/settings/security');
    expect(link('Sign-in & security').getAttribute('aria-current')).toBe('page');
    expect(link('Profile').getAttribute('aria-current')).toBeNull();
    expect(section('Email')).toBeDefined();
    expect(section('Password')).toBeDefined();
    expect(el.querySelector('#delete-password')).toBeNull();

    function section(title: string) {
      return [...el.querySelectorAll('h2')].find((h) => h.textContent?.trim() === title);
    }
  });

  it('shows and hides each password field on its own', async () => {
    const { el, settle } = await open();
    const ids = ['#password-current', '#password-new', '#email-password'];
    const typeOf = (id: string) => el.querySelector<HTMLInputElement>(id)!.type;
    expect(ids.map(typeOf)).toEqual(['password', 'password', 'password']);

    const toggle = (id: string) =>
      el.querySelector(id)!.parentElement!.querySelector<HTMLButtonElement>('button')!;
    toggle('#password-new').click();
    await settle();
    expect(ids.map(typeOf)).toEqual(['password', 'text', 'password']);
    expect(toggle('#password-new').textContent).toContain('Hide');

    toggle('#password-new').click();
    await settle();
    expect(typeOf('#password-new')).toBe('password');
  });

  describe('password', () => {
    it('checks the fields with the sign-up rules before sending anything', async () => {
      const { el, type, submit } = await open();
      type('#password-new', 'short');
      await submit('Password');

      expect(el.querySelector('#password-current-error')?.textContent).toContain(
        'Enter your current password.',
      );
      expect(el.querySelector('#password-new-error')?.textContent).toContain(
        'Use at least 10 characters.',
      );
      expect(el.querySelector('#password-new')?.getAttribute('aria-invalid')).toBe('true');
    });

    it('changes the password, empties the form and says other devices are signed out', async () => {
      const { http, el, section, type, submit, settle } = await open();
      expect(section('Password').textContent).toContain('signs you out on your other devices');
      type('#password-current', 'old-password-123');
      type('#password-new', 'new-password-456');
      await submit('Password');

      const req = http.expectOne('/api/me/password');
      expect(req.request.body).toEqual({
        currentPassword: 'old-password-123',
        newPassword: 'new-password-456',
      });
      req.flush(null, { status: 204, statusText: 'No Content' });
      await settle();

      expect(section('Password').querySelector('[role="status"]')?.textContent).toContain(
        'other devices have been signed out',
      );
      expect(el.querySelector<HTMLInputElement>('#password-current')!.value).toBe('');
      expect(el.querySelector<HTMLInputElement>('#password-new')!.value).toBe('');
    });

    it('shows a wrong current password under its field without refreshing the session', async () => {
      const { http, el, type, submit, settle } = await open();
      type('#password-current', 'wrong-password');
      type('#password-new', 'new-password-456');
      await submit('Password');

      http
        .expectOne('/api/me/password')
        .flush(WRONG_PASSWORD, { status: 401, statusText: 'Unauthorized' });
      await settle();

      http.expectNone('/api/auth/refresh');
      expect(el.querySelector('#password-current-error')?.textContent).toContain(
        'Your current password is incorrect.',
      );
    });

    it('puts the API field errors under their fields', async () => {
      const { http, el, type, submit, settle } = await open();
      type('#password-current', 'old-password-123');
      type('#password-new', 'new-password-456');
      await submit('Password');

      http
        .expectOne('/api/me/password')
        .flush(
          { title: 'Validation failed', errors: { newPasswordWithinByteLimit: 'Too long' } },
          { status: 400, statusText: 'Bad Request' },
        );
      await settle();

      expect(el.querySelector('#password-new-error')?.textContent).toContain('Too long');
    });

    it('reports the rate limit with its wait time', async () => {
      const { http, section, type, submit, settle } = await open();
      type('#password-current', 'old-password-123');
      type('#password-new', 'new-password-456');
      await submit('Password');

      http
        .expectOne('/api/me/password')
        .flush(
          { title: 'Too many requests' },
          { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '120' } },
        );
      await settle();

      expect(section('Password').querySelector('[role="alert"]')?.textContent).toContain(
        'Try again in 120 seconds.',
      );
    });
  });

  describe('email', () => {
    it('shows the current address', async () => {
      const { section } = await open();
      expect(section('Email').textContent).toContain('You log in with shadi@example.com.');
    });

    it('refuses the current address, also with other case and spaces', async () => {
      const { http, el, type, submit } = await open();
      type('#email-new', '  Shadi@Example.COM ');
      type('#email-password', 'old-password-123');
      await submit('Email');

      http.expectNone('/api/me/email');
      expect(el.querySelector('#email-new-error')?.textContent).toContain(
        'This is already your email.',
      );
      expect(el.querySelector('#email-new')?.getAttribute('aria-invalid')).toBe('true');
    });

    it('checks the new address before sending anything', async () => {
      const { http, el, type, submit } = await open();
      type('#email-new', 'not-an-email');
      await submit('Email');

      http.expectNone('/api/me/email');
      expect(el.querySelector('#email-new-error')?.textContent).toContain('Enter a valid email.');
      expect(el.querySelector('#email-password-error')?.textContent).toContain(
        'Enter your current password.',
      );
    });

    it('sends the new address with the password, then asks to check the new inbox', async () => {
      const { http, section, type, submit, settle } = await open();
      type('#email-new', 'new@example.com');
      type('#email-password', 'old-password-123');
      await submit('Email');

      const req = http.expectOne('/api/me/email');
      expect(req.request.body).toEqual({
        currentPassword: 'old-password-123',
        newEmail: 'new@example.com',
      });
      req.flush(null, { status: 202, statusText: 'Accepted' });
      await settle();

      const status = section('Email').querySelector('[role="status"]')?.textContent;
      expect(status).toContain('Check your new inbox');
      expect(status).toContain('new@example.com');
    });

    it('shows a wrong current password under its field', async () => {
      const { http, el, type, submit, settle } = await open();
      type('#email-new', 'new@example.com');
      type('#email-password', 'wrong-password');
      await submit('Email');

      http
        .expectOne('/api/me/email')
        .flush(WRONG_PASSWORD, { status: 401, statusText: 'Unauthorized' });
      await settle();

      expect(el.querySelector('#email-password-error')?.textContent).toContain(
        'Your current password is incorrect.',
      );
    });

    it('shows a failed request above the button', async () => {
      const { http, section, type, submit, settle } = await open();
      type('#email-new', 'new@example.com');
      type('#email-password', 'old-password-123');
      await submit('Email');

      http.expectOne('/api/me/email').error(new ProgressEvent('error'));
      await settle();

      expect(section('Email').querySelector('[role="alert"]')?.textContent).toContain(
        "We couldn't save this change.",
      );
    });
  });

  describe('notifications', () => {
    const SETTINGS = '/api/me/notification-settings';

    async function openNotifications(enabled: boolean) {
      const opened = await open('/me/settings/notifications');
      opened.http.expectOne(SETTINGS).flush({ enabled: { COMMENT_REPLY: enabled } });
      await opened.settle();
      const toggle = () => opened.el.querySelector<HTMLButtonElement>('button[role="switch"]')!;
      return { ...opened, toggle };
    }

    it('is a section of its own with one labelled switch per type, as saved', async () => {
      const { el, toggle } = await openNotifications(false);
      const link = [...el.querySelectorAll('nav a')].find(
        (a) => a.textContent?.trim() === 'Notifications',
      );
      expect(link?.getAttribute('aria-current')).toBe('page');
      expect(toggle().textContent).toContain('Replies to my comments');
      expect(toggle().getAttribute('aria-checked')).toBe('false');
    });

    it('saves a switch at once and says so', async () => {
      const { http, section, toggle, settle } = await openNotifications(true);
      toggle().click();

      const req = http.expectOne(SETTINGS);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({ enabled: { COMMENT_REPLY: false } });
      req.flush({ enabled: { COMMENT_REPLY: false } });
      await settle();

      expect(toggle().getAttribute('aria-checked')).toBe('false');
      expect(section('Notifications').querySelector('[role="status"]')?.textContent).toContain(
        'Saved.',
      );
    });

    it('has a labelled switch for every type the API returns, an unknown one by its name', async () => {
      const { http, el, settle } = await open('/me/settings/notifications');
      http.expectOne(SETTINGS).flush({
        enabled: {
          COMMENT_REPLY: true,
          SAVED_EVENT_CHANGED: true,
          SAVED_EVENT_REMINDER: true,
          FOLLOWED_ORGANIZER_NEW_EVENT: false,
          SOMETHING_NEW: true,
        },
      });
      await settle();
      const switches = [...el.querySelectorAll('button[role="switch"]')];

      expect(switches.map((s) => s.textContent?.trim())).toEqual([
        'Replies to my comments',
        'Changes to events I saved',
        'A reminder the day before an event I saved',
        'New events from organizers I follow',
        'SOMETHING_NEW',
      ]);
      expect(switches[3].getAttribute('aria-checked')).toBe('false');

      (switches[2] as HTMLButtonElement).click();
      const req = http.expectOne(SETTINGS);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({ enabled: { SAVED_EVENT_REMINDER: false } });
      req.flush({
        enabled: {
          COMMENT_REPLY: true,
          SAVED_EVENT_CHANGED: true,
          SAVED_EVENT_REMINDER: false,
          FOLLOWED_ORGANIZER_NEW_EVENT: false,
          SOMETHING_NEW: true,
        },
      });
      await settle();

      expect(el.querySelectorAll('button[role="switch"]')[2].getAttribute('aria-checked')).toBe(
        'false',
      );
      expect(el.querySelector('button[role="switch"]')?.getAttribute('aria-checked')).toBe('true');
    });

    it('keeps the switch as it was when saving fails', async () => {
      const { http, section, toggle, settle } = await openNotifications(true);
      toggle().click();
      http.expectOne(SETTINGS).flush(null, { status: 500, statusText: 'Server Error' });
      await settle();

      expect(toggle().getAttribute('aria-checked')).toBe('true');
      expect(section('Notifications').querySelector('[role="alert"]')?.textContent).toContain(
        "We couldn't save this change.",
      );
    });

    it('shows the error state when the settings cannot load, and tries again', async () => {
      const { harness, http, el, settle } = await open('/me/settings/notifications');
      http.expectOne(SETTINGS).flush(null, { status: 500, statusText: 'Server Error' });
      await settle();

      el.querySelector<HTMLButtonElement>('[role="alert"] button')!.click();
      harness.detectChanges();
      http.expectOne(SETTINGS).flush({ enabled: { COMMENT_REPLY: true } });
      await settle();
      expect(el.querySelector('button[role="switch"]')?.getAttribute('aria-checked')).toBe('true');
    });
  });

  describe('deletion', () => {
    const button = (el: HTMLElement, label: string) =>
      [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === label);

    it('explains what is removed and needs the password before asking to confirm', async () => {
      const { http, el, section, submit } = await open('/me/settings/account');
      expect(section('Delete account').textContent).toContain('saved events');
      expect(section('Delete account').textContent).toContain('Deleted user');
      await submit('Delete account');

      http.expectNone('/api/me');
      expect(el.querySelector('#delete-password-error')?.textContent).toContain(
        'Enter your current password.',
      );
      expect(button(el, 'Yes, delete my account')).toBeUndefined();
    });

    it('asks to confirm, deletes, signs the member out and opens the home page', async () => {
      const { http, el, session, type, submit, settle } = await open('/me/settings/account');
      type('#delete-password', 'old-password-123');
      await submit('Delete account');
      http.expectNone('/api/me');
      expect(button(el, 'Yes, delete my account')).toBeDefined();

      await submit('Delete account');
      const req = http.expectOne('/api/me');
      expect(req.request.method).toBe('DELETE');
      expect(req.request.body).toEqual({ currentPassword: 'old-password-123' });
      req.flush(null, { status: 204, statusText: 'No Content' });
      await settle();

      expect(session.loggedIn()).toBe(false);
      expect(session.currentUser()).toBeNull();
      expect(TestBed.inject(Router).url).toBe('/');
    });

    it('shows and hides the password', async () => {
      const { el, settle } = await open('/me/settings/account');
      const input = el.querySelector<HTMLInputElement>('#delete-password')!;
      input.parentElement!.querySelector('button')!.click();
      await settle();
      expect(input.type).toBe('text');
    });

    it('cancelling the confirmation sends nothing', async () => {
      const { harness, http, el, type, submit } = await open('/me/settings/account');
      type('#delete-password', 'old-password-123');
      await submit('Delete account');
      button(el, 'Cancel')!.click();
      harness.detectChanges();

      http.expectNone('/api/me');
      expect(button(el, 'Yes, delete my account')).toBeUndefined();
      expect(button(el, 'Delete account')).toBeDefined();
    });

    it('keeps the member signed in when the password is wrong', async () => {
      const { http, el, session, type, submit, settle } = await open('/me/settings/account');
      type('#delete-password', 'wrong-password');
      await submit('Delete account');
      await submit('Delete account');

      http.expectOne('/api/me').flush(WRONG_PASSWORD, { status: 401, statusText: 'Unauthorized' });
      await settle();

      http.expectNone('/api/auth/refresh');
      expect(session.loggedIn()).toBe(true);
      expect(el.querySelector('#delete-password-error')?.textContent).toContain(
        'Your current password is incorrect.',
      );
      expect(TestBed.inject(Router).url).toBe('/me/settings/account');
    });
  });
});

describe('account settings routes', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it.each([
    ['/me/settings', '/me/settings/profile'],
    ['/me/profile', '/me/settings/profile'],
    ['/me/account', '/me/settings/security'],
  ])('opens %s at %s', async (from, to) => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter(routes)],
    });
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(AuthSession).start('token').subscribe();
    http.expectOne('/api/auth/me').flush(USER);

    const harness = await RouterTestingHarness.create(from);
    http.expectOne('/api/cities').flush([]);
    // The profile section loads the tags members pick their interests from.
    http.match('/api/events/filter-options').forEach((req) => req.flush({ tags: [] }));
    http.expectOne('/api/me/notifications/unread-count').flush({ count: 0 });
    await harness.fixture.whenStable();

    expect(TestBed.inject(Router).url).toBe(to);
  });
});
