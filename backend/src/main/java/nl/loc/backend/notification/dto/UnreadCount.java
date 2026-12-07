package nl.loc.backend.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "How many notifications of the signed-in member are unread.")
public record UnreadCount(
        @Schema(example = "3", requiredMode = Schema.RequiredMode.REQUIRED)
        long count) {
}
