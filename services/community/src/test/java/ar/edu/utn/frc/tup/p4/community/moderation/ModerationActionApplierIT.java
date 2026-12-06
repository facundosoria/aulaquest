package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;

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
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationActionApplier;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ReportService;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ModerationActionApplierIT extends AbstractIntegrationTest {

    @Autowired
    private ModerationActionApplier applier;

    @Autowired
    private ReportService reportService;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private ContentReportJpaRepository reportJpaRepository;

    @Autowired
    private ModerationAuditLogJpaRepository auditLogJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID moderatorUserId;
    private UUID authorUserId;
    private UUID reporterUserId;
    private GatewayPrincipal moderatorPrincipal;
    private ModerationAuthorization moderatorAuth;
    private UserIdentity reporterIdentity;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        moderatorUserId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        reporterUserId = UUID.randomUUID();

        moderatorPrincipal = GatewayPrincipal.person(moderatorUserId,
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(moderatorPrincipal, null, List.of()));
        moderatorAuth = new ModerationAuthorization(cohortId, CommunityRole.ADMIN);
        reporterIdentity = new UserIdentity(reporterUserId,
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));

        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Moderation Flow Cohort", TestOrganizations.ORGANIZATION_ID);

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("Moderation Forum", "For moderation flows", 1, false), moderatorUserId);
        forumId = forum.id();
    }

    private PostEntity createPost(String status) {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Moderation Post Target");
        post.setContentMarkdown("Test content for moderation");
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

    @Test
    @DisplayName("applier HIDE action on post updates status to HIDDEN, creates audit log and resolves linked report")
    void applyHidePost_resolvesReportAndAudits() {
        PostEntity post = createPost("OPEN");

        CreateReportRequest reportReq = new CreateReportRequest(
                ReportTargetType.POST, post.getId(), ReportReason.SPAM, "Spamming links");
        ReportResponse report = reportService.createReport(cohortId, reportReq, reporterIdentity);

        ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "Content contains prohibited advertising", report.id(), null);

        ModerationActionResponse response = applier.apply(
                ReportTargetType.POST, post.getId(), request, moderatorPrincipal, moderatorAuth);

        assertThat(response).isNotNull();
        assertThat(response.action()).isEqualTo("HIDE");

        // Verify post is now HIDDEN in DB
        PostEntity updatedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(updatedPost.getStatus()).isEqualTo("HIDDEN");

        // Verify linked report is RESOLVED
        ContentReportEntity updatedReport = reportJpaRepository.findById(report.id()).orElseThrow();
        assertThat(updatedReport.getStatus()).isEqualTo("RESOLVED");
        assertThat(updatedReport.getResolutionNotes()).isEqualTo("Content contains prohibited advertising");
        assertThat(updatedReport.getReviewedByUserId()).isEqualTo(moderatorUserId);

        // Verify audit log entry
        List<ModerationAuditLogEntity> audits = auditEntriesFor("POST", post.getId());
        assertThat(audits).hasSize(1);
        ModerationAuditLogEntity audit = audits.get(0);
        assertThat(audit.getTargetType()).isEqualTo("POST");
        assertThat(audit.getTargetId()).isEqualTo(post.getId());
        assertThat(audit.getAction()).isEqualTo("HIDE_CONTENT");
        assertThat(audit.getModeratorUserId()).isEqualTo(moderatorUserId);
        assertThat(audit.getReason()).isEqualTo("Content contains prohibited advertising");
    }

    @Test
    @DisplayName("applier RESTORE action on hidden post restores status to OPEN and dismisses linked report")
    void applyRestorePost_dismissesReportAndRestoresStatus() {
        PostEntity post = createPost("HIDDEN");

        CreateReportRequest reportReq = new CreateReportRequest(
                ReportTargetType.POST, post.getId(), ReportReason.OFFENSIVE, "Misunderstood harmless question");
        ReportResponse report = reportService.createReport(cohortId, reportReq, reporterIdentity);

        ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.RESTORE, "Content was reviewed and is safe", report.id(), null);

        ModerationActionResponse response = applier.apply(
                ReportTargetType.POST, post.getId(), request, moderatorPrincipal, moderatorAuth);

        assertThat(response.action()).isEqualTo("RESTORE");

        // Verify post restored
        PostEntity updatedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(updatedPost.getStatus()).isEqualTo("OPEN");

        // For RESTORE, report is DISMISSED
        ContentReportEntity updatedReport = reportJpaRepository.findById(report.id()).orElseThrow();
        assertThat(updatedReport.getStatus()).isEqualTo("DISMISSED");
    }

    @Test
    @DisplayName("applier FEATURE action on post toggles is_featured flag and audits change")
    void applyFeaturePost_togglesFeatured() {
        PostEntity post = createPost("OPEN");
        assertThat(post.isFeatured()).isFalse();

        ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.FEATURE, "Outstanding educational guide", null, null);

        applier.apply(ReportTargetType.POST, post.getId(), request, moderatorPrincipal, moderatorAuth);

        PostEntity featuredPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(featuredPost.isFeatured()).isTrue();

        List<ModerationAuditLogEntity> featureAudits = auditEntriesFor("POST", post.getId());
        assertThat(featureAudits).hasSize(1);
        ModerationAuditLogEntity featureAudit = featureAudits.get(0);
        assertThat(featureAudit.getAction()).isEqualTo(ModerationAuditLogEntity.ACTION_FEATURE_POST);
        assertThat(featureAudit.getTargetId()).isEqualTo(post.getId());
        assertThat(featureAudit.getModeratorUserId()).isEqualTo(moderatorUserId);
        assertThat(featureAudit.getReason()).isEqualTo("Outstanding educational guide");

        // Toggling feature again with FEATURE action toggles it back to false
        ModerationActionRequest unfeatureReq = new ModerationActionRequest(
                ModerationAction.FEATURE, "Normalizing thread priority", null, null);
        applier.apply(ReportTargetType.POST, post.getId(), unfeatureReq, moderatorPrincipal, moderatorAuth);

        PostEntity unfeaturedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(unfeaturedPost.isFeatured()).isFalse();
    }

    private List<ModerationAuditLogEntity> auditEntriesFor(String targetType, UUID targetId) {
        return auditLogJpaRepository.findAll(Sort.by("createdAt")).stream()
                .filter(entry -> targetType.equals(entry.getTargetType()) && targetId.equals(entry.getTargetId()))
                .toList();
    }
}
