package nl.loc.backend.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import nl.loc.backend.notification.model.NotificationPayload;
import nl.loc.backend.notification.model.NotificationType;
import nl.loc.backend.notification.repository.CatalogNotificationRepository;
import nl.loc.backend.notification.repository.CatalogNotificationRepository.Change;
import nl.loc.backend.notification.repository.CatalogNotificationRepository.Reminder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Notifications from catalog changes: saved shows that changed or start tomorrow, and new shows of followed organizers. */
@Service
@Slf4j
public class CatalogNotificationService {

    static final int BATCH_SIZE = 500;
    private static final ZoneId AMSTERDAM = ZoneId.of("Europe/Amsterdam");
    private static final List<String> DATE_FIELDS = List.of("local_start_date", "local_end_date");
    private static final List<String> TIME_FIELDS = List.of("local_start_time", "local_end_time");
    // coordinates are left out: geocoding corrections move the pin, not the venue
    private static final List<String> PLACE_FIELDS = List.of("type", "venue_name", "address", "city");

    private final CatalogNotificationRepository repository;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final Clock clock;

    public CatalogNotificationService(CatalogNotificationRepository repository, TransactionTemplate transaction,
                                      JsonMapper json, Clock clock) {
        this.repository = repository;
        this.transaction = transaction;
        this.json = json;
        this.clock = clock;
    }

    /** Reads the change log in batches; each batch and its cursor move commit together. */
    @Scheduled(cron = "0 */5 * * * *", zone = "Europe/Amsterdam")
    public void processChanges() {
        int processed = 0;
        int batch;
        do {
            batch = Objects.requireNonNull(transaction.execute(status -> processBatch()));
            processed += batch;
        } while (batch == BATCH_SIZE);
        if (processed > 0) {
            log.info("Read {} change log rows for notifications", processed);
        }
    }

    private int processBatch() {
        Optional<Long> cursor = repository.lockCursor();
        if (cursor.isEmpty()) {
            repository.startCursorAtEnd();
            return 0;
        }
        List<Change> changes = repository.changesAfter(cursor.get(), BATCH_SIZE);
        Instant now = clock.instant();
        for (Change change : changes) {
            if (change.showId() != null && !change.hidden()) {
                notifySaversOfChange(change, now);
                notifyFollowersOfNewShow(change, now);
            }
        }
        if (!changes.isEmpty()) {
            repository.moveCursor(changes.getLast().sequence());
        }
        return changes.size();
    }

    private void notifySaversOfChange(Change change, Instant now) {
        if (change.previousEvent() == null) {
            return;
        }
        JsonNode event = json.readTree(change.event());
        JsonNode previous = json.readTree(change.previousEvent());
        Instant startsAt = startsAt(event);
        if (startsAt == null || !startsAt.isAfter(now)) {
            return;
        }
        List<String> changes = changes(change.operation(), event, change.previousOperation(), previous);
        if (changes.isEmpty()) {
            return;
        }
        boolean moved = changes.contains("DATE") || changes.contains("TIME");
        NotificationPayload payload = new NotificationPayload(change.showId(), null, null, null,
                text(event, "title"), changes, startsAt, moved ? startsAt(previous) : null, null, null);
        repository.notifySavers(change.showId(), NotificationType.SAVED_EVENT_CHANGED, json.writeValueAsString(payload),
                "changed:%s:%s:%d".formatted(change.showId(), change.occurrenceId(), change.revision()), now);
    }

    /** Only date, time, place and cancellation count; every other payload field may change without notice. */
    private static List<String> changes(String operation, JsonNode event, String previousOperation, JsonNode previous) {
        List<String> changes = new ArrayList<>();
        if (differs(event.path("schedule"), previous.path("schedule"), DATE_FIELDS)) {
            changes.add("DATE");
        }
        if (differs(event.path("schedule"), previous.path("schedule"), TIME_FIELDS)) {
            changes.add("TIME");
        }
        if (differs(event.path("location"), previous.path("location"), PLACE_FIELDS)) {
            changes.add("PLACE");
        }
        boolean cancelled = cancelled(event);
        if (cancelled && !cancelled(previous)) {
            changes.add("CANCELLED");
        } else if (!cancelled && "WITHDRAW".equals(operation) && "UPSERT".equals(previousOperation)) {
            changes.add("UNAVAILABLE");
        }
        return changes;
    }

    private void notifyFollowersOfNewShow(Change change, Instant now) {
        if (!"UPSERT".equals(change.operation()) || !change.firstOfShow() || !change.available()) {
            return;
        }
        JsonNode current = json.readTree(change.current());
        Instant startsAt = startsAt(current);
        if (startsAt == null || !startsAt.isAfter(now) || current.path("organizers").isEmpty()) {
            return;
        }
        NotificationPayload payload = new NotificationPayload(change.showId(), null, null, null,
                text(current, "title"), null, startsAt, null, null, null);
        repository.notifyFollowers(current.path("organizers").toString(), json.writeValueAsString(payload),
                "new:" + change.showId(), now);
    }

    /** Runs in the caller's transaction, so a failed hide leaves no notification. */
    public void eventHidden(UUID showId) {
        repository.notifySaversOfHide(showId, clock.instant());
    }

    @Scheduled(cron = "0 0 10 * * *", zone = "Europe/Amsterdam")
    public void sendReminders() {
        Instant now = clock.instant();
        LocalDate tomorrow = LocalDate.ofInstant(now, AMSTERDAM).plusDays(1);
        int created = 0;
        for (Reminder reminder : repository.savedShowsStartingOn(tomorrow)) {
            NotificationPayload payload = new NotificationPayload(reminder.showId(), null, null, null,
                    reminder.title(), null, reminder.startsAt(), null, null, null);
            created += repository.notifySavers(reminder.showId(), NotificationType.SAVED_EVENT_REMINDER,
                    json.writeValueAsString(payload), "reminder:%s:%s".formatted(reminder.showId(), tomorrow), now);
        }
        log.info("Created {} reminders for saved events on {}", created, tomorrow);
    }

    private static boolean differs(JsonNode current, JsonNode previous, List<String> fields) {
        return fields.stream().anyMatch(field -> !current.path(field).equals(previous.path(field)));
    }

    private static boolean cancelled(JsonNode event) {
        return "CANCELLED".equals(text(event, "lifecycle")) || "CANCELLED".equals(text(event, "state"));
    }

    private static Instant startsAt(JsonNode event) {
        String start = text(event.path("schedule"), "starts_at");
        return start == null ? null : OffsetDateTime.parse(start).toInstant();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.asString() : null;
    }
}
