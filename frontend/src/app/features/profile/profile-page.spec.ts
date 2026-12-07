import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { PublicProfile } from '../../core/models';
import { ProfilePage } from './profile-page';

const PROFILE: PublicProfile = {
  displayName: 'Anouk',
  avatarUrl: '/avatars/sun.svg',
  memberSince: '2026-03-15T10:00:00Z',
  bio: 'Jazz on Sundays.',
  interests: ['jazz', 'live-music'],
};
const TAGS = [
  { value: 'jazz', label: 'Jazz' },
  { value: 'live-music', label: 'Live music' },
];

async function open(id = 'u1') {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([{ path: 'users/:id', component: ProfilePage }], withComponentInputBinding()),
    ],
  });
  const harness = await RouterTestingHarness.create(`/users/${id}`);
  const http = TestBed.inject(HttpTestingController);
  http.expectOne('/api/events/filter-options').flush({ tags: TAGS });
  return { harness, http, el: () => harness.routeNativeElement! };
}

describe('ProfilePage', () => {
  beforeEach(() => {
    // jsdom has no modal dialogs.
    HTMLDialogElement.prototype.showModal = function () {
      this.open = true;
    };
    HTMLDialogElement.prototype.close = function () {
      this.open = false;
    };
  });
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('shows the avatar, name, member since, bio and interests with their labels', async () => {
    const { harness, http, el } = await open();
    http.expectOne('/api/users/u1').flush(PROFILE);
    await harness.fixture.whenStable();

    expect(el().querySelector('h1')?.textContent).toContain('Anouk');
    expect(el().textContent).toContain('Member since March 2026');
    expect(el().textContent).toContain('Jazz on Sundays.');
    const chips = [...el().querySelectorAll('a.chip')].map((a) => a.textContent?.trim());
    expect(chips).toEqual(['#Jazz', '#Live music']);
    expect(el().querySelector('a.chip')?.getAttribute('href')).toContain('tag=jazz');
    expect(el().querySelector('img')?.getAttribute('src')).toBe('/avatars/sun.svg');
    expect(TestBed.inject(Title).getTitle()).toBe('Anouk – Loc');
  });

  it('leaves out the bio and interests when there are none', async () => {
    const { harness, http, el } = await open();
    http.expectOne('/api/users/u1').flush({ ...PROFILE, bio: null, interests: [] });
    await harness.fixture.whenStable();

    expect(el().textContent).not.toContain('Interests');
    expect(el().querySelector('a.chip')).toBeNull();
  });

  it('opens a larger view of the avatar in a dialog', async () => {
    const { harness, http, el } = await open();
    http.expectOne('/api/users/u1').flush(PROFILE);
    await harness.fixture.whenStable();
    const dialog = el().querySelector('dialog')!;
    expect(dialog.open).toBe(false);

    el().querySelector<HTMLButtonElement>('button[aria-haspopup="dialog"]')!.click();
    expect(dialog.open).toBe(true);
    expect(dialog.querySelector('img')?.getAttribute('alt')).toBe('Avatar of Anouk');

    [...dialog.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Close')!.click();
    expect(dialog.open).toBe(false);
  });

  it('says the user no longer exists on 404', async () => {
    const { harness, http, el } = await open();
    http
      .expectOne('/api/users/u1')
      .flush({ status: 404 }, { status: 404, statusText: 'Not Found' });
    await harness.fixture.whenStable();

    expect(el().querySelector('h1')?.textContent).toContain('This user no longer exists');
  });

  it('treats an id that is not a UUID (400) the same way', async () => {
    const { harness, http, el } = await open('nope');
    http
      .expectOne('/api/users/nope')
      .flush({ status: 400 }, { status: 400, statusText: 'Bad Request' });
    await harness.fixture.whenStable();

    expect(el().textContent).toContain('This user no longer exists');
  });

  it('offers a retry when the profile fails to load', async () => {
    const { harness, http, el } = await open();
    http.expectOne('/api/users/u1').error(new ProgressEvent('error'));
    await harness.fixture.whenStable();
    expect(el().textContent).toContain("We couldn't load this profile");

    [...el().querySelectorAll('button')].find((b) => b.textContent?.includes('Try again'))!.click();
    harness.detectChanges();
    http.expectOne('/api/users/u1').flush(PROFILE);
  });
});
