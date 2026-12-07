# Notifications

A signed-in member gets an in-app notification when someone else replies to their
comment, official admin replies included. There are no email notifications.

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
        "replierName": "Bram",
        "official": false
      },
      "createdAt": "2030-06-01T10:00:00Z",
      "read": false
    }
  ]
}
```

`type` is `COMMENT_REPLY`. `eventId` is the show id, so `/events/{eventId}` opens it.
`replierName` is the display name at the time of the reply and does not follow later
changes. `official` is `true` for an official admin reply.

## When one is created

- Created in the same transaction as the reply, so a failed reply leaves none.
- Replying to your own comment creates nothing.
- A comment whose author deleted their account gets none.
- A type that is off creates nothing. Turning it on again does not bring back missed ones.

## Settings

```json
{ "enabled": { "COMMENT_REPLY": true } }
```

Every type is on until the member turns it off. `PUT` takes the same shape and sets
only the types in the body. An empty or missing `enabled`, an unknown type or a value
that is not `true` or `false` is `400`. `PUT` answers `401` when the account of the
token no longer exists.

## Storage and retention

- `app.notification`: `id`, `user_id`, `type`, `payload` (jsonb), `created_at`,
  `read_at`. Indexed on `(user_id, created_at DESC, id DESC)` for the list and on
  `user_id` where `read_at` is null for the unread count.
- `app.notification_setting`: primary key `(user_id, type)`, `enabled`. No row means on.
- Both are deleted with the account.
- Notifications older than 90 days, read or not, are deleted every night at 03:45
  Amsterdam time (`NotificationService.deleteOld`).

## Tests

`NotificationHttpTest` runs against real PostgreSQL (Testcontainers, Docker needed).
`NotificationServiceTest` covers when a reply creates a notification without Docker.

```bash
cd backend
./mvnw test -Dtest=NotificationHttpTest,NotificationServiceTest checkstyle:check
```
