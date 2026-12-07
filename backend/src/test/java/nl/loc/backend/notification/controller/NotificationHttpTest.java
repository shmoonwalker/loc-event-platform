package nl.loc.backend.notification.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import nl.loc.backend.notification.service.NotificationService;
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

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
// nothing listens on port 1, so the rate limiter fails open and never limits these tests
@TestPropertySource(properties = "spring.data.redis.url=redis://localhost:1")
@Sql(scripts = "/db/publication-discoverable-events.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class NotificationHttpTest {

    private static final UUID SHOW_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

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
    private NotificationService notificationService;

    private UserAccount admin;
    private UserAccount alice;
    private UserAccount bob;

    @BeforeEach
    void setUp() {
        jdbc.sql("DELETE FROM app.comment").update();
        // deleting users cascades to their notifications and settings
        userRepository.deleteAll();
        jdbc.sql("DELETE FROM publication.event_snapshot").update();
        admin = userRepository.save(new UserAccount("ada@example.com", "Ada", "hash", Instant.now()));
        alice = userRepository.save(new UserAccount("alice@example.com", "Alice", "hash", Instant.now()));
        bob = userRepository.save(new UserAccount("bob@example.com", "Bob", "hash", Instant.now()));
        publish();
    }

    @Test
    void replyCreatesOneNotificationForTheCommentAuthor() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        UUID reply = reply(bob, comment, "Yes, behind the venue");

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items[0].id").isNotEmpty())
                .andExpect(jsonPath("$.items[0].type").value("COMMENT_REPLY"))
                .andExpect(jsonPath("$.items[0].payload.eventId").value(SHOW_ID.toString()))
                .andExpect(jsonPath("$.items[0].payload.commentId").value(comment.toString()))
                .andExpect(jsonPath("$.items[0].payload.replyId").value(reply.toString()))
                .andExpect(jsonPath("$.items[0].replierName").value("Bob"))
                .andExpect(jsonPath("$.items[0].payload.official").value(false))
                .andExpect(jsonPath("$.items[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.items[0].read").value(false));
        assertThat(notificationCount()).isEqualTo(1);
        unreadCount(alice).andExpect(jsonPath("$.count").value(1));
        unreadCount(bob).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void officialAdminReplyNotifiesTheAuthorAsOfficial() throws Exception {
        UUID comment = comment(alice, "Is there parking?");

        perform(json(post("/api/admin/comments/{id}/official-replies", comment), "{\"body\": \"Yes\"}"),
                adminToken()).andExpect(status().isCreated());

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].replierName").value("Ada"))
                .andExpect(jsonPath("$.items[0].payload.official").value(true));
    }

    @Test
    void replierNameFollowsTheAccountAndIsGoneOnceItIsDeleted() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes, behind the venue");
        jdbc.sql("UPDATE app.app_user SET display_name = 'Bobby' WHERE id = :id").param("id", bob.getId()).update();

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.items[0].replierName").value("Bobby"));

        userRepository.delete(bob);

        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].replierName").value(nullValue()));
    }

    @Test
    void replyingToYourOwnCommentCreatesNothing() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(alice, comment, "Never mind, found it");

        assertThat(notificationCount()).isZero();
    }

    @Test
    void replyToACommentWhoseAuthorDeletedTheirAccountCreatesNothing() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        userRepository.delete(alice);

        reply(bob, comment, "Yes");

        assertThat(notificationCount()).isZero();
    }

    @Test
    void listIsNewestFirstAndPaged() throws Exception {
        UUID first = comment(alice, "First");
        UUID second = comment(alice, "Second");
        reply(bob, first, "Reply one");
        UUID latest = reply(bob, second, "Reply two");

        perform(get("/api/me/notifications").param("size", "1"), token(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].payload.replyId").value(latest.toString()));
        perform(get("/api/me/notifications").param("page", "1").param("size", "1"), token(alice))
                .andExpect(jsonPath("$.items[0].payload.commentId").value(first.toString()));
    }

    @Test
    void listRejectsInvalidPaging() throws Exception {
        perform(get("/api/me/notifications").param("page", "-1"), token(alice)).andExpect(status().isBadRequest());
        perform(get("/api/me/notifications").param("size", "0"), token(alice)).andExpect(status().isBadRequest());
        perform(get("/api/me/notifications").param("size", "21"), token(alice)).andExpect(status().isBadRequest());
    }

    @Test
    void markReadMarksOneAndLowersTheUnreadCount() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes");
        reply(bob, comment, "And it is free");
        UUID id = notificationIds(alice).get(0);

        perform(post("/api/me/notifications/{id}/read", id), token(alice)).andExpect(status().isNoContent());
        perform(post("/api/me/notifications/{id}/read", id), token(alice)).andExpect(status().isNoContent());

        unreadCount(alice).andExpect(jsonPath("$.count").value(1));
        perform(get("/api/me/notifications"), token(alice))
                .andExpect(jsonPath("$.items[0].read").value(true))
                .andExpect(jsonPath("$.items[1].read").value(false));
    }

    @Test
    void markAllReadClearsTheUnreadCount() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes");
        reply(bob, comment, "And it is free");
        UUID bobsComment = comment(bob, "Doors at eight?");
        reply(alice, bobsComment, "Yes");

        perform(post("/api/me/notifications/read-all"), token(alice)).andExpect(status().isNoContent());

        unreadCount(alice).andExpect(jsonPath("$.count").value(0));
        unreadCount(bob).andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void aMemberOnlySeesTheirOwnNotifications() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes");
        UUID alicesNotification = notificationIds(alice).get(0);

        perform(get("/api/me/notifications"), token(bob)).andExpect(jsonPath("$.totalElements").value(0));
        perform(post("/api/me/notifications/{id}/read", alicesNotification), token(bob))
                .andExpect(status().isNotFound());
        perform(post("/api/me/notifications/read-all"), token(bob)).andExpect(status().isNoContent());

        unreadCount(alice).andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void markingAnUnknownOrMalformedIdAnswersNotFoundOrBadRequest() throws Exception {
        perform(post("/api/me/notifications/{id}/read", UUID.randomUUID()), token(alice))
                .andExpect(status().isNotFound());
        perform(post("/api/me/notifications/not-a-uuid/read"), token(alice)).andExpect(status().isBadRequest());
    }

    @Test
    void settingsAreAllOnByDefault() throws Exception {
        perform(get("/api/me/notification-settings"), token(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled.COMMENT_REPLY").value(true));
    }

    @Test
    void turningRepliesOffStopsNewReplyNotifications() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes");

        updateSettings(alice, "{\"enabled\": {\"COMMENT_REPLY\": false}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled.COMMENT_REPLY").value(false));
        reply(bob, comment, "And it is free");

        perform(get("/api/me/notification-settings"), token(alice))
                .andExpect(jsonPath("$.enabled.COMMENT_REPLY").value(false));
        perform(get("/api/me/notifications"), token(alice)).andExpect(jsonPath("$.totalElements").value(1));

        updateSettings(alice, "{\"enabled\": {\"COMMENT_REPLY\": true}}").andExpect(status().isOk());
        reply(bob, comment, "Bring cash");

        perform(get("/api/me/notifications"), token(alice)).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void invalidSettingsAnswerBadRequest() throws Exception {
        updateSettings(alice, "{}").andExpect(status().isBadRequest());
        updateSettings(alice, "{\"enabled\": {}}").andExpect(status().isBadRequest());
        updateSettings(alice, "{\"enabled\": {\"COMMENT_REPLY\": null}}").andExpect(status().isBadRequest());
        updateSettings(alice, "{\"enabled\": {\"NOT_A_TYPE\": true}}").andExpect(status().isBadRequest());
    }

    @Test
    void changingSettingsAfterTheAccountWasDeletedAnswersUnauthorized() throws Exception {
        String token = token(alice);
        userRepository.delete(alice);

        perform(json(put("/api/me/notification-settings"), "{\"enabled\": {\"COMMENT_REPLY\": false}}"), token)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void signedOutCallsAnswerUnauthorized() throws Exception {
        mockMvc.perform(get("/api/me/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/notifications/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/me/notifications/{id}/read", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/me/notifications/read-all")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/notification-settings")).andExpect(status().isUnauthorized());
        mockMvc.perform(json(put("/api/me/notification-settings"), "{\"enabled\": {\"COMMENT_REPLY\": false}}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminTokensAreForbidden() throws Exception {
        perform(get("/api/me/notifications"), adminToken()).andExpect(status().isForbidden());
        perform(get("/api/me/notifications/unread-count"), adminToken()).andExpect(status().isForbidden());
        perform(post("/api/me/notifications/{id}/read", UUID.randomUUID()), adminToken())
                .andExpect(status().isForbidden());
        perform(post("/api/me/notifications/read-all"), adminToken()).andExpect(status().isForbidden());
        perform(get("/api/me/notification-settings"), adminToken()).andExpect(status().isForbidden());
        perform(json(put("/api/me/notification-settings"), "{\"enabled\": {\"COMMENT_REPLY\": false}}"),
                adminToken()).andExpect(status().isForbidden());
    }

    @Test
    void deletingTheAccountRemovesItsNotificationsAndSettings() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Yes");
        updateSettings(alice, "{\"enabled\": {\"COMMENT_REPLY\": false}}").andExpect(status().isOk());

        userRepository.delete(alice);

        assertThat(notificationCount()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM app.notification_setting").query(Long.class).single()).isZero();
    }

    @Test
    void cleanupDeletesNotificationsOlderThanNinetyDays() throws Exception {
        UUID comment = comment(alice, "Is there parking?");
        reply(bob, comment, "Old");
        reply(bob, comment, "Recent");
        List<UUID> ids = notificationIds(alice);
        UUID recent = ids.get(0);
        UUID old = ids.get(1);
        age(old, Duration.ofDays(91));
        age(recent, Duration.ofDays(89));

        notificationService.deleteOld();

        assertThat(notificationIds(alice)).containsExactly(recent);
    }

    private UUID comment(UserAccount user, String body) throws Exception {
        return id(perform(json(post("/api/events/{id}/comments", SHOW_ID), "{\"body\": \"" + body + "\"}"),
                token(user)).andExpect(status().isCreated()));
    }

    private UUID reply(UserAccount user, UUID commentId, String body) throws Exception {
        return id(perform(json(post("/api/comments/{id}/replies", commentId), "{\"body\": \"" + body + "\"}"),
                token(user)).andExpect(status().isCreated()));
    }

    private ResultActions unreadCount(UserAccount user) throws Exception {
        return perform(get("/api/me/notifications/unread-count"), token(user)).andExpect(status().isOk());
    }

    private ResultActions updateSettings(UserAccount user, String body) throws Exception {
        return perform(json(put("/api/me/notification-settings"), body), token(user));
    }

    private List<UUID> notificationIds(UserAccount user) {
        return jdbc.sql("SELECT id FROM app.notification WHERE user_id = :userId ORDER BY created_at DESC, id DESC")
                .param("userId", user.getId())
                .query(UUID.class)
                .list();
    }

    private void age(UUID notificationId, Duration age) {
        jdbc.sql("UPDATE app.notification SET created_at = :createdAt WHERE id = :id")
                .param("createdAt", OffsetDateTime.now(ZoneOffset.UTC).minus(age))
                .param("id", notificationId)
                .update();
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

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static UUID id(ResultActions result) throws Exception {
        return UUID.fromString(JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    private void publish() {
        jdbc.sql("""
                INSERT INTO publication.event_snapshot (
                    loc_occurrence_id, loc_event_id, loc_group_id, revision, discoverable, state, payload,
                    first_published_at, updated_at
                ) VALUES (
                    :occurrenceId, :showId, :showId, 1, true, 'UPCOMING',
                    CAST('{"title": "Late night jazz", "location": {"type": "ONLINE"},
                           "schedule": {"starts_at": "2998-01-01T20:00:00Z"},
                           "validUntil": "2999-01-01T00:00:00Z"}' AS jsonb), now(), now()
                )
                """)
                .param("occurrenceId", UUID.randomUUID())
                .param("showId", SHOW_ID)
                .update();
    }
}
