package nl.loc.backend.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import nl.loc.backend.notification.model.Notification;
import nl.loc.backend.notification.model.NotificationPayload;
import nl.loc.backend.notification.model.NotificationType;

@Schema(description = "One in-app notification of the signed-in member.")
public record NotificationResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        UUID id,

        @Schema(description = "What happened: COMMENT_REPLY, SAVED_EVENT_CHANGED, SAVED_EVENT_REMINDER "
                + "or FOLLOWED_ORGANIZER_NEW_EVENT.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        NotificationType type,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        NotificationPayload payload,

        @Schema(description = "COMMENT_REPLY: current display name of whoever replied; null once their "
                + "account is deleted, and for every other type.",
                example = "Anouk")
        String replierName,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        Instant createdAt,

        @Schema(description = "True once the member marked it read.", requiredMode = Schema.RequiredMode.REQUIRED)
        boolean read) {

    public static NotificationResponse of(Notification notification, String replierName) {
        return new NotificationResponse(notification.getId(), notification.getType(), notification.getPayload(),
                replierName, notification.getCreatedAt(), notification.isRead());
    }
}
