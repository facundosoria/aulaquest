package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.message.AuthorizationRule;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendContext;
import java.util.Optional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * DIRECT room rule: while its message request is not accepted, only the requester's first message
 * goes in. Membership was already checked by the room rule, so the recipient, who joins on
 * acceptance, never reaches this one before.
 */
@Component
@Order(MessageRequestRule.ORDER)
@SuppressWarnings("PMD.CommentSize")
public final class MessageRequestRule implements AuthorizationRule {

    /** Right after the room rule, which checks membership and access. */
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 3;

    /** Message requests. */
    private final MessageRequestRepository requests;

    /**
     * Creates the rule.
     *
     * @param requestRepository message requests.
     */
    public MessageRequestRule(final MessageRequestRepository requestRepository) {
        this.requests = requestRepository;
    }

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        if (context.room().kind() != RoomKind.DIRECT) {
            return Optional.empty();
        }
        return requests.findByChannelId(context.room().id())
                .map(request -> verdict(request, context))
                // A DIRECT room is always opened by a request; one without it is not a conversation.
                .orElse(Optional.of(DenialReason.NOT_ALLOWED));
    }

    private static Optional<DenialReason> verdict(final MessageRequest request, final SendContext context) {
        if (request.getStatus() == MessageRequestStatus.ACCEPTED
                || request.awaitsFirstMessageFrom(context.senderId())) {
            return Optional.empty();
        }
        if (request.getStatus() == MessageRequestStatus.DECLINED) {
            return Optional.of(DenialReason.REQUEST_DECLINED);
        }
        return Optional.of(DenialReason.REQUEST_PENDING);
    }
}
