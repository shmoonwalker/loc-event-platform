package nl.loc.backend.user.dto.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "The profile fields a member can change. Leave bio or interests out to keep them.")
public record UpdateProfileRequest(
        // same rules as RegisterRequest.displayName
        @NotBlank(message = "Please provide a display name")
        @Size(max = 100, message = "Display name must not exceed 100 characters")
        @Schema(description = "Name shown to other users. Stored trimmed.",
                example = "Anouk de Vries", maxLength = 100,
                requiredMode = Schema.RequiredMode.REQUIRED)
        String displayName,

        @Size(max = 300, message = "Bio must not exceed 300 characters")
        // no http(s) URLs, www. addresses or bare domains such as example.com
        @Pattern(regexp = "(?is)(?!.*(https?://|www\\.|\\b[a-z0-9-]+\\.[a-z]{2,}\\b)).*",
                message = "Bio must not contain links")
        @Schema(description = "Plain text shown on the public profile, without links. Stored trimmed; "
                + "an empty bio removes it.", example = "Jazz lover, always up for a city walk.", maxLength = 300)
        String bio,

        @Interests
        @ArraySchema(arraySchema = @Schema(description = "Event tag values (slugs) the member likes: "
                + "5 to 8 different ones, or an empty list to remove them all. See /api/tags."),
                schema = @Schema(example = "jazz"))
        List<String> interests
) {
}
