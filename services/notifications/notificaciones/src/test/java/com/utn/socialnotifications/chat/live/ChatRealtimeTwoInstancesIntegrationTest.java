package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.utn.socialnotifications.Application;
import com.utn.socialnotifications.chat.dto.ChatMessageDto;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.websocket.ChatMissedMessageReplay;
import java.lang.reflect.Type;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs two instances of the chat service against one PostgreSQL and one Redis, and drives them with
 * a real STOMP client over a real socket. This is T10 of both stories: `#4965` of HU3/10 (connect,
 * subscribe, publish, refuse and reconnect) and `#5473` of HU3/14 (Testcontainers and two
 * instances).
 *
 * <p>Everything else in the module is tested with mocks, which can only show that each piece does
 * what it was told. The two claims that matter here cannot be shown that way: that a message
 * published by the replica that stored it reaches somebody connected to the <b>other</b> replica
 * (CA1 of HU3/14, CA4 of HU3/10), and that the handshake and the subscription refuse what they are
 * supposed to refuse when a real client is on the other end.</p>
 *
 * <p>Both instances are started in this JVM on random ports, pointing at the same containers. The
 * Flyway chain runs on the first one and is a no-op on the second, which is also worth knowing works
 * before two replicas are ever deployed.</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class ChatRealtimeTwoInstancesIntegrationTest {

    /** The budget CA4 of HU3/10 sets for a message to cross from one replica to the other. */
    private static final Duration CROSS_REPLICA_BUDGET = Duration.ofMillis(500);

    /** How long a test waits before deciding a message is never arriving. */
    private static final int WAIT_SECONDS = 10;

    /** Shared database of both instances. */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Shared live state of both instances. */
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    /** The replica that stores the messages. */
    private ConfigurableApplicationContext instanceA;

    /** The replica the clients connect to. */
    private ConfigurableApplicationContext instanceB;

    /** Channel both members belong to. */
    private final UUID channelId = UUID.randomUUID();

    /** Member who writes. */
    private final UUID authorId = UUID.randomUUID();

    /** Member who reads. */
    private final UUID readerId = UUID.randomUUID();

    /** Somebody who does not belong to the channel. */
    private final UUID outsiderId = UUID.randomUUID();

    @BeforeAll
    void startTwoReplicasAndAChannel() {
        POSTGRES.start();
        REDIS.start();
        instanceA = startReplica();
        instanceB = startReplica();
        instanceA.getBean(ChatChannelRepository.class)
                .save(ChatFixtures.channel(channelId, "sala de dos replicas"));
        final ChatChannelMemberRepository members = instanceA.getBean(ChatChannelMemberRepository.class);
        members.save(ChatFixtures.member(channelId, authorId));
        members.save(ChatFixtures.member(channelId, readerId));
    }

    @AfterAll
    void stopBothReplicas() {
        if (instanceA != null) {
            instanceA.close();
        }
        if (instanceB != null) {
            instanceB.close();
        }
    }

    @Test
    void aMessageStoredOnOneReplicaReachesSomebodyConnectedToTheOther() throws Exception {
        final BlockingQueue<ChatLiveMessage> received = new LinkedBlockingQueue<ChatLiveMessage>();
        final StompSession reader = connect(portOf(instanceB), readerId);
        subscribeToChannel(reader, received, null);
        // One warm-up message first: the first send of a replica pays for the Redis connection and
        // the JIT, which has nothing to do with the budget this asserts.
        sendOn(instanceA, "calentando");
        assertThat(received.poll(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();

        final long startedAt = System.nanoTime();
        sendOn(instanceA, "hola desde la otra replica");
        final ChatLiveMessage delivered = received.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        final Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        assertThat(delivered).isNotNull();
        assertThat(delivered.body()).isEqualTo("hola desde la otra replica");
        assertThat(delivered.channelId()).isEqualTo(channelId);
        assertThat(delivered.messageId()).isNotNull();
        assertThat(elapsed).isLessThan(CROSS_REPLICA_BUDGET);
        reader.disconnect();
    }

    @Test
    void theUpgradeIsRefusedWithoutAnIdentityFromTheGateway() {
        final WebSocketStompClient client = stompClient();

        assertThatThrownBy(() -> client
                .connectAsync(endpoint(portOf(instanceB)), new WebSocketHttpHeaders(),
                        new StompSessionHandlerAdapter() { })
                .get(WAIT_SECONDS, TimeUnit.SECONDS))
                .isNotNull();
    }

    @Test
    void subscribingToAChannelSomebodyDoesNotBelongToIsRefused() throws Exception {
        final CompletableFuture<String> refusal = new CompletableFuture<>();
        final WebSocketStompClient client = stompClient();
        final StompSession outsider = client.connectAsync(endpoint(portOf(instanceB)),
                identityOf(outsiderId), new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(final StompHeaders headers, final Object payload) {
                        refusal.complete(String.valueOf(headers.getFirst("message")));
                    }

                    @Override
                    public void handleException(final StompSession session, final StompCommand command,
                                                final StompHeaders headers, final byte[] payload,
                                                final Throwable exception) {
                        refusal.complete(headers.getFirst("message") + " " + exception.getMessage());
                    }
                }).get(WAIT_SECONDS, TimeUnit.SECONDS);

        outsider.subscribe("/topic/channels/" + channelId, new StompSessionHandlerAdapter() { });

        assertThat(refusal.get(WAIT_SECONDS, TimeUnit.SECONDS)).contains("403");
    }

    @Test
    void aReconnectingClientGetsWhatItMissed() throws Exception {
        final ChatMessageDto first = sendOn(instanceA, "lo ultimo que vi");
        final UUID cursor = lastMessageIdOn(instanceA);
        sendOn(instanceA, "me lo perdi 1");
        sendOn(instanceA, "me lo perdi 2");

        final BlockingQueue<ChatLiveMessage> replayed = new LinkedBlockingQueue<ChatLiveMessage>();
        final StompSession reconnected = connect(portOf(instanceB), readerId);
        reconnected.subscribe("/user/queue/messages", collectorInto(replayed));
        subscribeToChannel(reconnected, new LinkedBlockingQueue<ChatLiveMessage>(), cursor.toString());

        final List<String> bodies = new ArrayList<>();
        bodies.add(replayed.poll(WAIT_SECONDS, TimeUnit.SECONDS).body());
        bodies.add(replayed.poll(WAIT_SECONDS, TimeUnit.SECONDS).body());

        assertThat(first.body()).isEqualTo("lo ultimo que vi");
        assertThat(bodies).containsExactly("me lo perdi 1", "me lo perdi 2");
        assertThat(replayed.poll(1, TimeUnit.SECONDS)).isNull();
        reconnected.disconnect();
    }

    @Test
    void presenceIsSharedBetweenReplicas() throws Exception {
        final StompSession reader = connect(portOf(instanceB), readerId);
        subscribeToChannel(reader, new LinkedBlockingQueue<ChatLiveMessage>(), null);

        final HttpHeaders headers = new HttpHeaders();
        headers.add("X-Principal-Type", "user");
        headers.add("X-User-Roles", "STUDENT");
        headers.add("X-User-Id", authorId.toString());
        headers.add("X-User-Roles", "STUDENT");
        final ResponseEntity<String[]> present = new RestTemplate().exchange(
                "http://localhost:" + portOf(instanceA) + "/api/notifications/chat/channels/" + channelId + "/presence",
                HttpMethod.GET, new HttpEntity<>(headers), String[].class);

        assertThat(present.getBody()).contains(readerId.toString());
        reader.disconnect();
    }

    /**
     * Boots one replica against the shared containers.
     *
     * @return the running context.
     */
    private ConfigurableApplicationContext startReplica() {
        // Command-line arguments and not defaultProperties: the latter is the lowest-precedence
        // source there is, so the H2 datasource of src/test/resources would win over it and the
        // replica would come up on an in-memory database with no schema.
        final List<String> arguments = List.of(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--spring.datasource.driverClassName=" + POSTGRES.getDriverClassName(),
                "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.jpa.defer-datasource-initialization=false",
                "--spring.sql.init.mode=never",
                "--spring.flyway.enabled=true",
                "--spring.data.redis.host=" + REDIS.getHost(),
                "--spring.data.redis.port=" + REDIS.getMappedPort(6379),
                "--app.chat.live.fanout.enabled=true");
        return new SpringApplicationBuilder(Application.class).run(arguments.toArray(new String[0]));
    }

    /**
     * Reads the port a replica ended up on.
     *
     * @param instance running replica.
     * @return its HTTP port.
     */
    private int portOf(final ConfigurableApplicationContext instance) {
        return Integer.parseInt(instance.getEnvironment().getProperty("local.server.port", "0"));
    }

    /**
     * Stores a message on a replica, through the single send path the REST endpoint calls.
     *
     * @param instance replica that stores it.
     * @param body message text.
     * @return what the sender is answered.
     */
    private ChatMessageDto sendOn(final ConfigurableApplicationContext instance, final String body) {
        final ChatMessage stored = instance.getBean(SendMessageUseCase.class)
                .send(new SendMessageCommand(channelId, authorId, body));
        return new ChatMessageDto(stored.getChannelId(), stored.getAuthorId(), stored.getContent(), false);
    }

    /**
     * Reads the identifier of the newest message of the channel, which the client would have
     * confirmed before losing its connection.
     *
     * @param instance replica to read from.
     * @return the newest message identifier.
     */
    private UUID lastMessageIdOn(final ConfigurableApplicationContext instance) {
        return instance.getBean(com.utn.socialnotifications.chat.repository.ChatMessageRepository.class)
                .findByChannelId(channelId).stream()
                .max((left, right) -> left.getCreatedAt().compareTo(right.getCreatedAt()))
                .orElseThrow()
                .getId();
    }

    /**
     * Opens a STOMP session with the identity the gateway would have injected.
     *
     * @param port replica to connect to.
     * @param userId who is connecting.
     * @return the connected session.
     * @throws Exception when the handshake does not complete.
     */
    private StompSession connect(final int port, final UUID userId) throws Exception {
        return stompClient()
                .connectAsync(endpoint(port), identityOf(userId), new StompSessionHandlerAdapter() { })
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Subscribes to the broadcast of the channel, optionally asking to be caught up.
     *
     * @param session connected session.
     * @param sink where delivered messages are collected.
     * @param lastAckId identifier the client last confirmed, null when it is not catching up.
     */
    private void subscribeToChannel(final StompSession session, final BlockingQueue<ChatLiveMessage> sink,
                                    final String lastAckId) {
        final StompHeaders headers = new StompHeaders();
        headers.setDestination("/topic/channels/" + channelId);
        if (lastAckId != null) {
            headers.add(ChatMissedMessageReplay.LAST_ACK_HEADER, lastAckId);
        }
        session.subscribe(headers, collectorInto(sink));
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
     * A STOMP client that speaks JSON.
     *
     * @return the client.
     */
    private WebSocketStompClient stompClient() {
        final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        final MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        // The payload carries an Instant, and the mapper this converter builds on its own does not
        // read one. A client that cannot deserialise a frame drops it in silence, which is what made
        // this look like a message that never arrived.
        // The service emits snake_case on the wire (global spring.jackson naming strategy), so the client
        // has to read it the same way or the frame is dropped and nothing ever arrives.
        converter.setObjectMapper(new ObjectMapper().findAndRegisterModules()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE));
        client.setMessageConverter(converter);
        return client;
    }

    /**
     * The endpoint of a replica.
     *
     * @param port replica port.
     * @return the WebSocket URL.
     */
    private String endpoint(final int port) {
        return "ws://localhost:" + port + "/api/notifications/chat/ws";
    }
}
