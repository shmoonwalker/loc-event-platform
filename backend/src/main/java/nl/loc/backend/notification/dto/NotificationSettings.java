package nl.loc.backend.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import nl.loc.backend.notification.model.NotificationType;

@Schema(description = "One on/off switch per notification type. A type that is off creates no notifications.")
public record NotificationSettings(
        @Schema(description = "Switch per type. Every type is on until the member turns it off. "
                + "When updating, types left out keep their current switch.",
                example = "{\"COMMENT_REPLY\": true}", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty
        Map<NotificationType, @NotNull Boolean> enabled) {
}
