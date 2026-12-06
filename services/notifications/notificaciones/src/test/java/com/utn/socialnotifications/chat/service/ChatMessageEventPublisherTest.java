package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ChatMessageEventPublisherTest {

    private ObjectMapper objectMapper;
    private ChatChannelMemberRepository membershipRepository;
    private ChatChannelRepository channelRepository;
    private PresencePort presencePort;
    private ChatChannelMuteRepository muteRepository;
    private UnreadWindowService windowService;
    private ChatOutboxWriter outboxWriter;
    private SimpleMeterRegistry meterRegistry;
    private PlatformTransactionManager transactionManager;
    private ChatMessageMentionRepository mentionRepository;
    private ChatMessageEventPublisher publisher;

    @BeforeEach
    void setUp() {
        objectMapper = Jackson2ObjectMapperBuilder.json()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        membershipRepository = mock(ChatChannelMemberRepository.class);
        channelRepository = mock(ChatChannelRepository.class);
        presencePort = mock(PresencePort.class);
        muteRepository = mock(ChatChannelMuteRepository.class);
        windowService = mock(UnreadWindowService.class);
        outboxWriter = mock(ChatOutboxWriter.class);
        meterRegistry = new SimpleMeterRegistry();
        transactionManager = mock(PlatformTransactionManager.class);
        mentionRepository = mock(ChatMessageMentionRepository.class);
        publisher = new ChatMessageEventPublisher(
                membershipRepository,
                channelRepository,
                presencePort,
                muteRepository,
                windowService,
                outboxWriter,
                new ChatNotificationMetrics(meterRegistry),
                transactionManager,
                mentionRepository
        );
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void doesNotNotifyARecipientWhoSilencedTheChannel() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID mutedRecipientId = UUID.randomUUID();
        UUID otherRecipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                ChatFixtures.member(roomId, mutedRecipientId),
                ChatFixtures.member(roomId, otherRecipientId)
        ));
        when(muteRepository.findMutedUserIds(roomId)).thenReturn(List.of(mutedRecipientId));

        publisher.publish(message);

        // The member who silenced the channel gets neither the bell event nor an unread window; the
        // one who did not is untouched, which is what keeps muting a private decision.
        verify(outboxWriter, times(1)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(windowService).record(otherRecipientId, message);
        verify(windowService, never()).record(eq(mutedRecipientId), any());
    }

    @Test
    void adminsAndGestoresGetNoBellEventOrUnreadWindow() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID gestorId = UUID.randomUUID();
        UUID professorId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                new ChatChannelMember(UUID.randomUUID(), roomId, adminId, ParticipantRole.ADMIN, Instant.now()),
                new ChatChannelMember(UUID.randomUUID(), roomId, gestorId, ParticipantRole.GESTOR, Instant.now()),
                new ChatChannelMember(UUID.randomUUID(), roomId, professorId, ParticipantRole.PROFESSOR, Instant.now())
        ));

        publisher.publish(message);

        // Admins and gestores have no chat: only the professor is told.
        verify(outboxWriter, times(1)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(windowService).record(professorId, message);
        verify(windowService, never()).record(eq(adminId), any());
        verify(windowService, never()).record(eq(gestorId), any());
    }

    @Test
    void leavesTheGroupBellOutForSomeoneTheMessageMentions() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID mentionedId = UUID.randomUUID();
        UUID otherRecipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "@Bruno hola", false,
                Instant.now());
        when(channelRepository.findById(roomId))
                .thenReturn(Optional.of(ChatFixtures.courseChannel(roomId, "Programación IV", UUID.randomUUID())));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                ChatFixtures.member(roomId, mentionedId),
                ChatFixtures.member(roomId, otherRecipientId)
        ));
        when(mentionRepository.mentionedUserIds(message.getId())).thenReturn(List.of(mentionedId));

        publisher.publish(message);

        // The mention bell already tells this person; the rest of the group keeps the usual one.
        verify(outboxWriter, times(1)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(windowService).record(otherRecipientId, message);
        verify(windowService, never()).record(eq(mentionedId), any());
    }

    @Test
    void keepsTheGroupBellForSomeoneMentionedWhereNoMentionBellRings() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID mentionedId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "@Bruno hola", false,
                Instant.now());
        ChatChannel readOnly = ChatFixtures.courseChannel(roomId, "Programación IV", UUID.randomUUID());
        readOnly.markDraft();
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(readOnly));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                ChatFixtures.member(roomId, mentionedId)
        ));
        when(mentionRepository.mentionedUserIds(message.getId())).thenReturn(List.of(mentionedId));

        publisher.publish(message);

        // MentionFanout stays quiet in a room that takes no messages, so dropping this bell would leave
        // the person with none.
        verify(outboxWriter, times(1)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(mentionRepository, never()).mentionedUserIds(any());
    }

    @Test
    void asksOnceWhoSilencedTheChannelRatherThanMemberByMember() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                ChatFixtures.member(roomId, UUID.randomUUID()),
                ChatFixtures.member(roomId, UUID.randomUUID()),
                ChatFixtures.member(roomId, UUID.randomUUID())
        ));
        when(muteRepository.findMutedUserIds(roomId)).thenReturn(List.of());

        publisher.publish(message);

        // Every send walks this loop, so the preferences are read once for the channel and not once
        // per member.
        verify(muteRepository, times(1)).findMutedUserIds(roomId);
    }

    @Test
    void enqueuesOneApprovedEventPerRecipientExceptAuthor() throws Exception {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        UUID otherRecipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, authorId),
                ChatFixtures.member(roomId, recipientId),
                ChatFixtures.member(roomId, otherRecipientId)
        ));

        publisher.publish(message);

        ArgumentCaptor<Object> envelopeCaptor = ArgumentCaptor.forClass(Object.class);
        verify(outboxWriter, times(2)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), envelopeCaptor.capture());
        verify(windowService).record(recipientId, message);
        verify(windowService).record(otherRecipientId, message);

        JsonNode firstEnvelope = objectMapper.readTree(objectMapper.writeValueAsString(envelopeCaptor.getAllValues().getFirst()));
        assertEquals(ChatMessageEventPublisher.EVENT_TYPE, firstEnvelope.get("event_type").asText());
        assertEquals(1, firstEnvelope.get("event_version").asInt());
        assertEquals(com.utn.socialnotifications.support.Organizations.ORG_A.toString(),
                firstEnvelope.get("organization_id").asText());
        assertEquals(ChatMessageEventPublisher.STATUS_APPROVED, firstEnvelope.get("payload").get("status").asText());
        assertEquals(recipientId.toString(), firstEnvelope.get("payload").get("recipient_id").asText());
        assertEquals(authorId.toString(), firstEnvelope.get("payload").get("author_id").asText());
        assertEquals(roomId.toString(), firstEnvelope.get("payload").get("room_id").asText());
        assertEquals(ChatMessageEventPublisher.EVENT_TYPE,
                firstEnvelope.get("payload").get("notification_type").asText());
        assertEquals(2.0D, meterRegistry.get(ChatNotificationMetrics.EVENTS_PUBLISHED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "support")
                .counter().count());
    }

    @Test
    void doesNotPublishBlockedMessages() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, " ", true, Instant.now());

        publisher.publish(message);

        verifyNoInteractions(outboxWriter);
        verify(membershipRepository, never()).findByChannelIdAndLeftAtIsNull(roomId);
        verifyNoInteractions(windowService);
    }

    @Test
    void doesNotPublishPendingMessages() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(roomId)
                .author(authorId, AuthorRole.STUDENT)
                .content("hola")
                .moderationStatus(ModerationStatus.PENDING)
                .createdAt(Instant.now())
                .build();

        publisher.publish(message);

        verifyNoInteractions(outboxWriter);
        verify(membershipRepository, never()).findByChannelIdAndLeftAtIsNull(roomId);
        verifyNoInteractions(windowService);
    }

    @Test
    void skipsRecipientViewingTheChannel() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, recipientId)
        ));
        when(presencePort.isViewing(recipientId, roomId)).thenReturn(true);

        publisher.publish(message);

        verifyNoInteractions(outboxWriter);
        verify(windowService, never()).record(recipientId, message);
        assertEquals(1.0D, meterRegistry.get(ChatNotificationMetrics.SUPPRESSED_PRESENCE)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "support")
                .counter().count());
    }

    @Test
    void publishesRecipientNotViewingTheChannel() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, recipientId)
        ));
        when(presencePort.isViewing(recipientId, roomId)).thenReturn(false);

        publisher.publish(message);

        verify(outboxWriter).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(windowService).record(recipientId, message);
        assertEquals(1.0D, meterRegistry.get(ChatNotificationMetrics.EVENTS_PUBLISHED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "support")
                .counter().count());
    }

    @Test
    void publishesWhenPresenceFails() {
        UUID roomId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola", false, Instant.now());
        when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.channel(roomId, "staff")));
        when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                ChatFixtures.member(roomId, recipientId)
        ));
        when(presencePort.isViewing(recipientId, roomId)).thenThrow(new IllegalStateException("down"));

        publisher.publish(message);

        verify(outboxWriter).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                eq("chat_message"), eq(roomId), any());
        verify(windowService).record(recipientId, message);
    }

    @Test
        void aFailingWindowNeverFailsThePublishAndEveryRecipientStillGetsItsOutboxRow() {
            UUID roomId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            UUID firstId = UUID.randomUUID();
            UUID secondId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola",
  false, Instant.now());
            when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.
  channel(roomId, "staff")));
            when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                    ChatFixtures.member(roomId, firstId),
                    ChatFixtures.member(roomId, secondId)
            ));
            doThrow(new IllegalStateException("window down")).when(windowService).record(firstId,
  message);

            assertDoesNotThrow(() -> publisher.publish(message));

            verify(outboxWriter, times(2)).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.
  EVENT_TYPE),
                    eq("chat_message"), eq(roomId), any());
            verify(windowService).record(secondId, message);
        }

        @Test
        void theWindowRunsOnlyAfterCommitWhenATransactionIsActiveAndTheOutboxRowIsEnqueuedBefore()
  {
            UUID roomId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            UUID recipientId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "hola",
  false, Instant.now());
            when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.
  channel(roomId, "staff")));
            when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                    ChatFixtures.member(roomId, recipientId)
            ));
            TransactionSynchronizationManager.initSynchronization();

            publisher.publish(message);

            verify(outboxWriter).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                    eq("chat_message"), eq(roomId), any());
            verifyNoInteractions(windowService);
            List<TransactionSynchronization> registered = TransactionSynchronizationManager.
  getSynchronizations();
            assertEquals(1, registered.size());

            registered.forEach(TransactionSynchronization::afterCommit);

            verify(windowService).record(recipientId, message);
        }

        @Test
        void theWindowRunsInItsOwnNewTransactionAfterCommit() {
            UUID roomId = UUID.randomUUID();
            UUID recipientId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, UUID.randomUUID(),
  "hola", false,
                    Instant.now());
            when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.
  channel(roomId, "staff")));
            when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                    ChatFixtures.member(roomId, recipientId)
            ));

            publisher.publish(message);

            ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.
  forClass(TransactionDefinition.class);
            verify(transactionManager).getTransaction(definition.capture());
            assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, definition.getValue().
  getPropagationBehavior());
            verify(transactionManager).commit(any());
        }

        @Test
        void withoutAnActiveTransactionTheWindowRunsImmediately() {
            UUID roomId = UUID.randomUUID();
            UUID recipientId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, UUID.randomUUID(),
  "hola", false,
                    Instant.now());
            when(channelRepository.findById(roomId)).thenReturn(Optional.of(ChatFixtures.
  channel(roomId, "staff")));
            when(membershipRepository.findByChannelIdAndLeftAtIsNull(roomId)).thenReturn(List.of(
                    ChatFixtures.member(roomId, recipientId)
            ));

            publisher.publish(message);

            verify(windowService).record(recipientId, message);
        }

        @Test
        void publishesBlockedMessageWithCourseId() throws Exception {
            UUID roomId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            UUID courseId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "bad",
  true, Instant.now());
            com.utn.socialnotifications.chat.model.ChatChannel channel = mock(com.utn.
  socialnotifications.chat.model.ChatChannel.class);
            when(channel.getCourseId()).thenReturn(courseId);
            when(channelRepository.findById(roomId)).thenReturn(Optional.of(channel));

            publisher.publishBlocked(message);

            ArgumentCaptor<Object> envelopeCaptor = ArgumentCaptor.forClass(Object.class);
            verify(outboxWriter).enqueue(any(UUID.class), eq("CHAT_MESSAGE_BLOCKED"),
                    eq("chat_message"), eq(roomId), envelopeCaptor.capture());

            JsonNode envelopeNode = objectMapper.readTree(objectMapper.
  writeValueAsString(envelopeCaptor.getValue()));
            assertEquals("CHAT_MESSAGE_BLOCKED", envelopeNode.get("event_type").asText());
            assertEquals(message.getId().toString(), envelopeNode.get("payload").get("message_id").
  asText());
            assertEquals(authorId.toString(), envelopeNode.get("payload").get("sender_id").
  asText());
            assertEquals(roomId.toString(), envelopeNode.get("payload").get("channel_id").asText());
            assertEquals(courseId.toString(), envelopeNode.get("payload").get("course_id").
  asText());
        }

        @Test
        void publishesBlockedMessageWithoutCourseId() throws Exception {
            UUID roomId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            ChatMessage message = ChatFixtures.message(UUID.randomUUID(), roomId, authorId, "bad",
  true, Instant.now());
            when(channelRepository.findById(roomId)).thenReturn(Optional.empty());

            publisher.publishBlocked(message);

            ArgumentCaptor<Object> envelopeCaptor = ArgumentCaptor.forClass(Object.class);
            verify(outboxWriter).enqueue(any(UUID.class), eq("CHAT_MESSAGE_BLOCKED"),
                    eq("chat_message"), eq(roomId), envelopeCaptor.capture());

            JsonNode envelopeNode = objectMapper.readTree(objectMapper.
  writeValueAsString(envelopeCaptor.getValue()));
            assertEquals("CHAT_MESSAGE_BLOCKED", envelopeNode.get("event_type").asText());
            assertEquals(message.getId().toString(), envelopeNode.get("payload").get("message_id").
  asText());
            assertEquals(authorId.toString(), envelopeNode.get("payload").get("sender_id").
  asText());
            assertEquals(roomId.toString(), envelopeNode.get("payload").get("channel_id").asText());
            org.junit.jupiter.api.Assertions.assertTrue(envelopeNode.get("payload").
  get("course_id").isNull());
        }
}
