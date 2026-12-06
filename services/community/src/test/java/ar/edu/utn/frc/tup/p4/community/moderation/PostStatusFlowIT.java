package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.services.PostStatusStateService;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class PostStatusFlowIT extends AbstractIntegrationTest {

    @Autowired
    private PostStatusStateService statusStateService;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private ModerationAuditLogJpaRepository auditLogJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID staffUserId;
    private UUID authorUserId;
    private GatewayPrincipal staffPrincipal;
    private GatewayPrincipal studentPrincipal;
    private ModerationAuthorization staffAuth;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        staffUserId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();

        staffPrincipal = GatewayPrincipal.person(staffUserId,
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(staffPrincipal, null, List.of()));
        studentPrincipal = GatewayPrincipal.person(UUID.randomUUID(),
                TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        staffAuth = new ModerationAuthorization(cohortId, CommunityRole.ADMIN);

        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Status Transition Cohort", TestOrganizations.ORGANIZATION_ID);

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("Status Forum", "Testing status transitions", 1, false), staffUserId);
        forumId = forum.id();
    }

    private PostEntity createPost(String status) {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Status Transition Target Question");
        post.setContentMarkdown("Content discussing status state machine");
        post.setPostType("QUESTION");
        post.setStatus(status);
        post.setAuthorUserId(authorUserId);
        post.setAnswersCount(0);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        post.setDeleted(false);
        return postJpaRepository.saveAndFlush(post);
    }

    @Test
    @DisplayName("close and reopen status transitions on an open post")
    void closeAndReopenTransitions() {
        PostEntity post = createPost("OPEN");

        // 1. Close post
        ContentStateChange closedChange = statusStateService.apply(
                post.getId(), ModerationAction.CLOSE, staffAuth);

        assertThat(closedChange.targetType()).isEqualTo(ReportTargetType.POST);
        assertThat(closedChange.targetId()).isEqualTo(post.getId());
        assertThat(closedChange.after()).isEqualTo(Map.of("status", "CLOSED"));

        PostEntity closedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(closedPost.getStatus()).isEqualTo("CLOSED");

        // 2. Reopen post
        ContentStateChange reopenedChange = statusStateService.apply(
                post.getId(), ModerationAction.REOPEN, staffAuth);

        assertThat(reopenedChange.after()).isEqualTo(Map.of("status", "OPEN"));
        PostEntity reopenedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(reopenedPost.getStatus()).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("lock post locks interaction and unlock returns to audited prior status")
    void lockAndUnlockAuditedPriorStatusRestoration() {
        PostEntity post = createPost("CLOSED");

        // First audit log record to register prior status before lock
        ModerationAuditLogEntity initialAudit = new ModerationAuditLogEntity();
        initialAudit.setId(UUID.randomUUID());
        initialAudit.setCohortId(cohortId);
        initialAudit.setTargetType("POST");
        initialAudit.setTargetId(post.getId());
        initialAudit.setAction(ModerationAuditLogEntity.ACTION_LOCK_POST);
        initialAudit.setModeratorUserId(staffUserId);
        initialAudit.setModeratorSystemRole("ADMIN");
        initialAudit.setReason("Locking post");
        initialAudit.setCreatedAt(Instant.now());
        initialAudit.setDetails("{\"before\":{\"status\":\"CLOSED\"},\"after\":{\"status\":\"LOCKED\"}}");
        auditLogJpaRepository.saveAndFlush(initialAudit);

        // 1. Lock post
        ContentStateChange lockChange = statusStateService.apply(
                post.getId(), ModerationAction.LOCK, staffAuth);

        assertThat(lockChange.after()).isEqualTo(Map.of("status", "LOCKED"));
        PostEntity lockedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(lockedPost.getStatus()).isEqualTo("LOCKED");

        // 2. Unlock post -> should return to prior status (CLOSED)
        ContentStateChange unlockChange = statusStateService.apply(
                post.getId(), ModerationAction.UNLOCK, staffAuth);

        assertThat(unlockChange.after()).isEqualTo(Map.of("status", "CLOSED"));
        PostEntity unlockedPost = postJpaRepository.findById(post.getId()).orElseThrow();
        assertThat(unlockedPost.getStatus()).isEqualTo("CLOSED");
    }

    @Test
    @DisplayName("authorize verifies permissions: student without LOCK_POSTS permission is rejected")
    void authorizeLockDeniedForStudents() {
        PostEntity post = createPost("OPEN");

        assertThatThrownBy(() -> statusStateService.authorize(
                post.getId(), ModerationAction.LOCK, studentPrincipal))
                .isInstanceOf(CommunityException.class);
    }
}
