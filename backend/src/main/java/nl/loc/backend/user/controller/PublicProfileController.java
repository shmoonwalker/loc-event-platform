package nl.loc.backend.user.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import nl.loc.backend.user.dto.response.PublicProfileResponse;
import nl.loc.backend.user.service.ProfileService;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Public profile", description = "What everyone can see of a member.")
public class PublicProfileController {

    private final ProfileService profileService;

    public PublicProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/api/users/{id}")
    @Operation(
            summary = "Show a member's public profile",
            description = "Returns the display name, avatar, member since date, bio and interests of a member. "
                    + "Open to everyone, signed in or not.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The public profile."),
            @ApiResponse(
                    responseCode = "400",
                    description = "The id is not a UUID.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "No such member: the account was deleted, never existed, or is not verified yet.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public PublicProfileResponse publicProfile(@Parameter(description = "Account id.") @PathVariable UUID id) {
        return profileService.publicProfile(id);
    }
}
