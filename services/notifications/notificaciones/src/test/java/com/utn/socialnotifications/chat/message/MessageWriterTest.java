package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.live.ChatUnreadCounterService;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;

class MessageWriterTest {

    private static final UUID MESSAGE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHANNEL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID AUTHOR = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID PARENT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-10-02T12:00:00Z");

    private ChatChannelMemberRepository members;
    private ChatMessageRepository messages;
    private ChatUnreadCounterService unread;
    private ChatChannelRepository channels;
    private MessageWriter writer;

    @BeforeEach
    void setUp() {
        members = mock(ChatChannelMemberRepository.class);
        messages = mock(ChatMessageRepository.class);
        unread = mock(ChatUnreadCounterService.class);
        channels = mock(ChatChannelRepository.class);
        writer = new MessageWriter(members, messages, unread, Clock.fixed(NOW, ZoneOffset.UTC), channels);
        when(messages.saveAndFlush(any(ChatMessage.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void theAuthorRoleIsTheRoleOfTheMemberInThatChannel() {
        memberWithRole(ParticipantRole.PROFESSOR);

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "hello",
                ModerationStatus.ALLOWED, NOW));

        ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages).saveAndFlush(saved.capture());
        assertEquals(stored, saved.getValue());
        assertEquals(MESSAGE, stored.getId());
        assertEquals(CHANNEL, stored.getChannelId());
        assertEquals(AUTHOR, stored.getAuthorId());
        assertEquals(AuthorRole.PROFESSOR, stored.getAuthorRole());
        assertEquals("hello", stored.getContent());
        assertEquals(ModerationStatus.ALLOWED, stored.getModerationStatus());
        assertEquals(NOW, stored.getCreatedAt());
        assertEquals(ReplyType.DIRECT, stored.getReplyType());
    }

    @Test
    void aBlockedMessageIsStoredWithTheBlockedStatus() {
        memberWithRole(ParticipantRole.STUDENT);

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "bad",
                ModerationStatus.BLOCKED, NOW));

        assertEquals(ModerationStatus.BLOCKED, stored.getModerationStatus());
    }

    @Test
    void someoneWhoIsNotAnActiveMemberIsRefusedAndNothingIsStored() {
        when(members.findByChannelIdAndUserIdAndLeftAtIsNull(CHANNEL, AUTHOR)).thenReturn(Optional.empty());

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "hello",
                        ModerationStatus.ALLOWED, NOW)));

        assertEquals(DenialReason.NOT_A_MEMBER, denied.reason());
        verifyNoInteractions(messages);
    }

    @Test
    void theClientIdOfTheRetryIsStoredWithTheMessage() {
        memberWithRole(ParticipantRole.STUDENT);

        ChatMessage stored = writer.write(new NewMessage(MESSAGE, CHANNEL, AUTHOR, "hello",
                ModerationStatus.ALLOWED, NOW, "c-1", null, ReplyType.DIRECT));

        assertEquals("c-1", stored.getClientMessageId());
    }

    @Test
    void aBroadcastMessageIsStoredWithItsCampaign() {
        memberWithRole(ParticipantRole.PROFESSOR);
        final UUID campaign = UUID.randomUUID();

        ChatMessage stored = writer.write(new NewMessage(MESSAGE, CHANNEL, AUTHOR, "aviso",
                ModerationStatus.ALLOWED, NOW, "c-1", null, ReplyType.DIRECT, null, null, campaign));

        assertEquals(campaign, stored.getBroadcastId());
        assertTrue(stored.isBroadcast());
    }

    @Test
    void aMessageTypedInTheRoomCarriesNoCampaign() {
        memberWithRole(ParticipantRole.STUDENT);

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "hello",
                ModerationStatus.ALLOWED, NOW));

        assertEquals(null, stored.getBroadcastId());
        assertFalse(stored.isBroadcast());
    }

    @Test
    void aThreadReplyIsStoredWithItsParentAndCountedOnTheRoot() {
        memberWithRole(ParticipantRole.STUDENT);
        ChatMessage root = parentMessage();
        when(messages.findById(PARENT)).thenReturn(Optional.of(root));

        ChatMessage stored = writer.write(reply(ReplyType.THREAD_REPLY, ModerationStatus.ALLOWED));

        assertEquals(PARENT, stored.getParentMessageId());
        assertEquals(ReplyType.THREAD_REPLY, stored.getReplyType());
        assertEquals(1, root.getThreadReplyCount());
        assertTrue(root.isThreadRoot());
        verify(messages).save(root);
    }

    @Test
    void aQuoteIsStoredWithItsParentButIsNotCountedAsAThreadReply() {
        memberWithRole(ParticipantRole.STUDENT);
        ChatMessage quoted = parentMessage();
        when(messages.findById(PARENT)).thenReturn(Optional.of(quoted));

        ChatMessage stored = writer.write(reply(ReplyType.QUOTE, ModerationStatus.ALLOWED));

        assertEquals(ReplyType.QUOTE, stored.getReplyType());
        assertEquals(0, quoted.getThreadReplyCount());
        assertFalse(quoted.isThreadRoot());
        verify(messages, never()).save(any());
    }

    @Test
    void aReplyThatIsNotInTheRoomYetDoesNotCountUntilItIsDelivered() {
        memberWithRole(ParticipantRole.STUDENT);
        ChatMessage root = parentMessage();
        when(messages.findById(PARENT)).thenReturn(Optional.of(root));

        writer.write(reply(ReplyType.THREAD_REPLY, ModerationStatus.PENDING));
        writer.write(reply(ReplyType.THREAD_REPLY, ModerationStatus.BLOCKED));

        assertEquals(0, root.getThreadReplyCount());
        verify(messages, never()).save(any());
    }

    @Test
    void find_by_id_delegates_to_repository() {
        ChatMessage message = parentMessage();
        when(messages.findById(PARENT)).thenReturn(Optional.of(message));

        assertEquals(Optional.of(message), writer.findById(PARENT));
    }

    @Test
    void save_and_flush_records_delivery_for_visible_message() {
        ChatMessage message = parentMessage();

        ChatMessage stored = writer.saveAndFlush(message);

        assertEquals(message, stored);
        verify(messages).saveAndFlush(message);
        verify(unread).onMessageDelivered(message, NOW);
    }

    @Test
    void studentPairChannelYieldsSocialRetentionClass() {
        memberWithRole(ParticipantRole.STUDENT);
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getRoomKind()).thenReturn(RoomKind.STUDENT_PAIR);
        when(channels.findById(CHANNEL)).thenReturn(Optional.of(channel));

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "social",
                ModerationStatus.ALLOWED, NOW));

        assertEquals(RetentionClass.SOCIAL, stored.getRetentionClass());
        assertFalse(stored.isRetainedByIncident());
    }

    @Test
    void studentTeacherChannelYieldsAcademicRetentionClass() {
        memberWithRole(ParticipantRole.STUDENT);
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getRoomKind()).thenReturn(RoomKind.STUDENT_TEACHER);
        when(channels.findById(CHANNEL)).thenReturn(Optional.of(channel));

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "academic question",
                ModerationStatus.ALLOWED, NOW));

        assertEquals(RetentionClass.ACADEMIC, stored.getRetentionClass());
    }

    @Test
    void staffChannelYieldsAcademicRetentionClass() {
        memberWithRole(ParticipantRole.ADMIN);
        ChatChannel channel = mock(ChatChannel.class);
        when(channel.getRoomKind()).thenReturn(RoomKind.STAFF);
        when(channels.findById(CHANNEL)).thenReturn(Optional.of(channel));

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "staff message",
                ModerationStatus.ALLOWED, NOW));

        assertEquals(RetentionClass.ACADEMIC, stored.getRetentionClass());
    }

    @Test
    void agentAuthorYieldsAiRetentionClass() {
        assertEquals(RetentionClass.AI, writer.resolveRetentionClass(CHANNEL, AuthorRole.AGENT));
    }

    @Test
    void unresolvedChannelYieldsAcademicRetentionClassAsDefensiveFallback() {
        memberWithRole(ParticipantRole.STUDENT);
        when(channels.findById(CHANNEL)).thenReturn(Optional.empty());

        ChatMessage stored = writer.write(NewMessage.direct(MESSAGE, CHANNEL, AUTHOR, "fallback message",
                ModerationStatus.ALLOWED, NOW));

        assertEquals(RetentionClass.ACADEMIC, stored.getRetentionClass());
    }

    private void memberWithRole(final ParticipantRole role) {
        ChatChannelMember member = mock(ChatChannelMember.class);
        when(member.getMemberRole()).thenReturn(role);
        when(members.findByChannelIdAndUserIdAndLeftAtIsNull(CHANNEL, AUTHOR)).thenReturn(Optional.of(member));
    }

    private static NewMessage reply(final ReplyType type, final ModerationStatus status) {
        return new NewMessage(UUID.randomUUID(), CHANNEL, AUTHOR, "reply", status, NOW, null, PARENT, type);
    }

    private static ChatMessage parentMessage() {
        return ChatMessage.builder()
                .id(PARENT)
                .channelId(CHANNEL)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("root")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(NOW)
                .build();
    }
}
