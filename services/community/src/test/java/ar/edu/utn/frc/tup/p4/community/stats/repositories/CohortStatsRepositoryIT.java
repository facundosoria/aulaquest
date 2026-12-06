package ar.edu.utn.frc.tup.p4.community.stats.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.domain.UserParticipation;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration tests for {@link CohortStatsRepository} complex SQL aggregates and CTEs.
 */
class CohortStatsRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private CohortStatsRepository cohortStatsRepository;

    @Autowired
    private CohortCommunityJpaRepository communityRepository;

    @Test
    @DisplayName("activity verifies median vs mean with multiple latencies and excludes deleted/hidden rows")
    void activityCalculatesTrueMedianAndFiltersDeletedAndHiddenContent() {
        final UUID cohortId = UUID.randomUUID();
        final UUID otherCohortId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final UUID answererId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID otherForumId = UUID.randomUUID();
        final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Stats Test", "ACTIVE"
        ));
        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), otherCohortId, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Otra", "ACTIVE"
        ));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "Foro General", authorId);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, otherCohortId, "Foro Aislado", authorId);

        // --- Question 1: Latency 3600s (1 hour) ---
        final UUID post1 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P1', 'C1', 'QUESTION', 'OPEN', false, ?)",
                post1, cohortId, forumId, authorId, Timestamp.from(now.minus(10, ChronoUnit.HOURS)));

        final UUID answer1 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans 1', true, true, false, false, ?, ?)",
                answer1, post1, answererId, Timestamp.from(now.minus(9, ChronoUnit.HOURS)), Timestamp.from(now));

        // --- Question 2: Latency 7200s (2 hours) ---
        final UUID post2 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P2', 'C2', 'QUESTION', 'OPEN', false, ?)",
                post2, cohortId, forumId, authorId, Timestamp.from(now.minus(8, ChronoUnit.HOURS)));

        final UUID answer2 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans 2', false, false, false, false, ?, ?)",
                answer2, post2, answererId, Timestamp.from(now.minus(6, ChronoUnit.HOURS)), Timestamp.from(now));

        // --- Question 3: Latency 14400s (4 hours) ---
        final UUID post3 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P3', 'C3', 'QUESTION', 'OPEN', false, ?)",
                post3, cohortId, forumId, authorId, Timestamp.from(now.minus(5, ChronoUnit.HOURS)));

        final UUID answer3 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans 3', false, false, false, false, ?, ?)",
                answer3, post3, answererId, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));

        // --- Edge case: Question with deleted answer & hidden answer (should count as unanswered) ---
        final UUID postUnanswered = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P Unans', 'C', 'QUESTION', 'OPEN', false, ?)",
                postUnanswered, cohortId, forumId, authorId, Timestamp.from(now.minus(2, ChronoUnit.HOURS)));

        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Hidden Ans', false, true, true, false, ?, ?)",
                UUID.randomUUID(), postUnanswered, answererId, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Deleted Ans', false, true, false, true, ?, ?)",
                UUID.randomUUID(), postUnanswered, answererId, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));

        // --- Edge case: Isolation from other cohort ---
        final UUID postOtherCohort = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Other', 'C', 'QUESTION', 'OPEN', false, ?)",
                postOtherCohort, otherCohortId, otherForumId, authorId, Timestamp.from(now.minus(2, ChronoUnit.HOURS)));

        // Query stats for 7-day window
        final CohortActivity activity = cohortStatsRepository.activity(cohortId, now.minus(7, ChronoUnit.DAYS));

        // 3 answered questions + 1 unanswered question = 4 visible posts in the cohort
        assertThat(activity.posts()).isEqualTo(4L);
        assertThat(activity.answeredQuestions()).isEqualTo(3L);
        assertThat(activity.unansweredQuestions()).isEqualTo(1L);
        assertThat(activity.answersValidatedByTeacher()).isEqualTo(1L);
        assertThat(activity.resolvedQuestions()).isEqualTo(1L);

        // Latencies are 3600s, 7200s, 14400s -> median is 7200.0 (mean would be 8400.0)
        assertThat(activity.medianFirstResponseSeconds()).isNotNull();
        assertThat(activity.medianFirstResponseSeconds()).isCloseTo(7200.0, offset(1.0));
    }

    @Test
    @DisplayName("participation aggregates author activity and isolates by cohort")
    void participationAggregatesUserActivityAndEnforcesCohortIsolation() {
        final UUID cohortId = UUID.randomUUID();
        final UUID otherCohortId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID otherForumId = UUID.randomUUID();
        final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Participacion 1", "ACTIVE"
        ));
        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), otherCohortId, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad Participacion 2", "ACTIVE"
        ));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "Foro 1", authorId);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, otherCohortId, "Foro 2", authorId);

        // Activity in cohort 1
        final UUID post1 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Pregunta 1', 'Texto', 'QUESTION', 'OPEN', false, ?)",
                post1, cohortId, forumId, authorId, Timestamp.from(now));

        final UUID answer1 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Respuesta', true, true, false, false, ?, ?)",
                answer1, post1, authorId, Timestamp.from(now), Timestamp.from(now));

        // Activity in other cohort by same author
        final UUID otherPost = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Pregunta 2', 'Texto', 'QUESTION', 'OPEN', false, ?)",
                otherPost, otherCohortId, otherForumId, authorId, Timestamp.from(now));

        final UserParticipation participation = cohortStatsRepository.participation(cohortId, authorId);

        assertThat(participation.questions()).isEqualTo(1L);
        assertThat(participation.answers()).isEqualTo(1L);
        assertThat(participation.acceptedAnswers()).isEqualTo(1L);
        assertThat(participation.teacherValidatedAnswers()).isEqualTo(1L);
    }
}
