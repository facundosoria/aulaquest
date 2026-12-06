package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Admin support rule (HU3/5, T03 and T05).
 *
 * <p>For a SUPPORT room it requires the sender to be a member and the room to be well formed: the
 * ADMIN who opened it is one of its members. Both the admin and the contacted user may write; a
 * common user cannot create a SUPPORT room, which the conversation policy already refuses. A refusal
 * is 403.</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class AdminSupportAuthorizationRule implements AuthorizationRule {

    /** Channel memberships, to read the roles. */
    private final ChatChannelMemberRepository memberRepository;

    /**
     * Creates the rule.
     *
     * @param members membership repository.
     */
    public AdminSupportAuthorizationRule(final ChatChannelMemberRepository members) {
        this.memberRepository = members;
    }

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        final ConversationResponse room = context.room();
        if (room.kind() != RoomKind.ADMIN_DIRECT) {
            return Optional.empty();
        }
        if (!room.memberIds().contains(context.senderId())) {
            return Optional.of(DenialReason.NOT_A_MEMBER);
        }
        final List<ChatChannelMember> members = memberRepository.findByChannelIdAndLeftAtIsNull(room.id());
        final boolean openedByAnAdmin = members.stream()
                .anyMatch(member -> member.getMemberRole() == ParticipantRole.ADMIN);
        if (!openedByAnAdmin) {
            return Optional.of(DenialReason.NOT_ALLOWED);
        }
        return Optional.empty();
    }
}
