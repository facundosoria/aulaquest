package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjectionId;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.ratelimit.SendRateLimiter;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * The hybrid send path, end to end over HTTP: access, authorization, text rules, thread context,
 * moderation, store and fan-out, with the seams the production context really uses.
 *
 * <p>Two decisions make these scenarios observable without weakening production code. First, the whole
 * class runs with {@link Propagation#NOT_SUPPORTED}: the send path registers its fan-out on
 * {@code afterCommit}, so a rolled back test transaction would prove nothing about delivery, and a
 * blocked message would never be seen stored. Second, the {@link ModerationPort} the send path uses is
 * a real {@link TimeboxedModeration} wrapping a scripted evaluator, so the timeout and failure policy is
 * the production one instead of a mocked verdict.</p>
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(MessageHybridPipelineBddTest.SendPipelineTestConfiguration.class)
@DisplayName("Hybrid send pipeline")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class MessageHybridPipelineBddTest {

    /** Course the conversations belong to. */
    private static final UUID COURSE = UUID.randomUUID();

    /** Ada, a member of the room. */
    private static final UUID ADA = UUID.randomUUID();

    /** Bea, the other member of the room. */
    private static final UUID BEA = UUID.randomUUID();

    /** Cal, who is never a member of the room. */
    private static final UUID CAL = UUID.randomUUID();

    /** Seconds the limiter asks the client to wait. */
    private static final long RETRY_AFTER_SECONDS = 7L;

    /** How long the slow evaluator takes, longer than any moderation budget. */
    private static final Duration TOO_LATE = Duration.ofSeconds(5L);

    /** Client identifier of the retried send. */
    private static final String CLIENT_MESSAGE_ID = "bdd-duplicate-1";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private CourseProjectionRepository courseProjections;

    @Autowired
    private CourseMembershipProjectionRepository courseMemberships;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ScriptedEvaluator evaluator;

    @Autowired
    private RecordingFanout fanout;

    @MockitoBean
    private SendRateLimiter limiter;

    private MockMvc mockMvc;

    private List<UUID> openedChannels;

    private UUID channelId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        openedChannels = new ArrayList<>();
        evaluator.reset();
        fanout.forget();
        channelId = openConversationBetween(ADA, BEA);
    }

    @AfterEach
    void cleanUp() {
        for (UUID opened : openedChannels) {
            messages.deleteAll(messages.findByChannelId(opened));
            members.deleteAll(members.findByChannelIdAndLeftAtIsNull(opened));
            channels.deleteById(opened);
        }
    }

    @Test
    void plainTextIsStoredAsAllowedAndAnnouncedToTheFanOutsExactlyOnce() throws Exception {
        // Given a member of an open room
        // When the member sends plain text
        MvcResult sent = send(ADA, "{\"content\":\"hola\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.content").value("hola"))
                .andReturn();

        // Then one allowed row is stored and exactly one delivery is announced
        UUID messageId = idOf(sent);
        assertEquals(ModerationStatus.ALLOWED, stored(messageId).getModerationStatus());
        assertEquals(List.of(messageId), fanout.delivered());
        assertTrue(fanout.blocked().isEmpty());
        assertEquals(1, evaluator.calls());
    }

    @Test
    void sendingTheSameClientMessageIdAgainAnswersTheStoredMessageWithoutModeratingItTwice() throws Exception {
        // Given a message already stored under a client identifier
        MvcResult first = send(ADA, "{\"content\":\"hola\",\"client_message_id\":\"" + CLIENT_MESSAGE_ID + "\"}")
                .andExpect(status().isCreated())
                .andReturn();

        // When the same author sends the same identifier again
        MvcResult second = send(ADA, "{\"content\":\"hola\",\"client_message_id\":\"" + CLIENT_MESSAGE_ID + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(idOf(first).toString()))
                .andReturn();

        // Then the same message comes back and nothing is moderated, stored or announced twice
        assertEquals(idOf(first), idOf(second));
        assertEquals(1, messages.findByChannelId(channelId).size());
        assertEquals(1, evaluator.calls());
        assertEquals(List.of(idOf(first)), fanout.delivered());
    }

    @Test
    void aBlockedMessageIsRefusedWithItsIdentifierAndNeverEntersTheRoom() throws Exception {
        // Given an evaluator that blocks the text
        evaluator.willReturn(ModerationVerdict.BLOCKED);

        // When the member sends it
        MvcResult refused = send(ADA, "{\"content\":\"insulto\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("MODERATION_BLOCKED"))
                .andExpect(jsonPath("$.message_id").exists())
                .andReturn();

        // Then it stays stored as blocked for the appeal, and nothing was delivered to the room
        UUID messageId = identifierOf(refused, "message_id");
        ChatMessage blocked = stored(messageId);
        assertEquals(ModerationStatus.BLOCKED, blocked.getModerationStatus());
        assertEquals(ADA, blocked.getAuthorId());
        assertTrue(fanout.delivered().isEmpty());
        assertEquals(List.of(messageId), fanout.blocked());
    }

    @Test
    void anEvaluatorThatAnswersTooLateKeepsTheMessagePendingAndOutOfTheRoom() throws Exception {
        // Given an evaluator slower than the moderation budget
        evaluator.willTake(TOO_LATE);

        // When the member sends
        MvcResult sent = send(ADA, "{\"content\":\"hola\"}")
                .andExpect(status().isAccepted())
                .andReturn();

        // Then the message is kept as pending and nobody is told it was delivered
        assertEquals(ModerationStatus.PENDING, stored(idOf(sent)).getModerationStatus());
        assertTrue(fanout.delivered().isEmpty());
        assertTrue(fanout.blocked().isEmpty());
    }

    @Test
    void anEvaluatorThatFailsKeepsTheMessagePendingAndOutOfTheRoom() throws Exception {
        // Given an evaluator that blows up, the way a 5xx of the real one does
        evaluator.willFail(new IllegalStateException("moderation is down"));

        // When the member sends
        MvcResult sent = send(ADA, "{\"content\":\"hola\"}")
                .andExpect(status().isAccepted())
                .andReturn();

        // Then the message is kept as pending and nobody is told it was delivered
        assertEquals(ModerationStatus.PENDING, stored(idOf(sent)).getModerationStatus());
        assertTrue(fanout.delivered().isEmpty());
        assertTrue(fanout.blocked().isEmpty());
    }

    @Test
    void aThreadReplyCarriesItsParentAndCountsOnTheThreadRoot() throws Exception {
        // Given a message in the room to answer
        MvcResult root = send(ADA, "{\"content\":\"pregunta\"}")
                .andExpect(status().isCreated())
                .andReturn();
        UUID rootId = idOf(root);

        // When another member answers it inside its thread
        MvcResult reply = send(BEA, replyTo(rootId, "THREAD_REPLY", "respuesta"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parent_message_id").value(rootId.toString()))
                .andExpect(jsonPath("$.reply_type").value("THREAD_REPLY"))
                .andReturn();

        // Then the root counts one more reply and the reply is announced
        assertEquals(1, stored(rootId).getThreadReplyCount());
        assertEquals(ReplyType.THREAD_REPLY, stored(idOf(reply)).getReplyType());
        assertEquals(2, messages.findByChannelId(channelId).size());
        assertEquals(List.of(rootId, idOf(reply)), fanout.delivered());
    }

    @Test
    void aReplyToAReplyAndAParentOfAnotherRoomAreBothRefusedAndStoreNothing() throws Exception {
        // Given a thread root with one reply already under it
        MvcResult root = send(ADA, "{\"content\":\"pregunta\"}").andExpect(status().isCreated()).andReturn();
        MvcResult firstReply = send(BEA, replyTo(idOf(root), "THREAD_REPLY", "primera"))
                .andExpect(status().isCreated())
                .andReturn();

        // And a message living in another room
        UUID otherRoom = openConversationBetween(ADA, CAL);
        MvcResult stranger = sendTo(otherRoom, ADA, "{\"content\":\"otro cuarto\"}")
                .andExpect(status().isCreated())
                .andReturn();

        // When somebody answers the reply
        send(BEA, replyTo(idOf(firstReply), "THREAD_REPLY", "anidada"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("NESTED_THREAD"));

        // And when somebody answers the message of the other room
        send(BEA, replyTo(idOf(stranger), "THREAD_REPLY", "ajena"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("PARENT_NOT_FOUND"));

        // Then only the three accepted messages exist
        assertEquals(2, messages.findByChannelId(channelId).size());
        assertEquals(1, messages.findByChannelId(otherRoom).size());
    }

    @Test
    void aDirectReplyToAMessageIsRefusedBeforeAnythingIsReadModeratedOrStored() throws Exception {
        // Given a message in the room, already stored, so nothing of this test is moderated
        UUID rootId = givenVisibleMessage(ADA, "pregunta", Instant.now().minusSeconds(60L));

        // When a member calls it a direct message while answering it
        send(BEA, replyTo(rootId, "DIRECT", "hola"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("INVALID_REPLY"));

        // Then the contradiction is caught before the rate limiter, moderation or the store
        assertEquals(0, evaluator.calls());
        verify(limiter, never()).acquire(any());
        assertEquals(1, messages.findByChannelId(channelId).size());
        assertTrue(fanout.delivered().isEmpty());
    }

    @Test
    void moderationSeesTheTwoLatestVisibleMessagesBeforeTheNewOneAndNothingAfterIt() throws Exception {
        // Given three visible messages and one the room never saw, oldest first
        Instant now = Instant.now();
        givenVisibleMessage(ADA, "uno", now.minusSeconds(40L));
        givenBlockedMessage(ADA, "bloqueado", now.minusSeconds(35L));
        givenVisibleMessage(ADA, "dos", now.minusSeconds(30L));
        givenVisibleMessage(ADA, "tres", now.minusSeconds(25L));

        // When the member sends the fourth message
        send(ADA, "{\"content\":\"cuatro\"}").andExpect(status().isCreated());

        // Then moderation saw the two latest visible ones, and nothing after the reference
        ThreadContext context = evaluator.lastContext();
        assertNotNull(context);
        assertEquals("dos", contentOf(context.minusTwo()));
        assertEquals("tres", contentOf(context.minusOne()));
        assertTrue(context.plusOne().isEmpty());
    }

    @Test
    void aRateLimitedSenderIsRefusedWithRetryAfterAndNothingIsModeratedOrStored() throws Exception {
        // Given an author over the send limit
        doThrow(new RateLimitedException(RETRY_AFTER_SECONDS)).when(limiter).acquire(any());

        // When they send
        send(ADA, "{\"content\":\"hola\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", String.valueOf(RETRY_AFTER_SECONDS)))
                .andExpect(jsonPath("$.reason").value("RATE_LIMITED"));

        // Then the text never reaches moderation and nothing is stored or announced
        assertEquals(0, evaluator.calls());
        assertTrue(messages.findByChannelId(channelId).isEmpty());
        assertTrue(fanout.delivered().isEmpty());
        assertTrue(fanout.blocked().isEmpty());
    }

    @Test
    void somebodyWhoIsNotAMemberIsRefusedBeforeTheTextIsModeratedOrStored() throws Exception {
        // Given somebody who is not in the room
        // When they send anyway
        send(CAL, "{\"content\":\"hola\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_A_MEMBER"));

        // Then the text never reaches moderation, nothing is stored, and nobody is announced
        assertEquals(0, evaluator.calls());
        assertTrue(messages.findByChannelId(channelId).isEmpty());
        assertTrue(fanout.delivered().isEmpty());
        // The counter is the cheapest stage of the precheck and runs before membership is read,
        // so a refusal costs one rate limit attempt and nothing else.
        verify(limiter).acquire(CAL);
    }

    private ResultActions send(final UUID sender, final String body) throws Exception {
        return sendTo(channelId, sender, body);
    }

    private ResultActions sendTo(final UUID channel, final UUID sender, final String body) throws Exception {
        return mockMvc.perform(post("/api/notifications/chat/channels/" + channel + "/messages")
                .header("X-User-Id", sender).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String replyTo(final UUID parentId, final String replyType, final String content) {
        return "{\"content\":\"" + content + "\",\"parent_message_id\":\"" + parentId
                + "\",\"reply_type\":\"" + replyType + "\"}";
    }

    private UUID openConversationBetween(final UUID first, final UUID second) throws Exception {
        roster.enrollActive(COURSE, first);
        roster.enrollActive(COURSE, second);
        linkTeacher(first, second);
        CourseBody course = new CourseBody(COURSE, CoursePhase.ACTIVE, List.of(first), List.of(second));
        MvcResult opened = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", first.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new OpenConversationRequest(
                                new PersonBody(first, ParticipantRole.STUDENT),
                                new PersonBody(second, ParticipantRole.PROFESSOR), course))))
                .andExpect(status().isOk())
                .andReturn();
        UUID openedId = UUID.fromString(json(opened).get("id").asText());
        openedChannels.add(openedId);
        return openedId;
    }

    private void linkTeacher(final UUID studentId, final UUID teacherId) {
        if (courseProjections.findById(COURSE).isEmpty()) {
            courseProjections.saveAndFlush(new CourseProjection(COURSE, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        }
        remember(studentId, ParticipantRole.STUDENT);
        remember(teacherId, ParticipantRole.PROFESSOR);
    }

    private void remember(final UUID userId, final ParticipantRole role) {
        final CourseMembershipProjectionId id = new CourseMembershipProjectionId(COURSE, userId);
        if (courseMemberships.findById(id).isEmpty()) {
            courseMemberships.saveAndFlush(
                    new CourseMembershipProjection(COURSE, userId, role, Instant.now()));
        }
    }

    private UUID givenVisibleMessage(final UUID author, final String content, final Instant createdAt) {
        return messages.save(ChatFixtures.message(UUID.randomUUID(), channelId, author, content, false, createdAt))
                .getId();
    }

    private void givenBlockedMessage(final UUID author, final String content, final Instant createdAt) {
        messages.save(ChatFixtures.message(UUID.randomUUID(), channelId, author, content, true, createdAt));
    }

    private ChatMessage stored(final UUID messageId) {
        return messages.findById(messageId).orElseThrow();
    }

    private UUID idOf(final MvcResult result) throws Exception {
        return identifierOf(result, "id");
    }

    private UUID identifierOf(final MvcResult result, final String field) throws Exception {
        return UUID.fromString(json(result).get(field).asText());
    }

    private JsonNode json(final MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static String contentOf(final Optional<ContextMessage> position) {
        return position.map(ContextMessage::content).orElse(null);
    }

    /**
     * The moderation seam of this suite: a real {@link TimeboxedModeration} around an evaluator the
     * test scripts, so timeout and failure are the production policy.
     */
    @TestConfiguration
    static class SendPipelineTestConfiguration {

        /**
         * The scripted evaluator.
         *
         * @return the evaluator every test scripts for itself.
         */
        @Bean
        ScriptedEvaluator scriptedEvaluator() {
            return new ScriptedEvaluator();
        }

        /**
         * The moderation the send path uses.
         *
         * @param scripted the evaluator under test control.
         * @param budget how long the evaluator has to answer, the configured production budget.
         * @return the timeboxed moderation port.
         */
        @Bean
        @Primary
        ModerationPort scriptedTimeboxedModerationPort(
                final ScriptedEvaluator scripted,
                @Value("${app.chat.moderation.timeout:PT1.5S}") final Duration budget) {
            return new TimeboxedModeration(scripted, budget);
        }

        /**
         * An extra fan-out that only records, added to the production ones, so delivery is observable.
         *
         * @return the recording fan-out.
         */
        @Bean
        RecordingFanout recordingFanout() {
            return new RecordingFanout();
        }
    }

    /**
     * An evaluator the test scripts: it records every call and its context, and answers, waits or
     * fails on demand.
     */
    static final class ScriptedEvaluator implements ModerationPort {

        /** How many times moderation was asked. */
        private final AtomicInteger calls = new AtomicInteger();

        /** The context of every call, in order. */
        private final List<ThreadContext> contexts = new CopyOnWriteArrayList<>();

        /** What it answers when it is in time. */
        private volatile ModerationVerdict verdict = ModerationVerdict.PASS;

        /** How long it takes before answering. */
        private volatile Duration delay = Duration.ZERO;

        /** What it throws instead of answering. */
        private volatile RuntimeException failure;

        @Override
        public ModerationVerdict moderate(final UUID messageId, final String content,
                                          final ThreadContext context) {
            calls.incrementAndGet();
            contexts.add(context);
            RuntimeException broken = failure;
            if (broken != null) {
                throw broken;
            }
            Duration slow = delay;
            if (!slow.isZero()) {
                wait(slow);
            }
            return verdict;
        }

        @Override
        public ModerationVerdict moderate(
                final UUID messageId,
                final UUID courseCohortId,
                final UUID senderId,
                final String content,
                final ThreadContext context) {
            return moderate(messageId, content, context);
        }

        private static void wait(final Duration slow) {
            try {
                Thread.sleep(slow.toMillis());
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            }
        }

        private void reset() {
            calls.set(0);
            contexts.clear();
            verdict = ModerationVerdict.PASS;
            delay = Duration.ZERO;
            failure = null;
        }

        private void willReturn(final ModerationVerdict answer) {
            verdict = answer;
        }

        private void willTake(final Duration slow) {
            delay = slow;
        }

        private void willFail(final RuntimeException broken) {
            failure = broken;
        }

        private int calls() {
            return calls.get();
        }

        private ThreadContext lastContext() {
            return contexts.isEmpty() ? null : contexts.get(contexts.size() - 1);
        }
    }

    /**
     * A fan-out that only remembers what it was told, so delivery and blocking are observable.
     */
    static final class RecordingFanout implements MessageFanout {

        /** Messages the room was told about. */
        private final List<UUID> delivered = new CopyOnWriteArrayList<>();

        /** Messages moderation blocked. */
        private final List<UUID> blocked = new CopyOnWriteArrayList<>();

        @Override
        public void delivered(final ChatMessage message) {
            delivered.add(message.getId());
        }

        @Override
        public void blocked(final ChatMessage message) {
            blocked.add(message.getId());
        }

        private void forget() {
            delivered.clear();
            blocked.clear();
        }

        private List<UUID> delivered() {
            return List.copyOf(delivered);
        }

        private List<UUID> blocked() {
            return List.copyOf(blocked);
        }
    }
}
