package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedAuthorScope;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedFilter;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedTab;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedItemResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class FeedRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private FeedRepository feedRepository;

    @Autowired
    private PostJpaRepository postJpaRepository;

    @Autowired
    private ForumRepository forumRepository;

    private UUID cohortId;
    private UUID forumId;
    private UUID studentUserId;
    private UUID teacherUserId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();
        teacherUserId = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, created_at, organization_id)
                VALUES (?, ?, ?, 'ACTIVE', NOW(), ?)
                """, cohortId, UUID.randomUUID(), "Test Cohort", TestOrganizations.ORGANIZATION_ID);

        final ForumResponse forum = forumRepository.insert(cohortId,
                new ForumFields("General Forum", "Forum for tests", 1, false), teacherUserId);
        forumId = forum.id();
    }

    private PostEntity createPost(String title, String content, String postType, String status,
                                  int score, int answersCount, boolean isFeatured, UUID authorId,
                                  UUID challengeId, Instant createdAt) {
        PostEntity post = new PostEntity();
        post.setId(UUID.randomUUID());
        post.setCohortId(cohortId);
        post.setForumId(forumId);
        post.setTitle(title);
        post.setContentMarkdown(content);
        post.setPostType(postType);
        post.setStatus(status);
        post.setScore(score);
        post.setAnswersCount(answersCount);
        post.setFeatured(isFeatured);
        post.setAuthorUserId(authorId);
        post.setChallengeId(challengeId);
        post.setCreatedAt(createdAt);
        post.setUpdatedAt(createdAt);
        post.setDeleted(false);
        return postJpaRepository.saveAndFlush(post);
    }

    private UUID createForum(String title) {
        return forumRepository.insert(cohortId, new ForumFields(title, "Forum for tests", 2, false), teacherUserId).id();
    }

    private PostEntity createPostIn(UUID targetForumId, String title, boolean isFeatured, Instant createdAt) {
        final UUID previousForumId = forumId;
        forumId = targetForumId;
        try {
            return createPost(title, "Content of " + title, "QUESTION", "OPEN", 0, 0, isFeatured,
                    studentUserId, null, createdAt);
        } finally {
            forumId = previousForumId;
        }
    }

    private List<UUID> idsOf(FeedFilter filter) {
        return feedRepository.page(filter, new PostViewer(studentUserId, false)).stream()
                .map(FeedItemResponse::id).toList();
    }

    @Test
    @DisplayName("LIMIT/OFFSET: pages are disjoint, follow created_at DESC and the last page is shorter")
    void page_limitOffsetPagination() {
        final Instant now = Instant.now();
        final List<PostEntity> posts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            posts.add(createPost("Post " + i, "Content " + i, "QUESTION", "OPEN", 0, 0, false,
                    studentUserId, null, now.minus(i, ChronoUnit.MINUTES)));
        }
        // Newest first: Post 0 .. Post 4.
        final PostViewer viewer = new PostViewer(studentUserId, false);

        final FeedFilter firstPage = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 0, 2, FeedAuthorScope.ALL);
        final FeedFilter secondPage = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 1, 2, FeedAuthorScope.ALL);
        final FeedFilter lastPage = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 2, 2, FeedAuthorScope.ALL);
        final FeedFilter beyondLastPage = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 3, 2, FeedAuthorScope.ALL);

        assertThat(idsOf(firstPage)).containsExactly(posts.get(0).getId(), posts.get(1).getId());
        assertThat(idsOf(secondPage)).containsExactly(posts.get(2).getId(), posts.get(3).getId());
        assertThat(idsOf(lastPage)).containsExactly(posts.get(4).getId());
        assertThat(idsOf(beyondLastPage)).isEmpty();

        // count ignores LIMIT/OFFSET: it is the total used by the pagination metadata.
        assertThat(feedRepository.count(firstPage, viewer)).isEqualTo(5);
        assertThat(feedRepository.count(lastPage, viewer)).isEqualTo(5);
    }

    @Test
    @DisplayName("forum filter excludes posts of another forum of the same cohort")
    void page_forumFilterExcludesOtherForums() {
        final UUID otherForumId = createForum("Other Forum");
        final Instant now = Instant.now();
        final PostEntity inGeneral = createPostIn(forumId, "In general", false, now.minus(2, ChronoUnit.MINUTES));
        final PostEntity inOther = createPostIn(otherForumId, "In other", false, now.minus(1, ChronoUnit.MINUTES));
        final PostViewer viewer = new PostViewer(studentUserId, false);

        final FeedFilter generalOnly = new FeedFilter(cohortId, forumId, FeedTab.RECENT, List.of(), null, 0, 10, FeedAuthorScope.ALL);
        final FeedFilter otherOnly = new FeedFilter(cohortId, otherForumId, FeedTab.RECENT, List.of(), null, 0, 10, FeedAuthorScope.ALL);
        final FeedFilter wholeCohort = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 0, 10, FeedAuthorScope.ALL);

        assertThat(idsOf(generalOnly)).containsExactly(inGeneral.getId());
        assertThat(feedRepository.count(generalOnly, viewer)).isEqualTo(1);
        assertThat(idsOf(otherOnly)).containsExactly(inOther.getId());
        assertThat(feedRepository.count(otherOnly, viewer)).isEqualTo(1);
        assertThat(idsOf(wholeCohort)).containsExactly(inOther.getId(), inGeneral.getId());
    }

    @Test
    @DisplayName("inside a forum a featured post goes before a newer non-featured one; cohort-wide it does not")
    void page_featuredFirstOnlyInsideAForum() {
        final Instant now = Instant.now();
        final PostEntity oldFeatured = createPost("Old featured", "Pinned", "QUESTION", "OPEN", 0, 0, true,
                teacherUserId, null, now.minus(3, ChronoUnit.HOURS));
        final PostEntity newerPlain = createPost("Newer plain", "Fresh", "QUESTION", "OPEN", 0, 0, false,
                studentUserId, null, now.minus(1, ChronoUnit.MINUTES));

        final FeedFilter inForum = new FeedFilter(cohortId, forumId, FeedTab.RECENT, List.of(), null, 0, 10, FeedAuthorScope.ALL);
        final FeedFilter acrossCohort = new FeedFilter(cohortId, null, FeedTab.RECENT, List.of(), null, 0, 10, FeedAuthorScope.ALL);

        assertThat(idsOf(inForum)).containsExactly(oldFeatured.getId(), newerPlain.getId());
        assertThat(idsOf(acrossCohort)).containsExactly(newerPlain.getId(), oldFeatured.getId());
    }

    @Test
    @DisplayName("featured first is applied before LIMIT/OFFSET: featured fill page 1, the rest follow by recency")
    void page_featuredFirstCombinedWithPagination() {
        final Instant now = Instant.now();
        final PostEntity featuredOld = createPost("Featured old", "c", "QUESTION", "OPEN", 0, 0, true,
                teacherUserId, null, now.minus(5, ChronoUnit.HOURS));
        final PostEntity featuredNewer = createPost("Featured newer", "c", "QUESTION", "OPEN", 0, 0, true,
                teacherUserId, null, now.minus(4, ChronoUnit.HOURS));
        final PostEntity plain1 = createPost("Plain 1", "c", "QUESTION", "OPEN", 0, 0, false,
                studentUserId, null, now.minus(1, ChronoUnit.MINUTES));
        final PostEntity plain2 = createPost("Plain 2", "c", "QUESTION", "OPEN", 0, 0, false,
                studentUserId, null, now.minus(2, ChronoUnit.MINUTES));
        final PostEntity plain3 = createPost("Plain 3", "c", "QUESTION", "OPEN", 0, 0, false,
                studentUserId, null, now.minus(3, ChronoUnit.MINUTES));

        final FeedFilter page0 = new FeedFilter(cohortId, forumId, FeedTab.RECENT, List.of(), null, 0, 2, FeedAuthorScope.ALL);
        final FeedFilter page1 = new FeedFilter(cohortId, forumId, FeedTab.RECENT, List.of(), null, 1, 2, FeedAuthorScope.ALL);
        final FeedFilter page2 = new FeedFilter(cohortId, forumId, FeedTab.RECENT, List.of(), null, 2, 2, FeedAuthorScope.ALL);

        assertThat(idsOf(page0)).containsExactly(featuredNewer.getId(), featuredOld.getId());
        assertThat(idsOf(page1)).containsExactly(plain1.getId(), plain2.getId());
        assertThat(idsOf(page2)).containsExactly(plain3.getId());
    }
}
