package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * Creates reports through the endpoint and reads the outbox: the event goes to
 * each active moderator only when the pending queue stops being empty.
 */
class ReportCreatedEventIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private CohortModeratorAssignmentJpaRepository assignmentRepository;

    private UUID cohortId;
    private UUID postId;
    private UUID reporterId;
    private UUID studentModeratorId;
    private UUID professorId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(courseClient.getActiveReportManagers(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(Set.of(professorId, reporterId));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Cohort", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido");
        assignmentRepository.saveAndFlush(assignment(studentModeratorId, null));
        assignmentRepository.saveAndFlush(assignment(UUID.randomUUID(), Instant.now().minusSeconds(60)));
    }

    private CohortModeratorAssignmentEntity assignment(final UUID studentId, final Instant revokedAt) {
        final CohortModeratorAssignmentEntity entity = new CohortModeratorAssignmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        entity.setStudentUserId(studentId);
        entity.setAssignedByUserId(UUID.randomUUID());
        entity.setRevokedAt(revokedAt);
        return entity;
    }

    private int report(final UUID userId) throws Exception {
        return mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(userId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + postId + "\",\"reason\":\"SPAM\"}"))
                .andReturn().getResponse().getStatus();
    }

    private List<String> noticeKeys() {
        return jdbc.queryForList("SELECT message_key FROM outbox_events "
                        + "WHERE event_type = 'COMMUNITY_REPORT_CREATED' AND payload->'payload'->>'cohort_id' = ?",
                String.class, cohortId.toString());
    }

    @Test
    @DisplayName("El primer reporte avisa a cada moderador activo, sin revocados ni quien reporto, y el siguiente no")
    void firstPendingReportNotifiesActiveModeratorsOnlyOnce() throws Exception {
        assertThat(report(reporterId)).isEqualTo(HttpStatus.CREATED.value());

        assertThat(noticeKeys()).containsExactlyInAnyOrder(studentModeratorId.toString(), professorId.toString());

        assertThat(report(UUID.randomUUID())).isEqualTo(HttpStatus.CREATED.value());

        assertThat(noticeKeys()).hasSize(2);
    }

    @Test
    @DisplayName("Un reporte rechazado no deja eventos en el outbox")
    void rejectedReportLeavesNoEvent() throws Exception {
        final UUID missingPost = UUID.randomUUID();

        final int status = mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + missingPost
                                + "\",\"reason\":\"SPAM\"}"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(noticeKeys()).isEmpty();
    }
}
