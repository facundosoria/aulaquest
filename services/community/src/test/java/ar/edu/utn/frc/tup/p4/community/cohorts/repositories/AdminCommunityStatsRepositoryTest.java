package ar.edu.utn.frc.tup.p4.community.cohorts.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration test for AdminCommunityStatsRepository batch counting queries.
 */
class AdminCommunityStatsRepositoryTest extends AbstractIntegrationTest {

    @Autowired
    private AdminCommunityStatsRepository statsRepository;

    @Autowired
    private CohortCommunityJpaRepository communityRepository;

    @Test
    @DisplayName("findCounters computes batch counters across multiple cohorts accurately")
    void findCountersComputesBatchCounters() {
        final UUID cohort1 = UUID.randomUUID();
        final UUID cohort2 = UUID.randomUUID();
        final UUID user1 = UUID.randomUUID();
        final UUID user2 = UUID.randomUUID();
        final UUID forum1 = UUID.randomUUID();
        final Instant now = Instant.now();

        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohort1, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad 1", "ACTIVE"
        ));
        communityRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohort2, TestOrganizations.ORGANIZATION_ID,
                UUID.randomUUID(), "Comunidad 2", "ACTIVE"
        ));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forum1, cohort1, "Foro General", user1);

        // Post 1: QUESTION unanswered
        final UUID post1 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P1', 'C1', 'QUESTION', 'OPEN', false, ?)",
                post1, cohort1, forum1, user1, Timestamp.from(now.minus(2, ChronoUnit.HOURS)));

        // Post 2: QUESTION answered
        final UUID post2 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'P2', 'C2', 'QUESTION', 'OPEN', false, ?)",
                post2, cohort1, forum1, user1, Timestamp.from(now.minus(3, ChronoUnit.HOURS)));

        // Answer for Post 2
        final UUID answer1 = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans', false, false, false, false, ?, ?)",
                answer1, post2, user2, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));

        // Comment on Answer
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text, "
                        + "is_hidden, is_deleted, created_at) VALUES (?, ?, ?, ?, ?, 'Comment', false, false, ?)",
                UUID.randomUUID(), cohort1, post2, answer1, user1, Timestamp.from(now));

        // Pending report on Post 1
        jdbc.update("INSERT INTO content_reports (id, cohort_id, reporter_user_id, target_type, target_id, "
                        + "reason, status, created_at) VALUES (?, ?, ?, 'POST', ?, 'SPAM', 'PENDING', ?)",
                UUID.randomUUID(), cohort1, user2, post1, Timestamp.from(now));

        // Hidden post with answer and comment (should NOT count in posts or active participants)
        final UUID postHidden = UUID.randomUUID();
        final UUID user3 = UUID.randomUUID();
        final UUID user4 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Hidden', 'Cont', 'QUESTION', 'HIDDEN', false, ?)",
                postHidden, cohort1, forum1, user3, Timestamp.from(now.minus(1, ChronoUnit.HOURS)));
        final UUID answerHidden = UUID.randomUUID();
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans', false, false, false, false, ?, ?)",
                answerHidden, postHidden, user4, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, answer_id, author_user_id, content_text, "
                        + "is_hidden, is_deleted, created_at) VALUES (?, ?, ?, ?, ?, 'Comment', false, false, ?)",
                UUID.randomUUID(), cohort1, postHidden, answerHidden, user3, Timestamp.from(now));

        // Deleted post with answer and comment (should NOT count in posts or active participants)
        final UUID postDeleted = UUID.randomUUID();
        final UUID user5 = UUID.randomUUID();
        final UUID user6 = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, post_type, "
                        + "status, is_deleted, created_at) VALUES (?, ?, ?, ?, 'Del', 'Cont', 'QUESTION', 'OPEN', true, ?)",
                postDeleted, cohort1, forum1, user5, Timestamp.from(now.minus(1, ChronoUnit.HOURS)));
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, is_accepted, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'Ans', false, false, false, false, ?, ?)",
                UUID.randomUUID(), postDeleted, user6, Timestamp.from(now.minus(1, ChronoUnit.HOURS)), Timestamp.from(now));

        final Instant since = now.minus(7, ChronoUnit.DAYS);
        final Map<UUID, AdminCommunityStatsRepository.CommunityCounters> countersMap =
                statsRepository.findCounters(List.of(cohort1, cohort2), since);

        assertThat(countersMap).containsKeys(cohort1, cohort2);

        final AdminCommunityStatsRepository.CommunityCounters c1 = countersMap.get(cohort1);
        assertThat(c1.postsCount()).isEqualTo(2L);
        assertThat(c1.questionsCount()).isEqualTo(2L);
        assertThat(c1.questionsUnansweredCount()).isEqualTo(1L);
        assertThat(c1.openReportsCount()).isEqualTo(1L);
        assertThat(c1.activeParticipants7d()).isEqualTo(2L); // user1 and user2

        final AdminCommunityStatsRepository.CommunityCounters c2 = countersMap.get(cohort2);
        assertThat(c2.postsCount()).isZero();
        assertThat(c2.questionsCount()).isZero();
        assertThat(c2.questionsUnansweredCount()).isZero();
        assertThat(c2.openReportsCount()).isZero();
        assertThat(c2.activeParticipants7d()).isZero();
    }

    @Test
    @DisplayName("findCounters with empty list returns empty map")
    void findCountersEmptyListReturnsEmptyMap() {
        final Map<UUID, AdminCommunityStatsRepository.CommunityCounters> result =
                statsRepository.findCounters(List.of(), Instant.now());
        assertThat(result).isEmpty();
    }
}
