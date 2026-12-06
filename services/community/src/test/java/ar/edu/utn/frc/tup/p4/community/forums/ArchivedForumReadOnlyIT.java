package ar.edu.utn.frc.tup.p4.community.forums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.entities.AttachmentEntity;
import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.storage.PresignedUrlDto;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * An archived forum is read-only for participation: every write on its threads answers 409
 * {@code conflict}, while staff moderation stays allowed. Runs against PostgreSQL 16.
 */
@SuppressWarnings("PMD.CommentSize")
class ArchivedForumReadOnlyIT extends AbstractIntegrationTest {

    /** Type of the archived forum problem. */
    private static final String CONFLICT = "https://tpi.utn.frc/errors/forum-archived";

    /** Code of the archived forum problem, the one the front translates. */
    private static final String FORUM_ARCHIVED_CODE = "COMMUNITY_FORUM_ARCHIVED";

    /** Type of the read-only community problem. */
    private static final String COMMUNITY_READ_ONLY = "https://tpi.utn.frc/errors/community-read-only";

    /** Attachment records. */
    @Autowired
    private AttachmentJpaRepository attachments;

    /** Cohort of the thread. */
    private final UUID cohortId = UUID.randomUUID();

    /** Forum of the thread. */
    private final UUID forumId = UUID.randomUUID();

    /** Author of the question and its comment. */
    private final UUID author = UUID.randomUUID();

    /** Author of the answer. */
    private final UUID answerer = UUID.randomUUID();

    /** Student who votes and comments. */
    private final UUID voter = UUID.randomUUID();

    /** Student moderator of the cohort. */
    private final UUID moderator = UUID.randomUUID();

    /** Question. */
    private final UUID postId = UUID.randomUUID();

    /** Answer to the question. */
    private final UUID answerId = UUID.randomUUID();

    /** Comment on the question. */
    private final UUID commentId = UUID.randomUUID();

    /** Attachment of the question. */
    private final UUID attachmentId = UUID.randomUUID();

    @BeforeEach
    void seed() {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'Archivo', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', 'OPEN')",
                postId, cohortId, forumId, author);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) VALUES (?, ?, ?, ?)",
                answerId, postId, answerer, "Respuesta");
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                + "VALUES (?, ?, ?, ?, ?)", commentId, cohortId, postId, author, "Comentario");
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, "
                + "assigned_by_user_id) VALUES (?, ?, ?, ?)", UUID.randomUUID(), cohortId, moderator, author);
        attachments.saveAndFlush(new AttachmentEntity(attachmentId, postId, "tp.pdf", 10L, "application/pdf",
                "attachments/" + cohortId + "/" + postId + "/" + attachmentId, author));
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(storagePort.presignGetInline(any(), any(), eq("tp.pdf"), eq("application/pdf")))
                .thenReturn(new PresignedUrlDto("http://storage/preview/tp.pdf", Instant.now().plusSeconds(3600)));
    }

    private void archive() {
        jdbc.update("UPDATE forums SET is_archived = true WHERE id = ?", forumId);
    }

    private ResultActions send(final MockHttpServletRequestBuilder request, final UUID user, final String body)
            throws Exception {
        return mvc.perform(request.with(IdentityRequests.asUser(user, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body == null ? "" : body)
                .accept(MediaType.APPLICATION_JSON));
    }

    private void assertConflict(final ResultActions result) throws Exception {
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.type").value(CONFLICT))
                .andExpect(jsonPath("$.code").value(FORUM_ARCHIVED_CODE));
    }

    private int count(final String sql, final Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    @DisplayName("En un foro archivado se rechazan con 409 forum-archived las respuestas, su edicion, borrado y aceptacion")
    void answersAreReadOnly() throws Exception {
        archive();

        assertConflict(send(post("/api/community/posts/{id}/answers", postId), voter,
                "{\"content_markdown\":\"Otra respuesta\"}"));
        assertConflict(send(patch("/api/community/answers/{id}", answerId), answerer,
                "{\"content_markdown\":\"Editada\"}"));
        assertConflict(send(post("/api/community/answers/{id}/accept", answerId), author, null));
        assertConflict(send(delete("/api/community/answers/{id}", answerId), answerer, null));

        assertThat(count("SELECT count(*) FROM post_answers WHERE post_id = ?", postId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content_markdown FROM post_answers WHERE id = ?", String.class,
                answerId)).isEqualTo("Respuesta");
        assertThat(count("SELECT count(*) FROM post_answers WHERE id = ? AND is_accepted", answerId)).isZero();
        assertThat(count("SELECT count(*) FROM post_answers WHERE id = ? AND is_deleted", answerId)).isZero();
    }

    @Test
    @DisplayName("En un foro archivado se rechazan con 409 forum-archived los comentarios, su edicion y borrado")
    void commentsAreReadOnly() throws Exception {
        archive();

        assertConflict(send(post("/api/community/posts/{id}/comments", postId), voter,
                "{\"content_text\":\"Hola\"}"));
        assertConflict(send(post("/api/community/answers/{id}/comments", answerId), voter,
                "{\"content_text\":\"Hola\"}"));
        assertConflict(send(patch("/api/community/comments/{id}", commentId), author,
                "{\"content_text\":\"Editado\"}"));
        assertConflict(send(delete("/api/community/comments/{id}", commentId), author, null));

        assertThat(count("SELECT count(*) FROM post_comments WHERE post_id = ?", postId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM post_comments WHERE id = ? AND is_deleted", commentId)).isZero();
    }

    @Test
    @DisplayName("En un foro archivado se rechazan con 409 forum-archived los votos y quitarlos")
    void votesAreReadOnly() throws Exception {
        assertThat(count("SELECT count(*) FROM post_votes")).isZero();
        send(put("/api/community/posts/{id}/vote", postId), voter, "{\"value\":1}").andExpect(status().isOk());
        send(put("/api/community/answers/{id}/vote", answerId), voter, "{\"value\":1}").andExpect(status().isOk());
        archive();

        assertConflict(send(put("/api/community/posts/{id}/vote", postId), voter, "{\"value\":1}"));
        assertConflict(send(put("/api/community/posts/{id}/vote", postId), moderator, "{\"value\":-1}"));
        assertConflict(send(put("/api/community/answers/{id}/vote", answerId), voter, "{\"value\":1}"));

        assertThat(count("SELECT count(*) FROM post_votes WHERE post_id = ?", postId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM answer_votes WHERE answer_id = ?", answerId)).isEqualTo(1);
    }

    @Test
    @DisplayName("En un foro archivado se rechazan con 409 forum-archived editar y borrar el post")
    void postEditsAreReadOnly() throws Exception {
        archive();

        assertConflict(send(patch("/api/community/posts/{id}", postId), author,
                "{\"title\":\"Titulo nuevo del post\"}"));
        assertConflict(send(delete("/api/community/posts/{id}", postId), author, null));

        assertThat(jdbc.queryForObject("SELECT title FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("Titulo");
        assertThat(count("SELECT count(*) FROM posts WHERE id = ? AND is_deleted", postId)).isZero();
    }

    @Test
    @DisplayName("En un foro archivado se rechaza con 409 forum-archived publicar una pregunta")
    void publishingIsReadOnly() throws Exception {
        archive();

        assertConflict(send(post("/api/community/forums/{id}/posts", forumId), author,
                "{\"title\":\"Pregunta nueva del foro\",\"content_markdown\":\"Contenido\","
                        + "\"post_type\":\"QUESTION\"}"));

        assertThat(count("SELECT count(*) FROM posts WHERE forum_id = ?", forumId)).isEqualTo(1);
    }

    @Test
    @DisplayName("En un foro archivado se rechazan con 409 forum-archived subir y borrar adjuntos")
    void attachmentsAreReadOnly() throws Exception {
        archive();

        assertConflict(send(post("/api/community/posts/{id}/attachments/upload-url", postId), author,
                "{\"filename\":\"a.pdf\",\"content_type\":\"application/pdf\",\"size\":100}"));
        assertConflict(send(post("/api/community/posts/{id}/attachments", postId), author,
                "{\"upload_id\":\"" + UUID.randomUUID() + "\",\"filename\":\"a.pdf\"}"));
        assertConflict(send(delete("/api/community/attachments/{id}", attachmentId), author, null));

        assertThat(attachments.findById(attachmentId)).isPresent();
    }

    @Test
    @DisplayName("En un foro archivado la moderacion del staff sigue permitida")
    void moderationStaysAllowed() throws Exception {
        archive();

        send(post("/api/community/answers/{id}/moderation", answerId), moderator,
                "{\"action\":\"HIDE\",\"reason\":\"Contenido ofensivo\"}").andExpect(status().isOk());
        send(post("/api/community/posts/{id}/moderation", postId), moderator,
                "{\"action\":\"CLOSE\",\"reason\":\"Cerrada por el staff\"}").andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM post_answers WHERE id = ? AND is_hidden", answerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM posts WHERE id = ?", String.class, postId))
                .isEqualTo("CLOSED");
    }

    @Test
    @DisplayName("Un foro que no esta archivado sigue aceptando la participacion")
    void activeForumIsUnaffected() throws Exception {
        send(post("/api/community/posts/{id}/answers", postId), voter, "{\"content_markdown\":\"Otra respuesta\"}")
                .andExpect(status().isCreated());
        send(post("/api/community/posts/{id}/comments", postId), voter, "{\"content_text\":\"Hola\"}")
                .andExpect(status().isCreated());
        send(patch("/api/community/posts/{id}", postId), author, "{\"title\":\"Titulo nuevo del post\"}")
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Con la comunidad en solo lectura y el foro archivado gana el error de comunidad")
    void communityReadOnlyHasPriority() throws Exception {
        archive();
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);

        send(post("/api/community/posts/{id}/answers", postId), voter, "{\"content_markdown\":\"Otra\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(COMMUNITY_READ_ONLY));
    }

    @Test
    @DisplayName("El detalle del hilo expone forum_archived")
    void threadExposesForumArchived() throws Exception {
        send(get("/api/community/posts/{id}", postId), voter, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.forum_archived").value(false));

        archive();

        send(get("/api/community/posts/{id}", postId), voter, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.forum_archived").value(true));
    }
}
