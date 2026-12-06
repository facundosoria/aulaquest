package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

/**
 * STOMP entry for ephemeral typing notifications.
 */
@Controller
@SuppressWarnings("PMD.CommentSize")
public class ChatTypingController {

    /** How long a typing indicator lives without renewal. */
    private static final Duration TTL = Duration.ofSeconds(3);

    /** Active memberships. */
    private final ChatChannelMemberRepository members;

    /** Channel event publisher. */
    private final ChatChannelEventPublisher events;

    /** Rate limiter. */
    private final ChatTypingRateLimiter limiter;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the controller.
     *
     * @param memberRepository memberships.
     * @param eventPublisher channel event publisher.
     * @param typingLimiter typing rate limiter.
     * @param serviceClock clock.
     */
    public ChatTypingController(final ChatChannelMemberRepository memberRepository,
                                final ChatChannelEventPublisher eventPublisher,
                                final ChatTypingRateLimiter typingLimiter, final Clock serviceClock) {
        this.members = memberRepository;
        this.events = eventPublisher;
        this.limiter = typingLimiter;
        this.clock = serviceClock;
    }

    /**
     * Broadcasts that the caller started or stopped typing.
     *
     * @param channelId channel.
     * @param principal session user.
     * @param request typing flag.
     */
    @MessageMapping("/channels/{channelId}/typing")
    public void typing(@DestinationVariable("channelId") final UUID channelId,
                       final Principal principal,
                       @Payload final TypingRequest request) {
        final UUID userId = senderOf(principal);
        if (userId == null) {
            throw new MessagingException("403");
        }
        final boolean typing = request == null || request.typing() == null || request.typing();
        // The limit comes before the membership lookup: a frame that is going to be dropped must not
        // cost a database query, and a flood of them would otherwise cost one each.
        if (!(typing ? limiter.allow(userId, channelId) : limiter.allowStop(userId, channelId))) {
            return;
        }
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new MessagingException("403");
        }
        final Instant expiresAt = typing ? clock.instant().plus(TTL) : clock.instant();
        events.publishNow(channelId, TypingEvent.of(channelId, userId, typing, expiresAt));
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

    /**
     * Body of a typing frame.
     *
     * @param typing true while typing, false when stopped.
     */
    public record TypingRequest(Boolean typing) {
    }
}
