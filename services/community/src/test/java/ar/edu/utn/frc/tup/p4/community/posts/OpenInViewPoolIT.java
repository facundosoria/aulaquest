package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * With open-in-view on, the first JPA access keeps its connection until the request
 * ends; a JDBC read outside a transaction then needs a second one. More parallel
 * requests than pooled connections must still all succeed.
 */
@TestPropertySource(properties = {
    "spring.jpa.open-in-view=true",
    "spring.datasource.hikari.maximum-pool-size=2",
    "spring.datasource.hikari.minimum-idle=2",
    "spring.datasource.hikari.connection-timeout=2000"
})
class OpenInViewPoolIT extends AbstractIntegrationTest {

    private static final int REQUESTS = 6;

    private final UUID userId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void seedCommunity() {
        cohortId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Pool test community", TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    void parallelStudentFeedRequestsDoNotExhaustThePool() throws Exception {
        assertThat(parallelGets("posts", "STUDENT")).containsOnly(200);
    }

    @Test
    void parallelStudentTagRequestsDoNotExhaustThePool() throws Exception {
        assertThat(parallelGets("tags", "STUDENT")).containsOnly(200);
    }

    @Test
    void parallelProfessorTagRequestsDoNotExhaustThePool() throws Exception {
        assertThat(parallelGets("tags", "PROFESSOR")).containsOnly(200);
    }

    @Test
    void parallelProfessorFeedRequestsDoNotExhaustThePool() throws Exception {
        assertThat(parallelGets("posts", "PROFESSOR")).containsOnly(200);
    }

    // Exceptions escaping MockMvc count as 500: they are what a client would see.
    private List<Integer> parallelGets(final String resource, final String membership) throws Exception {
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of(membership));
        final ExecutorService executor = Executors.newFixedThreadPool(REQUESTS);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(REQUESTS);
        final List<Integer> statuses = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < REQUESTS; i++) {
            executor.submit(() -> {
                try {
                    start.await();
                    statuses.add(mvc.perform(get("/api/community/cohorts/{id}/" + resource, cohortId)
                                    .with(IdentityRequests.asUser(userId, "STUDENT")))
                            .andReturn().getResponse().getStatus());
                } catch (Exception error) {
                    statuses.add(500);
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        final boolean finished = done.await(30, TimeUnit.SECONDS);
        executor.shutdownNow();
        assertThat(finished).as("all requests finished").isTrue();
        assertThat(statuses).hasSize(REQUESTS);
        return statuses;
    }
}
