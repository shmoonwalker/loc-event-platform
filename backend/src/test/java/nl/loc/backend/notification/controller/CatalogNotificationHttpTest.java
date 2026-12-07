package nl.loc.backend.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import nl.loc.backend.notification.service.CatalogNotificationService;
import nl.loc.backend.user.model.UserAccount;
import nl.loc.backend.user.repository.UserAccountRepository;
import nl.loc.backend.user.service.AccessTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
// nothing listens on port 1, so the rate limiter fails open and never limits these tests
@TestPropertySource(properties = "spring.data.redis.url=redis://localhost:1")
@Sql(scripts = "/db/publication-discoverable-events.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class CatalogNotificationHttpTest {

    private static final ZoneId AMSTERDAM = ZoneId.of("Europe/Amsterdam");
    private static final UUID ORGANIZER = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OTHER_ORGANIZER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Instant NEXT_MONTH = Instant.now().plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.HOURS);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserAccountRepository userRepository;
    @Autowired
    private AccessTokenService accessTokenService;
    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private JsonMapper json;
    @Autowired
    private CatalogNotificationService service;

    private UserAccount admin;
    private UserAccount alice;
    private UserAccount bob;

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM app.hidden_event").update();
        // deleting users cascades to their notifications, settings, saves and follows
        userRepository.deleteAll();
        jdbc.sql("DELETE FROM publication.event_snapshot").update();
        jdbc.sql("DELETE FROM publication.change_log").update();
        admin = userRepository.save(new UserAccount("ada@example.com", "Ada", "hash", Instant.now()));
        jdbc.sql("UPDATE app.app_user SET role = 'ADMIN' WHERE id = :id").param("id", admin.getId()).update();
        alice = userRepository.save(new UserAccount("alice@example.com", "Alice", "hash", Instant.now()));
        bob = userRepository.save(new UserAccount("bob@example.com", "Bob", "hash", Instant.now()));
        cursorAtEnd();
    }

    @Test
    void firstRunStartsAtTheEndOfTheLogWithoutNotifyingHistory() {
        UUID show = UUID.randomUUID();
        UUID occurrence = UUID.randomUUID();
        publish(occurrence, show, 1, "UPSERT", event("Old news", NEXT_MONTH));
        save(alice, show);
        follow(bob, ORGANIZER);
        publish(occurrence, show, 2, "UPSERT", event("Old news", NEXT_MONTH.plus(Duration.ofDays(1))));
        jdbc.sql("DELETE FROM app.notification_cursor").update();

        service.processChanges();

        assertThat(notificationCount()).isZero();
        assertThat(cursor()).isEqualTo(maxSequence());

        publish(occurrence, show, 3, "UPSERT", event("Old news", NEXT_MONTH.plus(Duration.ofDays(2))));
        service.processChanges();

        assertThat(types(alice)).containsExactly("SAVED_EVENT_CHANGED");
    }

    @Test
    void dateAndTimeChangeNotifiesSaversOnceEvenWhenReprocessed() throws Exception {
        UUID show = UUID.randomUUID();
        UUID occurrence = UUID.randomUUID();
        publish(occurrence, show, 1, "UPSERT", event("Late night jazz", NEXT_MONTH));
        save(alice, show);
        save(admin, show);
        cursorAtEnd();
        Instant moved = NEXT_MONTH.plus(Duration.ofDays(1)).plus(Duration.ofHours(2));
        publish(occurrence, show, 2, "UPSERT", event("Late night jazz", moved));

        service.processChanges();
        service.processChanges();
        jdbc.sql("UPDATE app.notification_cursor SET last_sequence = 0").update();
        service.processChanges();

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].type").value("SAVED_EVENT_CHANGED"))
                .andExpect(jsonPath("$.items[0].payload.eventId").value(show.toString()))
                .andExpect(jsonPath("$.items[0].payload.title").value("Late night jazz"))
                .andExpect(jsonPath("$.items[0].payload.changes[0]").value("DATE"))
                .andExpect(jsonPath("$.items[0].payload.changes[1]").value("TIME"))
                .andExpect(jsonPath("$.items[0].payload.changes.length()").value(2))
                .andExpect(jsonPath("$.items[0].payload.startsAt").value(moved.toString()))
                .andExpect(jsonPath("$.items[0].payload.previousStartsAt").value(NEXT_MONTH.toString()))
                .andExpect(jsonPath("$.items[0].payload.commentId").doesNotExist())
                .andExpect(jsonPath("$.items[0].payload.official").doesNotExist())
                .andExpect(jsonPath("$.items[0].read").value(false));
        perform(get("/api/me/notifications"), token(bob)).andExpect(jsonPath("$.totalElements").value(0));
        assertThat(notificationCount()).isEqualTo(1);
    }

    @Test
    void changesOutsideDateTimePlaceAndCancellationNotifyNobody() {
        UUID show = UUID.randomUUID();
        UUID occurrence = UUID.randomUUID();
        Map<String, Object> before = event("Late night jazz", NEXT_MONTH);
        publish(occurrence, show, 1, "UPSERT", before);
        save(alice, show);
        cursorAtEnd();
        Map<String, Object> after = event("Late night jazz", NEXT_MONTH);
        after.put("description", "Now with a longer description");
        after.put("tagDetails", List.of(Map.of("tag", "jazz", "origin", "SOURCE")));
        after.put("state", "ONGOING");
        location(after).put("latitude", 52.37);

        publish(occurrence, show, 2, "UPSERT", after);
        service.processChanges();

        assertThat(notificationCount()).isZero();
    }

    @Test
    void placeChangeCancellationAndWithdrawalNameWhatChanged() {
        UUID moved = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        UUID withdrawn = UUID.randomUUID();
        UUID movedOccurrence = UUID.randomUUID();
        UUID cancelledOccurrence = UUID.randomUUID();
        UUID withdrawnOccurrence = UUID.randomUUID();
        publish(movedOccurrence, moved, 1, "UPSERT", event("Moved", NEXT_MONTH));
        publish(cancelledOccurrence, cancelled, 1, "UPSERT", event("Cancelled", NEXT_MONTH));
        publish(withdrawnOccurrence, withdrawn, 1, "UPSERT", event("Withdrawn", NEXT_MONTH));
        save(alice, moved);
        save(alice, cancelled);
        save(alice, withdrawn);
        cursorAtEnd();
        Map<String, Object> newVenue = event("Moved", NEXT_MONTH);
        location(newVenue).put("venue_name", "Melkweg");
        Map<String, Object> called = event("Cancelled", NEXT_MONTH);
        called.put("lifecycle", "CANCELLED");
        called.put("state", "CANCELLED");
        Map<String, Object> gone = event("Withdrawn", NEXT_MONTH);
        gone.put("state", "UNAVAILABLE");

        publish(movedOccurrence, moved, 2, "UPSERT", newVenue);
        publish(cancelledOccurrence, cancelled, 2, "WITHDRAW", called);
        publish(withdrawnOccurrence, withdrawn, 2, "WITHDRAW", gone);
        // a later withdrawal of an already withdrawn performance is not news
        publish(withdrawnOccurrence, withdrawn, 3, "WITHDRAW", gone);
        service.processChanges();

        assertThat(changes(alice, moved)).isEqualTo("[\"PLACE\"]");
        assertThat(changes(alice, cancelled)).isEqualTo("[\"CANCELLED\"]");
        assertThat(changes(alice, withdrawn)).isEqualTo("[\"UNAVAILABLE\"]");
        assertThat(notificationCount()).isEqualTo(3);
    }

    @Test
    void pastAndHiddenEventsNotifyNobody() {
        UUID past = UUID.randomUUID();
        UUID hidden = UUID.randomUUID();
        UUID pastOccurrence = UUID.randomUUID();
        UUID hiddenOccurrence = UUID.randomUUID();
        Instant yesterday = Instant.now().minus(Duration.ofDays(1));
        publish(pastOccurrence, past, 1, "UPSERT", event("Over", yesterday));
        publish(hiddenOccurrence, hidden, 1, "UPSERT", event("Hidden", NEXT_MONTH));
        save(alice, past);
        save(alice, hidden);
        hide(hidden);
        cursorAtEnd();

        publish(pastOccurrence, past, 2, "WITHDRAW", event("Over", yesterday));
        publish(hiddenOccurrence, hidden, 2, "UPSERT", event("Hidden", NEXT_MONTH.plus(Duration.ofDays(1))));
        service.processChanges();

        assertThat(notificationCount()).isZero();
    }

    @Test
    void newShowNotifiesFollowersOncePerShow() throws Exception {
        follow(bob, ORGANIZER);
        follow(bob, OTHER_ORGANIZER);
        follow(admin, ORGANIZER);
        UUID show = UUID.randomUUID();
        publish(UUID.randomUUID(), show, 1, "UPSERT", event("Brand new", NEXT_MONTH));
        publish(UUID.randomUUID(), show, 1, "UPSERT", event("Brand new", NEXT_MONTH.plus(Duration.ofDays(7))));

        service.processChanges();
        jdbc.sql("UPDATE app.notification_cursor SET last_sequence = 0").update();
        service.processChanges();

        perform(get("/api/me/notifications"), token(bob))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].type").value("FOLLOWED_ORGANIZER_NEW_EVENT"))
                .andExpect(jsonPath("$.items[0].payload.eventId").value(show.toString()))
                .andExpect(jsonPath("$.items[0].payload.title").value("Brand new"))
                .andExpect(jsonPath("$.items[0].payload.startsAt").value(NEXT_MONTH.toString()))
                .andExpect(jsonPath("$.items[0].payload.organizerId").value(ORGANIZER.toString()))
                .andExpect(jsonPath("$.items[0].payload.organizerName").value("Paradiso"))
                .andExpect(jsonPath("$.items[0].payload.changes").doesNotExist());
        perform(get("/api/me/notifications"), token(alice)).andExpect(jsonPath("$.totalElements").value(0));
        assertThat(notificationCount()).isEqualTo(1);
    }

    @Test
    void newDateOfAKnownShowAndUnpublishedOrPastShowsNotifyNobody() {
        UUID known = UUID.randomUUID();
        publish(UUID.randomUUID(), known, 1, "UPSERT", event("Known", NEXT_MONTH));
        follow(bob, ORGANIZER);
        cursorAtEnd();

        publish(UUID.randomUUID(), known, 1, "UPSERT", event("Known", NEXT_MONTH.plus(Duration.ofDays(7))));
        UUID withdrawnSoon = UUID.randomUUID();
        UUID occurrence = UUID.randomUUID();
        publish(occurrence, withdrawnSoon, 1, "UPSERT", event("Pulled", NEXT_MONTH));
        publish(occurrence, withdrawnSoon, 2, "WITHDRAW", event("Pulled", NEXT_MONTH));
        publish(UUID.randomUUID(), UUID.randomUUID(), 1, "UPSERT", event("Over", Instant.now().minus(Duration.ofHours(1))));
        service.processChanges();

        assertThat(notificationCount()).isZero();
    }

    @Test
    void typesTurnedOffCreateNothing() throws Exception {
        UUID saved = UUID.randomUUID();
        UUID occurrence = UUID.randomUUID();
        publish(occurrence, saved, 1, "UPSERT", event("Saved", NEXT_MONTH));
        save(alice, saved);
        follow(bob, ORGANIZER);
        cursorAtEnd();
        settings(alice, "{\"enabled\": {\"SAVED_EVENT_CHANGED\": false}}");
        settings(bob, "{\"enabled\": {\"FOLLOWED_ORGANIZER_NEW_EVENT\": false}}");

        publish(occurrence, saved, 2, "UPSERT", event("Saved", NEXT_MONTH.plus(Duration.ofDays(1))));
        publish(UUID.randomUUID(), UUID.randomUUID(), 1, "UPSERT", event("New", NEXT_MONTH));
        service.processChanges();

        assertThat(notificationCount()).isZero();
        perform(get("/api/me/notification-settings"), token(alice))
                .andExpect(jsonPath("$.enabled.SAVED_EVENT_CHANGED").value(false))
                .andExpect(jsonPath("$.enabled.SAVED_EVENT_REMINDER").value(true))
                .andExpect(jsonPath("$.enabled.FOLLOWED_ORGANIZER_NEW_EVENT").value(true))
                .andExpect(jsonPath("$.enabled.COMMENT_REPLY").value(true));
    }

    @Test
    void adminHideNotifiesSaversOncePerHide() throws Exception {
        UUID show = UUID.randomUUID();
        publish(UUID.randomUUID(), show, 1, "UPSERT", event("Secret concert", NEXT_MONTH));
        save(alice, show);
        save(admin, show);

        perform(hideRequest(show), adminToken()).andExpect(status().isNoContent());
        perform(hideRequest(show), adminToken()).andExpect(status().isNoContent());

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].type").value("SAVED_EVENT_CHANGED"))
                .andExpect(jsonPath("$.items[0].payload.eventId").value(show.toString()))
                .andExpect(jsonPath("$.items[0].payload.title").value("Secret concert"))
                .andExpect(jsonPath("$.items[0].payload.changes[0]").value("HIDDEN"))
                .andExpect(jsonPath("$.items[0].payload.startsAt").doesNotExist());

        perform(delete("/api/admin/events/{id}/hide", show), adminToken()).andExpect(status().isNoContent());
        assertThat(notificationCount()).isEqualTo(1);
    }

    @Test
    void reminderOnlyForSavedShowsStartingTomorrowAndOnlyOnce() throws Exception {
        LocalDate tomorrow = LocalDate.now(AMSTERDAM).plusDays(1);
        Instant tomorrowEvening = ZonedDateTime.of(tomorrow.atTime(20, 0), AMSTERDAM).toInstant();
        Instant tomorrowLate = ZonedDateTime.of(tomorrow.atTime(22, 30), AMSTERDAM).toInstant();
        Instant dayAfter = ZonedDateTime.of(tomorrow.plusDays(1).atTime(0, 30), AMSTERDAM).toInstant();
        UUID soon = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        UUID hidden = UUID.randomUUID();
        publish(UUID.randomUUID(), soon, 1, "UPSERT", event("Tomorrow", tomorrowLate));
        publish(UUID.randomUUID(), soon, 1, "UPSERT", event("Tomorrow", tomorrowEvening));
        publish(UUID.randomUUID(), later, 1, "UPSERT", event("Later", dayAfter));
        publish(UUID.randomUUID(), hidden, 1, "UPSERT", event("Hidden", tomorrowEvening));
        for (UUID show : List.of(soon, later, hidden)) {
            save(alice, show);
            save(admin, show);
        }
        save(bob, soon);
        hide(hidden);
        settings(bob, "{\"enabled\": {\"SAVED_EVENT_REMINDER\": false}}");

        service.sendReminders();
        service.sendReminders();

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].type").value("SAVED_EVENT_REMINDER"))
                .andExpect(jsonPath("$.items[0].payload.eventId").value(soon.toString()))
                .andExpect(jsonPath("$.items[0].payload.title").value("Tomorrow"))
                .andExpect(jsonPath("$.items[0].payload.startsAt").value(tomorrowEvening.toString()));
        assertThat(notificationCount()).isEqualTo(1);
    }

    private Map<String, Object> event(String title, Instant startsAt) {
        ZonedDateTime local = startsAt.atZone(AMSTERDAM);
        Map<String, Object> schedule = new HashMap<>();
        schedule.put("starts_at", startsAt.toString());
        schedule.put("local_start_date", local.toLocalDate().toString());
        schedule.put("local_start_time", local.toLocalTime().toString());
        schedule.put("timezone", "Europe/Amsterdam");
        Map<String, Object> location = new HashMap<>();
        location.put("type", "PHYSICAL");
        location.put("venue_name", "Paradiso");
        location.put("city", "Amsterdam");
        location.put("latitude", 52.36);
        Map<String, Object> event = new HashMap<>();
        event.put("title", title);
        event.put("lifecycle", "SCHEDULED");
        event.put("state", "UPCOMING");
        event.put("schedule", schedule);
        event.put("location", location);
        event.put("organizers", List.of(Map.of("locOrganizerId", ORGANIZER.toString(), "name", "Paradiso"),
                Map.of("locOrganizerId", OTHER_ORGANIZER.toString(), "name", "Mojo")));
        event.put("validUntil", "2999-01-01T00:00:00Z");
        return event;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> location(Map<String, Object> event) {
        return (Map<String, Object>) event.get("location");
    }

    /** Writes a snapshot and its change log row the way the data app does: same revision, event inside an envelope. */
    private void publish(UUID occurrence, UUID show, long revision, String operation, Map<String, Object> event) {
        Map<String, Object> payload = new HashMap<>(event);
        payload.put("locGroupId", show.toString());
        String body = json.writeValueAsString(payload);
        jdbc.sql("""
                INSERT INTO publication.event_snapshot (
                    loc_occurrence_id, loc_event_id, loc_group_id, revision, discoverable, state, payload,
                    first_published_at, updated_at
                ) VALUES (:occurrence, :show, :show, :revision, :discoverable, 'UPCOMING', CAST(:payload AS jsonb),
                          now(), now())
                ON CONFLICT (loc_occurrence_id) DO UPDATE SET revision = excluded.revision,
                    discoverable = excluded.discoverable, payload = excluded.payload, updated_at = now()
                """)
                .param("occurrence", occurrence)
                .param("show", show)
                .param("revision", revision)
                .param("discoverable", "UPSERT".equals(operation))
                .param("payload", body)
                .update();
        jdbc.sql("""
                INSERT INTO publication.change_log (loc_occurrence_id, revision, operation, payload, created_at)
                VALUES (:occurrence, :revision, :operation,
                        jsonb_build_object('schemaVersion', 1, 'operation', :operation, 'event', CAST(:payload AS jsonb)),
                        now())
                """)
                .param("occurrence", occurrence)
                .param("revision", revision)
                .param("operation", operation)
                .param("payload", body)
                .update();
    }

    private void cursorAtEnd() {
        jdbc.sql("""
                INSERT INTO app.notification_cursor (name, last_sequence)
                SELECT 'change_log', coalesce(max(sequence), 0) FROM publication.change_log
                ON CONFLICT (name) DO UPDATE SET last_sequence = excluded.last_sequence
                """).update();
    }

    private long cursor() {
        return jdbc.sql("SELECT last_sequence FROM app.notification_cursor WHERE name = 'change_log'")
                .query(Long.class).single();
    }

    private long maxSequence() {
        return jdbc.sql("SELECT max(sequence) FROM publication.change_log").query(Long.class).single();
    }

    private void save(UserAccount user, UUID show) {
        jdbc.sql("INSERT INTO app.saved_event (user_id, event_id) VALUES (:userId, :show)")
                .param("userId", user.getId())
                .param("show", show)
                .update();
    }

    private void follow(UserAccount user, UUID organizer) {
        jdbc.sql("INSERT INTO app.followed_organizer (user_id, organizer_id) VALUES (:userId, :organizer)")
                .param("userId", user.getId())
                .param("organizer", organizer)
                .update();
    }

    private void hide(UUID show) {
        jdbc.sql("INSERT INTO app.hidden_event (event_id, hidden_by, reason) VALUES (:show, NULL, 'Spam')")
                .param("show", show)
                .update();
    }

    private void settings(UserAccount user, String body) throws Exception {
        perform(put("/api/me/notification-settings").contentType(MediaType.APPLICATION_JSON).content(body), token(user))
                .andExpect(status().isOk());
    }

    private List<String> types(UserAccount user) {
        return jdbc.sql("SELECT type FROM app.notification WHERE user_id = :userId")
                .param("userId", user.getId())
                .query(String.class)
                .list();
    }

    private String changes(UserAccount user, UUID show) {
        return jdbc.sql("""
                SELECT payload->>'changes' FROM app.notification
                WHERE user_id = :userId AND payload->>'eventId' = :show
                """)
                .param("userId", user.getId())
                .param("show", show.toString())
                .query(String.class)
                .single();
    }

    private long notificationCount() {
        return jdbc.sql("SELECT count(*) FROM app.notification").query(Long.class).single();
    }

    private String token(UserAccount user) {
        return accessTokenService.issueAccessToken(user);
    }

    private String adminToken() {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(admin.getId().toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofMinutes(5)))
                .claim("roles", List.of("ADMIN"))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static MockHttpServletRequestBuilder hideRequest(UUID show) {
        return post("/api/admin/events/{id}/hide", show)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Spam\"}");
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
