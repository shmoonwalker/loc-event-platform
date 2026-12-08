# Frontend

This Angular application is Loc's user interface. It has these pages:

| Route                        | Page                                                                                                                                            |
| ---------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `/`                          | Home: highlight rails (tonight, this weekend, near you, online) and a searchable, filterable event list                                         |
| `/events/:id`                | Event detail: description, location, organizers, every upcoming date, per-date weather, photos and comments                                     |
| `/organizers/:id`            | Organizer profile, their upcoming events and the photos of all their events                                                                     |
| `/users/:id`                 | A member's public profile: avatar (click for a larger view), display name, member since, bio and interests                                      |
| `/register`                  | Create an account with name, email and password, then "check your email"                                                                        |
| `/verify-email`              | Opened from the verification or email-change email; verifies the account (or its new address) or offers a new link                              |
| `/login`                     | Log in with email and password, or resend verification for an unverified account                                                                |
| `/forgot-password`           | Ask for a password reset link; always shows the same "check your email", whether or not the email has an account                                |
| `/reset-password`            | Opened from the reset email; choose a new password, which signs out every session, or request a new link when this one is invalid or expired    |
| `/me`                        | Signed in: the dashboard with saved events and followed organizers                                                                              |
| `/me/notifications`          | Signed in: the member's notifications, newest first, with mark read and mark all read                                                           |
| `/me/settings/profile`       | Signed in: change the name, bio and interests, pick a preset avatar, or upload a picture (cropped and zoomed in a round preview), and remove it |
| `/me/settings/security`      | Signed in: change the email (the current one is shown) or the password                                                                          |
| `/me/settings/notifications` | Signed in: turn each notification type on or off                                                                                                |
| `/me/settings/account`       | Signed in: delete the account                                                                                                                   |
| `/holding`                   | Holding page from the earlier version of the site                                                                                               |

The list's filters are picked from menus: date (a preset or your own date range), time
of day (morning, afternoon, evening or late night), one city, and any number of
categories and tags. Filters live in the URL query string, so every filtered view is a
shareable link. The list shows one card per event; the event page lists all of its
dates. The frontend talks only to the backend API, described in the [Discovery API](../backend/docs/discovery.md).

From `frontend/`, install dependencies with `npm ci`. Use `npm start` for the
development server at `http://localhost:4200/` (it proxies `/api` to the backend on
`localhost:8081`, see `proxy.conf.json`), `npm run build` to build, `npm test` to run
the unit tests and `npm run lint` to lint. There is no end-to-end test runner configured.

Styling uses Tailwind CSS v4. The design tokens (light and dark) are CSS variables in
`src/styles.css`.

### Current user and roles

`AuthSession.start(accessToken)` loads `/api/auth/me`; sign-in callers subscribe before
opening the app. `refresh()` uses the same path on startup and after an expired token.
When that refresh fails the session is over: on a public page the call is retried without
a token, so the page loads as a guest and the header shows the signed-out state; on a
page that needs an account (`needsAccount()`) the visitor goes to `/login`, which returns
them to that page after signing in.
The header reads `currentUser` for the avatar, display name and role, and logout clears
both the token and account. Neither is persisted in browser storage. The profile settings
hand each account the profile API returns to `AuthSession.update()`, so the header
shows a new name or avatar without a reload. Preset avatars are served from
`public/avatars/`; uploaded pictures come from the image bucket's own domain.

Use `isAdmin()` for admin-only actions and `adminGuard` for admin routes. The backend
still authorizes every request. Visitors see sign-up and login in the header; members
see a notifications bell and their avatar, admins only their avatar. The avatar opens a
small menu with their name and role, Account settings, My profile and Dashboard (`/me`)
for members, and Log out; Escape or a click outside closes it. The admin account does not act as a member: it gets no save heart, follow
button, comment or reply form, or Edit and Delete links on comments.
Logging out keeps the visitor on a public page and opens the home page from a page
that needs an account (`needsAccount()` checks the route's guards). Google sign-in
must use this same session path on return.

### Admin panel

`/admin` is the admin panel, open only to admins (`adminGuard`); admins reach it from
the Admin link in the avatar menu, which members do not see. It has its own layout
instead of the member header and footer: a plum sidebar with an Admin badge, the
section links and Back to site, and a top bar with the theme switch. On small screens
the sidebar becomes a top bar whose Sections button opens the links. Its colours are
the `--admin-*` tokens in `src/styles.css`, and its buttons and fields use the
`admin-*` classes there. The start page is an overview with a card per section and the
number of items waiting there; sections are listed in `features/admin/admin-sections.ts`.
An unknown page under `/admin` opens the overview.

- **Reports** (`/admin/reports`) lists open reports, one row per event, comment or photo,
  newest activity first, with the number of reports and their reasons. Event rows link
  to the event by title; comment rows show the comment, its author and the event it is
  on; photo rows name the photo and the event. Dismiss closes all of an item's open
  reports without changing it. Hide event asks for a reason, takes the event out of
  every public list and page, and closes its reports. Remove photo deletes that photo.
- **Event photos** (`/admin/photos`) lists photos members uploaded, pending first.
  Approve makes a photo public; reject keeps it hidden. The approved list can remove
  a photo. The overview counts the photos still waiting. The picture URLs are the ones
  the API returns.
- **Hidden events** (`/admin/hidden-events`) lists hidden events, most recent first, with
  its title, who hid it, when and why, and Unhide.
- **Feedback** (`/admin/feedback`) lists website feedback, open items first and then the
  newest, one page at a time, with the date, whether a member or a visitor sent it, and
  the contact email. Mark handled closes an item. The overview counts the open items on
  the first page and shows `20+` when that whole page is open.

The endpoints are in the [admin moderation API](../backend/docs/admin-moderation.md).

### Feedback

`/feedback` is linked from the header, next to the theme switch, and open to everyone. Visitors can leave an email
to be answered on; a member's feedback is linked to their account, so they are not asked
for one. After sending, the page says thanks and offers to send more. Field errors show
under their fields, and the rate limit shows with its wait time. The endpoint is in
[Website feedback](../backend/docs/feedback.md).

### Event page

The event page opens with the title, categories, date (a date picker when there are several),
place, the save heart and Report, next to the event image; on phones the image comes first.
Under it, the description and tags sit in the main column with the photos and comments, and
the weather, map and organizers are cards in a side column. On phones the side cards come
after the description. Each organizer has a Follow button; a member's button starts in the
state their followed organizers list gives.

### Comments

The event page lists comments newest first, each with its replies, one page at a time.
Anyone can read them. Signed-in members write comments, reply to top-level comments,
and edit or delete their own (the admin account only reads them); deleting asks to confirm first. Visitors get a link to log
in instead of the form. A deleted comment that still has replies shows as "Comment
deleted", authors of deleted accounts show as the API names them, and official replies
carry an "Official" badge. A member author's name and avatar link to their public profile;
deleted users and official replies have no link. API errors, such as text that is too long or posting too
often, show under the form. Members can report the event (next to the save button) or
someone else's comment: a dialog asks for one of the fixed reasons and optional text,
then says thanks. Errors, such as reporting too often, show in the dialog. Visitors and
admins do not see Report. An admin sees Official reply instead of Reply, which posts a
reply with the "Official" badge, and Remove on every comment and reply instead of
Delete. Remove asks for a reason, which only admins see, and takes the comment away
for everyone; the admin endpoints are in [Admin comments](../backend/docs/admin-comments.md). The endpoints are in the [Member API](../backend/docs/member.md).

### Photos

The event page has a Photos section under the description, for every event including online
ones. It shows approved photos of this event and of every other event of its organizers, newest
first. A photo of another event names that event and links to it, under the picture and in the
larger view. The first six show; "See all photos" expands the grid and "Show fewer photos"
collapses it again. The grid loads 20 photos at a time; when there are more, "Load more photos"
in the expanded grid adds the next 20. Clicking a photo opens it larger, at the URL the API
returns. When there are none, one small line says so. A signed-in member can add a picture to
this event, see their own photos of it (waiting for approval, or not approved) and delete them,
and report a photo that isn't theirs. The admin account does not add or report photos.

The organizer page shows the same album after the upcoming events, with the approved photos of
all the organizer's events, each named and linked to its event. Photos are added from an event
page, so there is no upload here; a signed-in member can report a photo. Without photos, one line
says there are no photos from this organizer's events yet.

### Account settings

`/me/settings` is one page with the sections Profile, Sign-in & security, Notifications
and Account listed on the left (above the section on small screens); each section has its
own URL.
`/me/profile` and `/me/account` redirect to it. The email form shows the current address
and refuses it as the new one. A picked avatar picture is drawn on a canvas inside a
circle: drag it (or use the arrow keys) and zoom to choose the part to keep. Only that
square, 512 × 512 pixels, is uploaded, in the picked file's format. Clicking the avatar
opens a larger view in a dialog.

The About you form edits the bio and interests shown on the public profile. The bio is
optional, up to 300 characters and without links. Interests are picked from the event
tags, with the labels the tag filter uses: none, or 5 to 8. The form shows how many are
picked and keeps Save disabled in between. The API's field errors show under the bio and
the interests.

Changing the password, changing the email and deleting the account each ask for the
current password. A wrong one is shown under that field; the interceptor does not
refresh the session for it, because the API answers it with `401` like an expired token.
Deleting the account ends the session in the UI and opens the home page.

### Public profile

`/users/:id` is open to everyone. It shows the member's avatar, display name, the month
they joined, their bio and their interests. Each interest links to the event list
filtered by that tag. An empty bio or interest list is left out. Clicking the avatar
opens a larger view in a dialog. A deleted or unknown account shows "This user no longer
exists". The endpoint is in the [Member API](../backend/docs/member.md).

### Notifications

A member gets a notification when someone else replies to their comment, when an event
they saved moves, gets a new location, is cancelled or is hidden, the day before an event
they saved starts, and when an organizer they follow adds an event. The bell in the
header links to `/me/notifications` and shows the unread count ("9+" above nine; none at
zero); its label says the count. `UnreadNotifications` keeps that count for the header and
the page: it loads when a member account starts, every minute while the tab is visible,
when the tab becomes visible again, and right after marking notifications read. Nothing
is asked while the tab is hidden, signed out or for the admin account.

The page lists notifications newest first, one page at a time. Unread ones carry a "New"
label and a Mark as read button; Mark all as read appears while anything is unread.
Each type has its own text, for example "Bram replied to your comment", "Jazz Night moved
to Sat, 10 Oct 2026, 20:30 (was Fri, 9 Oct 2026, 20:00)", "Jazz Night has a new location",
"Jazz Night was cancelled", "Jazz Night is no longer available", "Jazz Night starts
tomorrow at 20:30" and "Paradiso has a new event: Jazz Night"; times are Amsterdam time.
A type the page does not know shows "New notification".
Opening a notification marks it read and opens its event page; a reply opens at the reply
(comments and replies have `comment-{id}` element ids, scrolled to once the comments
load). A reply on a later comments page, or one that was removed, just opens the event. An
event that no longer exists still opens, and its page says so. The Notifications section
of the account settings has one switch per type the API returns ("Replies to my
comments", "Changes to events I saved", "A reminder the day before an event I saved",
"New events from organizers I follow"; a type without a label shows its name); a click
saves it at once and says "Saved." or that it failed. The endpoints are in
[Notifications](../backend/docs/notifications.md).

### Saved events

Unsaving an event on the dashboard removes its card at once and says "Removed"; the
count goes down with it. An event that is no longer available still opens from the saved
list; its page says "This event is no longer available." and shows no weather.

### Deployment

The production image serves the built app with nginx and forwards `/api/` to the backend.
Set the `BACKEND_URL` environment variable on the frontend service to the backend's
address. It defaults to `http://backend:8080`, the backend's alias in `docker-compose.prod.yml`. Without a reachable backend every
API call answers `502`. See `nginx.conf.template` and `Dockerfile`.

The frontend never talks to PostgreSQL or the data application directly; see the
[system architecture](../docs/architecture/system-architecture.md).
