package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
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

/**
 * Integration test against PostgreSQL 16 Testcontainers for the teacher seal
 * endpoints: POST and DELETE on /posts/{postId}/validation and
 * /answers/{answerId}/validation.
 */
@SuppressWarnings("PMD.CommentSize")
class TeacherValidationEndpointIT extends AbstractIntegrationTest {

    private static final String POST_VALIDATION = "/api/community/posts/{postId}/validation";
    private static final String ANSWER_VALIDATION = "/api/community/answers/{answerId}/validation";

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private PostAnswerJpaRepository answerRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID postId;
    private UUID professorId;
    private UUID readOnlyProfessorId;
    private UUID gestorId;
    private UUID studentId;
    private UUID outsiderId;
    private UUID answerId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        readOnlyProfessorId = UUID.randomUUID();
        gestorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        outsiderId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());
        when(cohortMembershipPort.findRole(eq(cohortId), eq(professorId))).thenReturn(Optional.of("PROFESSOR"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(readOnlyProfessorId)))
                .thenReturn(Optional.of("PROFESSOR_READ_ONLY"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(gestorId))).thenReturn(Optional.of("GESTOR"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(studentId))).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", professorId);

        final PostEntity question = PostTestFactory.createWithForum(
                postId, cohortId, forumId, studentId, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", false);
        question.setStatus("OPEN");
        postRepository.saveAndFlush(question);

        answerId = createAnswer(false).getId();
    }

    private PostAnswerEntity createAnswer(final boolean accepted) {
        final Instant now = Instant.now();
        final PostAnswerEntity entity = new PostAnswerEntity();
        entity.setId(UUID.randomUUID());
        entity.setPostId(postId);
        entity.setAuthorUserId(studentId);
        entity.setContentMarkdown("Respuesta de prueba markdown");
        entity.setScore(0);
        entity.setUpvotesCount(0);
        entity.setDownvotesCount(0);
        entity.setAccepted(accepted);
        entity.setTeacherValidated(false);
        entity.setHidden(false);
        entity.setDeleted(false);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return answerRepository.saveAndFlush(entity);
    }

    private boolean answerSealed(final UUID id) {
        return answerRepository.findById(id).orElseThrow().isTeacherValidated();
    }

    private boolean postSealed() {
        return postRepository.findById(postId).orElseThrow().isTeacherValidated();
    }

    @Test
    @DisplayName("Un docente da el sello a una respuesta y convive con la respuesta aceptada")
    void professorValidatesAnswerAndKeepsAccepted() throws Exception {
        final UUID accepted = createAnswer(true).getId();

        mvc.perform(post(ANSWER_VALIDATION, accepted)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.target_id").value(accepted.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(true));

        final PostAnswerEntity persisted = answerRepository.findById(accepted).orElseThrow();
        assertThat(persisted.isTeacherValidated()).isTrue();
        assertThat(persisted.isAccepted()).isTrue();
    }

    @Test
    @DisplayName("El sello puede estar en varias respuestas de la misma pregunta")
    void severalAnswersCanBeValidated() throws Exception {
        final UUID other = createAnswer(false).getId();

        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk());
        mvc.perform(post(ANSWER_VALIDATION, other)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk());

        assertThat(answerSealed(answerId)).isTrue();
        assertThat(answerSealed(other)).isTrue();
    }

    @Test
    @DisplayName("Validar dos veces es idempotente y no toca updated_at la segunda vez")
    void validatingTwiceIsIdempotent() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk());
        final Instant afterFirst = answerRepository.findById(answerId).orElseThrow().getUpdatedAt();

        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_teacher_validated").value(true));

        final PostAnswerEntity persisted = answerRepository.findById(answerId).orElseThrow();
        assertThat(persisted.isTeacherValidated()).isTrue();
        assertThat(persisted.getUpdatedAt()).isEqualTo(afterFirst);
    }

    @Test
    @DisplayName("DELETE quita el sello y repetirlo sobre una respuesta sin sello responde 200")
    void removingSealIsIdempotent() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk());

        mvc.perform(delete(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_teacher_validated").value(false));
        assertThat(answerSealed(answerId)).isFalse();

        mvc.perform(delete(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_teacher_validated").value(false));
    }

    @Test
    @DisplayName("Un docente da y quita el sello de una publicacion")
    void professorValidatesAndUnvalidatesPost() throws Exception {
        mvc.perform(post(POST_VALIDATION, postId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(postId.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(true));
        assertThat(postSealed()).isTrue();

        mvc.perform(delete(POST_VALIDATION, postId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_teacher_validated").value(false));
        assertThat(postSealed()).isFalse();
    }

    @Test
    @DisplayName("GESTOR de la cohorte y ADMIN global tambien pueden dar el sello")
    void gestorAndAdminCanValidate() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(gestorId, "STUDENT")))
                .andExpect(status().isOk());
        assertThat(answerSealed(answerId)).isTrue();

        mvc.perform(delete(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "ADMIN")))
                .andExpect(status().isOk());
        assertThat(answerSealed(answerId)).isFalse();
    }

    @Test
    @DisplayName("PROFESSOR_READ_ONLY recibe 403 al dar o quitar el sello")
    void readOnlyProfessorIsForbidden() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(readOnlyProfessorId, "PROFESSOR_READ_ONLY")))
                .andExpect(status().isForbidden());
        mvc.perform(post(POST_VALIDATION, postId)
                        .with(IdentityRequests.asUser(readOnlyProfessorId, "PROFESSOR_READ_ONLY")))
                .andExpect(status().isForbidden());
        assertThat(answerSealed(answerId)).isFalse();
        assertThat(postSealed()).isFalse();

        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isOk());
        mvc.perform(delete(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(readOnlyProfessorId, "PROFESSOR_READ_ONLY")))
                .andExpect(status().isForbidden());
        assertThat(answerSealed(answerId)).isTrue();
    }

    @Test
    @DisplayName("Un alumno y alguien que no es de la cohorte reciben 403")
    void studentAndOutsiderAreForbidden() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(outsiderId, "STUDENT")))
                .andExpect(status().isForbidden());
        assertThat(answerSealed(answerId)).isFalse();
    }

    @Test
    @DisplayName("Un PROFESSOR global que no es de la cohorte no puede dar el sello")
    void globalProfessorOutsideCohortIsForbidden() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(outsiderId, "PROFESSOR")))
                .andExpect(status().isForbidden());
        assertThat(answerSealed(answerId)).isFalse();
    }

    @Test
    @DisplayName("Respuesta o publicacion inexistente o borrada responde 404")
    void missingOrDeletedTargetIsNotFound() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, UUID.randomUUID())
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(post(POST_VALIDATION, UUID.randomUUID())
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isNotFound());

        jdbc.update("UPDATE post_answers SET is_deleted = true WHERE id = ?", answerId);
        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isNotFound());

        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);
        mvc.perform(post(POST_VALIDATION, postId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("En una comunidad de solo lectura responde 409 y no cambia el sello")
    void readOnlyCommunityIsConflict() throws Exception {
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);

        mvc.perform(post(ANSWER_VALIDATION, answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR")))
                .andExpect(status().isConflict());
        assertThat(answerSealed(answerId)).isFalse();
    }

    @Test
    @DisplayName("Sin identidad responde 401")
    void anonymousIsRejected() throws Exception {
        mvc.perform(post(ANSWER_VALIDATION, answerId))
                .andExpect(status().isUnauthorized());
    }
}
