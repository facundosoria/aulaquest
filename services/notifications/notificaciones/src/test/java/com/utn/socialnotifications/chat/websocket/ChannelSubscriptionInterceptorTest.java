package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.service.UnreadWindowService;
import java.security.Principal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ChannelSubscriptionInterceptorTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();

    private ChatChannelMemberRepository members;
    private ChatMissedMessageReplay replay;
    private UnreadWindowService windows;
    private ChannelSubscriptionInterceptor interceptor;

    @BeforeEach
    void setUp() {
        members = mock(ChatChannelMemberRepository.class);
        replay = mock(ChatMissedMessageReplay.class);
        windows = mock(UnreadWindowService.class);
        interceptor = new ChannelSubscriptionInterceptor(members, replay, windows);
    }

    @Test
    void letsAMemberSubscribeToTheChannel() {
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(CHANNEL_ID, USER_ID)).thenReturn(true);
        Message<byte[]> subscribe = subscribe("/topic/channels/" + CHANNEL_ID, USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        verify(windows).cancel(USER_ID, CHANNEL_ID);
    }

    @Test
    void rejectsSomebodyWhoDoesNotBelongToTheChannel() {
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(CHANNEL_ID, USER_ID)).thenReturn(false);
        Message<byte[]> subscribe = subscribe("/topic/channels/" + CHANNEL_ID, USER_ID.toString());

        MessagingException denied = assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null));
        assertTrue(denied.getMessage().contains("403"));
        verifyNoInteractions(windows);
    }

    @Test
    void rejectsASessionWithoutAnIdentity() {
        Message<byte[]> subscribe = subscribe("/topic/channels/" + CHANNEL_ID, null);

        assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null));
        verifyNoInteractions(members, windows);
    }

    @Test
    void rejectsAChannelIdThatIsNotAnIdentifier() {
        Message<byte[]> subscribe = subscribe("/topic/channels/../../anything", USER_ID.toString());

        assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null));
        verifyNoInteractions(members, windows);
    }

    @Test
    void doesNotGuardThePrivateQueue() {
        Message<byte[]> subscribe = subscribe("/user/queue/messages", USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        verifyNoInteractions(members, windows);
    }

    @Test
    void rejectsAWildcardThatWouldMatchTheTopicOfEveryChannel() {
        // The simple broker matches wildcard subscriptions against the destination of each message, so a
        // pattern that does not start with /topic/channels/ would read every channel without a membership.
        for (String destination : new String[] {
                "/topic/**", "/topic/*", "/topic/*/" + CHANNEL_ID, "/topic/**/" + CHANNEL_ID, "/topic/channels/**"}) {
            Message<byte[]> subscribe = subscribe(destination, USER_ID.toString());

            MessagingException denied = assertThrows(MessagingException.class,
                    () -> interceptor.preSend(subscribe, null), destination);
            assertTrue(denied.getMessage().contains("403"), destination);
        }
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void rejectsEveryDestinationThatIsNotAChannelTopicOrThePrivateQueue() {
        for (String destination : new String[] {
                "/topic/anything", "/topic", "/queue/messages", "/user/queue/other", "/user/queue/*",
                "/user/**", "/app/channels/" + CHANNEL_ID + "/send", "/"}) {
            Message<byte[]> subscribe = subscribe(destination, USER_ID.toString());

            assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null), destination);
        }
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheErrorQueue() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.ERROR_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        assertEquals("/user/queue/errors", ChannelSubscriptionInterceptor.ERROR_QUEUE_DESTINATION);
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheProblemQueue() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.PROBLEM_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        assertEquals("/user/queue/problems", ChannelSubscriptionInterceptor.PROBLEM_QUEUE_DESTINATION);
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheChatFeedbackQueueTheClientAlwaysSubscribesTo() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.CHAT_FEEDBACK_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        assertEquals("/user/queue/chat-feedback", ChannelSubscriptionInterceptor.CHAT_FEEDBACK_QUEUE_DESTINATION);
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheChatActivityQueueOfTheGlobalConnection() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.ACTIVITY_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        assertEquals("/user/queue/chat-activity", ChannelSubscriptionInterceptor.ACTIVITY_QUEUE_DESTINATION);
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void rejectsAWildcardOverTheUserQueuesInsteadOfTheActivityQueue() {
        for (String destination : new String[] {"/user/queue/chat-activity/*", "/user/queue/chat-*", "/queue/chat-activity"}) {
            Message<byte[]> subscribe = subscribe(destination, USER_ID.toString());

            assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null), destination);
        }
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheNotificationsQueue() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.NOTIFICATIONS_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        assertEquals("/user/queue/notifications", ChannelSubscriptionInterceptor.NOTIFICATIONS_QUEUE_DESTINATION);
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void allowsTheChannelStatusQueue() {
        Message<byte[]> subscribe = subscribe(ChannelSubscriptionInterceptor.STATUS_QUEUE_DESTINATION,
                USER_ID.toString());

        assertSame(subscribe, interceptor.preSend(subscribe, null));
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void rejectsASubscriptionWithoutADestination() {
        Message<byte[]> subscribe = subscribe(null, USER_ID.toString());

        assertThrows(MessagingException.class, () -> interceptor.preSend(subscribe, null));
        verifyNoInteractions(members, replay, windows);
    }

    @Test
    void ignoresFramesThatAreNotSubscriptions() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/app/channels/" + CHANNEL_ID + "/send");
        accessor.setUser(principal(USER_ID.toString()));
        Message<byte[]> send = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertSame(send, interceptor.preSend(send, null));
        verifyNoInteractions(members, windows);
    }

    private Message<byte[]> subscribe(final String destination, final String userId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setSubscriptionId("sub-0");
        if (userId != null) {
            accessor.setUser(principal(userId));
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Principal principal(final String name) {
        return () -> name;
    }
}
