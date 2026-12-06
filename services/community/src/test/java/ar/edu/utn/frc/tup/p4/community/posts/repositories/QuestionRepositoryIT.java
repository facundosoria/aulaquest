package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.posts.domain.ForumPostingContext;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostInsertCommand;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;

class QuestionRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private QuestionRepository repository;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorId;

    @BeforeEach
    void setUpCohortAndForum() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'ACTIVE', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Consultas', 'Desc', 1, true, false, ?)", forumId, cohortId, authorId);
    }

    @Test
    @DisplayName("findForum returns forum context when forum exists")
    void findForum_existing() {
        final Optional<ForumPostingContext> context = repository.findForum(forumId);
        assertThat(context).isPresent();
        assertThat(context.get().cohortId()).isEqualTo(cohortId);
        assertThat(context.get().archived()).isFalse();
        assertThat(context.get().readOnly()).isFalse();
    }

    @Test
    @DisplayName("findForum returns empty when forum does not exist")
    void findForum_missing() {
        final Optional<ForumPostingContext> context = repository.findForum(UUID.randomUUID());
        assertThat(context).isEmpty();
    }

    @Test
    @DisplayName("lockForum returns context reflecting read-only cohort status")
    void lockForum_readOnlyCohort() {
        final UUID roCohort = UUID.randomUUID();
        final UUID roForum = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte RO', 'READ_ONLY', ?)",
                roCohort, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Consultas RO', 'Desc', 1, true, false, ?)", roForum, roCohort, authorId);

        final Optional<ForumPostingContext> context = repository.lockForum(roForum);
        assertThat(context).isPresent();
        assertThat(context.get().cohortId()).isEqualTo(roCohort);
        assertThat(context.get().archived()).isFalse();
        assertThat(context.get().readOnly()).isTrue();
    }

    @Test
    @DisplayName("lockForum returns context reflecting archived forum")
    void lockForum_archivedForum() {
        final UUID archForum = UUID.randomUUID();
        jdbc.update("INSERT INTO forums (id, cohort_id, title, description, display_order, is_official, is_archived, created_by_user_id) "
                + "VALUES (?, ?, 'Archived Forum', 'Desc', 1, true, true, ?)", archForum, cohortId, authorId);

        final Optional<ForumPostingContext> context = repository.lockForum(archForum);
        assertThat(context).isPresent();
        assertThat(context.get().archived()).isTrue();
        assertThat(context.get().readOnly()).isFalse();
    }

    @Test
    @DisplayName("insert and created successfully insert question and read back with tags")
    void insertAndCreated_successWithTags() {
        final UUID postId = UUID.randomUUID();
        repository.insert(new PostInsertCommand(postId, forumId, cohortId, authorId, "QUESTION", null,
                "¿Cómo funciona PostgreSQL?", "Explicación detallada", null));

        final UUID tag1 = UUID.randomUUID();
        final UUID tag2 = UUID.randomUUID();
        jdbc.update("INSERT INTO tags (id, cohort_id, name, normalized_name, usage_count, created_by_user_id) VALUES (?, ?, 'Postgres', 'postgres', 5, ?)",
                tag1, cohortId, authorId);
        jdbc.update("INSERT INTO tags (id, cohort_id, name, normalized_name, usage_count, created_by_user_id) VALUES (?, ?, 'Bases', 'bases', 10, ?)",
                tag2, cohortId, authorId);

        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, tag1);
        jdbc.update("INSERT INTO post_tags (post_id, tag_id) VALUES (?, ?)", postId, tag2);

        final QuestionResponse response = repository.created(postId);

        assertThat(response.id()).isEqualTo(postId);
        assertThat(response.forumId()).isEqualTo(forumId);
        assertThat(response.cohortId()).isEqualTo(cohortId);
        assertThat(response.authorUserId()).isEqualTo(authorId);
        assertThat(response.postType()).isEqualTo("QUESTION");
        assertThat(response.title()).isEqualTo("¿Cómo funciona PostgreSQL?");
        assertThat(response.contentMarkdown()).isEqualTo("Explicación detallada");
        assertThat(response.status()).isEqualTo("OPEN");
        assertThat(response.score()).isZero();
        assertThat(response.answersCount()).isZero();
        assertThat(response.createdAt()).isNotNull();

        assertThat(response.tags()).hasSize(2);
        // Ordered by normalized_name: bases, then postgres
        assertThat(response.tags().get(0).normalizedName()).isEqualTo("bases");
        assertThat(response.tags().get(0).usageCount()).isEqualTo(10);
        assertThat(response.tags().get(1).normalizedName()).isEqualTo("postgres");
        assertThat(response.tags().get(1).usageCount()).isEqualTo(5);
    }

    @Test
    @DisplayName("insert enforces foreign key constraint on forum_id")
    void insert_nonExistentForum_fails() {
        final UUID postId = UUID.randomUUID();
        assertThatThrownBy(() -> repository.insert(new PostInsertCommand(postId, UUID.randomUUID(), cohortId, authorId,
                "QUESTION", null, "Title", "Body", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("created throws EmptyResultDataAccessException when post does not exist")
    void created_nonExistentPost_throwsException() {
        assertThatThrownBy(() -> repository.created(UUID.randomUUID()))
                .isInstanceOf(EmptyResultDataAccessException.class);
    }
}
