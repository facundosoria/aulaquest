package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.BodySizeLimitFilter;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.service.ConversationService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.StopWatch;
import org.springframework.web.context.WebApplicationContext;

/**
 * BDD acceptance of the course group channel (HU3/1, T10): the four scenarios of the story, driven
 * through the real send path and the real listing.
 *
 * <p>Not transactional on purpose: provisioning runs in its own transaction, which only sees committed
 * projection rows. Every test uses fresh identifiers, so committed data does not leak between them.</p>
 */
@SpringBootTest
@DisplayName("HU3/1 / T10 — Course channel BDD")
class CourseChannelBddIntegrationTest {

    private final UUID ada = UUID.randomUUID();
    private final UUID bea = UUID.randomUUID();
    private final UUID prof = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();

    /** Cross the whole request path, including the send guards, in under half a second. */
    private static final long ROUND_TRIP_BUDGET_MILLIS = 500;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BodySizeLimitFilter bodySizeLimitFilter;

    @Autowired
    private CourseChannelProvisioningService provisioning;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(bodySizeLimitFilter)
                .build();
    }

    @Test
    @DisplayName("Scenario 1: a member writes in an active course channel and it is stored")
    void scenario1SendingInAnActiveCourse() throws Exception {
        UUID courseId = course(CourseStatus.ACTIVE);
        enroll(courseId, ada, ParticipantRole.STUDENT);
        enroll(courseId, prof, ParticipantRole.PROFESSOR);
        provision(courseId);
        UUID channelId = channelIdOf(courseId);
        String text = "Buenas tardes, ¿a qué hora cierra la entrega?";
        // Warm-up send first: the first request pays the servlet and filter initialization, which is
        // nothing the budget this asserts is about.
        mockMvc.perform(send(channelId, ada, "calentando")).andExpect(status().isCreated());

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        mockMvc.perform(send(channelId, ada, text))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.sender_id").value(ada.toString()))
                .andExpect(jsonPath("$.content").value(text));
        stopWatch.stop();

        assertThat(stopWatch.getTotalTimeMillis()).isLessThan(ROUND_TRIP_BUDGET_MILLIS);
        assertThat(messageRepository.findByChannelId(channelId)).hasSize(2);
    }

    @Test
    @DisplayName("Scenario 2: somebody who does not belong to the course is refused with 403")
    void scenario2AnOutsiderIsRefused() throws Exception {
        UUID courseId = course(CourseStatus.ACTIVE);
        enroll(courseId, ada, ParticipantRole.STUDENT);
        provision(courseId);
        UUID channelId = channelIdOf(courseId);

        mockMvc.perform(send(channelId, outsider, "no pertenezco a este curso"))
                .andExpect(status().isForbidden());

        assertThat(messageRepository.findByChannelId(channelId)).isEmpty();
    }

    @Test
    @DisplayName("Scenario 3: writing to an archived course channel is refused with 422")
    void scenario3ArchivedCourseIsReadOnly() throws Exception {
        UUID courseId = course(CourseStatus.ARCHIVED);
        enroll(courseId, ada, ParticipantRole.STUDENT);
        provision(courseId);
        UUID channelId = channelIdOf(courseId);

        mockMvc.perform(send(channelId, ada, "curso archivado"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("ROOM_CLOSED"));

        assertThat(messageRepository.findByChannelId(channelId)).isEmpty();
    }

    @Test
    @DisplayName("Scenario 4: a draft channel is hidden from the student and visible to the teacher")
    void scenario4DraftChannelIsHiddenFromStudents() {
        UUID courseId = course(CourseStatus.DRAFT);
        enroll(courseId, ada, ParticipantRole.STUDENT);
        enroll(courseId, prof, ParticipantRole.PROFESSOR);
        provision(courseId);
        UUID channelId = channelIdOf(courseId);

        assertThat(idsIn(conversationService.list(ada))).doesNotContain(channelId);
        assertThat(idsIn(conversationService.list(prof))).contains(channelId);
    }

    private UUID course(final CourseStatus status) {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, status, Instant.now()));
        return courseId;
    }

    private void enroll(final UUID courseId, final UUID userId, final ParticipantRole role) {
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, userId, role, Instant.now()));
    }

    private void provision(final UUID courseId) {
        provisioning.provision(courseId);
    }

    private UUID channelIdOf(final UUID courseId) {
        ChatChannel channel = channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow();
        return channel.getId();
    }

    private List<UUID> idsIn(final List<ConversationResponse> conversations) {
        return conversations.stream().map(ConversationResponse::id).toList();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder send(
            final UUID channelId, final UUID senderId, final String content) throws Exception {
        return post("/api/notifications/chat/channels/" + channelId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new SendMessageRequest(content)));
    }
}
