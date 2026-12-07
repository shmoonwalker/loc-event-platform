package nl.loc.backend.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import nl.loc.backend.user.model.AvatarPreset;
import nl.loc.backend.user.model.Role;
import nl.loc.backend.user.model.UserAccount;

@Schema(description = "The logged-in user, without password material")
public record UserResponse(
        @Schema(description = "Id of the account.", requiredMode = Schema.RequiredMode.REQUIRED)
        UUID id,

        @Schema(description = "Email address of the account.", example = "anouk.devries@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String email,

        @Schema(description = "Name shown to other users.", example = "Anouk de Vries",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String displayName,

        @Schema(description = "Role of the account.", requiredMode = Schema.RequiredMode.REQUIRED)
        Role role,

        @Schema(description = "Image to show for the account: the uploaded picture, or else the preset. "
                + "Presets are paths on the frontend origin.",
                example = "/avatars/sun.svg", requiredMode = Schema.RequiredMode.REQUIRED)
        String avatarUrl,

        @Schema(description = "Preset avatar of the account, shown when there is no uploaded picture.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        AvatarPreset avatarPreset,

        @Schema(description = "Plain text bio shown on the public profile. Null when there is none.")
        String bio,

        @Schema(description = "Event tag values (slugs) the member likes, in the order picked. Empty when none.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        List<String> interests) {

    public static UserResponse from(UserAccount account, String avatarUrl) {
        return new UserResponse(account.getId(), account.getEmail(), account.getDisplayName(), account.getRole(),
                avatarUrl, account.getAvatarPreset(), account.getBio(), account.getInterests());
    }
}
