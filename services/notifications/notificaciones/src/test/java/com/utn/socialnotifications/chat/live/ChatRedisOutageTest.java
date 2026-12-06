package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.channel.CourseChannelProvisioningService;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.support.MockPersonAuthenticationFilter;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * What the chat does while Redis is unreachable (HU3/18, T04).
 *
 * <p>The outage is forced by making the Redis template throw, not by assuming no Redis is running:
 * a developer with a local Redis would otherwise see this suite behave differently. Mocking the
 * template takes down every live component at once, which is what a real outage looks like.</p>
 *
 * <p>Not transactional, because sending goes through the real path and its fan-out runs after the
 * commit.</p>
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("HU3/18 / T04 — The chat while Redis is down")
class ChatRedisOutageTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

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
    private ChatChannelMemberRepository channelMemberRepository;

    @Autowired
    private ChatRedisGuard guard;

    @Autowired
    private DirectoryPersonRepository directoryRepository;

    @MockitoBean
    private StringRedisTemplate redis;

    private MockMvc mockMvc;

    private UUID channelId;

    private UUID courseId;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new MockPersonAuthenticationFilter())
                .defaultRequest(get("/")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_PRINCIPAL_TYPE)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString()))
                .build();
        // Every entry point of the template refuses, the way an unreachable Redis does.
        final QueryTimeoutException down = new QueryTimeoutException("redis is down");
        when(redis.opsForValue()).thenThrow(down);
        when(redis.opsForZSet()).thenThrow(down);
        when(redis.opsForHash()).thenThrow(down);
        when(redis.execute(any(), any(), any())).thenThrow(down);
        when(redis.expire(anyString(), any())).thenThrow(down);
        when(redis.delete(anyString())).thenThrow(down);

        courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        enroll(courseId, ana);
        enroll(courseId, bruno);
        final DirectoryPerson listed = new DirectoryPerson(bruno);
        listed.apply("Bruno", "Díaz", "STUDENT", DirectoryPerson.ACTIVE, Instant.now());
        directoryRepository.saveAndFlush(listed);
        provisioning.provision(courseId);
        channelId = channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow().getId();
    }

    @Test
    @DisplayName("A message is still sent and still read back")
    void aMessageIsStillSentAndStillReadBack() throws Exception {
        mockMvc.perform(post("/api/notifications/chat/channels/" + channelId + "/messages")
                        .header(IdentityHeaders.USER_ID, ana)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("sigue andando"))))
                .andExpect(status().isCreated());

        assertThat(messageRepository.findByChannelId(channelId)).hasSize(1);
        mockMvc.perform(get("/api/notifications/chat/channels/" + channelId + "/messages")
                        .header(IdentityHeaders.USER_ID, bruno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].content").value("sigue andando"));
    }

    @Test
    @DisplayName("The presence of a classmate reads unknown, never offline")
    void thePresenceOfAClassmateReadsUnknown() throws Exception {
        mockMvc.perform(get("/api/notifications/chat/presence")
                        .param("userIds", bruno.toString())
                        .header(IdentityHeaders.USER_ID, ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].user_id").value(bruno.toString()))
                .andExpect(jsonPath("$[0].status").value("UNKNOWN"));
    }

    @Test
    @DisplayName("The group counter answers not available, not a zero")
    void theGroupCounterAnswersNotAvailable() throws Exception {
        mockMvc.perform(get("/api/notifications/chat/channels/" + channelId + "/presence/count")
                        .header(IdentityHeaders.USER_ID, ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.online").value(0));
    }

    @Test
    @DisplayName("The breaker opens, so the outage is not retried on every call")
    void theBreakerOpensSoTheOutageIsNotRetriedOnEveryCall() throws Exception {
        for (int attempt = 0; attempt < ChatRedisGuard.FAILURES_TO_OPEN; attempt++) {
            mockMvc.perform(get("/api/notifications/chat/presence")
                            .param("userIds", bruno.toString())
                            .header(IdentityHeaders.USER_ID, ana))
                    .andExpect(status().isOk());
        }

        // Once open, the components skip Redis entirely instead of failing and logging per call,
        // which is what keeps an outage from flooding the logs.
        assertThat(guard.allow()).isFalse();
    }

    @AfterEach
    void cleanUp() {
        // This suite commits, so it has to take its rows back out: other suites assert on global
        // counts and would read these as their own.
        messageRepository.deleteAll(messageRepository.findByChannelId(channelId));
        channelMemberRepository.deleteAll(
                channelMemberRepository.findByChannelIdAndLeftAtIsNull(channelId));
        channelRepository.deleteById(channelId);
        membershipRepository.deleteAll(membershipRepository.findByCourseIdAndActiveTrue(courseId));
        courseRepository.deleteById(courseId);
        directoryRepository.deleteById(bruno);
    }

    private void enroll(final UUID enrolledCourseId, final UUID userId) {
        membershipRepository.saveAndFlush(
                new CourseMembershipProjection(enrolledCourseId, userId, ParticipantRole.STUDENT, Instant.now()));
    }
}
