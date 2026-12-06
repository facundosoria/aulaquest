package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.ratelimit.SendRateLimiter;
import com.utn.socialnotifications.chat.service.ConversationService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Everything that has to hold before the text of a message is even looked at: the sender is not
 * flooding, the channel lets them in, and the authorization chain agrees. The order is the cheapest
 * first, so a flood costs one counter and nothing else.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class SendPrecheck {

    /** Rate limit of the author. */
    private final SendRateLimiter limiter;

    /** Room rules of Tami. */
    private final ConversationService conversations;

    /** Deny-by-default rules. */
    private final AuthorizationChain chain;

    /**
     * Creates the precheck.
     *
     * @param rateLimiter rate limit of the author.
     * @param roomRules room access of Tami.
     * @param authorization authorization chain.
     */
    public SendPrecheck(final SendRateLimiter rateLimiter, final ConversationService roomRules,
                        final AuthorizationChain authorization) {
        this.limiter = rateLimiter;
        this.conversations = roomRules;
        this.chain = authorization;
    }

    /**
     * Requires the sender to be allowed to send to the channel right now.
     *
     * @param channelId destination channel.
     * @param senderId who sends.
     * @return resolved conversation.
     * @throws com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException when over the limit.
     * @throws SendDeniedException when the sender may not write.
     */
    public ConversationResponse require(final UUID channelId, final UUID senderId) {
        limiter.acquire(senderId);
        ConversationResponse room = conversations.access(channelId, senderId);
        chain.require(new SendContext(senderId, room));
        return room;
    }

    /**
     * Resolves a room without applying the caller's rate limit or authorization chain.
     *
     * <p>It is used by the synthetic agent author, which is not a channel member. The caller is
     * responsible for checking the returned access state before writing.</p>
     *
     * @param channelId destination channel.
     * @param readerId identity used for the response view.
     * @return resolved conversation.
     */
    public ConversationResponse access(final UUID channelId, final UUID readerId) {
        return conversations.access(channelId, readerId);
    }
}
