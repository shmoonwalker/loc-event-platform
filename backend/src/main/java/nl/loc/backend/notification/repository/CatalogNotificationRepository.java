package nl.loc.backend.notification.repository;

import static nl.loc.backend.event.repository.PublicEventRepository.NOT_HIDDEN;
import static nl.loc.backend.event.repository.PublicEventRepository.STARTS;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import nl.loc.backend.notification.model.NotificationType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads {@code publication.change_log} after a cursor and bulk-inserts catalog notifications.
 * Inserts skip admins, members who turned the type off and anything already created with the same dedupe key.
 */
@Repository
public class CatalogNotificationRepository {

    private static final String CURSOR = "change_log";
    // members only, and only those who did not turn :type off
    private static final String RECIPIENT = """
            u.role = 'USER'
              AND NOT EXISTS (SELECT 1 FROM app.notification_setting ns
                              WHERE ns.user_id = u.id AND ns.type = :type AND NOT ns.enabled)""";
    // members who saved any performance of :showId
    private static final String SAVED_SHOW = """
            EXISTS (SELECT 1 FROM app.saved_event se
                    JOIN publication.event_snapshot g ON g.loc_event_id = se.event_id
                    WHERE se.user_id = u.id AND g.loc_group_id = :showId)""";

    private final JdbcClient jdbc;

    public CatalogNotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One change-log row with what the notifications need. Events are the {@code event} object of the payload. */
    public record Change(long sequence, UUID occurrenceId, long revision, String operation, String event,
                         String previousOperation, String previousEvent, UUID showId, boolean hidden,
                         boolean firstOfShow, String current, boolean available) {
    }

    public record Reminder(UUID showId, String title, Instant startsAt) {
    }

    /** Locks the cursor until the transaction ends, so two instances never read the same rows. */
    public Optional<Long> lockCursor() {
        return jdbc.sql("SELECT last_sequence FROM app.notification_cursor WHERE name = :name FOR UPDATE")
                .param("name", CURSOR)
                .query(Long.class)
                .optional();
    }

    /** Starts at the end of the log, so history from before the first run notifies nobody. */
    public void startCursorAtEnd() {
        jdbc.sql("""
                INSERT INTO app.notification_cursor (name, last_sequence)
                SELECT :name, coalesce(max(sequence), 0) FROM publication.change_log
                ON CONFLICT (name) DO NOTHING
                """)
                .param("name", CURSOR)
                .update();
    }

    public void moveCursor(long sequence) {
        jdbc.sql("UPDATE app.notification_cursor SET last_sequence = :sequence WHERE name = :name")
                .param("sequence", sequence)
                .param("name", CURSOR)
                .update();
    }

    /**
     * Rows after the cursor in log order, each with the previous revision of its occurrence, its show and whether
     * the show has no earlier row in the log. The show comes from the current snapshot of the occurrence, which
     * also covers rows written before payloads carried {@code locGroupId}.
     */
    public List<Change> changesAfter(long sequence, int limit) {
        return jdbc.sql("""
                SELECT c.sequence, c.loc_occurrence_id, c.revision, c.operation,
                       (c.payload->'event')::text AS event,
                       p.operation AS previous_operation, (p.payload->'event')::text AS previous_event,
                       s.loc_group_id,
                       EXISTS (SELECT 1 FROM app.hidden_event h WHERE h.event_id = s.loc_group_id) AS hidden,
                       NOT EXISTS (SELECT 1 FROM publication.change_log e
                                   JOIN publication.event_snapshot es ON es.loc_occurrence_id = e.loc_occurrence_id
                                   WHERE es.loc_group_id = s.loc_group_id AND e.sequence < c.sequence) AS first_of_show,
                       s.payload::text AS current,
                       coalesce(s.discoverable AND (s.payload->>'validUntil')::timestamptz > CURRENT_TIMESTAMP, false)
                           AS available
                FROM publication.change_log c
                LEFT JOIN publication.change_log p
                       ON p.loc_occurrence_id = c.loc_occurrence_id AND p.revision = c.revision - 1
                LEFT JOIN publication.event_snapshot s ON s.loc_occurrence_id = c.loc_occurrence_id
                WHERE c.sequence > :sequence
                ORDER BY c.sequence
                LIMIT :limit
                """)
                .param("sequence", sequence)
                .param("limit", limit)
                .query((rs, row) -> new Change(
                        rs.getLong("sequence"),
                        rs.getObject("loc_occurrence_id", UUID.class),
                        rs.getLong("revision"),
                        rs.getString("operation"),
                        rs.getString("event"),
                        rs.getString("previous_operation"),
                        rs.getString("previous_event"),
                        rs.getObject("loc_group_id", UUID.class),
                        rs.getBoolean("hidden"),
                        rs.getBoolean("first_of_show"),
                        rs.getString("current"),
                        rs.getBoolean("available")))
                .list();
    }

    /** One notification per member who saved the show. */
    public int notifySavers(UUID showId, NotificationType type, String payload, String dedupeKey, Instant now) {
        return jdbc.sql("""
                INSERT INTO app.notification (user_id, type, payload, dedupe_key, created_at)
                SELECT u.id, :type, CAST(:payload AS jsonb), :dedupeKey, :now
                FROM app.app_user u
                WHERE %s AND %s
                ON CONFLICT (user_id, type, dedupe_key) DO NOTHING
                """.formatted(SAVED_SHOW, RECIPIENT))
                .param("showId", showId)
                .param("type", type.name())
                .param("payload", payload)
                .param("dedupeKey", dedupeKey)
                .param("now", utc(now))
                .update();
    }

    /**
     * One notification per member following any of the organizers, naming the first of them the member follows.
     * {@code organizers} is the {@code organizers} array of the payload, matched on {@code locOrganizerId}.
     */
    public int notifyFollowers(String organizers, String payload, String dedupeKey, Instant now) {
        return jdbc.sql("""
                INSERT INTO app.notification (user_id, type, payload, dedupe_key, created_at)
                SELECT DISTINCT ON (u.id) u.id, :type,
                       CAST(:payload AS jsonb) || jsonb_build_object('organizerId', o.org->>'locOrganizerId',
                                                                     'organizerName', nullif(trim(o.org->>'name'), '')),
                       :dedupeKey, :now
                FROM jsonb_array_elements(CAST(:organizers AS jsonb)) WITH ORDINALITY AS o(org, position)
                JOIN app.followed_organizer f ON f.organizer_id::text = o.org->>'locOrganizerId'
                JOIN app.app_user u ON u.id = f.user_id
                WHERE %s
                ORDER BY u.id, o.position
                ON CONFLICT (user_id, type, dedupe_key) DO NOTHING
                """.formatted(RECIPIENT))
                .param("organizers", organizers)
                .param("type", NotificationType.FOLLOWED_ORGANIZER_NEW_EVENT.name())
                .param("payload", payload)
                .param("dedupeKey", dedupeKey)
                .param("now", utc(now))
                .update();
    }

    /**
     * Tells members who saved the show that an admin hid it, once per hide: hiding a hidden show keeps the first
     * row, so its {@code hidden_at} keeps the key the same. Nothing when the show has no performance still to start.
     */
    public int notifySaversOfHide(UUID showId, Instant now) {
        return jdbc.sql("""
                INSERT INTO app.notification (user_id, type, payload, dedupe_key, created_at)
                SELECT u.id, :type,
                       jsonb_build_object('eventId', h.event_id, 'title', t.title, 'changes', jsonb_build_array('HIDDEN')),
                       'hidden:' || h.event_id || ':' || (extract(epoch FROM h.hidden_at) * 1000000)::bigint, :now
                FROM app.hidden_event h
                CROSS JOIN LATERAL (SELECT s.payload->>'title' AS title FROM publication.event_snapshot s
                                    WHERE s.loc_group_id = h.event_id
                                    ORDER BY s.updated_at DESC LIMIT 1) t
                CROSS JOIN app.app_user u
                WHERE h.event_id = :showId
                  AND EXISTS (SELECT 1 FROM publication.discoverable_events s
                              WHERE s.loc_group_id = h.event_id AND %s > :now)
                  AND %s AND %s
                ON CONFLICT (user_id, type, dedupe_key) DO NOTHING
                """.formatted(STARTS, SAVED_SHOW, RECIPIENT))
                .param("showId", showId)
                .param("type", NotificationType.SAVED_EVENT_CHANGED.name())
                .param("now", utc(now))
                .update();
    }

    /** Saved, visible shows with a performance starting on {@code date} in Amsterdam; the earliest one per show. */
    public List<Reminder> savedShowsStartingOn(LocalDate date) {
        return jdbc.sql("""
                SELECT DISTINCT ON (s.loc_group_id) s.loc_group_id, s.payload->>'title' AS title, %1$s AS start_at
                FROM publication.discoverable_events s
                WHERE (%1$s AT TIME ZONE 'Europe/Amsterdam')::date = :date
                  AND %2$s
                  AND EXISTS (SELECT 1 FROM app.saved_event se
                              JOIN publication.event_snapshot g ON g.loc_event_id = se.event_id
                              WHERE g.loc_group_id = s.loc_group_id)
                ORDER BY s.loc_group_id, start_at
                """.formatted(STARTS, NOT_HIDDEN))
                .param("date", date)
                .query((rs, row) -> new Reminder(
                        rs.getObject("loc_group_id", UUID.class),
                        rs.getString("title"),
                        rs.getObject("start_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
