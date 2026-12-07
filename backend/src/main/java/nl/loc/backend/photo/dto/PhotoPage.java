package nl.loc.backend.photo.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "One page of approved photos, newest first. page starts at 0. size is at most 20.")
public record PhotoPage(
        @Schema(description = "Zero-based page index.", example = "0", minimum = "0") int page,
        @Schema(description = "Page size. Defaults to 20 and cannot exceed 20.", example = "20", maximum = "20")
        int size,
        @Schema(description = "Total approved photos.") long totalElements,
        @Schema(description = "Total pages for this size. Zero when there are no photos.") int totalPages,
        @Schema(description = "Photos on this page.") List<EventPhotoResponse> items
) {
}
