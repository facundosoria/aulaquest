package ar.edu.utn.frc.tup.p4.community.moderation;

import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Hostile input and permission probes on the moderation surface: free text with NUL characters
 * or past its limit, search terms past their limit, and the screens a student, with or without
 * the moderator assignment, must not reach.
 */
class ModerationInputHardeningIT extends AbstractIntegrationTest {

    private static final String LONG_SEARCH = "a".repeat(201);

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID authorId;
    private UUID studentId;
    private UUID studentModeratorId;
    private UUID postId;
    private UUID reportId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        studentModeratorId = UUID.randomUUID();
        postId = UUID.randomUUID();
        reportId = UUID.randomUUID();
        UUID forumId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Cohort", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido");
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, studentModeratorId, authorId);
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, 'POST', ?, ?, 'SPAM', 'PENDING', ?)",
                reportId, cohortId, postId, studentId, Timestamp.from(Instant.now()));
    }

    private void moderate(String json, int expected) throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));
        mvc.perform(post("/api/community/posts/{id}/moderation", postId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().is(expected));
    }

    @Test
    @DisplayName("Un motivo de moderacion con NUL o de mas de 500 caracteres responde 422, no 500")
    void moderationReasonRejectsNulAndOversize() throws Exception {
        moderate("{\"action\":\"HIDE\",\"reason\":\"spam\\u0000x\"}", 422);
        moderate("{\"action\":\"HIDE\",\"reason\":\"" + "a".repeat(501) + "\"}", 422);
    }

    @Test
    @DisplayName("Las notas de resolucion con NUL responden 422")
    void resolutionNotesRejectNul() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));
        mvc.perform(patch("/api/community/reports/{id}", reportId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"no\\u0000\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("La descripcion de un reporte con NUL o de mas de 500 caracteres responde 422")
    void reportDescriptionRejectsNulAndOversize() throws Exception {
        for (String description : new String[] {"mal\\u0000", "a".repeat(501)}) {
            mvc.perform(post("/api/community/cohorts/{id}/reports", cohortId)
                            .with(IdentityRequests.asUser(studentId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"target_type\":\"POST\",\"target_id\":\"" + postId
                                    + "\",\"reason\":\"OTHER\",\"description\":\"" + description + "\"}"))
                    .andExpect(status().isUnprocessableEntity());
        }
    }

    @Test
    @DisplayName("Un termino de busqueda de mas de 200 caracteres responde 422 en reportes, auditoria y moderadores")
    void searchTermsAreBounded() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));
        for (String path : new String[] {"reports", "moderation-audit", "moderators"}) {
            mvc.perform(get("/api/community/cohorts/{id}/" + path, cohortId)
                            .param("search", LONG_SEARCH)
                            .with(IdentityRequests.asUser(UUID.randomUUID(), "PROFESSOR")))
                    .andExpect(status().isUnprocessableEntity());
        }
    }

    /** The same person headers, but for a person of another organization than the cohort's. */
    private static RequestPostProcessor fromOtherOrganization(UUID userId, String role) {
        return request -> {
            IdentityRequests.asUser(userId, role).postProcessRequest(request);
            request.removeHeader(IdentityHeaders.ORGANIZATION_ID);
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.OTHER_ORGANIZATION_ID.toString());
            return request;
        };
    }

    @Test
    @DisplayName("Un docente de otra organizacion recibe el 404 de siempre en toda la moderacion")
    void anotherOrganizationGetsNotFound() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));
        UUID professorId = UUID.randomUUID();
        for (String path : new String[] {"reports", "moderation-audit", "moderators"}) {
            mvc.perform(get("/api/community/cohorts/{id}/" + path, cohortId)
                            .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/community/cohorts/{id}/" + path, cohortId)
                            .with(fromOtherOrganization(professorId, "PROFESSOR")))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/community/posts/{id}/moderation", postId)
                        .with(fromOtherOrganization(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/community/reports/{id}", reportId)
                        .with(fromOtherOrganization(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISMISSED\",\"resolution_notes\":\"spam\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Un alumno sin cargo no ve reportes, auditoria ni moderadores")
    void plainStudentReachesNothing() throws Exception {
        for (String path : new String[] {"reports", "moderation-audit", "moderators"}) {
            mvc.perform(get("/api/community/cohorts/{id}/" + path, cohortId)
                            .with(IdentityRequests.asUser(studentId, "STUDENT")))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Un alumno moderador ve los reportes pero no la auditoria ni los moderadores")
    void studentModeratorOnlySeesReports() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentModeratorId, "STUDENT")))
                .andExpect(status().isOk());
        for (String path : new String[] {"moderation-audit", "moderators"}) {
            mvc.perform(get("/api/community/cohorts/{id}/" + path, cohortId)
                            .with(IdentityRequests.asUser(studentModeratorId, "STUDENT")))
                    .andExpect(status().isForbidden());
        }
    }
}
