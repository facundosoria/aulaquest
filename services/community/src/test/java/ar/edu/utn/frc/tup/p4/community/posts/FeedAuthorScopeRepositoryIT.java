package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedAuthorScope;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedFilter;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedTab;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedItemResponse;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.FeedRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The feed narrowed to students (issue 257): a post of every role, plus one with no stored role,
 * listed and counted by the real queries.
 */
class FeedAuthorScopeRepositoryIT extends AbstractIntegrationTest {

    private static final String LEGACY = "legacy-null";
    private static final List<String> STUDENT_SIDE = List.of("STUDENT", "STUDENT_MODERATOR", LEGACY);
    private static final PostViewer VIEWER = new PostViewer(UUID.randomUUID(), false);

    @Autowired
    private FeedRepository repository;

    private UUID cohortId;
    private UUID forumId;
    private UUID otherForumId;

    @BeforeEach
    void seedOnePostPerRole() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        otherForumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Author scope community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", UUID.randomUUID());
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                otherForumId, cohortId, "Other", UUID.randomUUID());
        for (final CommunityRole role : CommunityRole.values()) {
            insertPost(role.name(), role.name(), forumId);
        }
        insertPost(LEGACY, null, forumId);
    }

    @Test
    void unansweredWithTheStudentsScopeKeepsStudentsModeratorsAndLegacyPosts() {
        assertThat(titles(filter(FeedTab.UNANSWERED, FeedAuthorScope.STUDENTS)))
                .containsExactlyInAnyOrderElementsOf(STUDENT_SIDE);
    }

    @Test
    void theStudentsScopeLeavesOutEveryStaffAndNonMemberRole() {
        assertThat(titles(filter(FeedTab.UNANSWERED, FeedAuthorScope.STUDENTS)))
                .doesNotContain("ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY", "NONE");
    }

    @Test
    void withoutNarrowingEveryPostIsListed() {
        assertThat(titles(filter(FeedTab.UNANSWERED, FeedAuthorScope.ALL))).hasSize(CommunityRole.values().length + 1)
                .contains("ADMIN", "GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY", LEGACY);
    }

    @Test
    void theCountMatchesTheNarrowedPage() {
        final FeedFilter students = filter(FeedTab.UNANSWERED, FeedAuthorScope.STUDENTS);
        final FeedFilter everyone = filter(FeedTab.UNANSWERED, FeedAuthorScope.ALL);

        assertThat(repository.count(students, VIEWER)).isEqualTo(STUDENT_SIDE.size());
        assertThat(repository.count(everyone, VIEWER)).isEqualTo(CommunityRole.values().length + 1L);
    }

    @Test
    void theScopeCombinesWithTheOtherFilters() {
        insertPost("student-other-forum", "STUDENT", otherForumId);
        insertPost("professor-other-forum", "PROFESSOR", otherForumId);
        jdbc.update("UPDATE posts SET answers_count = 1 WHERE title = 'STUDENT'");

        final FeedFilter answeredStudents = filter(FeedTab.ANSWERED, FeedAuthorScope.STUDENTS);
        final FeedFilter inOtherForum = new FeedFilter(cohortId, otherForumId, FeedTab.RECENT, List.of(), null,
                0, 50, FeedAuthorScope.STUDENTS);

        assertThat(titles(answeredStudents)).containsExactly("STUDENT");
        assertThat(repository.count(answeredStudents, VIEWER)).isEqualTo(1);
        assertThat(titles(inOtherForum)).containsExactly("student-other-forum");
        assertThat(repository.count(inOtherForum, VIEWER)).isEqualTo(1);
    }

    @Test
    void aTeacherViewerStillGetsOnlyStudentPostsWhenAsking() {
        final PostViewer teacher = new PostViewer(UUID.randomUUID(), true);
        final FeedFilter students = filter(FeedTab.UNANSWERED, FeedAuthorScope.STUDENTS);

        assertThat(repository.page(students, teacher).stream().map(FeedItemResponse::title).toList())
                .containsExactlyInAnyOrderElementsOf(STUDENT_SIDE);
        assertThat(repository.count(students, teacher)).isEqualTo(STUDENT_SIDE.size());
    }

    private FeedFilter filter(final FeedTab tab, final FeedAuthorScope scope) {
        return new FeedFilter(cohortId, null, tab, List.of(), null, 0, 50, scope);
    }

    private List<String> titles(final FeedFilter filter) {
        return repository.page(filter, VIEWER).stream().map(FeedItemResponse::title).toList();
    }

    private void insertPost(final String title, final String role, final UUID forum) {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown, author_role) "
                + "VALUES (?, ?, ?, ?, ?, 'Body', ?)",
                UUID.randomUUID(), cohortId, forum, UUID.randomUUID(), title, role);
    }
}
