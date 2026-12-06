package ar.edu.utn.frc.tup.p4.community.forums.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

class TagRepositoryCustomQueriesIT extends AbstractIntegrationTest {

    @Autowired
    private TagRepository repository;

    private UUID cohortId;
    private UUID forumId;
    private UUID userId;
    private UUID postId;
    private UUID hiddenPostId;

    @BeforeEach
    void setUpData() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        userId = UUID.randomUUID();
        postId = UUID.randomUUID();
        hiddenPostId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) "
                + "VALUES (?, ?, 'Cohorte Tests', 'ACTIVE', ?)", cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);

        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Forum Tests', 'Desc', 0, true, false, ?)", forumId, cohortId, userId);

        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown, status, is_deleted) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Title 1', 'Content 1', 'OPEN', false)", postId, forumId, cohortId, userId);

        jdbc.update("INSERT INTO posts (id, forum_id, cohort_id, author_user_id, post_type, title, content_markdown, status, is_deleted) "
                + "VALUES (?, ?, ?, ?, 'QUESTION', 'Title Hidden', 'Content Hidden', 'HIDDEN', false)", hiddenPostId, forumId, cohortId, userId);
    }

    @Test
    @DisplayName("suggest orders tags by usage_count descending, then normalized_name ascending")
    void suggest_ordersByUsageDescendingThenNormalizedNameAscending() {
        final UUID tagA = repository.acquire(cohortId, "alpha", userId);
        final UUID tagB = repository.acquire(cohortId, "beta", userId);
        final UUID tagC = repository.acquire(cohortId, "charlie", userId);

        // give tagB usage = 2, tagC usage = 1, tagA usage = 1
        jdbc.update("UPDATE tags SET usage_count = 2 WHERE id = ?", tagB);
        jdbc.update("UPDATE tags SET usage_count = 1 WHERE id = ?", tagC);
        jdbc.update("UPDATE tags SET usage_count = 1 WHERE id = ?", tagA);

        final List<TagResponse> suggestions = repository.suggest(cohortId, "");

        assertThat(suggestions).hasSizeGreaterThanOrEqualTo(3);
        assertThat(suggestions.get(0).normalizedName()).isEqualTo("beta");
        assertThat(suggestions.get(1).normalizedName()).isEqualTo("alpha");
        assertThat(suggestions.get(2).normalizedName()).isEqualTo("charlie");
    }

    @Test
    @DisplayName("suggest without prefix lists only tags that are still in use")
    void suggest_withoutPrefix_omitsTagsWithZeroUsage() {
        final UUID used = repository.acquire(cohortId, "java", userId);
        repository.acquire(cohortId, "carmen", userId);
        jdbc.update("UPDATE tags SET usage_count = 3 WHERE id = ?", used);

        final List<TagResponse> suggestions = repository.suggest(cohortId, "");

        assertThat(suggestions).extracting(TagResponse::normalizedName)
                .containsExactly("java");
    }

    @Test
    @DisplayName("suggest with a prefix still offers tags without usage for autocomplete")
    void suggest_withPrefix_keepsTagsWithZeroUsage() {
        repository.acquire(cohortId, "carmen", userId);

        final List<TagResponse> suggestions = repository.suggest(cohortId, "car");

        assertThat(suggestions).extracting(TagResponse::normalizedName)
                .containsExactly("carmen");
    }

    @Test
    @DisplayName("suggest filters tags accurately by prefix")
    void suggest_filtersAccuratelyByPrefix() {
        repository.acquire(cohortId, "spring-boot", userId);
        repository.acquire(cohortId, "spring-security", userId);
        repository.acquire(cohortId, "docker", userId);

        final List<TagResponse> suggestions = repository.suggest(cohortId, "spring");

        assertThat(suggestions).extracting(TagResponse::normalizedName)
                .contains("spring-boot", "spring-security")
                .doesNotContain("docker");
    }

    @Test
    @DisplayName("associate increments usage_count when post is not hidden")
    void associate_incrementsUsageCountOnlyForVisiblePosts() {
        final UUID tagId = repository.acquire(cohortId, "kubernetes", userId);

        repository.associate(postId, tagId);

        final Integer usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isEqualTo(1);
    }

    @Test
    @DisplayName("associate does not increment usage_count when post is hidden")
    void associate_doesNotIncrementUsageCountWhenPostIsHidden() {
        final UUID tagId = repository.acquire(cohortId, "microservices", userId);

        repository.associate(hiddenPostId, tagId);

        final Integer usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isEqualTo(0);
    }

    @Test
    @DisplayName("disassociate decrements usage_count but never below zero")
    void disassociate_decrementsUsageCountNeverBelowZero() {
        final UUID tagId = repository.acquire(cohortId, "graphql", userId);
        // Manually seed the association with usage_count = 0 so disassociate triggers GREATEST(0, 0 - 1)
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, tagId);
        jdbc.update("UPDATE tags SET usage_count = 0 WHERE id = ?", tagId);

        repository.disassociate(postId, tagId);

        final Integer usage = jdbc.queryForObject("SELECT usage_count FROM tags WHERE id = ?", Integer.class, tagId);
        assertThat(usage).isEqualTo(0);

        final Integer postTagsCount = jdbc.queryForObject(
                "SELECT count(*) FROM post_tags WHERE post_id = ? AND tag_id = ?", Integer.class, postId, tagId);
        assertThat(postTagsCount).isEqualTo(0);
    }

    @Test
    @DisplayName("tag uniqueness per cohort enforces constraint on duplicate insert")
    void tagUniqueness_perCohort_enforcesConstraint() {
        repository.acquire(cohortId, "database-tag", userId);

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO tags (cohort_id, name, normalized_name, created_by_user_id) VALUES (?, 'database-tag', 'database-tag', ?)",
                cohortId, userId))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
