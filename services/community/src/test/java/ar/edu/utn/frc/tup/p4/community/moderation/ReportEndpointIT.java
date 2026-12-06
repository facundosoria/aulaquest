package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration test with a PostgreSQL 16 container for
 * POST /api/community/cohorts/{cohortId}/reports.
 */
class ReportEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID cohortId;
    private UUID otherCohortId;
    private UUID reporterUserId;
    private UUID authorUserId;
    private UUID postId;
    private UUID otherPostId;
    private UUID answerId;
    private UUID commentId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        otherCohortId = UUID.randomUUID();
        reporterUserId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        postId = UUID.randomUUID();
        otherPostId = UUID.randomUUID();
        answerId = UUID.randomUUID();
        commentId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort A", "ACTIVE"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), otherCohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort B", "ACTIVE"));

        UUID forumId = UUID.randomUUID();
        UUID otherForumId = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorUserId);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, otherCohortId, "Other", authorUserId);

        insertPost(postId, cohortId, forumId, "Pregunta de la cohorte A");
        insertPost(otherPostId, otherCohortId, otherForumId, "Pregunta de la cohorte B");

        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, authorUserId, "Respuesta de la cohorte A");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, authorUserId, "Comentario de la cohorte A");
    }

    private void insertPost(UUID id, UUID ownerCohortId, UUID forumId, String title) {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                id, ownerCohortId, forumId, authorUserId, title, "Contenido de la publicacion");
    }

    private String body(String targetType, UUID targetId, String reason) {
        return "{\"target_type\":\"" + targetType + "\",\"target_id\":\"" + targetId
                + "\",\"reason\":\"" + reason + "\"}";
    }

    @Test
    @DisplayName("Crea un reporte PENDING sobre un POST sin modificar el contenido reportado")
    void createReportForPostTarget() throws Exception {
        String json = mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(postId.toString()))
                .andExpect(jsonPath("$.reason").value("SPAM"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        UUID reportId = UUID.fromString(objectMapper.readTree(json).get("id").asText());
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT cohort_id, target_type, target_id, reporter_user_id, reason, description, status "
                        + "FROM content_reports WHERE id = ?", reportId);
        assertThat(row.get("cohort_id")).isEqualTo(cohortId);
        assertThat(row.get("target_type")).isEqualTo("POST");
        assertThat(row.get("target_id")).isEqualTo(postId);
        assertThat(row.get("reporter_user_id")).isEqualTo(reporterUserId);
        assertThat(row.get("reason")).isEqualTo("SPAM");
        assertThat(row.get("description")).isNull();
        assertThat(row.get("status")).isEqualTo("PENDING");

        String postStatus = jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId);
        assertThat(postStatus).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("Crea un reporte sobre una ANSWER y persiste el motivo con descripcion OTHER")
    void createReportForAnswerWithOtherReason() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"ANSWER\",\"target_id\":\"" + answerId
                                + "\",\"reason\":\"OTHER\",\"description\":\"detalle del problema\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.reason").value("OTHER"))
                .andExpect(jsonPath("$.description").value("detalle del problema"));

        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM content_reports WHERE target_type = 'ANSWER' AND target_id = ?",
                Integer.class, answerId);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("Crea un reporte sobre un COMMENT de la cohorte")
    void createReportForCommentTarget() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("COMMENT", commentId, "INAPPROPRIATE")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.target_type").value("COMMENT"))
                .andExpect(jsonPath("$.target_id").value(commentId.toString()));
    }

    @Test
    @DisplayName("Responde 422 cuando el motivo es OTHER sin descripcion y no persiste reporte")
    void createReportOtherWithoutDescription() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "OTHER")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 409 cuando el mismo usuario ya reporto el mismo contenido y sigue PENDING")
    void createDuplicatePendingReport() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "OFFENSIVE")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("Responde 404 cuando el contenido reportado pertenece a otra cohorte")
    void createReportForTargetOfAnotherCohort() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", otherPostId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 404 cuando el POST reportado fue borrado logicamente")
    void createReportForSoftDeletedPost() throws Exception {
        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 404 cuando la ANSWER reportada fue borrada logicamente")
    void createReportForSoftDeletedAnswer() throws Exception {
        jdbc.update("UPDATE post_answers SET is_deleted = true WHERE id = ?", answerId);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ANSWER", answerId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 404 cuando la ANSWER reportada pertenece a un POST borrado logicamente")
    void createReportForAnswerOfSoftDeletedPost() throws Exception {
        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ANSWER", answerId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 404 cuando el COMMENT reportado fue borrado logicamente")
    void createReportForSoftDeletedComment() throws Exception {
        jdbc.update("UPDATE post_comments SET is_deleted = true WHERE id = ?", commentId);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("COMMENT", commentId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));

        Integer count = jdbc.queryForObject("SELECT count(*) FROM content_reports", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    @DisplayName("Responde 404 cuando el contenido reportado no existe")
    void createReportForNonexistentTarget() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", UUID.randomUUID(), "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("Responde 404 cuando la comunidad de la cohorte no existe")
    void createReportForUnknownCohort() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", UUID.randomUUID())
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("Responde 409 community-read-only cuando la comunidad esta en solo lectura")
    void createReportWhenCommunityReadOnly() throws Exception {
        CohortCommunityEntity community = cohortRepository.findByCohortId(cohortId).orElseThrow();
        community.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(community);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("Responde 403 cuando el usuario no pertenece a la cohorte")
    void createReportWhenNonMember() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, reporterUserId)).thenReturn(Optional.empty());

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("Responde 401 cuando no hay identidad de gateway")
    void createReportWithoutIdentity() throws Exception {
        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un PROFESSOR global que no es miembro de la cohorte no puede reportar (issue #20)")
    void globalProfessorCannotReportWithoutMembership() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, reporterUserId)).thenReturn(Optional.empty());

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un GESTOR de plataforma puede reportar sin ser miembro de la cohorte")
    void gestorCanReportWithoutMembership() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, reporterUserId)).thenReturn(Optional.empty());

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterUserId, "GESTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("POST", postId, "SPAM")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
