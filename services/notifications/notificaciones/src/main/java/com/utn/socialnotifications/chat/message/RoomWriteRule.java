package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import java.util.Optional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Generic room rule: the room access of Tami decides whether the sender may write. Membership is
 * checked first, so an outsider learns nothing about the state of the room. It runs after
 * {@link CourseGroupChannelAuthorizationRule}, which gives a course group its own refusal code.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class RoomWriteRule implements AuthorizationRule {

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        if (!context.room().memberIds().contains(context.senderId())) {
            return Optional.of(DenialReason.NOT_A_MEMBER);
        }
        if (context.room().canWrite()) {
            return Optional.empty();
        }
        RoomAccess access = context.room().access();
        if (access == RoomAccess.HIDDEN) {
            return Optional.of(DenialReason.ROOM_ARCHIVED);
        }
        if (access == RoomAccess.CLOSED) {
            return Optional.of(DenialReason.ROOM_CLOSED);
        }
        return Optional.of(DenialReason.NOT_A_MEMBER);
    }
}
