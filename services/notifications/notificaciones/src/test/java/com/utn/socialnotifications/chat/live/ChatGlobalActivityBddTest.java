package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.lang.reflect.Type;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.CompositeMessageConverter;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Global chat connection: a person who only connected, with no conversation open, is told that a
 * message entered one of their channels. A real STOMP client against the running server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatGlobalActivityBddTest {

    private static final int WAIT_SECONDS = 10;

    /** How long a silence is watched before it is taken as "nothing arrives". */
    private static final int SILENCE_MILLIS = 1500;

    /** How long a subscribe is given to reach the broker before the test publishes. */
    private static final int SUBSCRIPTION_SETTLE_MILLIS = 500;

    private static final String ACTIVITY_QUEUE = "/user/queue/chat-activity";

    @LocalServerPort
    private int port;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private CourseRosterRepository rosterRows;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void removeRowsThisClassCommitted() {
        messages.deleteAll();
        members.deleteAll();
        channels.deleteAll();
        rosterRows.deleteAll();
    }

    @Test
    void aConnectedClassmateWithNoConversationOpenLearnsAboutTheMessage() throws Exception {
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        final String roomId = openPair(UUID.randomUUID(), ada, bea);
        final CompletableFuture<String> activity = listen(ada);

        send(bea, roomId, "hola");

        final JsonNode event = objectMapper.readTree(activity.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(roomId, event.get("channel_id").asText());
        assertEquals(bea.toString(), event.get("author_id").asText());
        assertTrue(event.hasNonNull("message_id"));
        assertTrue(event.hasNonNull("created_at"));
    }

    @Test
    void theEventCarriesNeitherTheTextNorACounter() throws Exception {
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        final String roomId = openPair(UUID.randomUUID(), ada, bea);
        final CompletableFuture<String> activity = listen(ada);

        send(bea, roomId, "texto-que-no-debe-viajar");

        final String raw = activity.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertFalse(raw.contains("texto-que-no-debe-viajar"), raw);
        assertFalse(raw.contains("unread"), raw);
    }

    @Test
    void theAuthorIsNotToldAboutTheirOwnMessage() throws Exception {
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        final String roomId = openPair(UUID.randomUUID(), ada, bea);
        final CompletableFuture<String> own = listen(bea);
        final CompletableFuture<String> other = listen(ada);

        send(bea, roomId, "hola");

        other.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThrows(TimeoutException.class, () -> own.get(SILENCE_MILLIS, TimeUnit.MILLISECONDS));
    }

    @Test
    void somebodyWhoIsNotInTheChannelLearnsNothing() throws Exception {
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        final UUID stranger = UUID.randomUUID();
        final String roomId = openPair(UUID.randomUUID(), ada, bea);
        final CompletableFuture<String> outsider = listen(stranger);
        final CompletableFuture<String> member = listen(ada);

        send(bea, roomId, "hola");

        member.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThrows(TimeoutException.class, () -> outsider.get(SILENCE_MILLIS, TimeUnit.MILLISECONDS));
    }

    @Test
    void aMessageThatIsRefusedIsNotAnnounced() throws Exception {
        final UUID ada = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();
        final UUID stranger = UUID.randomUUID();
        final String roomId = openPair(UUID.randomUUID(), ada, bea);
        final CompletableFuture<String> activity = listen(ada);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", stranger).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("hola"))))
                .andExpect(status().isForbidden());

        assertThrows(TimeoutException.class, () -> activity.get(SILENCE_MILLIS, TimeUnit.MILLISECONDS));
    }

    private void send(final UUID author, final String roomId, final String text) throws Exception {
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, author.toString()).header("X-User-Roles", "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID,
                                Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest(text))))
                .andExpect(status().isCreated());
    }

    private String openPair(final UUID courseId, final UUID first, final UUID second) throws Exception {
        roster.enrollActive(courseId, first);
        roster.enrollActive(courseId, second);
        final OpenConversationRequest body = new OpenConversationRequest(
                new PersonBody(first, ParticipantRole.STUDENT),
                new PersonBody(second, ParticipantRole.STUDENT),
                new CourseBody(courseId, CoursePhase.ACTIVE, List.of(first, second), List.of()));
        final MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, first.toString()).header("X-User-Roles", "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID,
                                Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    /** Connects as the person and subscribes to the activity queue, and nothing else. */
    private CompletableFuture<String> listen(final UUID userId) throws Exception {
        final CompletableFuture<String> received = new CompletableFuture<>();
        final StompSession session = client().connectAsync(endpoint(), headers(userId),
                new StompSessionHandlerAdapter() { }).get(WAIT_SECONDS, TimeUnit.SECONDS);
        final StompHeaders subscription = new StompHeaders();
        subscription.setDestination(ACTIVITY_QUEUE);
        session.subscribe(subscription, new StompFrameHandler() {
            @Override
            public Type getPayloadType(final StompHeaders stompHeaders) {
                return java.util.Map.class;
            }

            @Override
            public void handleFrame(final StompHeaders stompHeaders, final Object payload) {
                try {
                    received.complete(objectMapper.writeValueAsString(payload));
                } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                    received.completeExceptionally(ex);
                }
            }
        });
        TimeUnit.MILLISECONDS.sleep(SUBSCRIPTION_SETTLE_MILLIS);
        return received;
    }

    private WebSocketStompClient client() {
        final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.initialize();
        final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
        stomp.setMessageConverter(new CompositeMessageConverter(List.of(
                new StringMessageConverter(), new MappingJackson2MessageConverter())));
        stomp.setTaskScheduler(scheduler);
        return stomp;
    }

    private WebSocketHttpHeaders headers(final UUID userId) {
        final WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId.toString());
        headers.add("X-User-Roles", "STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
        return headers;
    }

    private String endpoint() {
        return "ws://localhost:" + port + "/api/notifications/chat/ws";
    }
}
