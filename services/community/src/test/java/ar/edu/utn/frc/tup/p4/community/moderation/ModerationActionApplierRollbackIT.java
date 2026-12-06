package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationActionApplier;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportService;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Forces a step to fail in the middle of {@link ModerationActionApplier#apply} and checks that the
 * single transaction rolls back every write made before the failure. It lives apart from
 * {@link ModerationActionApplierIT} because the spy beans give it its own Spring context.
 */
class ModerationActionApplierRollbackIT extends AbstractIntegrationTest {

    private static final String BOOM = "boom";

    @Autowired
    private ModerationActionApplier applier;

    @Autowired
    private ReportService reportService;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private PostAnswerJpaRepository answerJpaRepository;

    @MockitoSpyBean
    private ContentReportJpaRepository reportJpaRepository;

    @MockitoSpyBean
    private ModerationAuditLogJpaRepository auditLogJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID moderatorUserId;
    private UUID authorUserId;
    private GatewayPrincipal moderatorPrincipal;
    private ModerationAuthorization moderatorAuth;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        Mockito.reset(auditLogJpaRepository, reportJpaRepository);
        cohortId = UUID.randomUUID();
        moderatorUserId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        moderatorPrincipal = GatewayPrincipal.person(moderatorUserId,
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(moderatorPrincipal, null, List.of()));
        moderatorAuth = new ModerationAuthorization(cohortId, CommunityRole.ADMIN);

        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Moderation Rollback Cohort", TestOrganizations.ORGANIZATION_ID);

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("Rollback Forum", "For rollback flows", 1, false), moderatorUserId);
        forumId = forum.id();
    }

    private PostEntity createPost(String status) {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Rollback Post Target");
        post.setContentMarkdown("Test content for rollback");
        post.setPostType("QUESTION");
        post.setStatus(status);
        post.setAuthorUserId(authorUserId);
        post.setScore(0);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        post.setDeleted(false);
        post.setFeatured(false);
        return postJpaRepository.saveAndFlush(post);
    }

    private void failTheAuditStep() {
        doThrow(new RuntimeException(BOOM)).when(auditLogJpaRepository).save(any(ModerationAuditLogEntity.class));
    }

    private void assertNoAuditFor(ReportTargetType targetType, UUID targetId) {
        assertThat(auditLogJpaRepository.findAll().stream()
                .filter(entry -> targetType.name().equals(entry.getTargetType())
                        && targetId.equals(entry.getTargetId())))
                .isEmpty();
    }

    private ModerationActionRequest request(ModerationAction action, UUID reportId, UUID canonicalPostId) {
        return new ModerationActionRequest(action, "Rollback scenario reason", reportId, canonicalPostId);
    }

    @Test
    @DisplayName("HIDE of a post: a failing audit step rolls back the status change")
    void hidePost_auditFailureRollsBackStatus() {
        PostEntity post = createPost("OPEN");
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, post.getId(),
                request(ModerationAction.HIDE, null, null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertNoAuditFor(ReportTargetType.POST, post.getId());
    }

    @Test
    @DisplayName("RESTORE of a post: a failing audit step leaves the post hidden")
    void restorePost_auditFailureRollsBackStatus() {
        PostEntity post = createPost("HIDDEN");
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, post.getId(),
                request(ModerationAction.RESTORE, null, null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("HIDDEN");
        assertNoAuditFor(ReportTargetType.POST, post.getId());
    }

    @Test
    @DisplayName("FEATURE of a post: a failing audit step leaves the post unfeatured")
    void featurePost_auditFailureRollsBackFlag() {
        PostEntity post = createPost("OPEN");
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, post.getId(),
                request(ModerationAction.FEATURE, null, null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().isFeatured()).isFalse();
        assertNoAuditFor(ReportTargetType.POST, post.getId());
    }

    @Test
    @DisplayName("DUPLICATE of a post: a failing audit step leaves status and canonical link untouched")
    void duplicatePost_auditFailureRollsBackStatusAndCanonical() {
        PostEntity canonical = createPost("OPEN");
        PostEntity duplicate = createPost("OPEN");
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, duplicate.getId(),
                request(ModerationAction.DUPLICATE, null, canonical.getId()), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        PostEntity untouched = postJpaRepository.findById(duplicate.getId()).orElseThrow();
        assertThat(untouched.getStatus()).isEqualTo("OPEN");
        assertThat(untouched.getCanonicalPostId()).isNull();
        assertNoAuditFor(ReportTargetType.POST, duplicate.getId());
    }

    @Test
    @DisplayName("CLOSE of a post: a failing audit step leaves the post open")
    void closePost_auditFailureRollsBackStatus() {
        PostEntity post = createPost("OPEN");
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, post.getId(),
                request(ModerationAction.CLOSE, null, null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertNoAuditFor(ReportTargetType.POST, post.getId());
    }

    @Test
    @DisplayName("HIDE of an answer: a failing audit step leaves the answer visible")
    void hideAnswer_auditFailureRollsBackHiddenFlag() {
        PostEntity post = createPost("OPEN");
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(UUID.randomUUID());
        answer.setPostId(post.getId());
        answer.setAuthorUserId(authorUserId);
        answer.setContentMarkdown("Answer to roll back");
        answer.setHidden(false);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        answer.setDeleted(false);
        answerJpaRepository.saveAndFlush(answer);
        failTheAuditStep();

        assertThatThrownBy(() -> applier.apply(ReportTargetType.ANSWER, answer.getId(),
                request(ModerationAction.HIDE, null, null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        assertThat(answerJpaRepository.findById(answer.getId()).orElseThrow().isHidden()).isFalse();
        assertNoAuditFor(ReportTargetType.ANSWER, answer.getId());
    }

    @Test
    @DisplayName("HIDE with a linked report: a failing report resolution rolls back status and audit entry")
    void hidePost_reportResolutionFailureRollsBackStatusAndAudit() {
        PostEntity post = createPost("OPEN");
        ReportResponse report = reportService.createReport(cohortId,
                new CreateReportRequest(ReportTargetType.POST, post.getId(), ReportReason.SPAM, "Spam links"),
                new UserIdentity(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN")));
        doThrow(new RuntimeException(BOOM)).when(reportJpaRepository).save(any(ContentReportEntity.class));

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, post.getId(),
                request(ModerationAction.HIDE, report.id(), null), moderatorPrincipal, moderatorAuth))
                .isInstanceOf(RuntimeException.class)
                .hasMessage(BOOM);

        // The audit entry was written before the report step: the rollback must take it away too.
        assertThat(postJpaRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("OPEN");
        assertNoAuditFor(ReportTargetType.POST, post.getId());
        ContentReportEntity stillPending = reportJpaRepository.findById(report.id()).orElseThrow();
        assertThat(stillPending.getStatus()).isEqualTo("PENDING");
        assertThat(stillPending.getReviewedByUserId()).isNull();
    }
}
