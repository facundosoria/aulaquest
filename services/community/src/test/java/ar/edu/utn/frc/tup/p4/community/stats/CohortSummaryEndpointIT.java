package ar.edu.utn.frc.tup.p4.community.stats;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * GET /cohorts/{id}/summary on PostgreSQL: members can read the community
 * summary (posts and participants) with all-time unique participation.
 */
@SuppressWarnings("PMD.CommentSize")
class CohortSummaryEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID asker;
    private UUID student;
    private UUID professor;
    private UUID stranger;
    private Instant askedAt;

    @BeforeEach
    void setUp() {
        askedAt = Instant.now().minus(5, ChronoUnit.HOURS);
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        asker = UUID.randomUUID();
        student = UUID.randomUUID();
        professor = UUID.randomUUID();
        stranger = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(professor))).thenReturn(Optional.of("PROFESSOR"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(stranger))).thenReturn(Optional.empty());

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Summary Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", asker);
    }

    private UUID createPost(final UUID authorId, final String status, final boolean deleted) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, status, "
                        + "is_deleted, created_at) VALUES (?, ?, ?, ?, 'Titulo', 'Cuerpo', ?, ?, ?)",
                id, cohortId, forumId, authorId, status, deleted, Timestamp.from(askedAt));
        return id;
    }

    private void seedActivity() {
        // Post 1: visible by asker
        final UUID post1 = createPost(asker, "OPEN", false);

        // Post 2: visible by asker (same author, does not duplicate participant count)
        createPost(asker, "OPEN", false);

        // Visible answers on post 1
        final UUID answerAuthor1 = UUID.randomUUID();
        final UUID answerAuthor2 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, created_at) "
                        + "VALUES (?, ?, ?, 'Respuesta 1', ?)",
                UUID.randomUUID(), post1, answerAuthor1, Timestamp.from(askedAt.plus(1, ChronoUnit.HOURS)));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, created_at) "
                        + "VALUES (?, ?, ?, 'Respuesta 2', ?)",
                UUID.randomUUID(), post1, answerAuthor2, Timestamp.from(askedAt.plus(2, ChronoUnit.HOURS)));

        // Visible comment on post 1 by student
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text, created_at) "
                        + "VALUES (?, ?, ?, ?, 'Comentario', now())",
                UUID.randomUUID(), cohortId, post1, student);

        // Hidden post and deleted post (should not count as posts nor count author if they only posted here)
        final UUID hiddenAuthor = UUID.randomUUID();
        createPost(hiddenAuthor, "HIDDEN", false);

        final UUID deletedAuthor = UUID.randomUUID();
        createPost(deletedAuthor, "OPEN", true);

        // Hidden answer (should not count author)
        final UUID hiddenAnswerAuthor = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_hidden) "
                        + "VALUES (?, ?, ?, 'Oculta', true)",
                UUID.randomUUID(), post1, hiddenAnswerAuthor);

        // Hidden comment (should not count author)
        final UUID hiddenCommentAuthor = UUID.randomUUID();
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text, is_hidden) "
                        + "VALUES (?, ?, ?, ?, 'Comentario oculto', true)",
                UUID.randomUUID(), cohortId, post1, hiddenCommentAuthor);
    }

    /** Question answered {@code minutes} minutes after it was asked (both instants derive from askedAt). */
    private void answeredQuestion(final int minutes) {
        final UUID postId = createPost(asker, "OPEN", false);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, created_at) "
                        + "VALUES (?, ?, ?, 'Respuesta', ?)",
                UUID.randomUUID(), postId, UUID.randomUUID(),
                Timestamp.from(askedAt.plus(minutes, ChronoUnit.MINUTES)));
    }

    @Test
    @DisplayName("Un alumno lee el resumen de la comunidad con conteos correctos de posts y participantes")
    void studentReadsCommunitySummary() throws Exception {
        seedActivity();

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.posts").value(2))
                .andExpect(jsonPath("$.participants").value(4));
    }

    @Test
    @DisplayName("Un docente también puede leer el resumen de la comunidad")
    void teacherReadsCommunitySummary() throws Exception {
        seedActivity();

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.posts").value(2))
                .andExpect(jsonPath("$.participants").value(4));
    }

    @Test
    @DisplayName("Una comunidad sin publicaciones devuelve 0 posts y 0 participantes (nunca null)")
    void emptyCommunityReturnsZeros() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.posts").value(0))
                .andExpect(jsonPath("$.participants").value(0));
    }

    @Test
    @DisplayName("Un usuario sin membresía en la cohorte recibe 403 Forbidden")
    void userWithoutMembershipIsForbidden() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(stranger, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Una cohorte inexistente responde 404 Not Found")
    void unknownCohortIsNotFound() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/summary", UUID.randomUUID())
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Una cohorte en estado READ_ONLY permite leer el resumen a sus miembros")
    void readOnlyCohortAllowsSummary() throws Exception {
        final UUID readOnlyCohortId = UUID.randomUUID();
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), readOnlyCohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Read-Only Cohort", "READ_ONLY"));
        when(cohortMembershipPort.findRole(eq(readOnlyCohortId), eq(student))).thenReturn(Optional.of("STUDENT"));

        mvc.perform(get("/api/community/cohorts/{id}/summary", readOnlyCohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(readOnlyCohortId.toString()))
                .andExpect(jsonPath("$.posts").value(0))
                .andExpect(jsonPath("$.participants").value(0));
    }

    @Test
    @DisplayName("El conteo de posts de /summary coincide exactamente con posts de /stats sobre el mismo seed")
    void summaryPostsMatchesStatsPostsOnSameSeed() throws Exception {
        seedActivity();

        final String statsBody = mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        final Number statsPosts = JsonPath.read(statsBody, "$.posts");

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts").value(statsPosts));
    }

    @Test
    @DisplayName("El alumno lee las tres cifras nuevas y /summary no expone datos de staff")
    void studentReadsCardFieldsWithoutStaffData() throws Exception {
        for (int minutes = 10; minutes <= 50; minutes += 10) {
            answeredQuestion(minutes);
        }
        createPost(asker, "OPEN", false);

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.posts").value(6))
                .andExpect(jsonPath("$.questions_unanswered").value(1))
                .andExpect(jsonPath("$.median_first_response_seconds").value(1800.0))
                .andExpect(jsonPath("$.active_participants_7d").value(6))
                .andExpect(jsonPath("$.open_reports").doesNotExist())
                .andExpect(jsonPath("$.answers_validated_by_teacher").doesNotExist());
    }

    @Test
    @DisplayName("Con menos respuestas que el minimo de muestra la mediana va null")
    void medianIsNullBelowMinSample() throws Exception {
        answeredQuestion(15);

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.median_first_response_seconds").value((Object) null));
    }

    @Test
    @DisplayName("Una comunidad vacia devuelve ceros y mediana null en las cifras nuevas")
    void emptyCommunityReturnsZeroCardFieldsAndNullMedian() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions_unanswered").value(0))
                .andExpect(jsonPath("$.active_participants_7d").value(0))
                .andExpect(jsonPath("$.median_first_response_seconds").value((Object) null));
    }

    @Test
    @DisplayName("questions_unanswered y active_participants_7d coinciden con /stats sobre el mismo seed")
    void cardFieldsMatchStatsOnSameSeed() throws Exception {
        seedActivity();
        answeredQuestion(20);

        final String statsBody = mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        final Number unanswered = JsonPath.read(statsBody, "$.questions_unanswered");
        final Number active = JsonPath.read(statsBody, "$.active_participants_7d");

        mvc.perform(get("/api/community/cohorts/{id}/summary", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions_unanswered").value(unanswered))
                .andExpect(jsonPath("$.active_participants_7d").value(active));
    }
}
