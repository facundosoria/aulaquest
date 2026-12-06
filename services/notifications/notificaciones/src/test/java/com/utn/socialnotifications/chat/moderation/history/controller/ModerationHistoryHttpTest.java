package com.utn.socialnotifications.chat.moderation.history.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryService;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.MockPersonAuthenticationFilter;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * HTTP behaviour of the moderation history endpoint (HU 3/20 - T02).
 *
 * <p>Pins the wire as much as the behaviour. The query parameter that narrows by course travels
 * {@code course_id}, like the sibling retention-decisions endpoint the same backoffice reads, and
 * the body fields travel snake_case. Those names are the part a screen breaks on silently, so they
 * are asserted literally rather than through the DTO.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("Moderation history endpoint (HU 3/20 - T02)")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.TooManyFields"})
class ModerationHistoryHttpTest {

    /** Endpoint under test. */
    private static final String HISTORY = "/api/notifications/chat/admin/moderation/history";

    /** Reference instant every seeded row is positioned around. */
    private static final Instant T0 = Instant.parse("2026-10-01T00:00:00Z");

    /** Backoffice reader every request in this class travels as. Who may read is HU 3/20 - T03. */
    private static final UUID READER = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");

    @Autowired
    private ModerationHistoryController controller;

    @Autowired
    private ConversationExceptionHandler exceptionHandler;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Autowired
    private ChatModerationIncidentRepository moderationIncidentRepository;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private UUID courseA;
    private UUID courseB;
    private UUID channelA;
    private UUID channelB;
    private UUID ana;
    private UUID bruno;

    @BeforeEach
    void setUp() {
        mockMvc = WireMockMvc.standalone(controller)
                .addFilters(new MockPersonAuthenticationFilter())
                .setControllerAdvice(exceptionHandler)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        courseA = UUID.randomUUID();
        courseB = UUID.randomUUID();
        channelA = UUID.randomUUID();
        channelB = UUID.randomUUID();
        ana = UUID.randomUUID();
        bruno = UUID.randomUUID();

        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelA, "curso A", courseA));
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelB, "curso B", courseB));
        courseProjectionRepository.saveAndFlush(
                new CourseProjection(courseA, Organizations.ORG_A, CourseStatus.ACTIVE, T0));
        courseProjectionRepository.saveAndFlush(
                new CourseProjection(courseB, Organizations.ORG_A, CourseStatus.ACTIVE, T0));
    }

    @Test
    @DisplayName("Answers one record per incident with the field names the backoffice reads")
    void answersTheContractFieldNames() throws Exception {
        final UUID messageId = blockedMessage(channelA, ana, T0);
        final UUID incidentId = incident(courseA, channelA, messageId, T0);
        moderationIncident(messageId, "HATE_SPEECH");

        mockMvc.perform(history().param("course_id", courseA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].incident_id").value(incidentId.toString()))
                .andExpect(jsonPath("$.content[0].course_id").value(courseA.toString()))
                .andExpect(jsonPath("$.content[0].channel_id").value(channelA.toString()))
                .andExpect(jsonPath("$.content[0].message_id").value(messageId.toString()))
                .andExpect(jsonPath("$.content[0].author_id").value(ana.toString()))
                .andExpect(jsonPath("$.content[0].incident_type").value("MODERATION_BLOCK"))
                .andExpect(jsonPath("$.content[0].incident_status").value("ABIERTO"))
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.content[0].category").value("HATE_SPEECH"))
                .andExpect(jsonPath("$.content[0].occurred_at").exists());
    }

    @Test
    @DisplayName("Narrows by course")
    void narrowsByCourse() throws Exception {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);
        incident(courseB, channelB, blockedMessage(channelB, bruno, T0), T0);

        mockMvc.perform(history().param("course_id", courseA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].course_id").value(courseA.toString()));
    }

    @Test
    @DisplayName("Narrows by the author of the moderated message")
    void narrowsByUser() throws Exception {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);
        incident(courseA, channelA, blockedMessage(channelA, bruno, T0), T0);

        mockMvc.perform(history().param("user_id", ana.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].author_id").value(ana.toString()));
    }

    @Test
    @DisplayName("The date range includes its start and excludes its end")
    void appliesHalfOpenRange() throws Exception {
        final Instant end = T0.plus(2, ChronoUnit.DAYS);
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);
        incident(courseA, channelA, blockedMessage(channelA, ana, end), end);

        mockMvc.perform(history()
                        .param("course_id", courseA.toString())
                        .param("from", T0.toString())
                        .param("to", end.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].occurred_at").value(Matchers.startsWith("2026-10-01")));
    }

    @Test
    @DisplayName("Combined filters return only what satisfies all of them")
    void combinesEveryFilter() throws Exception {
        final Instant inRange = T0.plus(1, ChronoUnit.DAYS);
        final UUID wanted = incident(courseA, channelA, blockedMessage(channelA, ana, inRange), inRange);
        incident(courseA, channelA, blockedMessage(channelA, bruno, inRange), inRange);
        incident(courseB, channelB, blockedMessage(channelB, ana, inRange), inRange);
        incident(courseA, channelA, blockedMessage(channelA, ana, T0.plus(9, ChronoUnit.DAYS)),
                T0.plus(9, ChronoUnit.DAYS));

        mockMvc.perform(history()
                        .param("course_id", courseA.toString())
                        .param("user_id", ana.toString())
                        .param("from", T0.toString())
                        .param("to", T0.plus(2, ChronoUnit.DAYS).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].incident_id").value(wanted.toString()));
    }

    @Test
    @DisplayName("A page larger than the maximum is capped instead of being served whole")
    void capsThePageSize() throws Exception {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);

        mockMvc.perform(history().param("course_id", courseA.toString()).param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(ModerationHistoryService.MAX_PAGE_SIZE));
    }

    @Test
    @DisplayName("A range that ends before it starts is refused")
    void refusesAnInvertedRange() throws Exception {
        mockMvc.perform(history()
                        .param("from", T0.plus(2, ChronoUnit.DAYS).toString())
                        .param("to", T0.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("from"));
    }

    @Test
    @DisplayName("A course filter that is not an identifier is refused")
    void refusesACourseThatIsNotAnIdentifier() throws Exception {
        mockMvc.perform(history().param("course_id", "no-soy-un-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("The response never carries the blocked text")
    void neverCarriesTheBlockedText() throws Exception {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);

        mockMvc.perform(history().param("course_id", courseA.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.not(Matchers.containsString("mensaje moderado"))));
    }

    /**
     * A request to the history as a backoffice reader. The role travels on every call because the
     * endpoint refuses anyone else; that refusal has its own suite.
     *
     * @return the request builder, still open for parameters.
     */
    private MockHttpServletRequestBuilder history() {
        return get(HISTORY)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, READER.toString())
                .header(IdentityHeaders.USER_ROLES, "ADMIN")
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
    }

    private UUID blockedMessage(final UUID channelId, final UUID authorId, final Instant createdAt) {
        final UUID messageId = UUID.randomUUID();
        messageRepository.saveAndFlush(
                ChatFixtures.message(messageId, channelId, authorId, "mensaje moderado", true, createdAt));
        return messageId;
    }

    private UUID incident(final UUID courseId, final UUID channelId, final UUID messageId, final Instant openedAt) {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(messageId)
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .withSeverity(ModerationSeverity.HIGH)
                .withOpenedAt(openedAt)
                .build();
        incidentRepository.saveAndFlush(incident);
        jdbcTemplate.update("UPDATE chat_incident SET organization_id = ? WHERE id = ?",
                Organizations.ORG_A, incident.getId());
        return incident.getId();
    }

    private void moderationIncident(final UUID messageId, final String category) {
        moderationIncidentRepository.saveAndFlush(ChatModerationIncident.builder()
                .withIncidentId(UUID.randomUUID())
                .withMessageId(messageId)
                .withStatus(IncidentStatus.IN_APPEAL)
                .withSeverity(ModerationSeverity.HIGH)
                .withCategory(category)
                .withRetentionHold(true)
                .withCreatedAt(Instant.now())
                .build());
    }

}
