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
 * GET /cohorts/{id}/stats on PostgreSQL: the indicators count only visible
 * content, a value that cannot be computed is null, and only the staff of the
 * cohort may read them.
 */
class CohortStatsEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID asker;
    private UUID professor;
    private UUID student;
    private Instant askedAt;

    @BeforeEach
    void setUp() {
        askedAt = Instant.now().minus(5, ChronoUnit.HOURS);
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        asker = UUID.randomUUID();
        professor = UUID.randomUUID();
        student = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(eq(cohortId), eq(professor))).thenReturn(Optional.of("PROFESSOR"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Stats Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", asker);
    }

    private UUID post(final String status, final boolean deleted) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, status, "
                        + "is_deleted, created_at) VALUES (?, ?, ?, ?, 'Titulo', 'Cuerpo', ?, ?, ?)",
                id, cohortId, forumId, asker, status, deleted, Timestamp.from(askedAt));
        return id;
    }

    /**
     * Question answered {@code minutes} minutes after it was asked. Both instants come from {@code askedAt}: with
     * the database {@code now()} each statement is its own transaction and the gap drifts by microseconds.
     */
    private UUID answeredQuestion(final int minutes, final boolean teacherValidated) {
        final UUID postId = post("OPEN", false);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_teacher_validated, "
                        + "created_at) VALUES (?, ?, ?, 'Respuesta', ?, ?)",
                UUID.randomUUID(), postId, UUID.randomUUID(), teacherValidated,
                Timestamp.from(askedAt.plus(minutes, ChronoUnit.MINUTES)));
        return postId;
    }

    private void answer(final UUID postId, final boolean accepted, final boolean hidden, final boolean deleted) {
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, is_hidden, "
                        + "is_deleted) VALUES (?, ?, ?, 'Respuesta', ?, ?, ?)",
                UUID.randomUUID(), postId, UUID.randomUUID(), accepted, hidden, deleted);
    }

    private void seedActivity() {
        answeredQuestion(10, true);
        answeredQuestion(20, false);
        answeredQuestion(30, false);
        answeredQuestion(40, false);
        answeredQuestion(50, false);
        post("OPEN", false);
        final UUID hiddenAnswerQuestion = post("OPEN", false);
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_hidden) "
                + "VALUES (?, ?, ?, 'Oculta', true)", UUID.randomUUID(), hiddenAnswerQuestion, UUID.randomUUID());
        post("HIDDEN", false);
        post("OPEN", true);
        final UUID anyPost = post("OPEN", false);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text, created_at) "
                + "VALUES (?, ?, ?, ?, 'Reciente', now())", UUID.randomUUID(), cohortId, anyPost, student);
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text, created_at) "
                + "VALUES (?, ?, ?, ?, 'Vieja', now() - interval '10 days')",
                UUID.randomUUID(), cohortId, anyPost, UUID.randomUUID());
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, reason) "
                + "VALUES (?, ?, 'POST', ?, ?, 'SPAM')", UUID.randomUUID(), cohortId, anyPost, student);
    }

    @Test
    @DisplayName("El docente lee los indicadores: solo cuenta lo visible y la mediana sale en segundos")
    void teacherReadsTheIndicators() throws Exception {
        seedActivity();

        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.generated_at").exists())
                // 5 answered + 1 unanswered + 1 with a hidden answer + 1 comment target; hidden and deleted left out.
                .andExpect(jsonPath("$.posts").value(8))
                .andExpect(jsonPath("$.questions_unanswered").value(3))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value(1))
                .andExpect(jsonPath("$.open_reports").value(1))
                // the asker, 5 answer authors and the recent commenter; the old comment is outside the window.
                .andExpect(jsonPath("$.active_participants_7d").value(7))
                .andExpect(jsonPath("$.median_first_response_seconds").value(1800.0));
    }

    @Test
    @DisplayName("Con pocas preguntas respondidas la mediana va null con INSUFFICIENT_SAMPLE")
    void fewAnsweredQuestionsWithholdTheMedian() throws Exception {
        answeredQuestion(15, false);

        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_SAMPLE"))
                .andExpect(jsonPath("$.posts").value(1))
                .andExpect(jsonPath("$.median_first_response_seconds").value((Object) null));
    }

    @Test
    @DisplayName("Una comunidad sin publicaciones responde NO_DATA y los indicadores van null, no cero")
    void emptyCommunityIsNoData() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DATA"))
                .andExpect(jsonPath("$.posts").value((Object) null))
                .andExpect(jsonPath("$.questions_unanswered").value((Object) null))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value((Object) null))
                .andExpect(jsonPath("$.open_reports").value((Object) null))
                .andExpect(jsonPath("$.active_participants_7d").value((Object) null))
                .andExpect(jsonPath("$.median_first_response_seconds").value((Object) null))
                .andExpect(jsonPath("$.questions_resolved_pct").value((Object) null));
    }

    @Test
    @DisplayName("Un alumno recibe 403")
    void studentIsDenied() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(student, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Una cohorte sin comunidad responde 404")
    void unknownCohortIsNotFound() throws Exception {
        mvc.perform(get("/api/community/cohorts/{id}/stats", UUID.randomUUID())
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("El porcentaje de resueltas cuenta solo preguntas visibles con respuesta aceptada visible")
    void resolvedPctCountsVisibleAcceptedAnswers() throws Exception {
        answer(post("OPEN", false), true, false, false);
        answer(post("OPEN", false), false, false, false);
        post("OPEN", false);
        answer(post("OPEN", false), true, true, false);
        answer(post("OPEN", false), true, false, true);
        answer(post("HIDDEN", false), true, false, false);
        answer(post("OPEN", true), true, false, false);

        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                // 5 visible questions, only the first has a visible accepted answer.
                .andExpect(jsonPath("$.questions_resolved_pct").value(20.0));
    }

    @Test
    @DisplayName("Sin ninguna resuelta el porcentaje es cero")
    void resolvedPctIsZeroWhenNoneResolved() throws Exception {
        answer(post("OPEN", false), false, false, false);

        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(jsonPath("$.questions_resolved_pct").value(0.0));
    }

    @Test
    @DisplayName("Sin preguntas visibles el porcentaje va null")
    void resolvedPctIsNullWithoutQuestions() throws Exception {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type) "
                + "VALUES (?, ?, ?, ?, 'T', 'C', 'CHALLENGE_RESOLUTION')", UUID.randomUUID(), cohortId, forumId, asker);

        mvc.perform(get("/api/community/cohorts/{id}/stats", cohortId)
                        .with(IdentityRequests.asUser(professor, "PROFESSOR")))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.questions_resolved_pct").value((Object) null));
    }
}
