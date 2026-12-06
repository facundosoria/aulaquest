package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatLiveMessage;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Concurrency check of the course channel (HU3/1, T09): 120 sessions subscribed at once, a burst of
 * messages, and the assertion that every session receives all of them in the order they were sent.
 *
 * <p>It runs the real broker over real sockets, on an in-memory database and with the cross-replica
 * fan-out off, so it does not need Redis or Docker. What it adds over the unit tests is exactly what
 * they cannot show: that a burst does not drop a message nor reorder it for any subscriber.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.api.private-path=/api/notifications/chat",
        "app.chat.live.fanout.enabled=false"})
@DisplayName("HU3/1 / T09 — 120 concurrent sessions")
class CourseChannelConcurrencyTest {

    /** Sessions the story asks to support at once. */
    private static final int SESSIONS = 120;

    /** Messages of the measured burst. */
    private static final int BURST = 20;

    /** How long a test waits before deciding a message never arrives. */
    private static final int WAIT_SECONDS = 20;

    /** HTTP port of the running application. */
    @LocalServerPort
    private int port;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ChatDelivery delivery;

    /** Channel all sessions subscribe to. */
    private UUID channelId;

    /** Session-level failures reported by the STOMP clients, for diagnostics. */
    private final List<String> failures = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    void seedChannelWithOneHundredTwentyMembers() {
        failures.clear();
        channelId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, "concurrencia"));
        for (int i = 0; i < SESSIONS; i++) {
            memberRepository.saveAndFlush(new ChatChannelMember(UUID.randomUUID(), channelId, UUID.randomUUID(),
                    com.utn.socialnotifications.chat.conversation.ParticipantRole.STUDENT, Instant.now()));
        }
    }

    @Test
    @DisplayName("Every session receives the whole burst in order")
    void everySessionReceivesTheBurstInOrder() throws Exception {
        final WebSocketStompClient client = stompClient();
        final List<BlockingQueue<ChatLiveMessage>> inboxes = new ArrayList<>();
        final ExecutorService pool = Executors.newFixedThreadPool(SESSIONS);
        try {
            final List<Future<StompSession>> connections = new ArrayList<>();
            final List<UUID> members = memberRepository.findByChannelIdAndLeftAtIsNull(channelId).stream()
                    .map(ChatChannelMember::getUserId).toList();
            for (int i = 0; i < SESSIONS; i++) {
                final UUID memberId = members.get(i);
                final BlockingQueue<ChatLiveMessage> inbox = new LinkedBlockingQueue<>();
                inboxes.add(inbox);
                connections.add(pool.submit(subscribeOnce(client, memberId, inbox)));
            }
            final List<StompSession> sessions = new ArrayList<>();
            for (final Future<StompSession> connection : connections) {
                sessions.add(connection.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }

            awaitAllSubscribed(inboxes);

            final List<String> expected = new ArrayList<>();
            for (int i = 0; i < BURST; i++) {
                final String body = "mensaje-" + i;
                expected.add(body);
                delivery.broadcast(channelId, new ChatLiveMessage(UUID.randomUUID(), channelId, UUID.randomUUID(),
                        body, Instant.now()));
            }

            for (final BlockingQueue<ChatLiveMessage> inbox : inboxes) {
                final List<String> received = new ArrayList<>();
                while (received.size() < BURST) {
                    final ChatLiveMessage message = inbox.poll(WAIT_SECONDS, TimeUnit.SECONDS);
                    assertThat(message).as("every session receives every message").isNotNull();
                    if (message.body().startsWith("mensaje-")) {
                        received.add(message.body());
                    }
                }
                assertThat(received).as("delivery keeps the order").containsExactlyElementsOf(expected);
            }

            for (final StompSession session : sessions) {
                session.disconnect();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Waits until every session has received at least one message, which is what proves its
     * subscription is registered before the measured burst starts.
     *
     * @param inboxes the sessions' inboxes.
     * @throws Exception when a session never received anything.
     */
    private void awaitAllSubscribed(final List<BlockingQueue<ChatLiveMessage>> inboxes) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (System.nanoTime() < deadline) {
            delivery.broadcast(channelId, new ChatLiveMessage(UUID.randomUUID(), channelId, UUID.randomUUID(),
                    "listo", Instant.now()));
            if (inboxes.stream().noneMatch(BlockingQueue::isEmpty)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("not every session subscribed in time: "
                + inboxes.stream().filter(BlockingQueue::isEmpty).count() + " still empty; failures=" + failures);
    }

    /**
     * Connects one session and subscribes it to the channel broadcast.
     *
     * @param client the shared STOMP client.
     * @param userId who the session is.
     * @param inbox where its messages are collected.
     * @return a task that yields the connected session.
     */
    private Callable<StompSession> subscribeOnce(final WebSocketStompClient client, final UUID userId,
                                                 final BlockingQueue<ChatLiveMessage> inbox) {
        return () -> {
            final StompSession session = client
                    .connectAsync(endpoint(), identityOf(userId), new StompSessionHandlerAdapter() {
                        @Override
                        public void handleException(final StompSession session, final StompCommand command,
                                                    final StompHeaders headers, final byte[] payload,
                                                    final Throwable exception) {
                            failures.add(command + " " + headers + " " + exception.getMessage());
                        }
                    })
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            session.subscribe("/topic/channels/" + channelId, collectorInto(inbox));
            return session;
        };
    }

    /**
     * A handler that drops every message it receives into a queue.
     *
     * @param sink queue to fill.
     * @return the handler.
     */
    private StompSessionHandlerAdapter collectorInto(final BlockingQueue<ChatLiveMessage> sink) {
        return new StompSessionHandlerAdapter() {
            @Override
            public Type getPayloadType(final StompHeaders headers) {
                return ChatLiveMessage.class;
            }

            @Override
            public void handleFrame(final StompHeaders headers, final Object payload) {
                sink.add((ChatLiveMessage) payload);
            }
        };
    }

    /**
     * The headers the gateway puts on the upgrade.
     *
     * @param userId who is connecting.
     * @return handshake headers.
     */
    private WebSocketHttpHeaders identityOf(final UUID userId) {
        final WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add("X-Principal-Type", "user");
        headers.add("X-User-Id", userId.toString());
        return headers;
    }

    /**
     * A STOMP client that speaks JSON and reads an Instant.
     *
     * @return the client.
     */
    private WebSocketStompClient stompClient() {
        final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        final MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        // The module serialises the API in snake_case, and the payload carries an Instant: a mapper
        // that misses either drops the frame, which reads like a message that never arrived.
        converter.setObjectMapper(com.fasterxml.jackson.databind.json.JsonMapper.builder()
                .propertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                .build());
        client.setMessageConverter(converter);
        return client;
    }

    /**
     * The endpoint of the running instance.
     *
     * @return the WebSocket URL.
     */
    private String endpoint() {
        return "ws://localhost:" + port + "/api/notifications/chat/ws";
    }
}
