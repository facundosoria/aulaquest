package com.utn.socialnotifications.chat.websocket;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;

/**
 * Lets a client {@code SEND} only to the application, never to the broker.
 *
 * <p>A STOMP {@code SEND} whose destination starts with a broker prefix is not routed to a
 * controller: the simple broker takes it as a message to deliver and hands it to every subscriber of
 * that destination. Without this check any authenticated client could write into
 * {@code /topic/channels/{channelId}} of a channel it does not belong to, with an author of its own
 * choosing, or into {@code /user/{userId}/queue/...} of somebody else, skipping the role rule, the
 * moderation, the rate limit and the storage of the send path. Everything the server broadcasts is
 * published from the server side, which does not go through the inbound channel this interceptor
 * guards.</p>
 *
 * <p>The only legitimate client {@code SEND} goes to {@code /app/...}, where the controllers take
 * the author from the session principal. Anything else is refused, like a subscription the
 * membership check rejects.</p>
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ClientSendDestinationInterceptor implements ChannelInterceptor {

    /** The one destination prefix a client may send to. */
    public static final String APPLICATION_DESTINATION_PREFIX = "/app/";

    @Override
    public Message<?> preSend(final Message<?> message, final MessageChannel channel) {
        final StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        if (!StompCommand.SEND.equals(accessor.getCommand())) {
            return message;
        }
        final String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith(APPLICATION_DESTINATION_PREFIX)) {
            throw new MessagingException(message, "403 " + destination);
        }
        return message;
    }
}
