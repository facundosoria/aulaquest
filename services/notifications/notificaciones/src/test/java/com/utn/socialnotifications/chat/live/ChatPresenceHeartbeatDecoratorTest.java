package com.utn.socialnotifications.chat.live;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.websocket.GatewayHandshakeInterceptor;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

class ChatPresenceHeartbeatDecoratorTest {

    @Test
    void aHeartbeatRenewsEveryChannelOfTheSession() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        ChatPresence presence = mock(ChatPresence.class);
        WebSocketSession session = session(userId, Set.of(channelId));
        ChatUserPresence userPresence = mock(ChatUserPresence.class);
        ChatPresenceHeartbeatDecorator decorator = new ChatPresenceHeartbeatDecorator(
                mock(WebSocketHandler.class), presence, userPresence);

        decorator.handleMessage(session, new TextMessage("\n"));

        verify(presence).markPresent(channelId, userId, "session-1");
        // The raw heartbeat never reaches the STOMP interceptor, so this is the only thing keeping
        // the global presence of an idle session alive (HU3/18).
        verify(userPresence).markOnline(userId);
    }

    @Test
    void aNormalFrameIsNotTreatedAsAHeartbeat() throws Exception {
        ChatPresence presence = mock(ChatPresence.class);
        WebSocketSession session = session(UUID.randomUUID(), Set.of(UUID.randomUUID()));
        ChatUserPresence userPresence = mock(ChatUserPresence.class);
        ChatPresenceHeartbeatDecorator decorator = new ChatPresenceHeartbeatDecorator(
                mock(WebSocketHandler.class), presence, userPresence);

        decorator.handleMessage(session, new TextMessage("SEND\n\n{}"));

        verify(presence, never()).markPresent(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    private static WebSocketSession session(final UUID userId, final Set<UUID> channels) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-1");
        when(session.getAttributes()).thenReturn(Map.of(
                GatewayHandshakeInterceptor.USER_ID_ATTRIBUTE, userId.toString(),
                ChatPresenceInterceptor.CHANNELS_ATTRIBUTE, new LinkedHashSet<>(channels)));
        return session;
    }
}
