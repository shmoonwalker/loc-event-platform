package nl.loc.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import nl.loc.backend.user.mail.AccountMailer;
import nl.loc.backend.user.model.UserAccount;
import nl.loc.backend.user.repository.UserAccountRepository;
import nl.loc.backend.user.service.AccessTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
// nothing listens on port 1, so the rate limiter fails open and never limits these tests
@TestPropertySource(properties = "spring.data.redis.url=redis://localhost:1")
class ProfileHttpTest {
    private static final List<String> INTERESTS = List.of("jazz", "techno", "running", "coding", "nature");

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserAccountRepository accounts;
    @Autowired
    private PasswordEncoder passwords;
    @Autowired
    private AccessTokenService accessTokens;
    @MockitoBean
    private AccountMailer mailer;

    private UserAccount member;

    @BeforeEach
    void createMember() {
        accounts.deleteAll();
        member = new UserAccount("anouk@example.com", "Anouk", passwords.encode("current-password"), Instant.now());
        member.markEmailVerified(Instant.now());
        member = accounts.save(member);
    }

    @Test
    void updateStoresTrimmedBioAndCanonicalInterests() throws Exception {
        updateProfile(Map.of("displayName", "Anouk", "bio", "  Jazz lover.  ",
                "interests", List.of("Jazz", "techno", "running", "coding", "nature")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").value("Jazz lover."))
                .andExpect(jsonPath("$.interests").value(is(INTERESTS)));

        UserAccount stored = accounts.findById(member.getId()).orElseThrow();
        assertThat(stored.getBio()).isEqualTo("Jazz lover.");
        assertThat(stored.getInterests()).isEqualTo(INTERESTS);
    }

    @Test
    void missingFieldsKeepTheBioAndInterestsAndEmptyValuesClearThem() throws Exception {
        updateProfile(Map.of("displayName", "Anouk", "bio", "Jazz lover.", "interests", INTERESTS))
                .andExpect(status().isOk());

        updateProfile(Map.of("displayName", "Anouk de Vries"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").value("Jazz lover."))
                .andExpect(jsonPath("$.interests").value(is(INTERESTS)));

        updateProfile(Map.of("displayName", "Anouk", "bio", "  ", "interests", List.of()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").doesNotExist())
                .andExpect(jsonPath("$.interests").isEmpty());
    }

    @Test
    void invalidBioOrInterestsAnswer400AndChangeNothing() throws Exception {
        updateProfile(Map.of("displayName", "Anouk", "bio", "Find me at example.com"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.bio").exists());
        updateProfile(Map.of("displayName", "Anouk", "bio", "a".repeat(301)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.bio").exists());
        updateProfile(Map.of("displayName", "Anouk", "interests", List.of("jazz", "techno")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.interests").exists());

        UserAccount stored = accounts.findById(member.getId()).orElseThrow();
        assertThat(stored.getBio()).isNull();
        assertThat(stored.getInterests()).isEmpty();
    }

    @Test
    void publicProfileShowsOnlyPublicFieldsToSignedOutVisitors() throws Exception {
        updateProfile(Map.of("displayName", "Anouk", "bio", "Jazz lover.", "interests", INTERESTS))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/users/{id}", member.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Anouk"))
                .andExpect(jsonPath("$.avatarUrl").value(member.getAvatarPreset().url()))
                .andExpect(jsonPath("$.memberSince").exists())
                .andExpect(jsonPath("$.bio").value("Jazz lover."))
                .andExpect(jsonPath("$.interests").value(is(INTERESTS)))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.email").doesNotExist());
    }

    @Test
    void deletedUnknownAndUnverifiedAccountsAnswer404() throws Exception {
        UUID deletedId = member.getId();
        accounts.delete(member);
        UserAccount unverified = accounts.save(new UserAccount("new@example.com", "New", "hash", Instant.now()));

        for (UUID id : List.of(deletedId, UUID.randomUUID(), unverified.getId())) {
            mockMvc.perform(get("/api/users/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("User not found."));
        }
        mockMvc.perform(get("/api/users/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void currentEmailIsRefusedAsTheNewEmail() throws Exception {
        mockMvc.perform(post("/api/me/email")
                        .header("Authorization", "Bearer " + accessTokens.issueAccessToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonMapper.shared().writeValueAsString(
                                Map.of("newEmail", "Anouk@Example.COM", "currentPassword", "current-password"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The new email is your current email."));
    }

    private ResultActions updateProfile(Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch("/api/me/profile")
                .header("Authorization", "Bearer " + accessTokens.issueAccessToken(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonMapper.shared().writeValueAsString(body)));
    }
}
