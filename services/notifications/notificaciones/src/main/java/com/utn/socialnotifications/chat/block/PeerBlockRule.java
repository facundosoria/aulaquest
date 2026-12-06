package com.utn.socialnotifications.chat.block;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.AuthorizationRule;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendContext;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Rejects a send when the recipient of a student-to-student message has blocked the sender (HU-13 T03).
 *
 * <p>Applies to {@link RoomKind#STUDENT_PAIR} and {@link RoomKind#DIRECT} rooms, and to the first
 * message-request write. {@link RoomKind#FRIEND_GROUP} is not checked here: a block is enforced
 * when the group is created or a member is added, not on later sends in an existing group.</p>
 * <p>The block is directed: A blocking B only prevents B from writing to A — A can still write
 * to B (BR-02).</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 2)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class PeerBlockRule implements AuthorizationRule {

    /** Directed peer blocks. */
    private final ChatUserBlockRepository blocks;

    /**
     * Creates the rule.
     *
     * @param blockRepository directed peer blocks.
     */
    public PeerBlockRule(final ChatUserBlockRepository blockRepository) {
        this.blocks = blockRepository;
    }

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        ConversationResponse room = context.room();
        if (room.kind() != RoomKind.STUDENT_PAIR && room.kind() != RoomKind.DIRECT) {
            return Optional.empty();
        }
        UUID senderId = context.senderId();
        List<UUID> members = room.memberIds();
        Optional<UUID> recipientId = members.stream()
                .filter(id -> !id.equals(senderId))
                .findFirst();
        if (recipientId.isEmpty()) {
            return Optional.empty();
        }
        if (blocks.existsActiveBetween(senderId, recipientId.get())) {
            return Optional.of(DenialReason.PEER_BLOCKED);
        }
        return Optional.empty();
    }
}
