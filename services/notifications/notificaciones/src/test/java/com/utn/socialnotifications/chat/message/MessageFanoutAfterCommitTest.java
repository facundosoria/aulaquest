package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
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
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.service.UnreadWindowService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.support.Organizations;

/**
 * A fan-out is told about a message only after its transaction committed. A replica that learns about the
 * message from an announcement reads it from its own database, so it must already be there. The test
 * runs without a surrounding transaction and reads the row from another connection from inside the
 * fan-out: it only sees it if it was committed.
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MessageFanoutAfterCommitTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID ADA = UUID.randomUUID();
    private static final UUID BEA = UUID.randomUUID();

    /** Records, for each call, whether the row was already visible from another connection. */
    static final class RecordingFanout implements MessageFanout {

        private final ChatMessageRepository repository;
        private final List<Boolean> deliveredVisible = new CopyOnWriteArrayList<>();
        private final List<Boolean> blockedVisible = new CopyOnWriteArrayList<>();

        RecordingFanout(final ChatMessageRepository messageRepository) {
            this.repository = messageRepository;
        }

        @Override
        public void delivered(final ChatMessage message) {
            deliveredVisible.add(visibleFromAnotherConnection(message.getId()));
        }

        @Override
        public void blocked(final ChatMessage message) {
            blockedVisible.add(visibleFromAnotherConnection(message.getId()));
        }

        private boolean visibleFromAnotherConnection(final UUID id) {
            try {
                return CompletableFuture.supplyAsync(() -> repository.findById(id).isPresent())
                        .get(10, TimeUnit.SECONDS);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        RecordingFanout recordingFanout(final ChatMessageRepository repository) {
            return new RecordingFanout(repository);
        }
    }

    @MockitoBean
    private ModerationPort moderation;

    @MockitoBean
    private UnreadWindowService windowService;

    @Autowired
    private RecordingFanout recording;

    @Autowired
    private SendMessageUseCase useCase;

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatOutboxEventRepository outboxEvents;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private CourseProjectionRepository courseProjections;

    @Autowired
    private CourseMembershipProjectionRepository courseMemberships;

    private UUID channelId;

    @BeforeEach
    void setUp() throws Exception {
        recording.deliveredVisible.clear();
        recording.blockedVisible.clear();
        MockMvc mockMvc = WireMockMvc.standalone(conversationController)
                .setControllerAdvice(conversationExceptionHandler)
                .build();
        roster.enrollActive(COURSE, ADA);
        roster.enrollActive(COURSE, BEA);
        linkTeacher();
        CourseBody course = new CourseBody(COURSE, CoursePhase.ACTIVE, List.of(ADA), List.of(BEA));
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", ADA.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new OpenConversationRequest(
                                new PersonBody(ADA, ParticipantRole.STUDENT),
                                new PersonBody(BEA, ParticipantRole.PROFESSOR), course))))
                .andExpect(status().isOk())
                .andReturn();
        channelId = UUID.fromString(
                objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    private void linkTeacher() {
        if (courseProjections.findById(COURSE).isEmpty()) {
            courseProjections.saveAndFlush(new CourseProjection(COURSE, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        }
        remember(ADA, ParticipantRole.STUDENT);
        remember(BEA, ParticipantRole.PROFESSOR);
    }

    private void remember(final UUID userId, final ParticipantRole role) {
        final CourseMembershipProjectionId id = new CourseMembershipProjectionId(COURSE, userId);
        if (courseMemberships.findById(id).isEmpty()) {
            courseMemberships.saveAndFlush(
                    new CourseMembershipProjection(COURSE, userId, role, Instant.now()));
        }
    }

    @AfterEach
    void cleanUp() {
        outboxEvents.deleteAll();
        messages.deleteAll(messages.findByChannelId(channelId));
        members.deleteAll(members.findByChannelIdAndLeftAtIsNull(channelId));
        channels.deleteById(channelId);
    }

    @Test
    void deliveredIsCalledOnlyOnceTheMessageIsCommitted() {
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);

        useCase.send(new SendMessageCommand(channelId, ADA, "hello"));

        assertEquals(List.of(true), recording.deliveredVisible,
                "delivered() must run after the commit: the row is visible from another connection");
        assertEquals(1, outboxEvents.findAll().stream()
                .filter(event -> channelId.equals(event.getAggregateId()))
                .filter(event -> event.getStatus() == ChatOutboxStatus.PENDING)
                .count(), "the bus event must be durable before after-commit fan-outs run");
        assertTrue(recording.blockedVisible.isEmpty());
    }

    @Test
    void blockedIsCalledOnlyOnceTheBlockedMessageIsCommitted() {
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.BLOCKED);

        assertThrows(MessageBlockedException.class,
                () -> useCase.send(new SendMessageCommand(channelId, ADA, "something rude")));

        assertEquals(List.of(true), recording.blockedVisible,
                "blocked() must run after the commit too");
        assertFalse(recording.deliveredVisible.contains(true), "a blocked message is never delivered");
        assertTrue(recording.deliveredVisible.isEmpty());
    }
}
