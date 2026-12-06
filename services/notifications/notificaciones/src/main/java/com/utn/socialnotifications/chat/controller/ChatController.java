package com.utn.socialnotifications.chat.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.dto.ChatChannelPage;
import com.utn.socialnotifications.chat.dto.ChatMessageDto;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.service.ChatService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat endpoints.
 *
 * <p>The caller's identity is the {@code X-User-Id} header the gateway injects, never anything in
 * the request body: the gateway strips that header on every request and re-injects it from the
 * validated token, so it is the one thing here that cannot be claimed by whoever is calling.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatController {

    /** Default page size for room and channel listings. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Maximum allowed page size for room and channel listings. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Identity header injected by the gateway. */
    private static final String USER_ID = IdentityHeaders.USER_ID;

    /** Chat service. */
    private final ChatService chatService;

    /** The single send path. */
    private final SendMessageUseCase sendPath;

    /**
     * Creates the chat controller.
     *
     * @param service chat service.
     * @param useCase the single send path.
     */
    public ChatController(final ChatService service, final SendMessageUseCase useCase) {
        this.chatService = service;
        this.sendPath = useCase;
    }

    /**
     * Lists the channels and rooms the caller belongs to with pagination.
     *
     * @param userId caller, from the gateway's identity header.
     * @param page zero-based page index.
     * @param size page size, capped at {@value #MAX_PAGE_SIZE}.
     * @return one page of channels/rooms.
     */
    // ponytail: a missing or malformed header is a 400 from Spring, not the contract's 401
    // problem+json. The gateway guarantees the header on a private route, so its absence is a
    // deployment fault, not an anonymous caller. Proper 401s arrive with the identity filter in
    // HU 3/10 T02, for every endpoint at once.
    @GetMapping({"/channels", "/rooms"})
    public ChatChannelPage listChannels(
            @RequestHeader(USER_ID) final UUID userId,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        final int normalizedPage = Math.max(0, page);
        final int normalizedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        return chatService.listChannels(userId, normalizedPage, normalizedSize);
    }

    /**
     * Sends a message as the caller. Moderation may block it.
     *
     * <p>Kept for the clients that still call it: it goes through the same send path as
     * {@code POST /api/notifications/chat/channels/{channelId}/messages}, so it obeys the same rules.
     * Its answer keeps the old shape: accepted, with {@code blocked} telling whether moderation stopped
     * the message.</p>
     *
     * @param userId author, from the gateway's identity header.
     * @param message message to send. Its author field is ignored.
     * @return accepted or blocked payload.
     */
    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ChatMessageDto sendMessage(@RequestHeader(USER_ID) final UUID userId,
                                      @Valid @RequestBody final ChatMessageDto message) {
        try {
            final ChatMessage stored = sendPath.send(
                    new SendMessageCommand(message.roomId(), userId, message.body()));
            return new ChatMessageDto(stored.getChannelId(), stored.getAuthorId(), stored.getContent(), false);
        } catch (MessageBlockedException blocked) {
            return new ChatMessageDto(message.roomId(), userId, message.body(), true);
        }
    }
}
