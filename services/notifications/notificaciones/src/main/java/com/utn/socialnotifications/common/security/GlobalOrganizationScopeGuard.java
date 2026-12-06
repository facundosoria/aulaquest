package com.utn.socialnotifications.common.security;

import com.utn.socialnotifications.notifications.NotificationRecipientsProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Checks that a request to a global catalog comes from a platform account: one with no organization. */
@Component
public class GlobalOrganizationScopeGuard {

    /** Configured platform administrator identities. */
    private final List<UUID> platformAdminIds;

    /**
     * Creates the guard.
     *
     * @param recipients configured platform administrators.
     */
    @Autowired
    public GlobalOrganizationScopeGuard(final NotificationRecipientsProperties recipients) {
        this.platformAdminIds = recipients == null || recipients.adminUserIds() == null
                ? List.of() : recipients.adminUserIds();
    }

    /**
     * Creates a guard for controller tests.
     *
     * @param platformAdminIds configured platform administrators.
     */
    public GlobalOrganizationScopeGuard(final List<UUID> platformAdminIds) {
        this.platformAdminIds = platformAdminIds == null ? List.of() : List.copyOf(platformAdminIds);
    }

    /**
     * Returns whether the request has a trusted platform scope.
     *
     * @param request authenticated request.
     * @return whether the request may address a global catalog.
     */
    public boolean allows(final HttpServletRequest request) {
        final String organizationId = request.getHeader(IdentityHeaders.ORGANIZATION_ID);
        if (organizationId != null) {
            return false;
        }
        final String userId = request.getHeader(IdentityHeaders.USER_ID);
        if (userId == null || userId.isBlank()) {
            return "service".equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE));
        }
        try {
            return platformAdminIds.contains(UUID.fromString(userId));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
