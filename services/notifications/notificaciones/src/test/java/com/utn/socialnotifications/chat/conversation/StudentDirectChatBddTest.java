package com.utn.socialnotifications.chat.conversation;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.listener.CourseRosterListener;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.support.Organizations;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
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
import org.springframework.messaging.simp.stomp.StompCommand;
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
 * Student direct chat: a shared active cohort, a stranger, and an archive.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudentDirectChatBddTest {

    private static final int WAIT_SECONDS = 10;

    /** How long a subscribe is given to reach the broker before the test publishes. */
    private static final int SUBSCRIPTION_SETTLE_MILLIS = 500;

    @LocalServerPort
    private int port;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private CourseRosterListener courses;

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
    void classmatesWithAnActiveCourseCanSend() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("hola"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value("hola"));
    }

    @Test
    void aStrangerIsRefusedOnRestAndOnStomp() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        mockMvc.perform(get("/api/notifications/chat/eligibility/" + stranger)
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.shared_active_course_id").value(nullValue()));

        mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", ada.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(openBody(ada, stranger, UUID.randomUUID()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_ELIGIBLE"));

        String roomId = openPair(UUID.randomUUID(), ada, bea);
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", stranger).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("hola"))))
                .andExpect(status().isForbidden());

        String refusal = stompSend(stranger, roomId, "hola");
        assertTrue(refusal.contains("403"), refusal);
    }

    @Test
    void anEmojiOutsideTheAgreedListIsRefusedOnStomp() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        String refusal = stompSend(ada, roomId, "hola \uD83E\uDD84");

        assertTrue(refusal.contains("422"), refusal);
        assertEquals(0, messages.count());
    }

    @Test
    void archivingTheOnlySharedCourseClosesTheChannel() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        String roomId = openPair(courseId, ada, bea);
        CompletableFuture<String> notice = subscribeStatus(ada);

        courses.onCourseEvent(event("COURSE_COHORT_ARCHIVED", courseId), null);

        assertEquals(ChannelStatus.READ_ONLY, channels.findById(UUID.fromString(roomId)).orElseThrow().getStatus());
        assertTrue(notice.get(WAIT_SECONDS, TimeUnit.SECONDS).contains("READ_ONLY"), "the close was not announced");
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("otra"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("ROOM_CLOSED"));
    }

    @Test
    void anotherActiveCourseKeepsTheChannelOpen() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        UUID first = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
        UUID second = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
        roster.enrollActive(first, ada);
        roster.enrollActive(first, bea);
        roster.enrollActive(second, ada);
        roster.enrollActive(second, bea);
        String roomId = open(ada, bea, first);

        courses.onCourseEvent(event("COURSE_COHORT_ARCHIVED", first), null);

        assertEquals(ChannelStatus.ACTIVE, channels.findById(UUID.fromString(roomId)).orElseThrow().getStatus());
        assertEquals(second, channels.findById(UUID.fromString(roomId)).orElseThrow().getCourseId());
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("sigo"))))
                .andExpect(status().isCreated());
    }

    private String openPair(final UUID courseId, final UUID first, final UUID second) throws Exception {
        roster.enrollActive(courseId, first);
        roster.enrollActive(courseId, second);
        return open(first, second, courseId);
    }

    private String open(final UUID first, final UUID second, final UUID courseId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", first.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(openBody(first, second, courseId))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private OpenConversationRequest openBody(final UUID first, final UUID second, final UUID courseId) {
        return new OpenConversationRequest(
                new PersonBody(first, ParticipantRole.STUDENT),
                new PersonBody(second, ParticipantRole.STUDENT),
                new CourseBody(courseId, CoursePhase.ACTIVE, List.of(first, second), List.of()));
    }

    private String stompSend(final UUID userId, final String roomId, final String text) throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = connect(userId, error);
        await(session, "/user/queue/errors", error, String.class);
        session.send("/app/channels/" + roomId + "/send", Map.of("content", text));
        return error.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private CompletableFuture<String> subscribeStatus(final UUID userId) throws Exception {
        CompletableFuture<String> notice = new CompletableFuture<>();
        StompSession session = connect(userId, notice);
        await(session, "/user/queue/channel-status", notice, Map.class);
        return notice;
    }

    private StompSession connect(final UUID userId, final CompletableFuture<String> sink) throws Exception {
        return client().connectAsync(endpoint(), headers(userId), new StompSessionHandlerAdapter() {
            @Override
            public void handleFrame(final StompHeaders headers, final Object payload) {
                sink.complete(headers.getFirst("message") + " " + payload);
            }

            @Override
            public void handleException(final StompSession session, final StompCommand command,
                                        final StompHeaders headers, final byte[] payload,
                                        final Throwable exception) {
                int size = payload == null ? 0 : payload.length;
                sink.complete(session.getSessionId() + " " + command + " " + headers + " " + size + " " + exception);
            }
        }).get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private void await(final StompSession session, final String destination,
                       final CompletableFuture<String> sink, final Class<?> payloadType) throws Exception {
        StompHeaders headers = new StompHeaders();
        headers.setDestination(destination);
        session.subscribe(headers, new StompFrameHandler() {
            @Override
            public Type getPayloadType(final StompHeaders stompHeaders) {
                return payloadType;
            }

            @Override
            public void handleFrame(final StompHeaders stompHeaders, final Object payload) {
                sink.complete(String.valueOf(payload));
            }
        });
        TimeUnit.MILLISECONDS.sleep(SUBSCRIPTION_SETTLE_MILLIS);
    }

    private WebSocketStompClient client() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.initialize();
        WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
        stomp.setMessageConverter(new CompositeMessageConverter(List.of(
                new StringMessageConverter(), new MappingJackson2MessageConverter())));
        stomp.setTaskScheduler(scheduler);
        return stomp;
    }

    private WebSocketHttpHeaders headers(final UUID userId) {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add("X-Principal-Type", "user");
        headers.add("X-User-Id", userId.toString());
        headers.add("X-User-Roles", "STUDENT");
        headers.add("X-Organization-Id", Organizations.ORG_A.toString());
        return headers;
    }

    private String endpoint() {
        return "ws://localhost:" + port + "/api/notifications/chat/ws";
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    private static String event(final String eventType, final UUID courseId) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\","
                + "\"producer\":\"tema-02-cursos-matricula\",\"payload\":{\"course_cohort_id\":\""
                + courseId + "\"}}";
    }
}
