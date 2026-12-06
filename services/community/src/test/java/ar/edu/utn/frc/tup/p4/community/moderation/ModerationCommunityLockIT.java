package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationActionApplier;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportService;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pins that the cohort community lock taken by a moderation action that closes a report does not
 * conflict with the key-share locks that an insert referencing the community by foreign key takes
 * (a new comment, an agent note, an audit row). The lock only serializes the moderators of the
 * cohort so each report notifies once. If it ever became a full {@code FOR UPDATE} (a dialect or
 * query change), a moderation holding a content row could wait on an insert that holds the
 * community share and waits on that same row, and the database would abort one of them.
 * Every wait here is bounded, so a regression fails the test instead of hanging the build.
 */
class ModerationCommunityLockIT extends AbstractIntegrationTest {

    private static final long WAIT_SECONDS = 10;

    @Autowired
    private ModerationActionApplier applier;

    @Autowired
    private ReportService reportService;

    @Autowired
    private CohortCommunityJpaRepository communities;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private PostCommentJpaRepository commentJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DataSource dataSource;

    private ExecutorService executor;
    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;

    @BeforeEach
    void setUp() {
        executor = Executors.newSingleThreadExecutor();
        cohortId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Community Lock Cohort", TestOrganizations.ORGANIZATION_ID);
        forumId = forumRepository.insert(cohortId,
                new ForumFields("Community Lock Forum", "Lock order", 1, false), authorUserId).id();
    }

    @AfterEach
    void shutDown() {
        executor.shutdownNow();
    }

    @Test
    @DisplayName("an insert that references the community is not blocked while a moderation holds its lock")
    void communityLockDoesNotBlockInsertsReferencingTheCommunity() throws Exception {
        final PostEntity post = createPost();
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);

        tx.executeWithoutResult(status -> {
            communities.findByCohortIdForUpdate(cohortId);
            final Future<?> insert = executor.submit(() -> insertComment(post.getId()));
            try {
                insert.get(WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("The comment insert waited on the community lock", e);
            }
        });

        assertThat(commentJpaRepository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("a moderation that closes a report does not wait on an in-flight insert holding the community share")
    void moderationDoesNotWaitOnAnInsertHoldingTheCommunityShare() throws Exception {
        final PostEntity post = createPost();
        final UUID moderatorUserId = UUID.randomUUID();
        final GatewayPrincipal moderator = GatewayPrincipal.person(moderatorUserId,
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        final ReportResponse report = reportService.createReport(cohortId,
                new CreateReportRequest(ReportTargetType.POST, post.getId(), ReportReason.SPAM, "spam"),
                new UserIdentity(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN")));
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "advertising", report.id(), null);
        final ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.ADMIN);

        try (Connection inFlight = dataSource.getConnection()) {
            inFlight.setAutoCommit(false);
            // What an in-flight comment or agent note insert holds on the community (foreign key check).
            execute(inFlight, "SELECT 1 FROM cohort_communities WHERE cohort_id = '" + cohortId + "' FOR KEY SHARE");

            final Future<?> moderation = executor.submit(() -> {
                // The organization scope of the repositories reads the security context of the running thread.
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(moderator, null, List.of()));
                try {
                    return applier.apply(ReportTargetType.POST, post.getId(), request, moderator, authorization);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            try {
                moderation.get(WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("The moderation waited on the community share", e);
            } finally {
                inFlight.rollback();
            }
        }

        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("HIDDEN");
    }

    private void insertComment(final UUID postId) {
        final PostCommentEntity comment = new PostCommentEntity();
        comment.setId(UUID.randomUUID());
        comment.setCohortId(cohortId);
        comment.setPostId(postId);
        comment.setAuthorUserId(authorUserId);
        comment.setContentText("a comment");
        commentJpaRepository.saveAndFlush(comment);
    }

    private static void execute(final Connection connection, final String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private PostEntity createPost() {
        final PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Community Lock Post");
        post.setContentMarkdown("content");
        post.setPostType("QUESTION");
        post.setStatus("OPEN");
        post.setAuthorUserId(authorUserId);
        post.setScore(0);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        return postJpaRepository.saveAndFlush(post);
    }
}
