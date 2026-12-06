package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Parallel challenge creations with and without an Idempotency-Key (sheet row 79). */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false",
        "app.practical-challenge.reconciliation.enabled=false",
        "app.theoretical-challenge.reconciliation.enabled=false",
        "app.marketplace.copy.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChallengeCreationIdempotencyConcurrencyIntegrationTest {
    private static final int CALLERS = 8;
    private static final long WAIT_SECONDS = 60;

    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(ChallengeCreationIdempotencyConcurrencyIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired ChallengeLifecycle lifecycle;
    @Autowired JdbcTemplate jdbc;
    /** The retries limit (PAR-13) is a platform parameter that lives in Courses. */
    @MockitoBean CourseParametersProvider parameters;

    private final CurrentUser author =
            new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE challenge_creation_idempotency, outbox_event, challenge_version, challenge CASCADE");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(3));
    }

    private static ChallengeCreateRequest request(String title) {
        return new ChallengeCreateRequest(title, "description", "THEORETICAL", "BASIC", 0, 60, null, null, null, null);
    }

    private long count(String table) {
        Long rows = jdbc.queryForObject("select count(*) from " + table, Long.class);
        return rows == null ? 0 : rows;
    }

    /** Result of one caller: the response, or the failure it got. */
    private record Outcome(ChallengeResponse response, Throwable failure) {
    }

    /**
     * Runs every task on its own thread, released at the same instant, and waits for all of them with a
     * bound so a deadlock fails the test instead of hanging it.
     */
    private List<Outcome> raceAll(List<Callable<ChallengeResponse>> tasks)
            throws InterruptedException, TimeoutException {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<ChallengeResponse>> futures = new ArrayList<>();
            for (Callable<ChallengeResponse> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("every caller is waiting").isTrue();
            go.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<ChallengeResponse> future : futures) {
                try {
                    outcomes.add(new Outcome(future.get(WAIT_SECONDS, TimeUnit.SECONDS), null));
                } catch (ExecutionException failed) {
                    outcomes.add(new Outcome(null, failed.getCause()));
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }
    }

    private List<Callable<ChallengeResponse>> callers(int count, String key, String title) {
        List<Callable<ChallengeResponse>> tasks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tasks.add(() -> lifecycle.create(request(title), author, key));
        }
        return tasks;
    }

    @Test
    void eightParallelCreationsWithTheSameKeyProduceOneChallenge() throws Exception {
        List<Outcome> outcomes = raceAll(callers(CALLERS, "same-key-for-all", "one title"));

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertThat(outcomes).extracting(outcome -> outcome.response().id())
                .containsOnly(outcomes.get(0).response().id());
        assertThat(count("challenge")).isEqualTo(1);
        assertThat(count("challenge_version")).isEqualTo(1);
        assertThat(count("challenge_creation_idempotency")).isEqualTo(1);
    }

    @Test
    void eightParallelCreationsWithDifferentKeysProduceEightChallenges() throws Exception {
        List<Callable<ChallengeResponse>> tasks = new ArrayList<>();
        for (int i = 0; i < CALLERS; i++) {
            String key = "distinct-key-" + i;
            tasks.add(() -> lifecycle.create(request("one title"), author, key));
        }

        List<Outcome> outcomes = raceAll(tasks);

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertThat(outcomes).extracting(outcome -> outcome.response().id()).doesNotHaveDuplicates();
        assertThat(count("challenge")).isEqualTo(CALLERS);
        assertThat(count("challenge_creation_idempotency")).isEqualTo(CALLERS);
    }

    @Test
    void sameKeyWithTwoDifferentBodiesRacingLeavesOneCreatorAndConsistentConflicts() throws Exception {
        List<Callable<ChallengeResponse>> tasks = new ArrayList<>();
        tasks.addAll(callers(CALLERS / 2, "contested-key-1", "first body"));
        tasks.addAll(callers(CALLERS / 2, "contested-key-1", "second body"));

        List<Outcome> outcomes = raceAll(tasks);

        List<Outcome> created = outcomes.stream().filter(outcome -> outcome.response() != null).toList();
        List<Outcome> rejected = outcomes.stream().filter(outcome -> outcome.failure() != null).toList();
        // Whichever body won, its callers all get the one challenge and the other body's callers all conflict.
        assertThat(created).hasSize(CALLERS / 2);
        assertThat(rejected).hasSize(CALLERS / 2);
        assertThat(created).extracting(outcome -> outcome.response().id())
                .containsOnly(created.get(0).response().id());
        assertThat(created).extracting(outcome -> outcome.response().title()).containsOnly(
                created.get(0).response().title());
        assertThat(rejected).extracting(Outcome::failure).allMatch(IdempotencyKeyConflictException.class::isInstance);
        assertThat(count("challenge")).isEqualTo(1);
        assertThat(count("challenge_creation_idempotency")).isEqualTo(1);
    }

    @Test
    void parallelCreationsWithoutKeyAreNotDeduplicated() throws Exception {
        List<Outcome> outcomes = raceAll(callers(4, null, "one title"));

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertThat(outcomes).extracting(outcome -> outcome.response().id()).doesNotHaveDuplicates();
        assertThat(count("challenge")).isEqualTo(4);
        assertThat(count("challenge_creation_idempotency")).isZero();
    }

    @Test
    void parallelCreationsWithSameKeyAcrossDifferentAuthorsProduceIndependentChallenges() throws Exception {
        int distinctAuthors = 4;
        List<Callable<ChallengeResponse>> tasks = new ArrayList<>();
        String sharedKey = "shared-author-key";
        for (int i = 0; i < distinctAuthors; i++) {
            CurrentUser distinctAuthor =
                    new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
            tasks.add(() -> lifecycle.create(request("author title"), distinctAuthor, sharedKey));
        }

        List<Outcome> outcomes = raceAll(tasks);

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertThat(outcomes).extracting(outcome -> outcome.response().id()).doesNotHaveDuplicates();
        assertThat(count("challenge")).isEqualTo(distinctAuthors);
        assertThat(count("challenge_creation_idempotency")).isEqualTo(distinctAuthors);
    }

    @Test
    void parallelCreationsWithSameKeyAcrossDifferentOrganizationsProduceIndependentChallenges() throws Exception {
        int distinctOrgs = 4;
        List<Callable<ChallengeResponse>> tasks = new ArrayList<>();
        String sharedKey = "shared-org-key";
        for (int i = 0; i < distinctOrgs; i++) {
            CurrentUser distinctOrgAuthor =
                    new CurrentUser(UUID.randomUUID(), false, UUID.randomUUID());
            tasks.add(() -> lifecycle.create(request("org title"), distinctOrgAuthor, sharedKey));
        }

        List<Outcome> outcomes = raceAll(tasks);

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertThat(outcomes).extracting(outcome -> outcome.response().id()).doesNotHaveDuplicates();
        assertThat(count("challenge")).isEqualTo(distinctOrgs);
        assertThat(count("challenge_creation_idempotency")).isEqualTo(distinctOrgs);
    }
}
