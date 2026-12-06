package com.utn.socialnotifications.chat.message.clear;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint to record a personal clear of a conversation (HU-10 T02).
 *
 * <p>After this call, the caller's history view of the room starts at the clear instant.
 * The other member's history is unchanged (BR-01). Messages are not deleted (BR-02).</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}", "/api/chat" })
@SuppressWarnings("PMD.CommentSize")
public class ChatRoomClearController {

    /** Gateway header carrying the caller. */
    private static final String USER_ID = "X-User-Id";

    /** Clear-mark use cases. */
    private final ChatRoomClearService clearService;

    /** Hides channels owned by another organization. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param service clear service.
     */
    public ChatRoomClearController(final ChatRoomClearService service) {
        this(service, new OrganizationResourceGuard());
    }

    /**
     * Creates the controller with organization-aware channel checks.
     *
     * @param service clear service.
     * @param resourceGuard organization resource guard.
     */
    @Autowired
    public ChatRoomClearController(final ChatRoomClearService service,
                                   final OrganizationResourceGuard resourceGuard) {
        this.clearService = service;
        this.organizationGuard = resourceGuard;
    }

    /**
     * Clears the caller's view of a conversation from this instant onward.
     *
     * @param roomId channel (room) to clear.
     * @param userId caller, from the gateway header.
     */
    @PostMapping("/rooms/{roomId}/clear")
    @RequirePermission(value = "notifications.chat.clear",
            legacyRoles = {"PROFESSOR", "STUDENT", "TEACHER"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@PathVariable("roomId") final UUID roomId,
                      @RequestHeader(USER_ID) final UUID userId) {
        organizationGuard.requireChannel(roomId);
        clearService.clear(roomId, userId);
    }
}
