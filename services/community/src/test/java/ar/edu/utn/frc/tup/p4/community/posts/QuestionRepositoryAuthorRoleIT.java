package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostInsertCommand;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.QuestionRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

/** The role the author held is written with the post (issue 257), against the real schema. */
class QuestionRepositoryAuthorRoleIT extends AbstractIntegrationTest {

    @Autowired
    private QuestionRepository repository;

    private UUID cohortId;
    private UUID forumId;

    @BeforeEach
    void seedForum() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Author role community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", UUID.randomUUID());
    }

    @ParameterizedTest
    @EnumSource(CommunityRole.class)
    void theInsertedRowStoresTheAuthorRole(final CommunityRole role) {
        final UUID postId = UUID.randomUUID();

        repository.insert(command(postId, role));

        assertThat(storedRole(postId)).isEqualTo(role.name());
    }

    @Test
    void aNullRoleIsStoredAsNull() {
        final UUID postId = UUID.randomUUID();

        repository.insert(command(postId, null));

        assertThat(storedRole(postId)).isNull();
    }

    private PostInsertCommand command(final UUID postId, final CommunityRole role) {
        return new PostInsertCommand(postId, forumId, cohortId, UUID.randomUUID(), "QUESTION", null,
                "Title", "Body", role == null ? null : role.name());
    }

    private String storedRole(final UUID postId) {
        return jdbc.queryForObject("SELECT author_role FROM posts WHERE id = ?", String.class, postId);
    }
}
