package nl.loc.backend.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "One page of the signed-in member's notifications, newest first. page starts at 0.")
public record NotificationPage(
        @Schema(description = "Zero-based page index.", example = "0", minimum = "0",
                requiredMode = Schema.RequiredMode.REQUIRED)
        int page,

        @Schema(description = "Page size. Defaults to 20 and cannot exceed 20.", example = "20", maximum = "20",
                requiredMode = Schema.RequiredMode.REQUIRED)
        int size,

        @Schema(description = "Total notifications of the member.", requiredMode = Schema.RequiredMode.REQUIRED)
        long totalElements,

        @Schema(description = "Total pages for this size. Zero when there are none.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        int totalPages,

        @Schema(description = "Notifications on this page.", requiredMode = Schema.RequiredMode.REQUIRED)
        List<NotificationResponse> items) {
}
