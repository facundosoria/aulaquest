package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StopWatch;
import org.springframework.web.context.WebApplicationContext;

/**
 * BDD scenarios of HU3/7 (Taiga #5065), driven through the real servlet filter chain so the
 * body size limit really runs.
 */
@SpringBootTest
@Transactional
class MessageBddTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final String ACADEMIC_QUERY =
            "Buenas tardes, ¿qué tema entra en la clase práctica?";

    private static final String ENCODED_IMAGE =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAE...";

    private static final String METRIC_NAME = "chat.message.rejected";
    private static final String REASON_UNSUPPORTED = "UNSUPPORTED_CONTENT";

    private static final int BODY_LIMIT_BYTES = 16 * 1024;
    private static final int VALIDATION_BUDGET_MILLIS = 5;
    private static final int WARM_UP_ROUNDS = 1000;
    private static final int HASH_REPEATS = 19;
    private static final int OVERSIZED_CONTENT_CHARS = 20_000;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BodySizeLimitFilter bodySizeLimitFilter;

    @Autowired
    private TextOnlyFilter textOnlyFilter;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(bodySizeLimitFilter)
                .build();
    }

    @Test
    void scenario1_plainTextIsStoredAndDelivered() throws Exception {
        // Given: a user drafting an academic query in a room he can write to.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        // Then: the validation of that content stays inside the 5 ms budget.
        long validationMillis = timeValidationOf(ACADEMIC_QUERY);

        // When: he sends it.
        mockMvc.perform(send(roomId, ADA, ACADEMIC_QUERY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel_id").value(roomId))
                .andExpect(jsonPath("$.sender_id").value(ADA.toString()))
                .andExpect(jsonPath("$.content").value(ACADEMIC_QUERY))
                .andExpect(jsonPath("$.id").exists());

        // Then: it is persisted and delivered normally.
        assertEquals(1, messages.count());
        assertTrue(validationMillis < VALIDATION_BUDGET_MILLIS,
                "Content validation took " + validationMillis + " ms, budget is "
                        + VALIDATION_BUDGET_MILLIS + " ms");
    }

    @Test
    void scenario2_fileUploadByApiIsRefusedAndNothingIsStored() throws Exception {
        // Given: a script trying to push a PDF or a PNG to the messages endpoint.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        // When: it sends the request as multipart/form-data.
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content("--boundary\r\nContent-Disposition: form-data; name=\"file\";"
                                + " filename=\"evidence.pdf\"\r\n\r\nbytes\r\n--boundary--"))
                .andExpect(status().isUnsupportedMediaType());

        // Then: the server answers 415 and the file is not stored.
        assertEquals(0, messages.count());
    }

    @Test
    void scenario3_encodedImageIsRefusedCountedAndLoggedWithoutTheText() throws Exception {
        // Given: a user pasting an encoded image into the text box.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        ListAppender<ILoggingEvent> logs = attachAppenderToRejectionMetrics();
        double countBefore = rejectedCount(REASON_UNSUPPORTED);

        try {
            // When: he sends the message.
            mockMvc.perform(send(roomId, ADA, ENCODED_IMAGE))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.reason").value(REASON_UNSUPPORTED));

            // Then: nothing is persisted and the incident is counted.
            assertEquals(0, messages.count());
            assertEquals(countBefore + 1.0, rejectedCount(REASON_UNSUPPORTED), 0.0);

            // Then: one WARN line records the incident without ever carrying the text.
            List<ILoggingEvent> warnings = warnEvents(logs);
            assertEquals(1, warnings.size(), "Exactly one WARN log is expected");
            String formatted = warnings.get(0).getFormattedMessage();
            assertFalse(formatted.contains("iVBORw0KGgo"), "The log must not carry the payload");
            assertFalse(formatted.contains("data:image"), "The log must not carry the content");
            assertTrue(formatted.contains(REASON_UNSUPPORTED), "The log must carry the reason");
        } finally {
            detachAppender(logs);
        }
    }

    @Test
    void scenario4_legitimateCodeBlockIsNotBlockedByTheBase64Heuristic() throws Exception {
        // Given: a student writing a message with a fenced block holding a long hash.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String hash = "a1b2c3d4".repeat(HASH_REPEATS);
        String content = "mi hash:\n```\n" + hash + "\n```";

        // When: he sends it.
        mockMvc.perform(send(roomId, ADA, content))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value(content));

        // Then: it is delivered normally and the heuristic does not fire.
        assertEquals(1, messages.count());
    }

    @Test
    void scenario5_bodyOverTheLimitIsRefusedAndNothingIsStored() throws Exception {
        // Given: a room whose send path is protected by the 16 KB body limit.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String oversized = "a".repeat(OVERSIZED_CONTENT_CHARS);
        String body = json(new SendMessageRequest(oversized));

        // When: the body arrives larger than the limit.
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.reason").value("PAYLOAD_TOO_LARGE"));

        // Then: the request never reaches the pipeline and nothing is stored.
        assertTrue(body.getBytes(StandardCharsets.UTF_8).length > BODY_LIMIT_BYTES,
                "The fixture must exceed the 16 KB limit to prove anything");
        assertEquals(0, messages.count());
    }

    @Test
    void theLongestMessageTheRuleAllowsFitsTheBodyLimitWhateverItsCharacters() throws Exception {
        // Given: 2000 characters, the rule's maximum, each taking 3 bytes in UTF-8.
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String longest = "€".repeat(TextOnlyFilter.MAX_LENGTH);
        String body = json(new SendMessageRequest(longest));
        assertTrue(body.getBytes(StandardCharsets.UTF_8).length > 4096,
                "The fixture must exceed the old 4 KB limit to prove anything");

        // When / Then: it is published, instead of being refused as too large.
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
        assertEquals(1, messages.count());
    }

    private long timeValidationOf(final String content) {
        for (int round = 0; round < WARM_UP_ROUNDS; round++) {
            textOnlyFilter.inspect(content);
        }
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        textOnlyFilter.inspect(content);
        stopWatch.stop();
        return stopWatch.getTotalTimeMillis();
    }

    private double rejectedCount(final String reason) {
        Counter counter = meterRegistry.find(METRIC_NAME).tag("type", reason).counter();
        return counter == null ? 0.0 : counter.count();
    }

    private ListAppender<ILoggingEvent> attachAppenderToRejectionMetrics() {
        Logger logger = (Logger) LoggerFactory.getLogger(RejectionMetrics.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detachAppender(final ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(RejectionMetrics.class);
        logger.detachAppender(appender);
        appender.stop();
    }

    private List<ILoggingEvent> warnEvents(final ListAppender<ILoggingEvent> appender) {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .toList();
    }

    private MockHttpServletRequestBuilder send(final String roomId, final UUID senderId, final String content)
            throws Exception {
        return post("/api/notifications/chat/channels/" + roomId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new SendMessageRequest(content)));
    }

    private String open(final PersonBody actor, final PersonBody peer, final CoursePhase phase) throws Exception {
        if (phase == CoursePhase.ACTIVE) {
            roster.enrollActive(COURSE, actor.id());
            roster.enrollActive(COURSE, peer.id());
        }
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", actor.id().toString())
                        .header(IdentityHeaders.USER_ROLES, actor.role().name())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(actor, peer, course(phase)))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private CourseBody course(final CoursePhase phase) {
        return new CourseBody(COURSE, phase, List.of(ADA, BEA, CAL), List.of());
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
