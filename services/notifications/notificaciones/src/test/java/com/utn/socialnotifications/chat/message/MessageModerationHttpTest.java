package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ChatController;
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
import com.utn.socialnotifications.chat.dto.ChatMessageDto;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.support.Organizations;

/**
 * A message moderation blocks is refused, but it must stay stored as blocked so it can be appealed.
 * This test runs without a surrounding transaction: it proves the store really commits even though
 * the request ends with an error.
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MessageModerationHttpTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID ADA = UUID.randomUUID();
    private static final UUID BEA = UUID.randomUUID();

    @MockitoBean
    private ModerationPort moderation;

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private MessageController messageController;

    @Autowired
    private ChatController chatController;

    @Autowired
    private MessageExceptionHandler messageExceptionHandler;

    @Autowired
    private ChatMessageRepository messages;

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

    private MockMvc mockMvc;

    private UUID channelId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = WireMockMvc.standalone(conversationController, messageController, chatController)
                .setControllerAdvice(messageExceptionHandler, conversationExceptionHandler)
                .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
                .build();
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.BLOCKED);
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
        messages.deleteAll(messages.findByChannelId(channelId));
        members.deleteAll(members.findByChannelIdAndLeftAtIsNull(channelId));
        channels.deleteById(channelId);
    }

    @Test
    void anEvaluatorThatFailsLeavesTheMessageStoredAsPendingAndTheAuthorGets202() throws Exception {
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.DEFERRED);

        MvcResult result = mockMvc.perform(post("/api/notifications/chat/channels/" + channelId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.content").value("hello"))
                .andReturn();

        UUID messageId = UUID.fromString(
                objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
        assertEquals(ModerationStatus.PENDING, messages.findById(messageId).orElseThrow().getModerationStatus());
    }

    @Test
    void aBlockedMessageIsRefusedWithItsIdButStaysStoredAsBlocked() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/channels/" + channelId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"something rude\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("MODERATION_BLOCKED"))
                .andExpect(jsonPath("$.message_id").exists())
                .andReturn();

        UUID messageId = UUID.fromString(
                objectMapper.readTree(result.getResponse().getContentAsString()).get("message_id").asText());
        ChatMessage stored = messages.findById(messageId).orElseThrow();
        assertEquals(ModerationStatus.BLOCKED, stored.getModerationStatus());
        assertEquals(ADA, stored.getAuthorId());
        assertTrue(messages.findByChannelId(channelId).size() == 1);
    }

    @Test
    void theOldEndpointAnswersBlockedTrueAndStoresTheSameBlockedMessage() throws Exception {
        mockMvc.perform(post("/api/notifications/chat/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ChatMessageDto(channelId, null, "something rude", false))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.blocked").value(true));

        assertEquals(ModerationStatus.BLOCKED, messages.findByChannelId(channelId).get(0).getModerationStatus());
    }
}
