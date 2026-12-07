package nl.loc.backend.notification.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One shape for every type; fields a type does not use are left out of the JSON. */
@Schema(description = "What the notification is about, as it was when it was created. Which fields are set "
        + "depends on the type; unset fields are left out.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotificationPayload(
        @Schema(description = "Id of the event (the show), so /events/{eventId} opens it. Every type.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        UUID eventId,

        @Schema(description = "COMMENT_REPLY: id of the member's comment that was replied to.")
        UUID commentId,

        @Schema(description = "COMMENT_REPLY: id of the reply.")
        UUID replyId,

        @Schema(description = "COMMENT_REPLY: true when the reply is an official admin reply.")
        Boolean official,

        @Schema(description = "Catalog types: title of the event.", example = "Late night jazz")
        String title,

        @Schema(description = "SAVED_EVENT_CHANGED: what changed, any of DATE, TIME, PLACE, CANCELLED, "
                + "UNAVAILABLE (no longer published) and HIDDEN (hidden by an admin).",
                example = "[\"DATE\", \"TIME\"]")
        List<String> changes,

        @Schema(description = "Catalog types: start of the performance. For SAVED_EVENT_CHANGED the new start "
                + "(left out for HIDDEN).")
        Instant startsAt,

        @Schema(description = "SAVED_EVENT_CHANGED with DATE or TIME: the start before the change.")
        Instant previousStartsAt,

        @Schema(description = "FOLLOWED_ORGANIZER_NEW_EVENT: the followed organizer of the event.")
        UUID organizerId,

        @Schema(description = "FOLLOWED_ORGANIZER_NEW_EVENT: name of that organizer.", example = "Paradiso")
        String organizerName) {

    public NotificationPayload(UUID eventId, UUID commentId, UUID replyId, boolean official) {
        this(eventId, commentId, replyId, official, null, null, null, null, null, null);
    }
}
