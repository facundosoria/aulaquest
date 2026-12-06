package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

/**
 * STOMP entry of the send path. The author is the principal of the session,
 * never a field of the frame.
 */
@Controller
public class ChannelSendController {

    /** Largest text, in bytes, accepted before the use case runs. */
    static final int MAX_BODY_BYTES = 4096;

    /** The send path. */
    private final SendMessageUseCase sendMessage;

    /**
     * Creates the controller.
     *
     * @param useCase the send path.
     */
    public ChannelSendController(final SendMessageUseCase useCase) {
        this.sendMessage = useCase;
    }

    /**
     * Sends one message into a channel.
     *
     * @param channelId destination channel.
     * @param principal session user.
     * @param request the text.
     */
    @MessageMapping("/channels/{channelId}/send")
    public void send(@DestinationVariable("channelId") final UUID channelId,
                     final Principal principal,
                     @Payload final SendMessageRequest request) {
        UUID senderId = senderOf(principal);
        if (senderId == null) {
            throw new MessagingException("403");
        }
        if (request == null || request.content() == null) {
            throw new MessagingException("400 BLANK");
        }
        if (request.content().getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw new MessagingException("413 PAYLOAD_TOO_LARGE");
        }
        sendMessage.submit(new SendMessageCommand(channelId, senderId, request.content(),
                request.clientMessageId(), request.parentMessageId(), request.replyType(), request.mentions()));
    }

    private static UUID senderOf(final Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
