package ar.edu.utn.frc.tup.p4.community.posts.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.AnswerFixtures;
import ar.edu.utn.frc.tup.p4.community.support.ConcurrencyRunner;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Post edit ({@code PostEditService}), teacher validation ({@code TeacherValidationService}) and moderation
 * ({@code ContentHiddenStateService}, which locks a comment when hiding it, not when
 * editing it — {@code CommentEditService} itself uses a plain {@code findById}/{@code save}, no
 * lock) read, modify and write a row under {@code findByIdForUpdate}. The post and comment tests pin
 * that lock directly against the repositories; answer edit is covered through the real
 * {@code AnswerService.updateAnswer} path instead (see the answer test below): concurrent read-modify-write cycles must serialize and never
 * lose an update. A short pause between the locked read and the write forces real overlap between
 * threads, so a missing {@code @Lock} would actually fail the test instead of the threads
 * happening to serialize on their own.
 */
class RowLockConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private PostAnswerJpaRepository answerRepository;

    @Autowired
    private PostCommentJpaRepository commentRepository;

    @Autowired
    private ForumRepository forumRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final String INITIAL_ANSWER_CONTENT = "initial";

    @Autowired
    private AnswerService answerService;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO cohort_communities
                    (cohort_id, organization_id, course_base_id, name, status, created_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW())
                """, cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Lock Cohort");
        forumId = forumRepository.insert(cohortId,
                new ForumFields("Lock Forum", "Testing locks", 1, false), authorId).id();
    }

    private PostEntity createPost() {
        final PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Lock Post");
        post.setContentMarkdown("");
        post.setPostType("QUESTION");
        post.setStatus("OPEN");
        post.setAuthorUserId(authorId);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        return postRepository.saveAndFlush(post);
    }

    private PostAnswerEntity createAnswer(final PostEntity post) {
        return answerRepository.saveAndFlush(
                AnswerFixtures.plainAnswer(post.getId(), authorId, INITIAL_ANSWER_CONTENT));
    }

    @Test
    @DisplayName("concurrent locked edits of a post serialize without losing an update")
    void concurrentPostEdits_neverLoseAnUpdate() throws Exception {
        final PostEntity post = createPost();
        final int threads = 12;
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(30), () -> tx.executeWithoutResult(status -> {
            final PostEntity locked = postRepository.findByIdForUpdate(post.getId()).orElseThrow();
            sleepToForceOverlap();
            locked.setContentMarkdown(locked.getContentMarkdown() + "x");
            postRepository.saveAndFlush(locked);
        }));

        assertThat(postRepository.findById(post.getId()).orElseThrow().getContentMarkdown())
                .hasSize(threads);
    }

    @Test
    @DisplayName("concurrent locked updates of a comment (e.g. moderation hide) serialize without losing an update")
    void concurrentCommentLockedUpdates_neverLoseAnUpdate() throws Exception {
        final PostEntity post = createPost();
        final PostCommentEntity comment = new PostCommentEntity();
        comment.setId(UUID.randomUUID());
        comment.setCohortId(cohortId);
        comment.setPostId(post.getId());
        comment.setAuthorUserId(authorId);
        comment.setContentText("");
        commentRepository.saveAndFlush(comment);
        final int threads = 12;
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(30), () -> tx.executeWithoutResult(status -> {
            final PostCommentEntity locked = commentRepository.findByIdForUpdate(comment.getId()).orElseThrow();
            sleepToForceOverlap();
            locked.setContentText(locked.getContentText() + "x");
            commentRepository.saveAndFlush(locked);
        }));

        assertThat(commentRepository.findById(comment.getId()).orElseThrow().getContentText())
                .hasSize(threads);
    }

    @Test
    @DisplayName("concurrent AnswerService.updateAnswer calls keep one winner and a consistent revision chain")
    void concurrentAnswerEdits_keepConsistentRevisionChain() throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        final PostEntity post = createPost();
        final PostAnswerEntity answer = createAnswer(post);
        final int threads = 8;
        final AtomicInteger sequence = new AtomicInteger();
        final List<String> submitted = new CopyOnWriteArrayList<>();
        final UserIdentity author = new UserIdentity(authorId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        ConcurrencyRunner.runConcurrently(threads, Duration.ofSeconds(30), () -> {
            final String content = "edit-" + sequence.incrementAndGet();
            submitted.add(content);
            // Worker threads do not inherit the request's security context.
            final var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    GatewayPrincipal.person(authorId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT")),
                    null, List.of()));
            SecurityContextHolder.setContext(context);
            try {
                answerService.updateAnswer(answer.getId(), new UpdateAnswerRequest(content, null), author);
            } finally {
                SecurityContextHolder.clearContext();
            }
        });

        final String finalContent = answerRepository.findById(answer.getId()).orElseThrow().getContentMarkdown();
        assertThat(submitted).hasSize(threads).contains(finalContent);

        final List<String> previous = jdbc.queryForList("""
                SELECT previous_content FROM content_revisions
                WHERE target_type = 'ANSWER' AND target_id = ?
                """, String.class, answer.getId());
        // Each edit supersedes exactly one prior value: the initial one plus every submitted
        // value except the one that ended up winning. A missing lock makes edits read the same
        // prior value, so some value is recorded twice and another one never is.
        final List<String> expectedPrevious = new ArrayList<>(submitted);
        expectedPrevious.remove(finalContent);
        expectedPrevious.add(INITIAL_ANSWER_CONTENT);
        assertThat(previous).containsExactlyInAnyOrderElementsOf(expectedPrevious);
    }

    /**
     * Pauses briefly inside the locked transaction, between the {@code findByIdForUpdate} read and
     * the write. Without this, short in-memory transactions can happen to serialize on their own
     * even if the lock were removed, so the test would pass for the wrong reason; the pause gives
     * other threads a real chance to contend for the same row while one holds it.
     */
    private static void sleepToForceOverlap() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while forcing lock overlap", e);
        }
    }

}
