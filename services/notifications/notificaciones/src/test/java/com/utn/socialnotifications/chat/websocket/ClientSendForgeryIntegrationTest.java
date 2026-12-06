package com.utn.socialnotifications.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.live.ChatPresence;
import com.utn.socialnotifications.chat.live.ChatPresenceInterceptor;
import com.utn.socialnotifications.chat.live.ChatUserPresence;
import com.utn.socialnotifications.chat.live.SessionDeliveryDeduplicator;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.service.UnreadWindowService;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.servlet.autoconfigure.HttpEncodingAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Over a real socket, with the real STOMP configuration of the chat: somebody who is not in a
 * channel must not be able to make the broker deliver a frame it wrote itself, to that channel or to
 * the private queue of another person. Repositories and Redis are replaced, because the transport is
 * what is under test.
 *
 * <p>The same socket also carries the origin list of a deployment: the front can open it and a page
 * from any other site cannot, even if the visitor's cookie would travel with it. It lives in this
 * class on purpose: a context of its own would sit in the shared Spring test cache next to the ones
 * that use the in-memory database, and evicting any of them drops that database's tables.</p>
 */
@SpringBootTest(classes = ClientSendForgeryIntegrationTest.Transport.class, webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "app.chat.websocket.allowed-origin-patterns=https://front.example.edu,http://localhost:*")
class ClientSendForgeryIntegrationTest {

    private static final String FRONT_ORIGIN = "https://front.example.edu";

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID MEMBER_ID = UUID.randomUUID();
    private static final UUID OUTSIDER_ID = UUID.randomUUID();

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private SimpMessagingTemplate server;

    @Test
    void anOutsiderCannotWriteIntoAChannelBroadcast() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        StompSession member = connect(MEMBER_ID);
        member.subscribe("/topic/channels/" + CHANNEL_ID, collector(received));
        // The server's own publish reaches the subscription: it proves the guard leaves the broker
        // alone, and that the silence afterwards is the refusal and not a subscription that never worked.
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).until(() -> {
            server.convertAndSend("/topic/channels/" + CHANNEL_ID, "{\"body\":\"from the server\"}");
            return !received.isEmpty();
        });
        received.clear();

        StompSession outsider = connect(OUTSIDER_ID);
        outsider.send("/topic/channels/" + CHANNEL_ID, "{\"body\":\"forged\"}");

        await().atMost(Duration.ofSeconds(10)).until(() -> !outsider.isConnected());
        assertThat(received).noneMatch(frame -> frame.contains("forged"));
    }

    @Test
    void anOutsiderCannotWriteIntoAnotherPersonsPrivateQueue() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        StompSession member = connect(MEMBER_ID);
        member.subscribe("/user/queue/messages", collector(received));
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).until(() -> {
            server.convertAndSendToUser(MEMBER_ID.toString(), "/queue/messages", "{\"body\":\"from the server\"}");
            return !received.isEmpty();
        });
        received.clear();

        StompSession outsider = connect(OUTSIDER_ID);
        outsider.send("/user/" + MEMBER_ID + "/queue/messages", "{\"body\":\"forged\"}");

        await().atMost(Duration.ofSeconds(10)).until(() -> !outsider.isConnected());
        assertThat(received).noneMatch(frame -> frame.contains("forged"));
    }

    @Test
    void theFrontOfTheDeploymentMayOpenTheSocket() throws Exception {
        StompSession session = connect(MEMBER_ID, FRONT_ORIGIN);

        assertThat(session.isConnected()).isTrue();
        session.disconnect();
    }

    @Test
    void aLocalDevelopmentPageMayOpenTheSocket() throws Exception {
        StompSession session = connect(MEMBER_ID, "http://localhost:4200");

        assertThat(session.isConnected()).isTrue();
        session.disconnect();
    }

    @Test
    void aPageFromAnotherSiteCannotOpenTheSocket() {
        assertThatThrownBy(() -> connect(MEMBER_ID, "https://evil.example.com"))
                .isInstanceOf(ExecutionException.class);
    }

    @Test
    void aClientThatSendsNoOriginIsNotABrowserPageAndStillConnects() throws Exception {
        StompSession session = connect(MEMBER_ID, null);

        assertThat(session.isConnected()).isTrue();
        session.disconnect();
    }

    private StompSession connect(final UUID user) throws Exception {
        return connect(user, null);
    }

    private StompSession connect(final UUID user, final String origin) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.initialize();
        client.setTaskScheduler(scheduler);
        client.setMessageConverter(new StringMessageConverter());
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add("X-Principal-Type", "user");
        headers.add("X-User-Id", user.toString());
        if (origin != null) {
            headers.setOrigin(origin);
        }
        return client.connectAsync("ws://localhost:" + port + "/api/notifications/chat/ws", headers,
                new StompHeaders(), new StompSessionHandlerAdapter() { }).get(10, TimeUnit.SECONDS);
    }

    private StompFrameHandler collector(final List<String> sink) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(final StompHeaders headers) {
                return String.class;
            }

            @Override
            public void handleFrame(final StompHeaders headers, final Object payload) {
                sink.add(String.valueOf(payload));
            }
        };
    }

    @Configuration
    @EnableWebSocketMessageBroker
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, HttpEncodingAutoConfiguration.class})
    @Import({ChatWebSocketConfig.class,
            GatewayHandshakeInterceptor.class, ChatPresenceInterceptor.class})
    static class Transport {

        @Bean
        ChatChannelMemberRepository members() {
            ChatChannelMemberRepository repository = mock(ChatChannelMemberRepository.class);
            when(repository.existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any())).thenAnswer(call ->
                    CHANNEL_ID.equals(call.getArgument(0)) && MEMBER_ID.equals(call.getArgument(1)));
            return repository;
        }

        @Bean
        ChannelSubscriptionInterceptor subscriptions(final ChatChannelMemberRepository members) {
            return new ChannelSubscriptionInterceptor(members, mock(ChatMissedMessageReplay.class),
                    mock(UnreadWindowService.class));
        }

        @Bean
        SessionDeliveryDeduplicator deduplicator() {
            SessionDeliveryDeduplicator deduplicator = mock(SessionDeliveryDeduplicator.class);
            when(deduplicator.preSend(any(), any())).thenAnswer(call -> call.getArgument(0));
            return deduplicator;
        }

        @Bean
        ChatPresence presence() {
            return mock(ChatPresence.class);
        }

        @Bean
        ChatUserPresence userPresence() {
            return mock(ChatUserPresence.class);
        }
    }
}
