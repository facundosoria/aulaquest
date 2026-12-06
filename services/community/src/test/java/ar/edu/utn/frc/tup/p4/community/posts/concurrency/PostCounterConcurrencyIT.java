package ar.edu.utn.frc.tup.p4.community.posts.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.ConcurrencyRunner;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PostCounterConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO cohort_communities
                    (cohort_id, organization_id, course_base_id, name, status, created_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW())
                """, cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(),
                "Concurrency Cohort");

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("Concurrency Forum", "Testing Concurrency", 1, false), authorUserId);
        forumId = forum.id();
    }

    private PostEntity createPost() {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Concurrent Counters Post");
        post.setContentMarkdown("Testing concurrent counters");
        post.setPostType("QUESTION");
        post.setStatus("OPEN");
        post.setAuthorUserId(authorUserId);
        post.setScore(0);
        post.setUpvotesCount(0);
        post.setDownvotesCount(0);
        post.setAnswersCount(0);
        post.setViewsCount(0);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        post.setDeleted(false);
        return postJpaRepository.saveAndFlush(post);
    }

    @Test
    @DisplayName("concurrent incrementAndGetViewsCount and answersCount on post never lose writes")
    void concurrentViewsAndAnswersCount_atomicIncrements() throws Exception {
        final PostEntity post = createPost();
        final int threads = 20;

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(10), () -> {
            postJpaRepository.incrementAndGetViewsCount(post.getId());
            postJpaRepository.incrementAndGetAnswersCount(post.getId());
        });

        PostEntity updated = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(updated.getViewsCount()).isEqualTo(threads);
        assertThat(updated.getAnswersCount()).isEqualTo(threads);
    }

    @Test
    @DisplayName("concurrent decrementAndGetAnswersCount keeps a zero answers counter at zero")
    void concurrentDecrement_keepsZeroAtZero() throws Exception {
        final PostEntity post = createPost();
        final int threads = 20;

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(10),
                () -> postJpaRepository.decrementAndGetAnswersCount(post.getId()));

        PostEntity updated = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(updated.getAnswersCount()).isZero();
    }

    @Test
    @DisplayName("concurrent decrementAndGetAnswersCount floors the answers counter at zero")
    void concurrentDecrement_floorsAtZero() throws Exception {
        final PostEntity post = createPost();
        final int threads = 20;
        jdbc.update("UPDATE posts SET answers_count = 5 WHERE id = ?", post.getId());

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(10),
                () -> postJpaRepository.decrementAndGetAnswersCount(post.getId()));

        PostEntity updated = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(updated.getAnswersCount()).isZero();
    }
}
