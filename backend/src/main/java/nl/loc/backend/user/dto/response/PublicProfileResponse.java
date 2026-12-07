package nl.loc.backend.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

@Schema(description = "What everyone can see of a member. Nothing private such as the email address.")
public record PublicProfileResponse(
        @Schema(example = "Anouk de Vries", requiredMode = Schema.RequiredMode.REQUIRED)
        String displayName,

        @Schema(description = "Image to show for the member: the uploaded picture, or else the preset. "
                + "Presets are paths on the frontend origin.",
                example = "/avatars/sun.svg", requiredMode = Schema.RequiredMode.REQUIRED)
        String avatarUrl,

        @Schema(description = "When the account was created.", requiredMode = Schema.RequiredMode.REQUIRED)
        Instant memberSince,

        @Schema(description = "Plain text bio. Null when there is none.")
        String bio,

        @Schema(description = "Event tag values (slugs) the member likes, in the order picked. Empty when none. "
                + "Labels come from /api/tags.", requiredMode = Schema.RequiredMode.REQUIRED)
        List<String> interests) {
}
