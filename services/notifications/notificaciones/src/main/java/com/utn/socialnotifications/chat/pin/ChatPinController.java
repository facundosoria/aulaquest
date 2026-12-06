package com.utn.socialnotifications.chat.pin;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for pinned messages of a course group channel.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/channels/{channelId}/pins")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatPinController {

    /** Pin use cases. */
    private final ChatPinService service;

    /**
     * Creates the controller.
     *
     * @param pinService pins.
     */
    public ChatPinController(final ChatPinService pinService) {
        this.service = pinService;
    }

    /**
     * Pins a message.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param request message to pin.
     * @return the pins after the change.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PinnedMessagesResponse pin(@PathVariable("channelId") final UUID channelId,
                                      @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                      @RequestBody final PinMessageRequest request) {
        return service.pin(channelId, request == null ? null : request.messageId(), userId);
    }

    /**
     * Lists the pins.
     *
     * @param channelId channel.
     * @param userId caller.
     * @return pinned messages.
     */
    @GetMapping
    public PinnedMessagesResponse list(@PathVariable("channelId") final UUID channelId,
                                       @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return service.list(channelId, userId);
    }

    /**
     * Unpins a message.
     *
     * @param channelId channel.
     * @param messageId message.
     * @param userId caller.
     * @return the pins after the change.
     */
    @DeleteMapping("/{messageId}")
    public PinnedMessagesResponse unpin(@PathVariable("channelId") final UUID channelId,
                                        @PathVariable("messageId") final UUID messageId,
                                        @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return service.unpin(channelId, messageId, userId);
    }
}
