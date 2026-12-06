package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.MessagingException;

/** Who may say they are typing, how long it lasts and how often it is told. */
class ChatTypingControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);
    private final ChatTypingRateLimiter limiter = mock(ChatTypingRateLimiter.class);
    private final ChatTypingController controller = new ChatTypingController(members, events, limiter,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID channel = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channel, user)).thenReturn(true);
        when(limiter.allow(user, channel)).thenReturn(true);
        when(limiter.allowStop(user, channel)).thenReturn(true);
    }

    @Test
    void aMemberTypingIsToldForThreeSeconds() {
        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(true));

        final TypingEvent event = published();
        assertThat(event.typing()).isTrue();
        assertThat(event.userId()).isEqualTo(user);
        assertThat(event.expiresAt()).isEqualTo(NOW.plusSeconds(3));
    }

    @Test
    void anEmptyFrameMeansTyping() {
        controller.typing(channel, principal(user.toString()), null);
        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(null));

        verify(events, times(2)).publishNow(eq(channel), any());
    }

    @Test
    void stoppingIsToldAtOnceEvenWhenTheLimitIsReached() {
        when(limiter.allow(user, channel)).thenReturn(false);

        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(false));

        final TypingEvent event = published();
        assertThat(event.typing()).isFalse();
        assertThat(event.expiresAt()).isEqualTo(NOW);
    }

    @Test
    void typingTooOftenIsNotRepeated() {
        when(limiter.allow(user, channel)).thenReturn(false);

        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(true));

        verify(events, never()).publishNow(any(), any());
    }

    @Test
    void stoppingTooOftenIsNotRepeated() {
        when(limiter.allowStop(user, channel)).thenReturn(false);

        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(false));

        verify(events, never()).publishNow(any(), any());
    }

    @Test
    void aFrameThatIsDroppedCostsNoMembershipLookup() {
        when(limiter.allow(user, channel)).thenReturn(false);
        when(limiter.allowStop(user, channel)).thenReturn(false);

        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(true));
        controller.typing(channel, principal(user.toString()), new ChatTypingController.TypingRequest(false));

        verifyNoInteractions(members);
    }

    @Test
    void onlyAKnownMemberMayType() {
        final UUID stranger = UUID.randomUUID();
        when(limiter.allow(stranger, channel)).thenReturn(true);
        final ChatTypingController.TypingRequest typing = new ChatTypingController.TypingRequest(true);

        assertThrows(MessagingException.class, () -> controller.typing(channel, principal(stranger.toString()), typing));
        assertThrows(MessagingException.class, () -> controller.typing(channel, null, typing));
        assertThrows(MessagingException.class, () -> controller.typing(channel, principal(null), typing));
        assertThrows(MessagingException.class, () -> controller.typing(channel, principal(" "), typing));
        assertThrows(MessagingException.class, () -> controller.typing(channel, principal("not-a-uuid"), typing));
        verify(events, never()).publishNow(any(), any());
    }

    private TypingEvent published() {
        final ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishNow(eq(channel), event.capture());
        return (TypingEvent) event.getValue();
    }

    private static Principal principal(final String name) {
        return () -> name;
    }
}
