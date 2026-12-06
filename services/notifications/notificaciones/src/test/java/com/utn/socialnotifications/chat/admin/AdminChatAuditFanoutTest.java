package com.utn.socialnotifications.chat.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests of {@link AdminChatAuditFanout} (HU3/5, T06): only an ADMIN message in a support room is
 * audited.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/5 / T06 — Admin chat audit fan-out")
class AdminChatAuditFanoutTest {

    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID RECIPIENT = UUID.randomUUID();

    @Mock
    private ChatChannelRepository channelRepository;

    @Mock
    private ChatChannelMemberRepository memberRepository;

    @Mock
    private AdminChatAuditService audit;

    @InjectMocks
    private AdminChatAuditFanout fanout;

    @Test
    @DisplayName("An ADMIN message in a support room is audited with the motive")
    void anAdminMessageIsAudited() {
        when(channelRepository.findById(CHANNEL)).thenReturn(Optional.of(supportChannel()));
        when(memberRepository.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(
                member(ADMIN, ParticipantRole.ADMIN),
                member(RECIPIENT, ParticipantRole.STUDENT)));

        fanout.delivered(message(ADMIN));

        verify(audit).record(ADMIN, RECIPIENT, CHANNEL, "soporte");
    }

    @Test
    @DisplayName("A message of the contacted user is not audited")
    void aRecipientMessageIsNotAudited() {
        when(channelRepository.findById(CHANNEL)).thenReturn(Optional.of(supportChannel()));
        when(memberRepository.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(List.of(
                member(ADMIN, ParticipantRole.ADMIN),
                member(RECIPIENT, ParticipantRole.STUDENT)));

        fanout.delivered(message(RECIPIENT));

        verify(audit, never()).record(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A message in a non-support channel is not audited")
    void aCourseMessageIsNotAudited() {
        ChatChannel course = ChatChannel.fromPlan(UUID.randomUUID(), "group", new DirectPlan(RoomKind.GROUP,
                UUID.randomUUID(), RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, true, true, true), "group-key",
                Instant.now(), Organizations.ORG_A);
        when(channelRepository.findById(CHANNEL)).thenReturn(Optional.of(course));

        fanout.delivered(message(ADMIN));

        verify(audit, never()).record(any(), any(), any(), any());
    }

    private static ChatChannel supportChannel() {
        ChatChannel channel = ChatChannel.fromPlan(CHANNEL, "ADMIN_DIRECT", new DirectPlan(RoomKind.ADMIN_DIRECT,
                null, RoomAccess.OPEN, ArchiveEffect.UNTOUCHED, false, false, true), "admin-key", Instant.now(), Organizations.ORG_A);
        channel.assignReason("soporte");
        return channel;
    }

    private static ChatChannelMember member(final UUID userId, final ParticipantRole role) {
        return new ChatChannelMember(UUID.randomUUID(), CHANNEL, userId, role, Instant.now());
    }

    private static ChatMessage message(final UUID authorId) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(CHANNEL)
                .author(authorId, AuthorRole.ADMIN)
                .content("hola")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(Instant.now())
                .build();
    }
}
