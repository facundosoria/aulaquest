package com.utn.socialnotifications.chat.message;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.directory.AuthorNames;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.service.PresencePort;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MentionFanoutTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID BRUNO = UUID.randomUUID();
    private static final UUID CARLA = UUID.randomUUID();

    private ChatMessageMentionRepository mentions;
    private ChatChannelRepository channels;
    private ChatChannelMemberRepository members;
    private ChatChannelMuteRepository mutes;
    private PresencePort presence;
    private AuthorNames names;
    private ChatBellNotifier bell;
    private MentionFanout fanout;

    @BeforeEach
    void setUp() {
        mentions = mock(ChatMessageMentionRepository.class);
        channels = mock(ChatChannelRepository.class);
        members = mock(ChatChannelMemberRepository.class);
        mutes = mock(ChatChannelMuteRepository.class);
        presence = mock(PresencePort.class);
        names = mock(AuthorNames.class);
        bell = mock(ChatBellNotifier.class);
        fanout = new MentionFanout(mentions, channels, members, mutes, presence, names, bell, null);
    }

    @Test
    void tellsEachMemberMentionedWhoMentionedThemWithALinkToTheMessage() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO, CARLA));
        ChatChannel room = group(true);
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(room));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(names.nameOf(message.getAuthorId())).thenReturn(Optional.of("Ana Alumno"));

        fanout.delivered(message);

        String link = "/chat/courses/" + COURSE + "?message=" + message.getId();
        verify(bell).notifyMention(Organizations.ORG_A, BRUNO, message.getAuthorId(), "Ana Alumno", link);
        verify(bell).notifyMention(Organizations.ORG_A, CARLA, message.getAuthorId(), "Ana Alumno", link);
        // One name per message, not one lookup per person mentioned.
        verify(names, times(1)).nameOf(message.getAuthorId());
    }

    @Test
    void anAuthorUsersCannotNameIsStillTold() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(group(true)));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(names.nameOf(message.getAuthorId())).thenReturn(Optional.empty());

        fanout.delivered(message);

        verify(bell).notifyMention(eq(Organizations.ORG_A), eq(BRUNO), eq(message.getAuthorId()), isNull(), any());
    }

    @Test
    void someoneWhoSilencedTheRoomIsNotToldTheyWereMentioned() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO, CARLA));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(group(true)));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(mutes.findMutedUserIds(message.getChannelId())).thenReturn(List.of(CARLA));

        fanout.delivered(message);

        // Silencing a room (HU3/17) silences its mentions too.
        verify(bell).notifyMention(any(), eq(BRUNO), any(), any(), any());
        verify(bell, never()).notifyMention(any(), eq(CARLA), any(), any(), any());
    }

    @Test
    void anAdminOrGestorMentionedIsNotToldInTheBell() {
        ChatMessage message = message(AuthorRole.STUDENT);
        final UUID admin = UUID.randomUUID();
        final UUID gestor = UUID.randomUUID();
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO, admin, gestor));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(group(true)));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(members.findByChannelIdAndLeftAtIsNull(message.getChannelId())).thenReturn(List.of(
                new ChatChannelMember(UUID.randomUUID(), message.getChannelId(), admin, ParticipantRole.ADMIN,
                        Instant.now()),
                new ChatChannelMember(UUID.randomUUID(), message.getChannelId(), gestor, ParticipantRole.GESTOR,
                        Instant.now())));

        fanout.delivered(message);

        // Admins and gestores have no chat, so a mention does not ring for them.
        verify(bell).notifyMention(any(), eq(BRUNO), any(), any(), any());
        verify(bell, never()).notifyMention(any(), eq(admin), any(), any(), any());
        verify(bell, never()).notifyMention(any(), eq(gestor), any(), any(), any());
    }

    @Test
    void someoneLookingAtTheRoomIsNotToldTheyWereMentioned() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO, CARLA));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(group(true)));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(presence.isViewing(CARLA, message.getChannelId())).thenReturn(true);

        fanout.delivered(message);

        // Carla has the chat open and sees the message arrive, so a bell would only interrupt her.
        verify(bell).notifyMention(any(), eq(BRUNO), any(), any(), any());
        verify(bell, never()).notifyMention(any(), eq(CARLA), any(), any(), any());
    }

    @Test
    void whenEveryoneMentionedSilencedTheRoomUsersIsNotAsked() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(group(true)));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenReturn(true);
        when(mutes.findMutedUserIds(message.getChannelId())).thenReturn(List.of(BRUNO));

        fanout.delivered(message);

        verifyNoInteractions(names, bell);
    }

    @Test
    void someoneWhoLeftTheRoomMeanwhileIsNotTold() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO, CARLA));
        ChatChannel room = group(true);
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(room));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(message.getChannelId(), BRUNO)).thenReturn(true);

        fanout.delivered(message);

        verify(bell).notifyMention(any(), eq(BRUNO), any(), any(), any());
        verify(bell, never()).notifyMention(any(), eq(CARLA), any(), any(), any());
    }

    @Test
    void onlyACourseGroupMentionsAnybody() {
        ChatMessage message = message(AuthorRole.STUDENT);
        ChatChannel direct = ChatFixtures.channel(UUID.randomUUID(), "staff");
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO));
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(direct));

        fanout.delivered(message);

        verifyNoInteractions(bell);
    }

    @Test
    void aRoomThatClosedBeforeModerationAllowedTheMessageTellsNobody() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of(BRUNO));
        ChatChannel room = group(false);
        when(channels.findById(message.getChannelId())).thenReturn(Optional.of(room));

        fanout.delivered(message);

        verifyNoInteractions(bell);
    }

    @Test
    void aMessageThatMentionsNobodyDoesNotReadTheChannel() {
        ChatMessage message = message(AuthorRole.STUDENT);
        when(mentions.mentionedUserIds(message.getId())).thenReturn(List.of());

        fanout.delivered(message);

        verifyNoInteractions(channels, bell);
    }

    @Test
    void theAgentNeverMentionsAnybody() {
        fanout.delivered(message(AuthorRole.AGENT));

        verifyNoInteractions(mentions, channels, bell);
    }

    @Test
    void aBlockedMessageIsNotADelivery() {
        fanout.blocked(message(AuthorRole.STUDENT));

        verifyNoInteractions(mentions, bell);
    }

    private static ChatChannel group(final boolean writable) {
        ChatChannel channel = ChatFixtures.courseChannel(UUID.randomUUID(), "Programación IV", COURSE);
        if (!writable) {
            channel.markDraft();
        }
        return channel;
    }

    private static ChatMessage message(final AuthorRole role) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(UUID.randomUUID())
                .author(UUID.randomUUID(), role)
                .content("@Bruno mirá")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(Instant.parse("2026-10-17T12:00:00Z"))
                .build();
    }
}
