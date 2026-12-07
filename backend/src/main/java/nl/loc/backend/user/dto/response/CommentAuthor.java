package nl.loc.backend.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Who wrote a comment. Displays 'Deleted user' when the account was deleted.")
public record CommentAuthor(
        @Schema(description = "Account id for the author's public profile at /api/users/{id}. "
                + "Null for admins and deleted accounts, which have no public profile.")
        UUID id,

        @Schema(description = "Display name of the author.", requiredMode = Schema.RequiredMode.REQUIRED)
        String displayName,

        @Schema(description = "Image to show for the author: the uploaded picture, or else the preset. "
                + "Presets are paths on the frontend origin. Null when the account was deleted.",
                example = "/avatars/sun.svg")
        String avatarUrl) {
}
