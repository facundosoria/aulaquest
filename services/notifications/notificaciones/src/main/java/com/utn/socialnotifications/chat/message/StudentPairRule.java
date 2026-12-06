package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Student to student rule. Whether the course is still active is already part of the room access
 * that {@link RoomWriteRule} reads on every message. This rule only checks that the pair is well formed.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class StudentPairRule implements AuthorizationRule {

    /** People in a direct room. */
    private static final int PAIR_SIZE = 2;

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        ConversationResponse room = context.room();
        if (room.kind() != RoomKind.STUDENT_PAIR) {
            return Optional.empty();
        }
        List<UUID> members = room.memberIds();
        if (room.courseId() == null || members.size() != PAIR_SIZE || members.get(0).equals(members.get(1))) {
            return Optional.of(DenialReason.NOT_ALLOWED);
        }
        if (!members.contains(context.senderId())) {
            return Optional.of(DenialReason.NOT_A_MEMBER);
        }
        return Optional.empty();
    }
}
