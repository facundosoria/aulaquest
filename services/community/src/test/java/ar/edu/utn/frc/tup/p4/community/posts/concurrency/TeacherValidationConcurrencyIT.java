package ar.edu.utn.frc.tup.p4.community.posts.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.services.TeacherValidationService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.AnswerFixtures;
import ar.edu.utn.frc.tup.p4.community.support.ConcurrencyRunner;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Concurrent teacher seal requests through the real {@code TeacherValidationService}. The seal flips
 * under a row lock, so N requests for the same state must produce exactly one transition and so one
 * {@code COMMUNITY_TEACHER_VALIDATION_CHANGED} notice in the outbox. The publisher is spied to pause
 * inside the transaction, after the seal is flipped and before the commit: without the lock, the other
 * threads read the old state in that window and every one of them emits its own notice.
 */
class TeacherValidationConcurrencyIT extends AbstractIntegrationTest {

    private static final String SEAL_EVENT = "COMMUNITY_TEACHER_VALIDATION_CHANGED";
    private static final int THREADS = 8;
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    @Autowired
    private TeacherValidationService service;

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private PostAnswerJpaRepository answerRepository;

    @Autowired
    private ForumRepository forumRepository;

    @MockitoSpyBean
    private CommunityActivityPublisher publisher;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;
    private UUID professorId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO cohort_communities
                    (cohort_id, organization_id, course_base_id, name, status, created_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', NOW())
                """, cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Seal Cohort");
        forumId = forumRepository.insert(cohortId,
                new ForumFields("Seal Forum", "Testing the seal", 1, false), authorId).id();
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("PROFESSOR"));
        doAnswer(invocation -> {
            Thread.sleep(50);
            return invocation.callRealMethod();
        }).when(publisher).validationChanged(any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("concurrent seals of a post produce one transition and one notice")
    void concurrentPostSeals_emitOneNotice() throws Exception {
        final PostEntity post = createPost();

        ConcurrencyRunner.runConcurrently(THREADS, TIMEOUT,
                () -> asProfessor(() -> service.applyPostValidation(post.getId(), true, professor())));

        assertThat(postRepository.findById(post.getId()).orElseThrow().isTeacherValidated()).isTrue();
        assertThat(sealNotices(post.getId(), true)).isEqualTo(1);
        assertThat(sealNotices(post.getId(), false)).isZero();
    }

    @Test
    @DisplayName("concurrent seals of an answer produce one transition and one notice")
    void concurrentAnswerSeals_emitOneNotice() throws Exception {
        final PostAnswerEntity answer = createAnswer(createPost());

        ConcurrencyRunner.runConcurrently(THREADS, TIMEOUT,
                () -> asProfessor(() -> service.applyAnswerValidation(answer.getId(), true, professor())));

        assertThat(answerRepository.findById(answer.getId()).orElseThrow().isTeacherValidated()).isTrue();
        assertThat(sealNotices(answer.getId(), true)).isEqualTo(1);
        assertThat(sealNotices(answer.getId(), false)).isZero();
    }

    @Test
    @DisplayName("concurrent mixed seal and unseal of a post keep notices consistent with the final state")
    void concurrentMixedPostSeals_noticesMatchFinalState() throws Exception {
        final PostEntity post = createPost();
        final AtomicInteger sequence = new AtomicInteger();

        ConcurrencyRunner.runConcurrently(THREADS, TIMEOUT, () -> {
            final boolean validated = sequence.getAndIncrement() % 2 == 0;
            asProfessor(() -> service.applyPostValidation(post.getId(), validated, professor()));
        });

        // Transitions serialize and alternate from the unsealed start (seal, unseal, seal...), so the
        // sealed notices exceed the unsealed ones by one exactly when the post ends sealed.
        final boolean sealed = postRepository.findById(post.getId()).orElseThrow().isTeacherValidated();
        final int gave = sealNotices(post.getId(), true);
        final int removed = sealNotices(post.getId(), false);
        assertThat(gave).isPositive();
        assertThat(gave - removed).isEqualTo(sealed ? 1 : 0);
    }

    private GatewayPrincipal professor() {
        return GatewayPrincipal.person(professorId, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));
    }

    // Worker threads do not inherit the request's security context.
    private void asProfessor(final Runnable action) {
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(professor(), null, List.of()));
        SecurityContextHolder.setContext(context);
        try {
            action.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private int sealNotices(final UUID targetId, final boolean validated) {
        final Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM outbox_events
                WHERE event_type = ? AND payload::text LIKE ? AND payload::text ~ ?
                """, Integer.class, SEAL_EVENT, "%" + targetId + "%",
                "\"validated\"\\s*:\\s*" + validated);
        return count == null ? 0 : count;
    }

    private PostEntity createPost() {
        final PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Seal Post");
        post.setContentMarkdown("");
        post.setPostType("QUESTION");
        post.setStatus("OPEN");
        post.setAuthorUserId(authorId);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        return postRepository.saveAndFlush(post);
    }

    private PostAnswerEntity createAnswer(final PostEntity post) {
        return answerRepository.saveAndFlush(AnswerFixtures.plainAnswer(post.getId(), authorId, "answer"));
    }
}
