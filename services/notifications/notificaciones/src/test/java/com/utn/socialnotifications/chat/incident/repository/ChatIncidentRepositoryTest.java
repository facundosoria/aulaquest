package com.utn.socialnotifications.chat.incident.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentMessage;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.IncidentMessageRole;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repository tests for {@link ChatIncidentRepository} and {@link ChatIncidentMessageRepository} (HU 5/3 - T01).
 */
@SpringBootTest
@Transactional
@DisplayName("ChatIncident and ChatIncidentMessage JPA Repository Tests (HU 5/3 - T01)")
class ChatIncidentRepositoryTest {

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Autowired
    private ChatIncidentMessageRepository incidentMessageRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID channelId;
    private UUID courseId;

    @BeforeEach
    void setUp() {
        // H2 does not run the PostgreSQL trigger that derives this column from course_projection.
        jdbcTemplate.execute("ALTER TABLE chat_incident ALTER COLUMN organization_id SET DEFAULT CAST('"
                + Organizations.ORG_A + "' AS UUID)");
        channelId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        courseProjectionRepository.saveAndFlush(
                new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, "incident-repo-h2-test"));
    }

    @AfterEach
    void removeH2OrganizationDefault() {
        jdbcTemplate.execute("ALTER TABLE chat_incident ALTER COLUMN organization_id DROP DEFAULT");
    }

    @Test
    @DisplayName("Persist and query ChatIncident and ChatIncidentMessage with relationship")
    void persistAndQueryIncidentWithMessages() {
        final UUID originMessageId = saveMessage("origin reported message");
        final UUID prevMessageId = saveMessage("context previous message");
        final UUID nextMessageId = saveMessage("context next message");
        final UUID reporterId = UUID.randomUUID();

        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(originMessageId)
                .withReporterId(reporterId)
                .withReason(ChatIncidentReason.USER_REPORT)
                .build();

        incident.addRetainedMessage(originMessageId, IncidentMessageRole.ORIGIN);
        incident.addRetainedMessage(prevMessageId, IncidentMessageRole.PREVIOUS_CONTEXT);
        incident.addRetainedMessage(nextMessageId, IncidentMessageRole.NEXT_CONTEXT);

        incidentRepository.saveAndFlush(incident);

        // Verify incident query
        final ChatIncident fetched = incidentRepository.findById(incident.getId()).orElseThrow();
        assertThat(fetched.getCourseId()).isEqualTo(courseId);
        assertThat(fetched.getChannelId()).isEqualTo(channelId);
        assertThat(fetched.getOriginMessageId()).isEqualTo(originMessageId);
        assertThat(fetched.getStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(fetched.getReason()).isEqualTo(ChatIncidentReason.USER_REPORT);
        assertThat(fetched.getReporterId()).isEqualTo(reporterId);

        // Verify query by course and status
        final List<ChatIncident> openCourseIncidents =
                incidentRepository.findByCourseIdAndStatus(courseId, ChatIncidentStatus.ABIERTO);
        assertThat(openCourseIncidents).hasSize(1);
        assertThat(openCourseIncidents.get(0).getId()).isEqualTo(incident.getId());

        // Verify query by origin message
        assertThat(incidentRepository.existsByOriginMessageIdAndStatus(originMessageId, ChatIncidentStatus.ABIERTO)).isTrue();
        assertThat(incidentRepository.countByCourseIdAndStatus(courseId, ChatIncidentStatus.ABIERTO)).isEqualTo(1L);

        // Verify message relations
        final List<ChatIncidentMessage> messages = incidentMessageRepository.findByIncidentId(incident.getId());
        assertThat(messages).hasSize(3);

        // Verify BR-02 check query
        assertThat(incidentMessageRepository.isMessageProtectedByActiveIncident(originMessageId)).isTrue();
        assertThat(incidentMessageRepository.countActiveIncidentsProtectingMessage(originMessageId)).isEqualTo(1L);
        assertThat(incidentMessageRepository.isMessageProtectedByActiveIncident(prevMessageId)).isTrue();
        assertThat(incidentMessageRepository.isMessageProtectedByActiveIncident(nextMessageId)).isTrue();

        // Resolve incident
        final UUID resolverId = UUID.randomUUID();
        final Instant resolvedAt = Instant.now();
        fetched.resolve(resolverId, resolvedAt);
        incidentRepository.saveAndFlush(fetched);

        assertThat(incidentRepository.countByCourseIdAndStatus(courseId, ChatIncidentStatus.ABIERTO)).isZero();
        assertThat(incidentRepository.countByCourseIdAndStatus(courseId, ChatIncidentStatus.RESUELTO)).isEqualTo(1L);
        assertThat(incidentMessageRepository.isMessageProtectedByActiveIncident(originMessageId)).isFalse();
        assertThat(incidentMessageRepository.countActiveIncidentsProtectingMessage(originMessageId)).isZero();
    }

    private UUID saveMessage(final String content) {
        final UUID id = UUID.randomUUID();
        final ChatMessage message = ChatMessage.builder()
                .id(id)
                .channelId(channelId)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content(content)
                .retentionClass(RetentionClass.SOCIAL)
                .retainedByIncident(false)
                .createdAt(Instant.now())
                .build();
        messageRepository.saveAndFlush(message);
        return id;
    }
}
