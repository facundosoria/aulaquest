package com.utn.socialnotifications.chat.teacher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.message.MessageController;
import com.utn.socialnotifications.chat.message.MessageExceptionHandler;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/**
 * BDD acceptance of the teacher-student chat (HU3/4, T09): the four scenarios of the story, driven
 * through the real open and send paths, with the academic link taken from the projection.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/4 / T09 — Teacher direct BDD")
class TeacherDirectChatBddIntegrationTest {

    private static final UUID TEACHER = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID STUDENT = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID STRANGER = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private MessageController messageController;

    @Autowired
    private MessageExceptionHandler messageExceptionHandler;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipProjectionRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = WireMockMvc.standalone(conversationController, messageController)
                .setControllerAdvice(messageExceptionHandler, conversationExceptionHandler)
                .build();
        // The archived course where the teacher and the student met. The stranger never took it.
        courseProjectionRepository.saveAndFlush(new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ARCHIVED, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, TEACHER, ParticipantRole.PROFESSOR, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, STUDENT, ParticipantRole.STUDENT, Instant.now()));
    }

    @Test
    @DisplayName("Scenario 1: the teacher writes in an archived course")
    void scenario1TeacherWritesInAnArchivedCourse() throws Exception {
        String roomId = open(TEACHER, ParticipantRole.PROFESSOR, STUDENT, ParticipantRole.STUDENT);

        send(roomId, TEACHER, "Quedó cargada la nota final del recuperatorio en actas")
                .andExpect(status().isCreated());

        assertThat(messages.findByChannelId(UUID.fromString(roomId))).hasSize(1);
        assertThat(channels.findById(UUID.fromString(roomId)).orElseThrow().isAcademicRecord())
                .as("the teacher channel is part of the academic record")
                .isTrue();
    }

    @Test
    @DisplayName("Scenario 2: the student replies inside the thread the teacher opened")
    void scenario2StudentRepliesInTheThread() throws Exception {
        String roomId = open(TEACHER, ParticipantRole.PROFESSOR, STUDENT, ParticipantRole.STUDENT);
        send(roomId, TEACHER, "Quedó cargada la nota final").andExpect(status().isCreated());

        send(roomId, STUDENT, "Muchas gracias, profesor, confirmado").andExpect(status().isCreated());

        assertThat(messages.findByChannelId(UUID.fromString(roomId))).hasSize(2);
    }

    @Test
    @DisplayName("Scenario 3: a teacher cannot open a chat with a student of other teachers")
    void scenario3TeacherCannotReachAStranger() throws Exception {
        mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", TEACHER.toString()).header("X-User-Roles", "PROFESSOR").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(teacher(TEACHER), student(STRANGER), course()))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Scenario 4: a student cannot start the conversation in an archived course")
    void scenario4StudentCannotStartInAnArchivedCourse() throws Exception {
        mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", STUDENT.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(student(STUDENT), teacher(TEACHER), course()))))
                .andExpect(status().isForbidden());
    }

    private String open(final UUID actorId, final ParticipantRole actorRole,
                        final UUID peerId, final ParticipantRole peerRole) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", actorId.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(new PersonBody(actorId, actorRole),
                                new PersonBody(peerId, peerRole), course()))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions send(final String roomId, final UUID senderId,
                                                                   final String content) throws Exception {
        return mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new SendMessageRequest(content))));
    }

    private PersonBody teacher(final UUID id) {
        return new PersonBody(id, ParticipantRole.PROFESSOR);
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private CourseBody course() {
        return new CourseBody(COURSE, CoursePhase.ARCHIVED, List.of(STUDENT), List.of(TEACHER));
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
