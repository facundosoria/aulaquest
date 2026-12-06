package com.utn.socialnotifications.notifications.preference.controller;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.preference.dto.NotificationPreferencesResponse;
import com.utn.socialnotifications.notifications.preference.dto.UpdateNotificationPreferencesRequest;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for user notification preferences (HU-19).
 */
@RestController
@RequestMapping("${app.api.private-path}/preferences")
@Tag(name = "Notification Preferences", description = "Centro de preferencias de notificaciones (HU-19)")
@PreAuthorize("isAuthenticated() and principal.isUser()")
@SuppressWarnings("PMD.CommentSize")
public class NotificationPreferenceController {

    /** HTTP 401 response code. */
    private static final String NOT_AUTHENTICATED_CODE = "401";

    /** HTTP 401 response description. */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "The request carries no valid identity.";

    /** HTTP 403 response code. */
    private static final String FORBIDDEN_CODE = "403";

    /** HTTP 403 response description. */
    private static final String FORBIDDEN_DESCRIPTION = "The caller is not a user principal.";

    /** User notification preferences service. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the preferences controller.
     *
     * @param service preferences service.
     */
    @Autowired
    public NotificationPreferenceController(final NotificationPreferenceService service) {
        this.preferenceService = service;
    }

    /**
     * Reads current notification preferences for the authenticated user.
     *
     * @param principal caller identity injected by gateway.
     * @return current preferences.
     */
    @GetMapping
    @Operation(summary = "Get user notification preferences",
            description = "Returns the status of the 5 bell categories and sound preference.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Preferences returned successfully."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public NotificationPreferencesResponse getPreferences(@AuthenticationPrincipal final GatewayPrincipal principal) {
        UUID userId = resolveUserId(principal);
        return preferenceService.getPreferences(userId);
    }

    /**
     * Updates notification preferences for the authenticated user.
     *
     * @param principal caller identity injected by gateway.
     * @param request updated categories or sound preference.
     * @return updated preferences.
     */
    @PutMapping
    @Operation(summary = "Update user notification preferences",
            description = "Updates category enabled status and sound preference for the authenticated user.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Preferences updated successfully."),
            @ApiResponse(responseCode = "400", description = "Unknown category or invalid payload."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public NotificationPreferencesResponse updatePreferences(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestBody final UpdateNotificationPreferencesRequest request) {
        UUID userId = resolveUserId(principal);
        return preferenceService.updatePreferences(userId, request);
    }

    private UUID resolveUserId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.notAuthenticated(exception);
        }
    }
}
