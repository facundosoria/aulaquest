package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.user.SimpSession;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;

class ChatLiveMetricsTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();

    @Test
    void publishesTheSessionsOfThisReplicaUnderTheNameTheStoryDocuments() {
        Set<SimpUser> connected = Set.of(userWith(2), userWith(1));
        SimpUserRegistry users = mock(SimpUserRegistry.class);
        when(users.getUsers()).thenReturn(connected);
        when(users.getUserCount()).thenReturn(2);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();

        new ChatLiveMetrics(users).bindTo(meters);

        assertEquals(3.0, meters.get("chat.websocket.sessions").gauge().value());
        assertEquals(2.0, meters.get("chat.websocket.users").gauge().value());
        assertEquals(3.0, meters.get("chat.channel.subscriptions").gauge().value());
        assertEquals(1.0, meters.get("chat.channel.subscribed").gauge().value());
    }

    private SimpUser userWith(final int sessions) {
        SimpUser user = mock(SimpUser.class);
        Set<SimpSession> open = new HashSet<>();
        for (int i = 0; i < sessions; i++) {
            open.add(sessionSubscribedTo("/topic/channels/" + CHANNEL_ID, "/user/queue/messages"));
        }
        when(user.getSessions()).thenReturn(open);
        return user;
    }

    private SimpSession sessionSubscribedTo(final String... destinations) {
        SimpSession session = mock(SimpSession.class);
        Set<SimpSubscription> subscriptions = new HashSet<>();
        for (final String destination : destinations) {
            SimpSubscription subscription = mock(SimpSubscription.class);
            when(subscription.getDestination()).thenReturn(destination);
            subscriptions.add(subscription);
        }
        when(session.getSubscriptions()).thenReturn(subscriptions);
        return session;
    }
}
