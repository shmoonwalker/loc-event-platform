package nl.loc.backend.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import nl.loc.backend.event.controller.BrowseCriteriaParser;
import nl.loc.backend.notification.dto.NotificationPage;
import nl.loc.backend.notification.dto.NotificationSettings;
import nl.loc.backend.notification.dto.UnreadCount;
import nl.loc.backend.notification.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
@Tag(name = "Notifications", description = "In-app notifications of the signed-in member and their settings.")
@ApiResponses({
        @ApiResponse(
                responseCode = "401",
                description = "Missing, invalid or expired access token.",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(
                responseCode = "403",
                description = "The access token is an admin; admins do not take member actions.",
                content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
})
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/notifications")
    @Operation(
            summary = "My notifications",
            description = "One page of the notifications of the member of the access token in the Authorization "
                    + "header, newest first (page from 0, size 1-20, default 20, same as /api/events). "
                    + "Notifications are kept for 90 days.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "One page of notifications."),
            @ApiResponse(
                    responseCode = "400",
                    description = "page is negative, or size is not between 1 and 20.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public NotificationPage notifications(@AuthenticationPrincipal Jwt jwt,
                                          @Parameter(description = "Zero-based page index. Defaults to 0.")
                                          @RequestParam(required = false) Integer page,
                                          @Parameter(description = "Page size from 1 to 20. Defaults to 20.")
                                          @RequestParam(required = false) Integer size) {
        return notificationService.notifications(UUID.fromString(jwt.getSubject()),
                BrowseCriteriaParser.page(page), BrowseCriteriaParser.size(size));
    }

    @GetMapping("/notifications/unread-count")
    @Operation(summary = "Unread notifications", description = "How many notifications of the member are unread.")
    @ApiResponse(responseCode = "200", description = "The unread count.")
    public UnreadCount unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return new UnreadCount(notificationService.unreadCount(UUID.fromString(jwt.getSubject())));
    }

    @PostMapping("/notifications/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "Mark a notification read",
            description = "Marks one notification of the member read. Marking it again changes nothing.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "The notification is read."),
            @ApiResponse(
                    responseCode = "400",
                    description = "The notification id is not a UUID.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "No notification of this member with this id.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public void markRead(@AuthenticationPrincipal Jwt jwt,
                         @Parameter(description = "Id of the notification.") @PathVariable UUID notificationId) {
        notificationService.markRead(UUID.fromString(jwt.getSubject()), notificationId);
    }

    @PostMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark all notifications read", description = "Marks every notification of the member read.")
    @ApiResponse(responseCode = "204", description = "Every notification is read.")
    public void markAllRead(@AuthenticationPrincipal Jwt jwt) {
        notificationService.markAllRead(UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/notification-settings")
    @Operation(
            summary = "My notification settings",
            description = "One switch per notification type. Every type is on until the member turns it off.")
    @ApiResponse(responseCode = "200", description = "The switch of every type.")
    public NotificationSettings settings(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.settings(UUID.fromString(jwt.getSubject()));
    }

    @PutMapping("/notification-settings")
    @Operation(
            summary = "Change my notification settings",
            description = "Sets the switch of each type in the body; types left out keep theirs. "
                    + "A type that is off creates no new notifications; existing ones stay.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The switch of every type after the change."),
            @ApiResponse(
                    responseCode = "400",
                    description = "enabled is missing or empty, has an unknown type, or a switch that is not "
                            + "true or false.",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    public NotificationSettings updateSettings(@AuthenticationPrincipal Jwt jwt,
                                               @Valid @RequestBody NotificationSettings request) {
        return notificationService.updateSettings(UUID.fromString(jwt.getSubject()), request.enabled());
    }
}
