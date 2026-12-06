package com.utn.socialnotifications.chat.broadcast;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for diffusion campaigns.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/broadcasts")
@RequirePermission(value = "notifications.chat-broadcast.write", legacyRoles = {"PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatBroadcastController {

    /** Path variable that names a campaign. */
    private static final String BROADCAST_ID = "broadcastId";

    /** Optional idempotency header. */
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    /**
     * Role every sender has in the chat. Administrators have no chat, so they are refused at the gate
     * and the only people who reach this class are professors (TEACHER is the same role).
     */
    private static final ParticipantRole SENDER_ROLE = ParticipantRole.PROFESSOR;

    /** Campaign use cases. */
    private final ChatBroadcastService service;

    /**
     * Creates the controller.
     *
     * @param broadcastService campaigns.
     */
    public ChatBroadcastController(final ChatBroadcastService broadcastService) {
        this.service = broadcastService;
    }

    /**
     * Sends one private text to every recipient.
     *
     * @param senderId caller, from the gateway header.
     * @param organizationId caller organization, from the gateway header.
     * @param request campaign payload.
     * @param idempotencyKey optional idempotency key.
     * @return the campaign and per-recipient results.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BroadcastResponse create(@RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
                                    @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false)
                                    final UUID organizationId,
                                    @RequestBody final CreateBroadcastRequest request,
                                    @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
                                    final String idempotencyKey) {
        return service.broadcast(senderId, SENDER_ROLE, requireOrganization(organizationId), request,
                idempotencyKey);
    }

    /**
     * Lists the caller's campaigns, newest first.
     *
     * @param senderId caller, from the gateway header.
     * @param page zero-based page index.
     * @param size page size.
     * @return one page of history rows.
     */
    @GetMapping
    public BroadcastPage history(@RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
                                 @RequestParam(name = "page", defaultValue = "0") final int page,
                                 @RequestParam(name = "size", defaultValue = "20") final int size) {
        return service.history(senderId, page, size);
    }

    /**
     * Adds another text to the audience of an existing campaign.
     *
     * @param senderId caller, from the gateway header.
     * @param organizationId caller organization, from the gateway header.
     * @param broadcastId campaign identifier.
     * @param request message payload.
     * @param idempotencyKey optional idempotency key.
     * @return the stored message and its per-recipient results.
     */
    @PostMapping("/{broadcastId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public BroadcastMessageResponse appendMessage(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId,
            @PathVariable(BROADCAST_ID) final UUID broadcastId,
            @RequestBody final AppendBroadcastMessageRequest request,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) final String idempotencyKey) {
        return service.appendMessage(senderId, SENDER_ROLE, requireOrganization(organizationId),
                broadcastId, request, idempotencyKey);
    }

    /**
     * Reads one campaign and its audience.
     *
     * @param senderId caller, from the gateway header.
     * @param broadcastId campaign identifier.
     * @return campaign header, audience and message count.
     */
    @GetMapping("/{broadcastId}")
    public BroadcastDetail detail(@RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
                                  @PathVariable(BROADCAST_ID) final UUID broadcastId) {
        return service.detail(senderId, broadcastId);
    }

    /**
     * Lists the messages of one campaign, newest first.
     *
     * @param senderId caller, from the gateway header.
     * @param broadcastId campaign identifier.
     * @param page zero-based page index.
     * @param size page size.
     * @return one page of messages.
     */
    @GetMapping("/{broadcastId}/messages")
    public BroadcastMessagePage messages(@RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
                                         @PathVariable(BROADCAST_ID) final UUID broadcastId,
                                         @RequestParam(name = "page", defaultValue = "0") final int page,
                                         @RequestParam(name = "size", defaultValue = "20") final int size) {
        return service.messagePage(senderId, broadcastId, page, size);
    }

    /**
     * Deletes a campaign and its history. The private messages already delivered stay in the chats.
     *
     * @param senderId caller, from the gateway header.
     * @param broadcastId campaign identifier.
     */
    @DeleteMapping("/{broadcastId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestHeader(IdentityHeaders.USER_ID) final UUID senderId,
                       @PathVariable(BROADCAST_ID) final UUID broadcastId) {
        service.delete(senderId, broadcastId);
    }

    private static UUID requireOrganization(final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        return organizationId;
    }
}
