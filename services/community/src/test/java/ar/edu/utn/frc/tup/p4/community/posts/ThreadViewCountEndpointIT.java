package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Thread views count once per reader and window, never for the author (issue 118).
 */
class ThreadViewCountEndpointIT extends AbstractIntegrationTest {

    private static final String THREAD = "/api/community/posts/{postId}";

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID authorId;

    private UUID postId;

    @BeforeEach
    void setUp() {
        final UUID cohortId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        postId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorId);
        final PostEntity post = PostTestFactory.createWithForum(postId, cohortId, forumId, authorId,
                "QUESTION", null, "Como se cuentan las vistas", "Detalle de la consulta", false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);
    }

    @Test
    @DisplayName("Dos lecturas seguidas del mismo alumno suman una sola vista")
    void repeatedReadsOfTheSameStudentCountOnce() throws Exception {
        final UUID reader = UUID.randomUUID();

        read(reader);
        read(reader);

        assertThat(views()).isEqualTo(1);
    }

    @Test
    @DisplayName("Las lecturas del autor no suman vistas")
    void readsOfTheAuthorDoNotCount() throws Exception {
        read(authorId);
        read(authorId);

        assertThat(views()).isZero();
    }

    @Test
    @DisplayName("Una lectura que no cuenta la vista no espera el lock de la fila del post")
    void anUncountedReadDoesNotWaitForTheRowLock() throws Exception {
        final UUID reader = UUID.randomUUID();
        read(reader);

        try (Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement("SELECT id FROM posts WHERE id = ? FOR UPDATE")) {
                lock.setObject(1, postId);
                lock.executeQuery();
            }
            final CompletableFuture<Void> reading = CompletableFuture.runAsync(() -> {
                try {
                    read(reader);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            try {
                reading.get(5, TimeUnit.SECONDS);
            } finally {
                holder.rollback();
            }
        }
        assertThat(views()).isEqualTo(1);
    }

    private void read(final UUID userId) throws Exception {
        mvc.perform(get(THREAD, postId).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk());
    }

    private int views() {
        return jdbc.queryForObject("SELECT views_count FROM posts WHERE id = ?", Integer.class, postId);
    }
}
