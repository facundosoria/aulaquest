package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatUnreadWindow;
import com.utn.socialnotifications.chat.model.ChatUnreadWindowId;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatUnreadWindowRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Constructor;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

class UnreadWindowServiceTest {

    private ChatChannelRepository channels;
    private ChatUnreadWindowRepository windows;
    private ApplicationEventPublisher events;
    private SimpleMeterRegistry meterRegistry;
    private UnreadWindowService service;

    @BeforeEach
    void set_up() {
        channels = mock(ChatChannelRepository.class);
        windows = mock(ChatUnreadWindowRepository.class);
        events = mock(ApplicationEventPublisher.class);
        meterRegistry = new SimpleMeterRegistry();
        service = new UnreadWindowService(channels, windows, events, new ChatNotificationMetrics(meterRegistry),
                Duration.ofMinutes(2));
    }

    @Test
    void records_twenty_messages_in_one_pair_and_uses_configured_duration() {
        UUID channel_id = UUID.randomUUID();
        UUID recipient_id = UUID.randomUUID();
        UUID sender_id = UUID.randomUUID();
        Instant created_at = Instant.parse("2026-10-05T10:00:00Z");
        ChatChannel channel = ChatFixtures.channel(channel_id, "staff");
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), channel_id, sender_id, "hola", false, created_at);
        when(channels.findByIdForUpdate(channel_id)).thenReturn(Optional.of(channel));
        when(windows.increment(recipient_id, channel_id, sender_id)).thenReturn(1);

        for (int count = 0; count < 20; count++) {
            service.record(recipient_id, message);
        }

        verify(windows, times(20)).increment(recipient_id, channel_id, sender_id);
        verify(windows, never()).save(any());
    }

    @Test
    void two_conversations_for_the_same_recipient_expire_as_two_events() {
        UUID recipient_id = UUID.randomUUID();
        UUID first_channel_id = UUID.randomUUID();
        UUID second_channel_id = UUID.randomUUID();
        ChatUnreadWindow first = window(recipient_id, first_channel_id, UUID.randomUUID(), RoomKind.STAFF, 2);
        ChatUnreadWindow second = window(recipient_id, second_channel_id, UUID.randomUUID(), RoomKind.GROUP, 3);
        when(windows.find_expired(any(Instant.class))).thenReturn(List.of(first, second));
        when(windows.claim_expired(eq(recipient_id), eq(first_channel_id), any(Instant.class))).thenReturn(1);
        when(windows.claim_expired(eq(recipient_id), eq(second_channel_id), any(Instant.class))).thenReturn(1);

        int closed = service.expire_overdue();

        assertEquals(2, closed);
        ArgumentCaptor<ChatUnreadWindowExpired> event = ArgumentCaptor.forClass(ChatUnreadWindowExpired.class);
        verify(events, times(2)).publishEvent(event.capture());
        assertEquals(List.of(first_channel_id, second_channel_id),
                event.getAllValues().stream().map(ChatUnreadWindowExpired::channel_id).toList());
    }

    @Test
    void expired_window_publishes_one_event_with_the_accumulated_count() {
        UUID recipient_id = UUID.randomUUID();
        UUID channel_id = UUID.randomUUID();
        UUID sender_id = UUID.randomUUID();
        ChatUnreadWindow window = window(recipient_id, channel_id, sender_id, RoomKind.STAFF, 20);
        when(windows.find_expired(any(Instant.class))).thenReturn(List.of(window));
        when(windows.claim_expired(eq(recipient_id), eq(channel_id), any(Instant.class))).thenReturn(1);

        int closed = service.expire_overdue();

        assertEquals(1, closed);
        ArgumentCaptor<ChatUnreadWindowExpired> event = ArgumentCaptor.forClass(ChatUnreadWindowExpired.class);
        verify(events).publishEvent(event.capture());
        assertEquals(recipient_id, event.getValue().recipient_id());
        assertEquals(channel_id, event.getValue().channel_id());
        assertEquals(sender_id, event.getValue().sender_id());
        assertEquals(20, event.getValue().unread_count());
        assertEquals(19.0D, meterRegistry.get(ChatNotificationMetrics.GROUPING_EVENTS_SAVED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "support")
                .counter().count());
    }

    @Test
    void cancelled_window_is_not_published() {
        UUID recipient_id = UUID.randomUUID();
        UUID channel_id = UUID.randomUUID();
        ChatUnreadWindow window = window(recipient_id, channel_id, UUID.randomUUID(), RoomKind.GROUP, 2);
        when(windows.findById(new ChatUnreadWindowId(recipient_id, channel_id))).thenReturn(Optional.of(window));
        when(windows.delete_by_recipient_id_and_channel_id(recipient_id, channel_id)).thenReturn(1);

        service.cancel(recipient_id, channel_id);
        int closed = service.expire_overdue();

        verify(windows).delete_by_recipient_id_and_channel_id(recipient_id, channel_id);
        assertEquals(0, closed);
        verify(events, never()).publishEvent(any());
        assertEquals(1.0D, meterRegistry.get(ChatNotificationMetrics.UNREAD_WINDOWS_CANCELLED)
                .tag(ChatNotificationMetrics.TAG_CHANNEL_TYPE, "course_group")
                .counter().count());
    }

    @Test
    void missing_channel_does_not_open_a_window() {
        UUID channel_id = UUID.randomUUID();
        UUID recipient_id = UUID.randomUUID();
        ChatMessage message = ChatFixtures.message(UUID.randomUUID(), channel_id, UUID.randomUUID(), "hola", false,
                Instant.now());
        when(channels.findByIdForUpdate(channel_id)).thenReturn(Optional.empty());

        service.record(recipient_id, message);

        verify(windows, never()).increment(any(), any(), any());
        verify(windows, never()).save(any());
    }

    private ChatUnreadWindow window(final UUID recipient_id,
                                      final UUID channel_id,
                                      final UUID sender_id,
                                      final RoomKind room_kind,
                                      final int unread_count) {
        ChatUnreadWindow window = new_window();
        ReflectionTestUtils.setField(window, "recipient_id", recipient_id);
        ReflectionTestUtils.setField(window, "channel_id", channel_id);
        ReflectionTestUtils.setField(window, "sender_id", sender_id);
        ReflectionTestUtils.setField(window, "room_kind", room_kind);
        ReflectionTestUtils.setField(window, "unread_count", unread_count);
        ReflectionTestUtils.setField(window, "window_started_at", Instant.parse("2026-10-05T10:00:00Z"));
        ReflectionTestUtils.setField(window, "expires_at", Instant.parse("2026-10-05T10:02:00Z"));
        return window;
    }

    private ChatUnreadWindow new_window() {
        try {
            Constructor<ChatUnreadWindow> constructor = ChatUnreadWindow.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Could not create unread window test fixture", ex);
        }
    }
}
