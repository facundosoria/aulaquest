package com.utn.socialnotifications.notifications.templates.controller;

import com.utn.socialnotifications.notifications.templates.dto.NotificationRenderRequest;
import com.utn.socialnotifications.notifications.templates.dto.NotificationRenderResponse;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal REST API for service-to-service notification rendering (G02-T08).
 * Accessible exclusively by trusted internal microservices (BR-02).
 */
@RestController
@RequestMapping("${app.api.private-path}/internal")
@Tag(name = "Internal Notifications", description = "Internal service-to-service notification rendering")
@SuppressWarnings("PMD.CommentSize")
public class NotificationRenderInternalController {

    /** SpEL expression requiring caller to be an authenticated internal service (BR-02). */
    private static final String SERVICE_ONLY = "authentication.principal.isService()"
            + " and hasAuthority('notifications.render')";

    /** Notification template rendering engine. */
    private final NotificationTemplateEngine templateEngine;

    /**
     * Creates the internal render controller.
     *
     * @param engine template rendering engine.
     */
    public NotificationRenderInternalController(final NotificationTemplateEngine engine) {
        this.templateEngine = Objects.requireNonNull(engine, "engine must not be null");
    }

    /**
     * Renders a notification template for an event.
     *
     * @param request event type and payload variables.
     * @return rendered notification response.
     */
    @PostMapping("/render")
    @PreAuthorize(SERVICE_ONLY)
    @Operation(summary = "Render notification template",
            description = "Resolves the approved template and renders title and body for the given event.")
    @ApiResponse(responseCode = "200", description = "Notification rendered or explicit no-template indicator")
    @ApiResponse(responseCode = "400", description = "Malformed request or blank eventType")
    @ApiResponse(responseCode = "401", description = "Not authenticated")
    @ApiResponse(responseCode = "403", description = "Access denied: caller is not an internal service")
    public ResponseEntity<NotificationRenderResponse> render(
            @Valid @RequestBody final NotificationRenderRequest request) {
        RenderedNotification rendered = templateEngine.render(request.eventType(), request.payload());
        return ResponseEntity.ok(NotificationRenderResponse.from(rendered));
    }
}
