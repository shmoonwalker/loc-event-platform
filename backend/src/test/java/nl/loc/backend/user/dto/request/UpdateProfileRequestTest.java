package nl.loc.backend.user.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UpdateProfileRequestTest {
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final List<String> FIVE = List.of("jazz", "techno", "running", "coding", "nature");

    @ParameterizedTest
    @ValueSource(strings = {"", "Jazz lover, always up for a city walk.", "Coffee at 9.30 and e.g. a museum."})
    void acceptsPlainBios(String bio) {
        assertThat(invalidFields(bio, null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"see https://example.com", "HTTP://EXAMPLE.COM", "visit www.example",
            "find me at example.com", "mail.anouk.nl rocks"})
    void refusesBiosWithLinks(String bio) {
        assertThat(invalidFields(bio, null)).containsExactly("bio");
    }

    @Test
    void refusesBiosLongerThan300Characters() {
        assertThat(invalidFields("a".repeat(300), null)).isEmpty();
        assertThat(invalidFields("a".repeat(301), null)).containsExactly("bio");
    }

    @Test
    void acceptsNoInterestsOrFiveToEightKnownTags() {
        assertThat(invalidFields(null, List.of())).isEmpty();
        assertThat(invalidFields(null, FIVE)).isEmpty();
        assertThat(invalidFields(null, List.of("jazz", "techno", "running", "coding", "nature", "pop", "rock",
                "hip-hop"))).isEmpty();
    }

    @Test
    void refusesTooFewTooManyUnknownOrRepeatedInterests() {
        assertThat(invalidFields(null, FIVE.subList(0, 4))).containsExactly("interests");
        assertThat(invalidFields(null, List.of("jazz", "techno", "running", "coding", "nature", "pop", "rock",
                "hip-hop", "free"))).containsExactly("interests");
        assertThat(invalidFields(null, List.of("jazz", "techno", "running", "coding", "knitting")))
                .containsExactly("interests");
        assertThat(invalidFields(null, List.of("jazz", "JAZZ", "running", "coding", "nature")))
                .containsExactly("interests");
    }

    private static List<String> invalidFields(String bio, List<String> interests) {
        Set<ConstraintViolation<UpdateProfileRequest>> violations =
                VALIDATOR.validate(new UpdateProfileRequest("Anouk", bio, interests));
        return violations.stream().map(v -> v.getPropertyPath().toString()).distinct().toList();
    }
}
