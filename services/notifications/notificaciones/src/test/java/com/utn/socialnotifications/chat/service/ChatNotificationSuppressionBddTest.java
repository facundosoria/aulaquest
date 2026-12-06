package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.AuthorizationChain;
import com.utn.socialnotifications.chat.message.ContentGate;
import com.utn.socialnotifications.chat.message.MentionStage;
import com.utn.socialnotifications.chat.message.MessageFanout;
import com.utn.socialnotifications.chat.message.MessageNotifications;
import com.utn.socialnotifications.chat.message.MessageWriter;
import com.utn.socialnotifications.chat.message.ModerationPort;
import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.NewMessage;
import com.utn.socialnotifications.chat.message.RejectionMetrics;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.SendOutcome;
import com.utn.socialnotifications.chat.message.SendPrecheck;
import com.utn.socialnotifications.chat.message.TextOnlyFilter;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadStage;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.ChatUnreadWindow;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.repository.ChatUnreadWindowRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

class ChatNotificationSuppressionBddTest {

    private static final Instant now = Instant.parse("2026-10-07T10:00:00Z");
    private static final Clock clock = Clock.fixed(now.plus(Duration.ofMinutes(2)), ZoneOffset.UTC);

    @Nested
    class NotificationEvents {

        @Test
        void given_recipient_absent_when_allowed_message_is_sent_then_notification_event_is_queued() {
            PublisherFixture fx = new PublisherFixture();
            when(fx.presence.isViewing(fx.recipient_id, fx.channel_id)).thenReturn(false);

            fx.publisher.publish(fx.allowed_message());

            verify(fx.outbox).enqueue(any(UUID.class), eq(ChatMessageEventPublisher.EVENT_TYPE),
                    eq("chat_message"), eq(fx.channel_id), any());
            verify(fx.windows).record(eq(fx.recipient_id), any(ChatMessage.class));
        }

        @Test
        void given_recipient_present_when_allowed_message_is_sent_then_no_notification_event_is_queued() {
            PublisherFixture fx = new PublisherFixture();
            when(fx.presence.isViewing(fx.recipient_id, fx.channel_id)).thenReturn(true);

            fx.publisher.publish(fx.allowed_message());

            verifyNoInteractions(fx.outbox);
            verify(fx.windows, never()).record(any(), any());
        }

        @Test
        void given_message_pending_moderation_when_it_is_processed_then_no_notification_event_is_queued() {
            PublisherFixture fx = new PublisherFixture();

            fx.publisher.publish(fx.pending_message());

            verifyNoInteractions(fx.outbox, fx.windows);
        }
    }

    @Nested
    class WindowEvents {

        @Test
        void given_burst_of_messages_when_window_expires_then_one_grouped_event_is_published() {
            WindowFixture fx = new WindowFixture();
            ChatUnreadWindow window = new ChatUnreadWindow(fx.recipient_id, fx.channel_id, fx.sender_id,
                    RoomKind.STAFF, now, now.plus(Duration.ofMinutes(2)));
            set_unread_count(window, 5);
            when(fx.windows.find_expired(clock.instant())).thenReturn(List.of(window));
            when(fx.windows.claim_expired(fx.recipient_id, fx.channel_id, clock.instant())).thenReturn(1);

            int closed = fx.service.expire_overdue();

            assertEquals(1, closed);
            ArgumentCaptor<ChatUnreadWindowExpired> event = ArgumentCaptor.forClass(ChatUnreadWindowExpired.class);
            verify(fx.events).publishEvent(event.capture());
            assertEquals(5, event.getValue().unread_count());
            assertEquals(fx.channel_id, event.getValue().channel_id());
        }

        @Test
        void given_recipient_reads_before_expiry_when_window_is_swept_then_no_grouped_event_is_published() {
            WindowFixture fx = new WindowFixture();
            when(fx.windows.delete_by_recipient_id_and_channel_id(fx.recipient_id, fx.channel_id)).thenReturn(1);
            when(fx.windows.find_expired(clock.instant())).thenReturn(List.of());

            fx.service.cancel(fx.recipient_id, fx.channel_id);
            int closed = fx.service.expire_overdue();

            assertEquals(0, closed);
            verify(fx.events, never()).publishEvent(any());
        }
    }

    @Nested
    class DeferredModeration {

        @Test
        void given_pending_message_when_verdict_resolves_allowed_then_message_is_delivered() {
            SendFixture fx = new SendFixture();
            when(fx.moderation.moderate(any(), eq("slow"), any())).thenReturn(ModerationVerdict.DEFERRED);
            when(fx.conversations.access(fx.channel_id, fx.sender_id)).thenReturn(fx.room());

            SendOutcome pending = fx.use_case.submit(new SendMessageCommand(fx.channel_id, fx.sender_id, "slow"));
            when(fx.writer.findById(pending.message().getId())).thenReturn(Optional.of(pending.message()));

            fx.use_case.applyDeferredAllowed(pending.message().getId());

            assertEquals(ModerationStatus.ALLOWED, pending.message().getModerationStatus());
            verify(fx.fanout).delivered(pending.message());
        }

        @Test
        void given_pending_message_when_verdict_resolves_blocked_then_message_is_never_delivered() {
            SendFixture fx = new SendFixture();
            when(fx.moderation.moderate(any(), eq("slow"), any())).thenReturn(ModerationVerdict.DEFERRED);
            when(fx.conversations.access(fx.channel_id, fx.sender_id)).thenReturn(fx.room());

            SendOutcome pending = fx.use_case.submit(new SendMessageCommand(fx.channel_id, fx.sender_id, "slow"));
            when(fx.writer.findById(pending.message().getId())).thenReturn(Optional.of(pending.message()));

            fx.use_case.applyDeferredBlocked(pending.message().getId(), true);

            assertEquals(ModerationStatus.BLOCKED, pending.message().getModerationStatus());
            assertTrue(pending.message().isRetained());
            verify(fx.fanout, never()).delivered(any());
            verify(fx.fanout).blocked(pending.message());
        }
    }

    private static void set_unread_count(final ChatUnreadWindow window, final int unread_count) {
        org.springframework.test.util.ReflectionTestUtils.setField(window, "unread_count", unread_count);
    }

    private static final class PublisherFixture {

        private final UUID channel_id = UUID.randomUUID();
        private final UUID sender_id = UUID.randomUUID();
        private final UUID recipient_id = UUID.randomUUID();
        private final ChatChannelMemberRepository memberships = mock(ChatChannelMemberRepository.class);
        private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
        private final PresencePort presence = mock(PresencePort.class);
        private final ChatChannelMuteRepository mutes = mock(ChatChannelMuteRepository.class);
        private final UnreadWindowService windows = mock(UnreadWindowService.class);
        private final ChatOutboxWriter outbox = mock(ChatOutboxWriter.class);
        private final ChatMessageEventPublisher publisher;

        private PublisherFixture() {
            ChatChannel channel = ChatFixtures.channel(channel_id, "staff");
            when(channels.findById(channel_id)).thenReturn(Optional.of(channel));
            when(memberships.findByChannelIdAndLeftAtIsNull(channel_id)).thenReturn(List.of(
                    ChatFixtures.member(channel_id, sender_id),
                    ChatFixtures.member(channel_id, recipient_id)
            ));
            when(mutes.findMutedUserIds(channel_id)).thenReturn(List.of());
            publisher = new ChatMessageEventPublisher(memberships, channels, presence, mutes, windows, outbox,
                    new ChatNotificationMetrics(new SimpleMeterRegistry()),
                    mock(PlatformTransactionManager.class), mock(ChatMessageMentionRepository.class));
        }

        private ChatMessage allowed_message() {
            return ChatFixtures.message(UUID.randomUUID(), channel_id, sender_id, "hola", false, now);
        }

        private ChatMessage pending_message() {
            return ChatMessage.builder()
                    .id(UUID.randomUUID())
                    .channelId(channel_id)
                    .author(sender_id, AuthorRole.STUDENT)
                    .content("slow")
                    .moderationStatus(ModerationStatus.PENDING)
                    .createdAt(now)
                    .build();
        }
    }

    private static final class WindowFixture {

        private final UUID channel_id = UUID.randomUUID();
        private final UUID recipient_id = UUID.randomUUID();
        private final UUID sender_id = UUID.randomUUID();
        private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
        private final ChatUnreadWindowRepository windows = mock(ChatUnreadWindowRepository.class);
        private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        private final UnreadWindowService service = new UnreadWindowService(channels, windows, events,
                new ChatNotificationMetrics(new SimpleMeterRegistry()), Duration.ofMinutes(2), clock);
    }

    private static final class SendFixture {

        private final UUID channel_id = UUID.randomUUID();
        private final UUID sender_id = UUID.randomUUID();
        private final ConversationService conversations = mock(ConversationService.class);
        private final ModerationPort moderation = mock(ModerationPort.class);
        private final MessageWriter writer = mock(MessageWriter.class);
        private final ThreadStage thread = mock(ThreadStage.class);
        private final MessageFanout fanout = mock(MessageFanout.class);
        private final SendMessageUseCase use_case;

        private SendFixture() {
            when(thread.require(any(), any(), any(), any())).thenReturn(ThreadContext.empty());
            when(writer.write(any(NewMessage.class))).thenAnswer(call -> stored_from(call.getArgument(0)));
            MessageNotifications notifications = new MessageNotifications(List.of(fanout),
                    mock(ChatMessageEventPublisher.class), new ChatNotificationMetrics(new SimpleMeterRegistry()),
                    new MentionStage(mock(ChatMessageMentionRepository.class)));
            use_case = new SendMessageUseCase(
                    new SendPrecheck(authorId -> { }, conversations,
                            new AuthorizationChain(List.of(ctx -> Optional.empty()))),
                    new ContentGate(new TextOnlyFilter(), new RejectionMetrics(new SimpleMeterRegistry())),
                    thread,
                    moderation,
                    writer,
                    notifications,
                    Clock.fixed(now, ZoneOffset.UTC));
        }

        private ConversationResponse room() {
            return new ConversationResponse(channel_id, RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN,
                    true, null, List.of(sender_id));
        }

        private static ChatMessage stored_from(final NewMessage message) {
            return ChatMessage.builder()
                    .id(message.id())
                    .channelId(message.channelId())
                    .author(message.authorId(), AuthorRole.STUDENT)
                    .content(message.content())
                    .moderationStatus(message.status())
                    .clientMessageId(message.clientMessageId())
                    .createdAt(message.createdAt())
                    .replyTo(message.parentMessageId(), message.replyType() == null ? ReplyType.DIRECT : message.replyType())
                    .build();
        }
    }
}
