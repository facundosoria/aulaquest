package com.utn.socialnotifications.chat.retention.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import com.utn.socialnotifications.chat.retention.service.RetentionAccessService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for querying academic channel retention status and cycle dates (HU 5/2 - T06).
 *
 * <p>Restricted to ADMIN and professors authorized for the course. Students and outsider
 * professors receive 403 Forbidden without revealing channel existence.</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/retention", "/api/chat/retention" })
@SuppressWarnings("PMD.CommentSize")
public class ChannelRetentionController {

    /** Retention access service. */
    private final RetentionAccessService retentionAccessService;

    /** Scopes channel retention reads to the caller organization. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the retention controller.
     *
     * @param service retention access service.
     */
    public ChannelRetentionController(final RetentionAccessService service) {
        this(service, new OrganizationResourceGuard());
    }

    /**
     * Creates the controller with organization-aware channel checks.
     *
     * @param service retention access service.
     * @param resourceGuard organization resource guard.
     */
    @Autowired
    public ChannelRetentionController(final RetentionAccessService service,
                                       final OrganizationResourceGuard resourceGuard) {
        this.retentionAccessService = Objects.requireNonNull(service, "service must not be null");
        this.organizationGuard = resourceGuard;
    }

    /**
     * Returns retention status and cycle dates for a channel.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier from gateway header.
     * @param userRoles roles held by the caller from gateway header.
     * @return retention lifecycle details.
     */
    @GetMapping("/channels/{channelId}")
    @RequirePermission(value = "notifications.retained-chat.read", legacyRoles = {"ADMIN", "PROFESSOR"})
    public ChannelRetentionResponse getRetentionStatus(
            @PathVariable("channelId") final UUID channelId,
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRoles) {
        organizationGuard.requireChannel(channelId);
        return retentionAccessService.getRetentionStatus(channelId, userId, userRoles);
    }
}
