package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import java.util.Optional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Course group rule (HU3/1, T05). It runs before the generic {@link RoomWriteRule} so that a course
 * channel that is not writable is refused as closed (422) rather than as archived (403), and it
 * checks membership first so an outsider learns nothing about the state of the room.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class CourseGroupChannelAuthorizationRule implements AuthorizationRule {

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        final ConversationResponse room = context.room();
        if (room.kind() != RoomKind.GROUP) {
            return Optional.empty();
        }
        if (!room.memberIds().contains(context.senderId())) {
            return Optional.of(DenialReason.NOT_A_MEMBER);
        }
        if (room.canWrite()) {
            return Optional.empty();
        }
        // Read-only because the course is archived, or not writable because it is still a draft.
        return Optional.of(DenialReason.ROOM_CLOSED);
    }
}
