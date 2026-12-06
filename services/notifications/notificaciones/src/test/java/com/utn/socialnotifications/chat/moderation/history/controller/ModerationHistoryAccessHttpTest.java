package com.utn.socialnotifications.chat.moderation.history.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryAuditor;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryService;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may read the moderation history over HTTP, and what the read leaves behind (HU 3/20 - T03).
 *
 * <p>CA2 is the reason this class exists: a student or a professor who asks for the history must be
 * refused and must not see a single record. The refusal is asserted on the body as well as on the
 * status, because a 403 that still carried rows would satisfy neither the story nor the reason it
 * was written.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("Moderation history access over HTTP (HU 3/20 - T03)")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.TooManyFields"})
class ModerationHistoryAccessHttpTest {

    /** Endpoint under test. */
    private static final String HISTORY = "/api/notifications/chat/admin/moderation/history";

    /** Reference instant the seeded row is positioned at. */
    private static final Instant T0 = Instant.parse("2026-10-01T00:00:00Z");

    /** Organization that owns the seeded course and incident. */
    private static final UUID TEST_ORGANIZATION = UUID.fromString("0a000000-0000-4000-8000-00000000000a");

    @Autowired
    private ModerationHistoryService historyService;

    @Autowired
    private ModerationHistoryAuditor historyAuditor;

    @Autowired
    private OrganizationResourceGuard organizationGuard;

    @Autowired
    private ConversationExceptionHandler exceptionHandler;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private Logger auditLogger;
    private ListAppender<ILoggingEvent> appender;
    private UUID course;
    private UUID channel;
    private UUID ana;
    private UUID reader;

    @BeforeEach
    void setUp() {
        mockMvc = WireMockMvc.standalone(securedController())
                .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                        exceptionHandler)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        auditLogger = (Logger) LoggerFactory.getLogger(ModerationHistoryAuditor.class);
        appender = new ListAppender<>();
        appender.start();
        auditLogger.addAppender(appender);
        // The test profile runs the root logger at WARN, so without this the trace never reaches
        // the appender and every assertion below would pass over an empty list.
        auditLogger.setLevel(Level.INFO);

        course = UUID.randomUUID();
        channel = UUID.randomUUID();
        ana = UUID.randomUUID();
        reader = UUID.randomUUID();

        courseProjectionRepository.saveAndFlush(new CourseProjection(course,
                TEST_ORGANIZATION, CourseStatus.ACTIVE, T0));
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channel, "curso", course));
        seedIncident();
    }

    @AfterEach
    void detachAppender() {
        auditLogger.detachAppender(appender);
        auditLogger.setLevel(null);
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("An administrator reads the history")
    void anAdministratorReads() throws Exception {
        mockMvc.perform(history("ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));
    }

    @Test
    @DisplayName("A gestor reads the history")
    void aGestorReads() throws Exception {
        mockMvc.perform(history("GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));
    }

    @Test
    @DisplayName("A student is refused and sees no record")
    void aStudentIsRefused() throws Exception {
        mockMvc.perform(history("STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.content").doesNotExist())
                .andExpect(jsonPath("$.total_elements").doesNotExist());
    }

    @Test
    @DisplayName("A professor is refused: this history is not the course console")
    void aProfessorIsRefused() throws Exception {
        mockMvc.perform(history("PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.content").doesNotExist());
    }

    @Test
    @DisplayName("A caller with no role at all is refused")
    void aCallerWithoutRolesIsRefused() throws Exception {
        mockMvc.perform(history(null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.content").doesNotExist());
    }

    @Test
    @DisplayName("A permitted read records who asked, what they asked and how much they got")
    void recordsThePermittedRead() throws Exception {
        mockMvc.perform(history("ADMIN")
                        .param("course_id", course.toString())
                        )
                .andExpect(status().isOk());

        assertThat(auditLines())
                .singleElement()
                .satisfies(line -> {
                    assertThat(line).contains("SECURITY.MODERATION_HISTORY");
                    assertThat(line).contains(reader.toString());
                    assertThat(line).contains("ADMIN");
                    assertThat(line).contains(course.toString());
                });
    }

    @Test
    @DisplayName("The audit line never carries the moderated text")
    void theAuditLineCarriesNoContent() throws Exception {
        mockMvc.perform(history("ADMIN"))
                .andExpect(status().isOk());

        assertThat(auditLines()).noneMatch(line -> line.contains("mensaje moderado"));
    }

    @Test
    @DisplayName("A refused read records nothing, because nothing was read")
    void aRefusedReadRecordsNothing() throws Exception {
        mockMvc.perform(history("STUDENT"))
                .andExpect(status().isForbidden());

        assertThat(auditLines()).isEmpty();
    }

    private List<String> auditLines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private MockHttpServletRequestBuilder history(final String roles) {
        final List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        if (roles != null) {
            for (final String role : roles.split(",")) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }
        }
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(reader.toString(), null, authorities));
        final MockHttpServletRequestBuilder request = get(HISTORY)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, reader.toString())
                .header(IdentityHeaders.ORGANIZATION_ID, TEST_ORGANIZATION.toString());
        if (roles != null) {
            request.header(IdentityHeaders.USER_ROLES, roles);
        }
        return request;
    }

    private ModerationHistoryController securedController() {
        final ModerationHistoryController target = new ModerationHistoryController(
                historyService, historyAuditor, organizationGuard);
        final ProxyFactory factory = new ProxyFactory(target);
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (ModerationHistoryController) factory.getProxy();
    }

    private void seedIncident() {
        final UUID messageId = UUID.randomUUID();
        messageRepository.saveAndFlush(
                ChatFixtures.message(messageId, channel, ana, "mensaje moderado", true, T0));
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(course)
                .withChannelId(channel)
                .withOriginMessageId(messageId)
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .withSeverity(ModerationSeverity.HIGH)
                .withOpenedAt(T0)
                .build();
        incidentRepository.saveAndFlush(incident);
        jdbcTemplate.update("UPDATE chat_incident SET organization_id = ? WHERE id = ?",
                TEST_ORGANIZATION, incident.getId());
    }
}
