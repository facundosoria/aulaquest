package com.utn.socialnotifications.chat.read;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for the read state of a channel.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/channels/{channelId}/read-state")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatReadStateController {

    /** Read state. */
    private final ChatReadStateService service;

    /**
     * Creates the controller.
     *
     * @param readStateService read state.
     */
    public ChatReadStateController(final ChatReadStateService readStateService) {
        this.service = readStateService;
    }

    /**
     * Returns who read up to which instant.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param page zero-based page index.
     * @param size page size.
     * @return read state.
     */
    @GetMapping
    public ChannelReadStateResponse read(@PathVariable("channelId") final UUID channelId,
                                         @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                         @RequestParam(name = "page", defaultValue = "0") final int page,
                                         @RequestParam(name = "size", defaultValue = "50") final int size) {
        return service.read(channelId, userId, page, size);
    }
}
