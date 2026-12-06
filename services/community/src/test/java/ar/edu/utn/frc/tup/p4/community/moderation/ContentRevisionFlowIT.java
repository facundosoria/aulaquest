package ar.edu.utn.frc.tup.p4.community.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentRevisionEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentRevisionJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

class ContentRevisionFlowIT extends AbstractIntegrationTest {

    @Autowired
    private ContentRevisionService revisionService;

    @Autowired
    private ContentRevisionJpaRepository revisionJpaRepository;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private PostAnswerJpaRepository answerJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;
    private GatewayPrincipal adminPrincipal;
    private GatewayPrincipal studentPrincipal;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();

        adminPrincipal = GatewayPrincipal.person(UUID.randomUUID(),
                TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));
        studentPrincipal = GatewayPrincipal.person(UUID.randomUUID(),
                TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));

        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Revision Cohort", TestOrganizations.ORGANIZATION_ID);

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("Revision Forum", "For revision flows", 1, false), authorUserId);
        forumId = forum.id();
    }

    private PostEntity createPost() {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle("Initial Question Title");
        post.setContentMarkdown("Initial post content version 1");
        post.setPostType("QUESTION");
        post.setStatus("OPEN");
        post.setAuthorUserId(authorUserId);
        post.setScore(0);
        post.setCreatedAt(Instant.now());
        post.setUpdatedAt(Instant.now());
        post.setDeleted(false);
        return postJpaRepository.saveAndFlush(post);
    }

    private PostAnswerEntity createAnswer(UUID postId) {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(UUID.randomUUID());
        answer.setPostId(postId);
        answer.setAuthorUserId(authorUserId);
        answer.setContentMarkdown("Initial answer content");
        answer.setScore(0);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        answer.setDeleted(false);
        return answerJpaRepository.saveAndFlush(answer);
    }

    @Test
    @DisplayName("record and list answer revisions with null title")
    void recordAndList_answerRevisions() {
        PostEntity post = createPost();
        PostAnswerEntity answer = createAnswer(post.getId());

        ContentVersion ansV1 = new ContentVersion(null, "Answer content version 1");
        revisionService.record(cohortId, ReportTargetType.ANSWER, answer.getId(), authorUserId, ansV1);

        ContentRevisionListRequest request = new ContentRevisionListRequest(
                "ANSWER", answer.getId(), 0, 10);
        ContentRevisionPageResponse page = revisionService.list(cohortId, request, adminPrincipal);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).previousTitle()).isNull();
        assertThat(page.items().get(0).previousContent()).isEqualTo("Answer content version 1");
    }

    @Test
    @DisplayName("list revisions of a non-existent cohort fails with 404 NOT_FOUND")
    void listRevisions_unknownCohortIsNotFound() {
        PostEntity post = createPost();
        ContentRevisionListRequest request = new ContentRevisionListRequest(
                "POST", post.getId(), 0, 10);
        UUID fakeCohort = UUID.randomUUID();

        assertThatThrownBy(() -> revisionService.list(fakeCohort, request, adminPrincipal))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> {
                    CommunityException failure = (CommunityException) error;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(failure.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("list revisions without the VIEW_AUDIT permission fails with 403 FORBIDDEN")
    void listRevisions_studentWithoutViewAuditIsForbidden() {
        PostEntity post = createPost();
        ContentRevisionListRequest request = new ContentRevisionListRequest(
                "POST", post.getId(), 0, 10);

        assertThatThrownBy(() -> revisionService.list(cohortId, request, studentPrincipal))
                .isInstanceOf(CommunityException.class)
                .satisfies(error -> {
                    CommunityException failure = (CommunityException) error;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(failure.getCode()).isEqualTo(ErrorCode.FORBIDDEN);
                });
    }
}
