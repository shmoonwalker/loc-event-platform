package nl.loc.data.publication;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PublishedTagsTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void keepsEachOriginAndPublishesATagOnceWithTheMostSpecificOrigin() throws Exception {
        Map<String, String> tags = PublicationService.publishedTags(input("SUCCEEDED", """
                [{"tag":"live-music","origin":"CATEGORY"},
                 {"tag":"rock","origin":"SOURCE"},
                 {"tag":"rock","origin":"GEMINI"},
                 {"tag":"jazz","origin":"CATEGORY"},
                 {"tag":"jazz","origin":"GEMINI"},
                 {"tag":"outdoor","origin":"GEMINI"}]
                """));

        assertThat(tags).containsExactly(
                Map.entry("jazz", "GEMINI"),
                Map.entry("live-music", "CATEGORY"),
                Map.entry("outdoor", "GEMINI"),
                Map.entry("rock", "SOURCE"));
    }

    @Test
    void publishesTheSameTagListAsBeforeAndDropsOtherFromBoth() throws Exception {
        Map<String, String> tags = PublicationService.publishedTags(input("PENDING", """
                [{"tag":"other","origin":"CATEGORY"},
                 {"tag":"theatre","origin":"SOURCE"},
                 {"tag":"comedy","origin":"GEMINI"}]
                """));

        assertThat(tags).containsExactly(Map.entry("theatre", "SOURCE"));
    }

    @Test
    void fallsBackToOtherFromTheCategory() throws Exception {
        assertThat(PublicationService.publishedTags(input("SUCCEEDED", "[]")))
                .containsExactly(Map.entry("other", "CATEGORY"));
    }

    private JsonNode input(String geminiStatus, String tags) throws Exception {
        return json.readTree("{\"tagging\":{\"gemini_status\":\"" + geminiStatus + "\"},\"tags\":" + tags + "}");
    }
}
