package ar.edu.utn.frc.tup.p4.community.regression;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.ChallengeWindow;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import ar.edu.utn.frc.tup.p4.community.support.RemoteCallProbe;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Issue #110: the write endpoints that lock a row must resolve the caller's
 * cohort membership (a call to tpi-course) and any other remote data before the
 * write transaction opens, so a slow remote service never holds a pooled
 * connection or a row lock. Issue #111 extends the rule to the rest of the
 * endpoints that call tpi-course, roadmap, users-service or the object store.
 * Every remote port is stubbed to record whether a transaction was open when it
 * was called.
 */
@SuppressWarnings("PMD.CommentSize")
class RemoteCallsOutsideTransactionIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private DataSource dataSource;

    private final RemoteCallProbe probe = new RemoteCallProbe();

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;
    private UUID answererId;
    private UUID voterId;
    private UUID teacherId;
    private UUID postId;
    private UUID answerId;
    private UUID commentId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        answererId = UUID.randomUUID();
        voterId = UUID.randomUUID();
        teacherId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();
        commentId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenAnswer(probe.membership(Map.of(
                authorId, "STUDENT", answererId, "STUDENT", voterId, "STUDENT", teacherId, "PROFESSOR")));
        when(usersClient.miniProfilesByIds(any(), any())).thenAnswer(probe.returning("miniProfilesByIds", List.of()));
        when(usersClient.usersByIds(any(), any())).thenAnswer(probe.returning("usersByIds", List.of()));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", teacherId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido de la pregunta");
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, answererId, "Respuesta");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, ?)",
                commentId, cohortId, postId, answererId, "Comentario");
    }

    private void assertRemoteCallsOutsideTransaction() {
        assertRemoteCallsMadeFreely(probe);
    }

    private static void assertRemoteCallsMadeFreely(final RemoteCallProbe observed) {
        assertThat(observed.calls()).as("remote calls made by the request").isPositive();
        assertThat(observed.insideTransaction()).as("remote calls made while holding a transaction or lock").isEmpty();
    }

    private void perform(final MockHttpServletRequestBuilder request, final UUID caller, final String role,
            final String body) throws Exception {
        perform(request, caller, role, body, HttpStatus.OK);
    }

    private void perform(final MockHttpServletRequestBuilder request, final UUID caller, final String role,
            final String body, final HttpStatus expected) throws Exception {
        mvc.perform(request
                        .with(IdentityRequests.asUser(caller, role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body == null ? "" : body)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(expected.value()));
    }

    private UUID insertResolution() {
        final UUID resolutionId = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'CHALLENGE_RESOLUTION', ?, ?, ?, 'OPEN')",
                resolutionId, cohortId, forumId, authorId, UUID.randomUUID(), "Resolucion", "Codigo");
        when(roadmapClient.findWindow(any(), any(), any()))
                .thenAnswer(probe.returning("findWindow", Optional.<ChallengeWindow>empty()));
        return resolutionId;
    }

    private UUID insertAttachment() {
        final UUID attachmentId = UUID.randomUUID();
        jdbc.update("INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, "
                        + "s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                attachmentId, postId, "Main.java", 10L, "text/plain", "attachments/key/" + attachmentId, authorId);
        return attachmentId;
    }

    private UUID insertReport(final String targetType, final UUID targetId) {
        final UUID reportId = UUID.randomUUID();
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, ?, ?, 'SPAM', 'PENDING', ?)",
                reportId, cohortId, targetType, targetId, voterId, Timestamp.from(Instant.now()));
        return reportId;
    }

    private static String moderation(final String action, final UUID reportId) {
        final String report = reportId == null ? "" : ",\"report_id\":\"" + reportId + "\"";
        return "{\"action\":\"" + action + "\",\"reason\":\"Motivo\"" + report + "}";
    }

    @Test
    @DisplayName("Votar una publicacion resuelve la membresia antes de abrir la transaccion")
    void votePostResolvesMembershipOutsideTransaction() throws Exception {
        perform(put("/api/community/posts/{postId}/vote", postId), voterId, "STUDENT", "{\"value\":1}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Votar una respuesta resuelve la membresia antes de abrir la transaccion")
    void voteAnswerResolvesMembershipOutsideTransaction() throws Exception {
        perform(put("/api/community/answers/{answerId}/vote", answerId), voterId, "STUDENT", "{\"value\":1}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Votar una resolucion consulta la liberacion en roadmap antes de abrir la transaccion")
    void voteResolutionChecksReleaseOutsideTransaction() throws Exception {
        final UUID resolutionId = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, challenge_id, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'CHALLENGE_RESOLUTION', ?, ?, ?, 'OPEN')",
                resolutionId, cohortId, forumId, authorId, UUID.randomUUID(), "Resolucion", "Codigo");
        when(roadmapClient.findWindow(any(), any(), any()))
                .thenAnswer(probe.returning("findWindow", Optional.<ChallengeWindow>empty()));

        // Not released yet (D18), so the vote is a 404; the point is where the release was asked.
        mvc.perform(put("/api/community/posts/{postId}/vote", resolutionId)
                        .with(IdentityRequests.asUser(voterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotFound());

        assertThat(probe.calls()).as("membership and release calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Aceptar una respuesta resuelve la membresia antes de abrir la transaccion")
    void acceptAnswerResolvesMembershipOutsideTransaction() throws Exception {
        // The thread read that builds the response runs in its own transaction after the commit and
        // locks nothing, so this test looks for the lock on the post row instead of an open transaction.
        final RemoteCallProbe locks = RemoteCallProbe.holdingRowLock(dataSource, "posts", postId);
        doAnswer(locks.membership(Map.of(authorId, "STUDENT"))).when(cohortMembershipPort).findRole(any(), any());

        perform(post("/api/community/answers/{answerId}/accept", answerId), authorId, "STUDENT", null);

        assertRemoteCallsMadeFreely(locks);
    }

    @Test
    @DisplayName("Validar una publicacion resuelve la membresia antes de abrir la transaccion")
    void validatePostResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/validation", postId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Validar una respuesta resuelve la membresia antes de abrir la transaccion")
    void validateAnswerResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/answers/{answerId}/validation", answerId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Ocultar una respuesta con reporte no llama a servicios remotos dentro de la transaccion")
    void hideAnswerWithReportCallsNothingInsideTransaction() throws Exception {
        perform(post("/api/community/answers/{answerId}/moderation", answerId), teacherId, "PROFESSOR",
                moderation("HIDE", insertReport("ANSWER", answerId)));

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Ocultar una publicacion resuelve la membresia antes de abrir la transaccion")
    void hidePostResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/moderation", postId), teacherId, "PROFESSOR",
                moderation("HIDE", null));

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Ocultar un comentario resuelve la membresia antes de abrir la transaccion")
    void hideCommentResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/comments/{commentId}/moderation", commentId), teacherId, "PROFESSOR",
                moderation("HIDE", null));

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Marcar un duplicado resuelve la membresia antes de abrir la transaccion")
    void duplicateResolvesMembershipOutsideTransaction() throws Exception {
        final UUID canonicalId = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                canonicalId, cohortId, forumId, authorId, "Original", "Contenido");

        perform(post("/api/community/posts/{postId}/moderation", postId), teacherId, "PROFESSOR",
                "{\"action\":\"DUPLICATE\",\"reason\":\"Ya respondida\",\"canonical_post_id\":\""
                        + canonicalId + "\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Destacar una pregunta resuelve la membresia antes de abrir la transaccion")
    void featureResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/moderation", postId), teacherId, "PROFESSOR",
                moderation("FEATURE", null));

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Cerrar una pregunta resuelve la membresia antes de abrir la transaccion")
    void closeResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/moderation", postId), teacherId, "PROFESSOR",
                moderation("CLOSE", null));

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Leer el hilo resuelve rol y visibilidad antes de abrir la transaccion")
    void getThreadResolvesAccessOutsideTransaction() throws Exception {
        perform(get("/api/community/posts/{postId}", postId), voterId, "STUDENT", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Leer el hilo de una resolucion consulta la liberacion en roadmap fuera de la transaccion")
    void getThreadChecksReleaseOutsideTransaction() throws Exception {
        final UUID resolutionId = insertResolution();

        perform(get("/api/community/posts/{postId}", resolutionId), voterId, "STUDENT", null, HttpStatus.NOT_FOUND);

        assertThat(probe.calls()).as("membership and release calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Listar las notas del agente resuelve rol y visibilidad antes de abrir la transaccion")
    void agentNotesResolveAccessOutsideTransaction() throws Exception {
        perform(get("/api/community/posts/{postId}/agent-notes", postId), voterId, "STUDENT", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Responder resuelve visibilidad y membresia antes de abrir la transaccion")
    void createAnswerResolvesAccessOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/answers", postId), voterId, "STUDENT",
                "{\"content_markdown\":\"Una respuesta\"}", HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Responder mencionando al agente no resuelve el rol dentro de la transaccion")
    void createAnswerWithMentionResolvesRoleOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/answers", postId), voterId, "STUDENT",
                "{\"content_markdown\":\"@agente ayuda\"}", HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Responder una resolucion consulta la liberacion en roadmap fuera de la transaccion")
    void createAnswerChecksReleaseOutsideTransaction() throws Exception {
        final UUID resolutionId = insertResolution();

        perform(post("/api/community/posts/{postId}/answers", resolutionId), voterId, "STUDENT",
                "{\"content_markdown\":\"Una respuesta\"}", HttpStatus.NOT_FOUND);

        // The release check answers 404 before the membership is asked.
        assertThat(probe.calls()).as("release calls").isPositive();
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Editar una respuesta resuelve el rol antes de abrir la transaccion")
    void updateAnswerResolvesRoleOutsideTransaction() throws Exception {
        perform(patch("/api/community/answers/{answerId}", answerId), answererId, "STUDENT",
                "{\"content_markdown\":\"Respuesta corregida\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Borrar una respuesta resuelve el rol antes de abrir la transaccion")
    void deleteAnswerResolvesRoleOutsideTransaction() throws Exception {
        perform(delete("/api/community/answers/{answerId}", answerId), answererId, "STUDENT", null,
                HttpStatus.NO_CONTENT);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Comentar una publicacion resuelve rol y visibilidad antes de abrir la transaccion")
    void commentPostResolvesAccessOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/comments", postId), voterId, "STUDENT",
                "{\"content_text\":\"Un comentario\"}", HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Comentar mencionando al agente no resuelve el rol dentro de la transaccion")
    void commentWithMentionResolvesRoleOutsideTransaction() throws Exception {
        perform(post("/api/community/posts/{postId}/comments", postId), voterId, "STUDENT",
                "{\"content_text\":\"@agente ayuda\"}", HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Comentar una respuesta resuelve rol y visibilidad antes de abrir la transaccion")
    void commentAnswerResolvesAccessOutsideTransaction() throws Exception {
        perform(post("/api/community/answers/{answerId}/comments", answerId), voterId, "STUDENT",
                "{\"content_text\":\"Un comentario\"}", HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Editar un comentario resuelve el rol antes de abrir la transaccion")
    void editCommentResolvesRoleOutsideTransaction() throws Exception {
        perform(patch("/api/community/comments/{commentId}", commentId), answererId, "STUDENT",
                "{\"content_text\":\"Comentario corregido\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Editar un comentario agregando al agente no resuelve el rol dentro de la transaccion")
    void editCommentWithMentionResolvesRoleOutsideTransaction() throws Exception {
        perform(patch("/api/community/comments/{commentId}", commentId), answererId, "STUDENT",
                "{\"content_text\":\"@agente ayuda\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Borrar un comentario no llama a servicios remotos dentro de la transaccion")
    void deleteCommentCallsNothingInsideTransaction() throws Exception {
        perform(delete("/api/community/comments/{commentId}", commentId), answererId, "STUDENT", null,
                HttpStatus.NO_CONTENT);

        // Only the author can delete, so no role is resolved and there is nothing remote to move.
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Editar una publicacion resuelve el rol antes de abrir la transaccion")
    void updatePostResolvesRoleOutsideTransaction() throws Exception {
        perform(patch("/api/community/posts/{postId}", postId), authorId, "STUDENT",
                "{\"title\":\"Titulo corregido de la pregunta\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Borrar una publicacion resuelve el rol antes de abrir la transaccion")
    void deletePostResolvesRoleOutsideTransaction() throws Exception {
        perform(delete("/api/community/posts/{postId}", postId), authorId, "STUDENT", null,
                HttpStatus.NO_CONTENT);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Reportar resuelve la membresia antes de abrir la transaccion")
    void createReportResolvesMembershipOutsideTransaction() throws Exception {
        perform(post("/api/community/cohorts/{cohortId}/reports", cohortId), voterId, "STUDENT",
                "{\"target_type\":\"POST\",\"target_id\":\"" + postId + "\",\"reason\":\"SPAM\"}",
                HttpStatus.CREATED);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Resolver un reporte autoriza y resuelve los nombres fuera de la transaccion")
    void resolveReportCallsNothingInsideTransaction() throws Exception {
        final UUID reportId = insertReport("POST", postId);

        perform(patch("/api/community/reports/{reportId}", reportId), teacherId, "PROFESSOR",
                "{\"status\":\"RESOLVED\",\"resolution_notes\":\"Atendido\"}");

        assertThat(probe.calls()).as("membership and name calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Listar reportes autoriza y resuelve los nombres sin transaccion abierta")
    void listReportsCallsNothingInsideTransaction() throws Exception {
        insertReport("POST", postId);

        perform(get("/api/community/cohorts/{cohortId}/reports", cohortId), teacherId, "PROFESSOR", null);

        assertThat(probe.calls()).as("membership and name calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Listar la auditoria de moderacion autoriza sin transaccion abierta")
    void listModerationAuditCallsNothingInsideTransaction() throws Exception {
        perform(get("/api/community/cohorts/{cohortId}/moderation-audit", cohortId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Listar moderadores autoriza antes de abrir la transaccion")
    void listModeratorsResolvesRoleOutsideTransaction() throws Exception {
        perform(get("/api/community/cohorts/{cohortId}/moderators", cohortId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Revocar un moderador autoriza antes de abrir la transaccion")
    void revokeModeratorResolvesRoleOutsideTransaction() throws Exception {
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id, assigned_at) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, voterId, teacherId, Timestamp.from(Instant.now().minusSeconds(60)));

        perform(delete("/api/community/cohorts/{cohortId}/moderators/{studentId}", cohortId, voterId), teacherId,
                "PROFESSOR", "{\"revocation_reason\":\"Fin del periodo\"}", HttpStatus.NO_CONTENT);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Pedir la URL de descarga firma fuera de la transaccion")
    void downloadUrlPresignsOutsideTransaction() throws Exception {
        final UUID attachmentId = insertAttachment();
        when(storagePort.presignGet(any(), any(), any())).thenAnswer(
                probe.returning("presignGet", new PresignedUrlDto("https://s3/get", Instant.now().plusSeconds(60))));

        perform(get("/api/community/attachments/{attachmentId}/download-url", attachmentId), voterId, "STUDENT",
                null);

        assertThat(probe.calls()).as("membership and presign calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Borrar un adjunto resuelve el rol y borra el objeto fuera de la transaccion")
    void deleteAttachmentCallsNothingInsideTransaction() throws Exception {
        final UUID attachmentId = insertAttachment();
        doAnswer(probe.returning("storageDelete", null)).when(storagePort).delete(any());

        perform(delete("/api/community/attachments/{attachmentId}", attachmentId), authorId, "STUDENT", null,
                HttpStatus.NO_CONTENT);

        assertThat(probe.calls()).as("membership and storage calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Pedir la URL de subida firma fuera de la transaccion")
    void uploadUrlPresignsOutsideTransaction() throws Exception {
        when(storagePort.presignPut(any(), any(), anyLong(), any())).thenAnswer(
                probe.returning("presignPut", new PresignedUrlDto("https://s3/put", Instant.now().plusSeconds(60))));

        perform(post("/api/community/posts/{postId}/attachments/upload-url", postId), authorId, "STUDENT",
                "{\"filename\":\"Main.java\",\"content_type\":\"text/plain\",\"size\":100}");

        assertThat(probe.calls()).as("membership and presign calls").isGreaterThanOrEqualTo(2);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Registrar un adjunto verifica y promueve el objeto fuera de la transaccion")
    void registerAttachmentCallsStorageOutsideTransaction() throws Exception {
        when(storagePort.head(any())).thenAnswer(
                probe.returning("head", Optional.of(new StoredObject(100, "text/plain"))));
        doAnswer(probe.returning("promote", null)).when(storagePort).promote(any(), any());

        perform(post("/api/community/posts/{postId}/attachments", postId), authorId, "STUDENT",
                "{\"upload_id\":\"" + UUID.randomUUID() + "\",\"filename\":\"Main.java\"}", HttpStatus.CREATED);

        assertThat(probe.calls()).as("membership and storage calls").isGreaterThanOrEqualTo(3);
        assertThat(probe.insideTransaction()).isEmpty();
    }

    @Test
    @DisplayName("Mover el vencimiento de un moderador autoriza antes de abrir la transaccion")
    void updateModeratorResolvesRoleOutsideTransaction() throws Exception {
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                        + "assigned_by_user_id, assigned_at) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), cohortId, voterId, teacherId, Timestamp.from(Instant.now().minusSeconds(60)));

        perform(patch("/api/community/cohorts/{cohortId}/moderators/{studentId}", cohortId, voterId), teacherId,
                "PROFESSOR", "{\"expires_at\":\"" + Instant.now().plusSeconds(86_400) + "\"}");

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Consultar las estadisticas de la cohorte autoriza sin transaccion abierta")
    void cohortStatsAuthorizeOutsideTransaction() throws Exception {
        perform(get("/api/community/cohorts/{cohortId}/stats", cohortId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }

    @Test
    @DisplayName("Consultar el historial de versiones autoriza sin transaccion abierta")
    void contentRevisionsAuthorizeOutsideTransaction() throws Exception {
        perform(get("/api/community/cohorts/{cohortId}/content-revisions?target_type=POST&target_id={postId}",
                cohortId, postId), teacherId, "PROFESSOR", null);

        assertRemoteCallsOutsideTransaction();
    }
}
