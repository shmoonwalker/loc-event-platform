package nl.loc.backend.notification.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "What the notification is about, as it was when it was created.")
public record NotificationPayload(
        @Schema(description = "Id of the event (the show) the comment is on.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        UUID eventId,

        @Schema(description = "Id of the member's comment that was replied to.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        UUID commentId,

        @Schema(description = "Id of the reply.", requiredMode = Schema.RequiredMode.REQUIRED)
        UUID replyId,

        @Schema(description = "Display name of whoever replied, when they replied.", example = "Anouk",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String replierName,

        @Schema(description = "True when the reply is an official admin reply.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        boolean official) {
}
