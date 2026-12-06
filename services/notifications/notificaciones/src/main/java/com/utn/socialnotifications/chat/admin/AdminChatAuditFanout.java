package com.utn.socialnotifications.chat.admin;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.message.MessageFanout;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Audits every message an ADMIN writes in a support channel (HU3/5, T06).
 *
 * <p>It is a {@link MessageFanout}, so it runs after the send path committed and never blocks or
 * undoes the store. Only the ADMIN side is audited; a reply of the contacted user is not an
 * administrative action.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class AdminChatAuditFanout implements MessageFanout {

    /** Channels. */
    private final ChatChannelRepository channelRepository;

    /** Memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Audit trail. */
    private final AdminChatAuditService audit;

    /**
     * Creates the fan-out.
     *
     * @param channels channel repository.
     * @param members membership repository.
     * @param auditService audit trail.
     */
    public AdminChatAuditFanout(final ChatChannelRepository channels,
                                final ChatChannelMemberRepository members,
                                final AdminChatAuditService auditService) {
        this.channelRepository = channels;
        this.memberRepository = members;
        this.audit = auditService;
    }

    @Override
    public void delivered(final ChatMessage message) {
        channelRepository.findById(message.getChannelId())
                .filter(channel -> channel.getRoomKind() == RoomKind.ADMIN_DIRECT)
                .ifPresent(channel -> {
                    final List<ChatChannelMember> active =
                            memberRepository.findByChannelIdAndLeftAtIsNull(channel.getId());
                    final boolean authorIsAdmin = active.stream().anyMatch(member ->
                            member.getUserId().equals(message.getAuthorId())
                                    && member.getMemberRole() == ParticipantRole.ADMIN);
                    if (authorIsAdmin) {
                        final UUID recipient = active.stream()
                                .filter(member -> !member.getUserId().equals(message.getAuthorId()))
                                .map(ChatChannelMember::getUserId)
                                .findFirst()
                                .orElse(null);
                        audit.record(message.getAuthorId(), recipient, channel.getId(), channel.getReason());
                    }
                });
    }
}
