package ar.edu.utn.frc.tup.p4.community.moderation.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Two simultaneous reports of the same content by the same user must leave exactly one PENDING
 * report; the loser gets the same 409 the sequential duplicate gets (issue #264).
 */
class ConcurrentReportIT extends AbstractIntegrationTest {

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortId;
    private UUID reporterId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        reporterId = UUID.randomUUID();
        postId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID authorId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, authorId, "Cohort", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', ?, ?, 'OPEN')",
                postId, cohortId, forumId, authorId, "Pregunta", "Contenido");
    }

    private int report() throws Exception {
        return mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(reporterId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"POST\",\"target_id\":\"" + postId + "\",\"reason\":\"SPAM\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("Dos reportes simultaneos del mismo contenido dejan un solo PENDING y el otro recibe 409")
    void simultaneousDuplicateReportsLeaveOnePending() throws Exception {
        final int threads = 2;
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                final Callable<Integer> call = () -> {
                    startLatch.await();
                    return report();
                };
                futures.add(executor.submit(call));
            }
            startLatch.countDown();

            final List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            startLatch.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM content_reports WHERE status = 'PENDING'", Integer.class)).isEqualTo(1);
    }
}
