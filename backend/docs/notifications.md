# Notifications

A signed-in member gets an in-app notification when:

- someone else replies to their comment, official admin replies included (`COMMENT_REPLY`);
- an event they saved changes date, time or place, is cancelled, is no longer available,
  or is hidden by an admin (`SAVED_EVENT_CHANGED`);
- an event they saved starts tomorrow, Amsterdam time (`SAVED_EVENT_REMINDER`);
- an organizer they follow has a new event (`FOLLOWED_ORGANIZER_NEW_EVENT`).

Only members get them, never admins. There are no email or push notifications.

Interactive docs: `/api/docs` (OpenAPI at `/api/docs/openapi.yaml`).

| Endpoint | Purpose |
| --- | --- |
| `GET /api/me/notifications` | One page of the member's notifications, newest first. |
| `GET /api/me/notifications/unread-count` | `{"count": 3}`, for the header bell. |
| `POST /api/me/notifications/{notificationId}/read` | Mark one read. `204`. Marking it again changes nothing. |
| `POST /api/me/notifications/read-all` | Mark every notification read. `204`. |
| `GET /api/me/notification-settings` | The on/off switch of every type. |
| `PUT /api/me/notification-settings` | Change switches. Returns every switch. |

Every route is for members only: signed out is `401`, an admin token is `403`, the same
as other member actions. The list takes `page` (zero-based, default 0) and `size`
(1–20, default 20), the same as `/api/events`; anything else is `400`. Someone else's
or an unknown notification id is `404`, never `403`. An id that is not a UUID is `400`.

## Notification

```json
{
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1,
  "items": [
    {
      "id": "01933d0a-7c8e-7000-8000-000000000001",
      "type": "COMMENT_REPLY",
      "payload": {
        "eventId": "01933d0a-7c8e-7000-8000-000000000002",
        "commentId": "01933d0a-7c8e-7000-8000-000000000003",
        "replyId": "01933d0a-7c8e-7000-8000-000000000004",
        "official": false
      },
      "replierName": "Bram",
      "createdAt": "2030-06-01T10:00:00Z",
      "read": false
    }
  ]
}
```

`payload` depends on `type`; fields a type does not use are left out. Every payload has
`eventId`, the show id, so `/events/{eventId}` opens it. `replierName` is only for
`COMMENT_REPLY`: the replier's current display name, or `null` once they deleted their
account. It is `null` for the other types.

### `COMMENT_REPLY`

```json
{ "eventId": "…", "commentId": "…", "replyId": "…", "official": false }
```

`official` is `true` for an official admin reply.

### `SAVED_EVENT_CHANGED`

```json
{
  "eventId": "…",
  "title": "Late night jazz",
  "changes": ["DATE", "TIME"],
  "startsAt": "2030-06-02T20:00:00Z",
  "previousStartsAt": "2030-06-01T18:00:00Z"
}
```

`changes` lists one or more of:

| Change | Meaning |
| --- | --- |
| `DATE` | Start or end date changed. |
| `TIME` | Start or end time changed. |
| `PLACE` | Location type, venue name, address or city changed. Coordinates alone do not count. |
| `CANCELLED` | The event was cancelled. |
| `UNAVAILABLE` | The event is no longer published, for any other reason. |
| `HIDDEN` | An admin hid the event. |

`startsAt` is the start of the performance after the change. `previousStartsAt` is only
there with `DATE` or `TIME`. A `HIDDEN` payload has only `eventId`, `title` and `changes`.

### `SAVED_EVENT_REMINDER`

```json
{ "eventId": "…", "title": "Late night jazz", "startsAt": "2030-06-02T18:00:00Z" }
```

`startsAt` is the earliest performance of the show tomorrow.

### `FOLLOWED_ORGANIZER_NEW_EVENT`

```json
{
  "eventId": "…",
  "title": "Late night jazz",
  "startsAt": "2030-06-02T18:00:00Z",
  "organizerId": "…",
  "organizerName": "Paradiso"
}
```

`startsAt` is the first published performance. `organizerId` and `organizerName` name the
first organizer of the event that the member follows.

## When one is created

Every type:

- Members only; an admin who saved an event or follows an organizer gets nothing.
- A type that is off creates nothing. Turning it on again does not bring back missed ones.
- The same change never creates the same notification twice, also when a job runs again or
  the backend restarts: each catalog notification has a dedupe key, unique per member and type.

### `COMMENT_REPLY`

- Created in the same transaction as the reply, so a failed reply leaves none.
- Replying to your own comment creates nothing.
- A comment whose author deleted their account gets none.

### From the publication change log

Every 5 minutes (`CatalogNotificationService.processChanges`) the backend reads new rows of
`publication.change_log`, which the data app writes for every new revision of a published
performance. It reads them in log order, 500 at a time. The notifications of a batch and
the cursor (`app.notification_cursor`, the last `sequence` read) are saved in one
transaction, with the cursor row locked, so two backend instances never read the same batch.
The very first run sets the cursor to the end of the log and notifies nobody, so old changes
never notify.

A saved event is a show: saving any performance saves all of them, so every member who
saved one of its performances is told.

- `SAVED_EVENT_CHANGED`: the revision is compared with the previous revision of the same
  performance. Only the start and end date and time, the place and cancellation count;
  any other change in the payload notifies nobody. A performance that stops being
  published is `UNAVAILABLE`, or `CANCELLED` when it was cancelled; a later revision
  of an already unpublished performance is not news. One notification per member per
  revision of a performance (key `changed:{show}:{performance}:{revision}`). Performances that
  already started and hidden shows notify nobody. A performance's first revision is never
  a change.
- `FOLLOWED_ORGANIZER_NEW_EVENT`: the first time any performance of a show is in the log,
  members following one of its organizers (`locOrganizerId`) are told. A new date of a show
  that was already published is not a new event. Only when the performance is still
  published, has not started and the show is not hidden. One per member per show (key `new:{show}`).

### `SAVED_EVENT_CHANGED` for a hidden event

Created in the same transaction as the admin hide, for members who saved the show, only
when the show still has a published performance to come. Hiding a hidden show again
creates nothing (key `hidden:{show}:{hidden at}`); unhiding creates nothing.

### `SAVED_EVENT_REMINDER`

Every day at 10:00 Amsterdam time (`CatalogNotificationService.sendReminders`) for saved
shows with a published performance whose start date in Amsterdam is tomorrow. Not for hidden
shows. One per member per show per day (key `reminder:{show}:{date}`). A day the backend is
down at 10:00 sends no reminders.

## Settings

```json
{
  "enabled": {
    "COMMENT_REPLY": true,
    "SAVED_EVENT_CHANGED": true,
    "SAVED_EVENT_REMINDER": true,
    "FOLLOWED_ORGANIZER_NEW_EVENT": false
  }
}
```

Every type is on until the member turns it off. `PUT` takes the same shape and sets
only the types in the body. An empty or missing `enabled`, an unknown type or a value
that is not `true` or `false` is `400`. `PUT` answers `401` when the account of the
token no longer exists.

## Storage and retention

- `app.notification`: `id`, `user_id`, `type`, `payload` (jsonb), `created_at`,
  `read_at`, `dedupe_key`. Indexed on `(user_id, created_at DESC, id DESC)` for the list
  and on `user_id` where `read_at` is null for the unread count. `(user_id, type, dedupe_key)`
  is unique; `COMMENT_REPLY` has no key.
- `app.notification_cursor`: `name` (`change_log`) and `last_sequence`, how far the change
  log was read.
- `app.notification_setting`: primary key `(user_id, type)`, `enabled`. No row means on.
- Both are deleted with the account.
- Notifications older than 90 days, read or not, are deleted every night at 03:45
  Amsterdam time (`NotificationService.deleteOld`).

## Tests

`NotificationHttpTest` and `CatalogNotificationHttpTest` run against real PostgreSQL
(Testcontainers, Docker needed). `NotificationServiceTest` covers when a reply creates a
notification without Docker.

```bash
cd backend
./mvnw test -Dtest=NotificationHttpTest,CatalogNotificationHttpTest,NotificationServiceTest checkstyle:check
```
