import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { authGuard } from './auth-guard';
import { authInterceptor } from './auth-interceptor';
import { AuthSession } from './auth-session';

@Component({ template: '' })
class PageStub {}

const NEW_TOKEN = { accessToken: 'new-token', tokenType: 'Bearer', expiresIn: 900 };

function setup(token: string | null) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideRouter([
        { path: 'events', component: PageStub },
        { path: 'me', component: PageStub, canActivate: [authGuard] },
      ]),
    ],
  });
  const session = TestBed.inject(AuthSession);
  if (token) session.start(token);
  const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  return {
    session,
    navigate,
    client: TestBed.inject(HttpClient),
    http: TestBed.inject(HttpTestingController),
  };
}

// navigateByUrl is mocked in setup; the original opens a real page for the route guards to be checked.
const openPage = (url: string) => Router.prototype.navigateByUrl.call(TestBed.inject(Router), url);

describe('authInterceptor', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('sends no Authorization header while signed out', () => {
    const { client, http } = setup(null);
    client.get('/api/events').subscribe();

    expect(http.expectOne('/api/events').request.headers.has('Authorization')).toBe(false);
  });

  it('adds the access token to our own API calls', () => {
    const { client, http } = setup('access-token');
    client.get('/api/auth/me').subscribe();

    expect(http.expectOne('/api/auth/me').request.headers.get('Authorization')).toBe(
      'Bearer access-token',
    );
  });

  it('never sends the token to another site', () => {
    const { client, http } = setup('access-token');
    client.get('https://example.com/api/data').subscribe();

    expect(
      http.expectOne('https://example.com/api/data').request.headers.has('Authorization'),
    ).toBe(false);
  });

  it('sends no token to refresh, so an expired one cannot make the refresh fail', () => {
    const { session, http } = setup('expired-token');
    session.refresh().subscribe();

    const req = http.expectOne('/api/auth/refresh');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush(NEW_TOKEN);
    http
      .expectOne('/api/auth/me')
      .flush({ id: 'member-id', email: 'shadi@example.com', displayName: 'Shadi', role: 'USER' });
  });

  it('renews an expired token and retries the call without showing the login page', () => {
    const { client, http, navigate } = setup('expired-token');
    let body: unknown;
    client.get('/api/auth/me').subscribe((b) => (body = b));

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(NEW_TOKEN);
    http
      .expectOne('/api/auth/me')
      .flush({ id: 'member-id', email: 'shadi@example.com', displayName: 'Shadi', role: 'USER' });
    const retry = http.expectOne('/api/auth/me');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer new-token');
    retry.flush({ displayName: 'Shadi' });

    expect(body).toEqual({ displayName: 'Shadi' });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('parallel 401s share one refresh', () => {
    const { client, http } = setup('expired-token');
    client.get('/api/auth/me').subscribe();
    client.get('/api/events').subscribe();

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/events').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(NEW_TOKEN);
    http
      .expectOne('/api/auth/me')
      .flush({ id: 'member-id', email: 'shadi@example.com', displayName: 'Shadi', role: 'USER' });
    http.expectOne('/api/auth/me').flush({});
    http.expectOne('/api/events').flush({});
  });

  it('a failed refresh on a page that needs an account ends the session and sends the visitor to login and back', async () => {
    const { client, http, navigate, session } = setup('expired-token');
    await openPage('/me');
    let status: number | undefined;
    client.get('/api/auth/me').subscribe({ error: (err) => (status = err.status) });

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(null, { status: 400, statusText: 'Bad Request' });

    expect(session.loggedIn()).toBe(false);
    expect(String(navigate.mock.calls[0][0])).toBe('/login?returnUrl=%2Fme');
    expect(status).toBe(401);
  });

  it('a failed refresh on a public page ends the session and retries the call as a guest', async () => {
    const { client, http, navigate, session } = setup('expired-token');
    await openPage('/events');
    let body: unknown;
    client.get('/api/events').subscribe((b) => (body = b));

    http.expectOne('/api/events').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(null, { status: 400, statusText: 'Bad Request' });
    const retry = http.expectOne('/api/events');
    expect(retry.request.headers.has('Authorization')).toBe(false);
    retry.flush([]);

    expect(body).toEqual([]);
    expect(session.loggedIn()).toBe(false);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not refresh again when the guest retry is refused too', async () => {
    const { client, http, navigate } = setup('expired-token');
    await openPage('/events');
    let status: number | undefined;
    client.get('/api/events').subscribe({ error: (err) => (status = err.status) });

    http.expectOne('/api/events').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(null, { status: 400, statusText: 'Bad Request' });
    http.expectOne('/api/events').flush(null, { status: 401, statusText: 'Unauthorized' });

    http.expectNone('/api/auth/refresh');
    expect(status).toBe(401);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('refreshes only once: a second 401 goes back to the caller', () => {
    const { client, http, navigate } = setup('expired-token');
    let status: number | undefined;
    client.get('/api/auth/me').subscribe({ error: (err) => (status = err.status) });

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(NEW_TOKEN);
    http
      .expectOne('/api/auth/me')
      .flush({ id: 'member-id', email: 'shadi@example.com', displayName: 'Shadi', role: 'USER' });
    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(status).toBe(401);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not refresh on a 401 from a call without a token, like a wrong password', () => {
    const { client, http } = setup(null);
    let status: number | undefined;
    client.post('/api/auth/login', {}).subscribe({ error: (err) => (status = err.status) });

    http.expectOne('/api/auth/login').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(status).toBe(401);
  });

  it('sends no token to the password reset calls, so an expired one cannot make them fail', () => {
    const { client, http } = setup('expired-token');
    client.post('/api/auth/forgot-password', {}).subscribe();
    client.post('/api/auth/reset-password', {}).subscribe();

    expect(http.expectOne('/api/auth/forgot-password').request.headers.has('Authorization')).toBe(
      false,
    );
    expect(http.expectOne('/api/auth/reset-password').request.headers.has('Authorization')).toBe(
      false,
    );
  });

  it('does not refresh when a signed-in call is refused for a wrong current password', () => {
    const { client, http, navigate } = setup('access-token');
    let status: number | undefined;
    client.post('/api/me/password', {}).subscribe({ error: (err) => (status = err.status) });

    http
      .expectOne('/api/me/password')
      .flush({ title: 'Invalid credentials' }, { status: 401, statusText: 'Unauthorized' });

    http.expectNone('/api/auth/refresh');
    expect(status).toBe(401);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('passes other errors through without a refresh', () => {
    const { client, http } = setup('access-token');
    let status: number | undefined;
    client.get('/api/events').subscribe({ error: (err) => (status = err.status) });

    http.expectOne('/api/events').flush(null, { status: 500, statusText: 'Server Error' });

    expect(status).toBe(500);
  });

  it('does not refresh recursively when the account lookup rejects a freshly issued token', () => {
    const { session, http } = setup(null);
    let status: number | undefined;
    session.refresh().subscribe({ error: (err) => (status = err.status) });
    http.expectOne('/api/auth/refresh').flush(NEW_TOKEN);
    const me = http.expectOne('/api/auth/me');
    expect(me.request.headers.get('Authorization')).toBe('Bearer new-token');
    me.flush(null, { status: 401, statusText: 'Unauthorized' });

    http.expectNone('/api/auth/refresh');
    expect(status).toBe(401);
    expect(session.currentUser()).toBeNull();
    expect(session.loggedIn()).toBe(false);
  });
});
