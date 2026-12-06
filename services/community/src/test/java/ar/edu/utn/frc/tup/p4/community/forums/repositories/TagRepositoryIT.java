package ar.edu.utn.frc.tup.p4.community.forums.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.forums.domain.PostTagContext;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TagRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private TagRepository repository;

    private UUID cohortId;
    private UUID forumId;
    private UUID userId;
    private UUID postId;

    @BeforeEach
    void setUpData() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        userId = UUID.randomUUID();
        postId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'ACTIVE', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Forum 1', 'Desc', 0, true, false, ?)", forumId, cohortId, userId);
        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown, is_deleted) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Title', 'Content', false)", postId, forumId, cohortId, userId);
    }

    @Test
    @DisplayName("acquire is idempotent and normalizes tag per cohort")
    void acquire_idempotency() {
        final UUID tag1 = repository.acquire(cohortId, "spring-boot", userId);
        final UUID tag2 = repository.acquire(cohortId, "spring-boot", userId);

        assertThat(tag1).isEqualTo(tag2);

        final Integer count = jdbc.queryForObject("SELECT count(*) FROM tags WHERE cohort_id = ?", Integer.class, cohortId);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("associate increments usage_count only on new association")
    void associate_incrementsUsageCount() {
        final UUID tagId = repository.acquire(cohortId, "docker", userId);

        repository.associate(postId, tagId);

        Integer usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isEqualTo(1);

        // duplicate association should DO NOTHING and not increment usage
        repository.associate(postId, tagId);
        usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isEqualTo(1);
    }

    @Test
    @DisplayName("findAssignedTags returns map of normalized names to UUIDs")
    void findAssignedTags_returnsMap() {
        final UUID t1 = repository.acquire(cohortId, "tag-a", userId);
        final UUID t2 = repository.acquire(cohortId, "tag-b", userId);

        repository.associate(postId, t1);
        repository.associate(postId, t2);

        final Map<String, UUID> assigned = repository.findAssignedTags(postId);
        assertThat(assigned).hasSize(2)
                .containsEntry("tag-a", t1)
                .containsEntry("tag-b", t2);
    }

    @Test
    @DisplayName("disassociate removes tag from post and decrements usage_count without dropping below zero")
    void disassociate_decrementsUsage() {
        final UUID tagId = repository.acquire(cohortId, "kubernetes", userId);
        repository.associate(postId, tagId);

        repository.disassociate(postId, tagId);

        final Map<String, UUID> assigned = repository.findAssignedTags(postId);
        assertThat(assigned).isEmpty();

        Integer usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isZero();

        // second disassociate on same tag does nothing and doesn't decrement below 0
        repository.disassociate(postId, tagId);
        usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isZero();
    }

    @Test
    @DisplayName("releaseUsage decrements all tags linked to a post")
    void releaseUsage_decrementsAllPostTags() {
        final UUID t1 = repository.acquire(cohortId, "t1", userId);
        final UUID t2 = repository.acquire(cohortId, "t2", userId);
        repository.associate(postId, t1);
        repository.associate(postId, t2);

        repository.releaseUsage(postId);

        final Integer u1 = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, t1);
        final Integer u2 = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, t2);
        assertThat(u1).isZero();
        assertThat(u2).isZero();
    }

    @Test
    @DisplayName("lockPost returns PostTagContext for active post and empty for deleted post")
    void lockPost_behavior() {
        final Optional<PostTagContext> ctx = repository.lockPost(postId);
        assertThat(ctx).isPresent();
        assertThat(ctx.get().cohortId()).isEqualTo(cohortId);
        assertThat(ctx.get().authorId()).isEqualTo(userId);
        assertThat(ctx.get().readOnly()).isFalse();

        // soft delete post
        jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);
        assertThat(repository.lockPost(postId)).isEmpty();

        // non existent post
        assertThat(repository.lockPost(UUID.randomUUID())).isEmpty();
    }
}
