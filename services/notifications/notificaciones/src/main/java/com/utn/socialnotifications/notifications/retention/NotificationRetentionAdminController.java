package com.utn.socialnotifications.notifications.retention;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative endpoints for in-app notification retention policy and manual purge dispatch.
 */
@RestController
@RequestMapping("${app.api.private-path}/admin/retention")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Notification Retention", description = "Retention policies and maintenance purge for in-app notifications.")
public class NotificationRetentionAdminController {

    /** Retention background job. */
    private final UserNotificationRetentionJob retentionJob;

    /** Retention configuration properties. */
    private final NotificationRetentionProperties properties;

    /**
     * Creates the retention admin controller.
     *
     * @param job retention background job.
     * @param props retention configuration properties.
     */
    public NotificationRetentionAdminController(final UserNotificationRetentionJob job,
                                                final NotificationRetentionProperties props) {
        this.retentionJob = Objects.requireNonNull(job, "job is required");
        this.properties = Objects.requireNonNull(props, "props is required");
    }

    /**
     * Returns current notification retention configuration.
     *
     * @return current configuration properties.
     */
    @GetMapping("/status")
    @Operation(summary = "Get retention configuration",
            description = "Returns whether automated retention is active and the retention window in days.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Retention configuration returned."),
            @ApiResponse(responseCode = "403", description = "Forbidden: caller lacks ADMIN role.")
    })
    public NotificationRetentionProperties status() {
        return properties;
    }

    /**
     * Triggers an immediate purge of expired read and archived notifications.
     *
     * @return purge summary with count and cutoff timestamp.
     */
    @PostMapping("/purge")
    @Operation(summary = "Trigger immediate retention purge",
            description = "Executes an on-demand retention purge for notifications exceeding the retention threshold.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Purge executed successfully."),
            @ApiResponse(responseCode = "403", description = "Forbidden: caller lacks ADMIN role.")
    })
    public NotificationPurgeResponse triggerPurge() {
        return retentionJob.purgeExpiredNotifications();
    }
}
