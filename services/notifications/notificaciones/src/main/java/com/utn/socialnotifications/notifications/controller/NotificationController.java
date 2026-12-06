package com.utn.socialnotifications.notifications.controller;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.service.NotificationService;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for the frontend notification bell, scoped to the calling user.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/system")
public class NotificationController {

    /** Default page size of the unread list. */
    private static final int UNREAD_PAGE_SIZE = 20;

    /** Notification service. */
    private final NotificationService notificationService;

    /**
     * Creates the notification controller.
     *
     * @param service notification service.
     */
    public NotificationController(final NotificationService service) {
        this.notificationService = service;
    }

    /**
     * Lists one page of unread notifications under the gateway-validated organization, newest first.
     * {@code size} defaults to 20 and is capped at 50.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId organization header injected by the gateway.
     * @param pageable page number and size.
     * @return unread notification page with its totals.
     */
    @GetMapping("/unread")
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    public PagedModel<Notification> listUnread(@AuthenticationPrincipal final GatewayPrincipal principal,
                                               @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                       required = false) final UUID organizationId,
                                               @PageableDefault(size = UNREAD_PAGE_SIZE) final Pageable pageable) {
        UUID userId = recipientId(principal);
        return new PagedModel<>(
                notificationService.listUnread(userId, requireOrganizationId(organizationId), pageable));
    }

    /**
     * Lists notification history under the gateway-validated organization.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId organization header injected by the gateway.
     * @param pageable pagination parameters.
     * @return notification page.
     */
    @GetMapping
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    public PagedModel<Notification> listHistory(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                        required = false) final UUID organizationId,
                                                @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC)
                                                final Pageable pageable) {
        UUID userId = recipientId(principal);
        Page<Notification> history =
                notificationService.listHistory(userId, requireOrganizationId(organizationId), pageable);
        return new PagedModel<>(history);
    }

    /**
     * Marks a notification only when its recipient and organization match the caller.
     *
     * @param principal identity injected by the gateway.
     * @param notificationId notification identifier.
     * @param organizationId organization header injected by the gateway.
     */
    @PostMapping("/{notificationId}/read")
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal final GatewayPrincipal principal,
                         @PathVariable final UUID notificationId,
                         @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false)
                         final UUID organizationId) {
        UUID userId = recipientId(principal);
        notificationService.markRead(notificationId, userId, requireOrganizationId(organizationId));
    }

    private UUID requireOrganizationId(final UUID organizationId) {
        // A caller without organization context (a platform account) owns no bell: answer 404, never TUP.
        if (organizationId == null) {
            throw ApiException.userNotificationNotFound();
        }
        return organizationId;
    }

    private UUID recipientId(final GatewayPrincipal principal) {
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
