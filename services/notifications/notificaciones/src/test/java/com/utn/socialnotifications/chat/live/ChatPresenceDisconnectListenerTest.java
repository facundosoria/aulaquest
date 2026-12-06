package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.security.Principal;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

class ChatPresenceDisconnectListenerTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final String SESSION_ID = "session-1";

    private ChatPresence presence;
    private ChatPresenceDisconnectListener listener;

    @BeforeEach
    void setUp() {
        presence = mock(ChatPresence.class);
        listener = new ChatPresenceDisconnectListener(presence);
    }

    @Test
    void aSessionThatEndsLeavesEveryChannelItWasIn() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(ChatPresenceInterceptor.CHANNELS_ATTRIBUTE, new LinkedHashSet<>(Set.of(first, second)));

        listener.onDisconnect(event(attributes, principal(USER_ID.toString())));

        verify(presence).markAbsent(first, USER_ID, SESSION_ID);
        verify(presence).markAbsent(second, USER_ID, SESSION_ID);
    }

    @Test
    void aSessionWithoutAnIdentityChangesNothing() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(ChatPresenceInterceptor.CHANNELS_ATTRIBUTE, new LinkedHashSet<>(Set.of(UUID.randomUUID())));

        listener.onDisconnect(event(attributes, null));

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void aSessionWithANonUuidIdentityChangesNothing() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(ChatPresenceInterceptor.CHANNELS_ATTRIBUTE, new LinkedHashSet<>(Set.of(UUID.randomUUID())));

        listener.onDisconnect(event(attributes, principal("not-a-uuid")));

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void aSessionWithoutAttributesChangesNothing() {
        listener.onDisconnect(event(null, principal(USER_ID.toString())));

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void aSessionThatWasInNoChannelChangesNothing() {
        listener.onDisconnect(event(new HashMap<>(), principal(USER_ID.toString())));

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
    }

    private SessionDisconnectEvent event(final Map<String, Object> attributes, final Principal user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        accessor.setSessionId(SESSION_ID);
        accessor.setSessionAttributes(attributes);
        accessor.setUser(user);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return new SessionDisconnectEvent(this, message, SESSION_ID, CloseStatus.NORMAL, user);
    }

    private Principal principal(final String name) {
        return () -> name;
    }
}
