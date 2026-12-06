package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ChatPresenceInterceptorTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String SESSION_ID = "session-1";
    private static final String OTHER_SESSION_ID = "session-2";

    private ChatPresence presence;
    private ChatUserPresence userPresence;
    private ChatPresenceInterceptor interceptor;
    private Map<String, Object> session;

    @BeforeEach
    void setUp() {
        presence = mock(ChatPresence.class);
        userPresence = mock(ChatUserPresence.class);
        interceptor = new ChatPresenceInterceptor(presence, userPresence);
        session = new HashMap<>();
    }

    @Test
    void anyFrameOfAnIdentifiedSessionKeepsThePersonOnline() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/channels/" + CHANNEL_ID), null);

        verify(userPresence).markOnline(USER_ID);
    }

    @Test
    void aSessionThatSubscribedToNothingIsStillOnline() {
        // Being online is not about having a room open: somebody with the application open and no
        // subscription yet still shows a green dot (HU3/18).
        interceptor.preSend(frame(StompCommand.SEND, "/app/channels/" + CHANNEL_ID + "/send"), null);

        verify(userPresence).markOnline(USER_ID);
        verify(presence, never()).markPresent(any(), any(), any());
    }

    @Test
    void subscribingPutsSomebodyInTheRoom() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/channels/" + CHANNEL_ID), null);

        verify(presence).markPresent(CHANNEL_ID, USER_ID, SESSION_ID);
    }

    @Test
    void aLaterFrameOfTheSameSessionKeepsThemThere() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/channels/" + CHANNEL_ID), null);
        interceptor.preSend(frame(StompCommand.SEND, "/app/channels/" + CHANNEL_ID + "/send"), null);

        verify(presence, times(2)).markPresent(CHANNEL_ID, USER_ID, SESSION_ID);
    }

    @Test
    void unsubscribingTakesSomebodyOutOfTheRoomAndLaterFramesDoNotBringThemBack() {
        interceptor.preSend(subscribe("sub-0", CHANNEL_ID), null);
        interceptor.preSend(unsubscribe("sub-0"), null);
        interceptor.preSend(frame(StompCommand.SEND, "/app/channels/" + CHANNEL_ID + "/send"), null);

        // Closing a chat leaves its room at once, instead of staying in it while the panel is connected.
        verify(presence).markAbsent(CHANNEL_ID, USER_ID, SESSION_ID);
        verify(presence, times(1)).markPresent(CHANNEL_ID, USER_ID, SESSION_ID);
    }

    @Test
    void closingOneOfTwoSubscriptionsToTheSameRoomKeepsSomebodyInIt() {
        interceptor.preSend(subscribe("sub-0", CHANNEL_ID), null);
        interceptor.preSend(subscribe("sub-1", CHANNEL_ID), null);
        interceptor.preSend(unsubscribe("sub-0"), null);

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void closingTheRoomInOneSessionNamesOnlyThatSessionWhenAnotherOneKeepsIt() {
        // Phone and laptop of the same person: each leaves under its own session id, which is what lets
        // ChatPresence keep the person in the room while the other session still has it open.
        Map<String, Object> laptop = new HashMap<>();
        interceptor.preSend(subscribe("sub-0", CHANNEL_ID), null);
        interceptor.preSend(subscribeFrom(laptop, OTHER_SESSION_ID, "sub-0", CHANNEL_ID), null);

        interceptor.preSend(unsubscribe("sub-0"), null);

        verify(presence).markAbsent(CHANNEL_ID, USER_ID, SESSION_ID);
        verify(presence, never()).markAbsent(CHANNEL_ID, USER_ID, OTHER_SESSION_ID);
        verify(presence).markPresent(CHANNEL_ID, USER_ID, OTHER_SESSION_ID);
    }

    @Test
    void unsubscribingFromOneRoomLeavesTheOthers() {
        UUID other = UUID.randomUUID();
        interceptor.preSend(subscribe("sub-0", CHANNEL_ID), null);
        interceptor.preSend(subscribe("sub-1", other), null);
        interceptor.preSend(unsubscribe("sub-0"), null);

        verify(presence).markAbsent(CHANNEL_ID, USER_ID, SESSION_ID);
        verify(presence, never()).markAbsent(other, USER_ID, SESSION_ID);
        verify(presence, times(2)).markPresent(other, USER_ID, SESSION_ID);
    }

    @Test
    void unsubscribingFromSomethingThatWasNotARoomChangesNothing() {
        interceptor.preSend(subscribe("sub-0", CHANNEL_ID), null);
        interceptor.preSend(unsubscribe("unknown"), null);

        verify(presence, never()).markAbsent(any(UUID.class), any(UUID.class), any(String.class));
        verify(presence, times(2)).markPresent(CHANNEL_ID, USER_ID, SESSION_ID);
    }

    @Test
    void aFrameOfASessionThatSubscribedToNothingReportsNobody() {
        interceptor.preSend(frame(StompCommand.SEND, "/app/channels/" + CHANNEL_ID + "/send"), null);

        verify(presence, never()).markPresent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void thePrivateQueueDoesNotPutSomebodyInARoom() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/messages"), null);

        verify(presence, never()).markPresent(any(UUID.class), any(UUID.class), any(String.class));
    }

    @Test
    void aSessionWithoutAnIdentityReportsNobody() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/channels/" + CHANNEL_ID);
        accessor.setSessionAttributes(session);
        accessor.setSessionId(SESSION_ID);
        interceptor.preSend(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()), null);

        verify(presence, never()).markPresent(any(UUID.class), any(UUID.class), any(String.class));
        verify(userPresence, never()).markOnline(any(UUID.class));
    }

    private Message<byte[]> frame(final StompCommand command, final String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        accessor.setSessionAttributes(session);
        accessor.setSessionId(SESSION_ID);
        accessor.setUser(principal());
        if (StompCommand.SUBSCRIBE.equals(command)) {
            accessor.setSubscriptionId("sub-0");
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Message<byte[]> subscribe(final String subscriptionId, final UUID channelId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/channels/" + channelId);
        accessor.setSubscriptionId(subscriptionId);
        accessor.setSessionAttributes(session);
        accessor.setSessionId(SESSION_ID);
        accessor.setUser(principal());
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Message<byte[]> unsubscribe(final String subscriptionId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.UNSUBSCRIBE);
        accessor.setSubscriptionId(subscriptionId);
        accessor.setSessionAttributes(session);
        accessor.setSessionId(SESSION_ID);
        accessor.setUser(principal());
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Message<byte[]> subscribeFrom(final Map<String, Object> attributes, final String sessionId,
                                          final String subscriptionId, final UUID channelId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/channels/" + channelId);
        accessor.setSubscriptionId(subscriptionId);
        accessor.setSessionAttributes(attributes);
        accessor.setSessionId(sessionId);
        accessor.setUser(principal());
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Principal principal() {
        return USER_ID::toString;
    }
}
