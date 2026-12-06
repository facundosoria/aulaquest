package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Las mismas carreras de {@link RecoveryRetryManualPublishConcurrencyTest} contra
 * PostgreSQL real, más la reserva condicional ({@code claimDue}) y el
 * {@code FOR UPDATE} del job con conexiones concurrentes, que es lo que ven dos
 * instancias del servicio. H2 acepta las mismas sentencias, pero su manejo de
 * locks no es el de Postgres. Sin Docker, se saltea.
 */
@DisplayName("Recuperación · reintento y publicación manual a la vez · PostgreSQL")
class RecoveryRetryManualPublishPostgresTest extends RecoveryRetryManualPublishConcurrencyTest {

    /** Misma imagen que el compose local. */
    private static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:16-alpine");

    private static final boolean DOCKER_AVAILABLE = DockerClientFactory.instance().isDockerAvailable();

    private static final GenericContainer<?> POSTGRES = new GenericContainer<>(POSTGRES_IMAGE)
            .withEnv("POSTGRES_DB", "roadmap")
            .withEnv("POSTGRES_USER", "roadmap")
            .withEnv("POSTGRES_PASSWORD", "roadmap")
            .withExposedPorts(5432);

    /** Instancias que compiten por el mismo job en cada ronda. */
    private static final int CONTENDERS = 4;

    /** Rondas de la reserva concurrente. */
    private static final int ROUNDS = 10;

    static {
        if (DOCKER_AVAILABLE) {
            POSTGRES.start();
        }
    }

    @Autowired
    private RecoveryGenerationJobRepository jobs;

    /** Apunta el contexto al contenedor: Flyway aplica el esquema real, V116 incluida. */
    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        if (DOCKER_AVAILABLE) {
            registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                    + POSTGRES.getMappedPort(5432) + "/roadmap");
            registry.add("spring.datasource.username", () -> "roadmap");
            registry.add("spring.datasource.password", () -> "roadmap");
        }
    }

    @BeforeEach
    void requireDocker() {
        assumeTrue(DOCKER_AVAILABLE, "Docker es necesario para la prueba contra PostgreSQL");
    }

    @Test
    @DisplayName("varias conexiones reservan el mismo job vencido a la vez: gana una sola")
    void onlyOneConnectionClaimsADueJob() throws Exception {
        UUID sectionId = section();
        ExecutorService pool = Executors.newFixedThreadPool(CONTENDERS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                UUID jobId = round == 0 ? duePublishingJob(sectionId) : makeDue(jobIdOf(sectionId));
                CyclicBarrier start = new CyclicBarrier(CONTENDERS);
                Instant now = Instant.now();
                List<Future<Integer>> claims = new ArrayList<>();
                List<UUID> leases = new ArrayList<>();
                for (int i = 0; i < CONTENDERS; i++) {
                    UUID leaseId = UUID.randomUUID();
                    leases.add(leaseId);
                    claims.add(pool.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return inTransaction(() -> jobs.claimDue(jobId, now, now.plusSeconds(120), leaseId));
                    }));
                }
                int winners = 0;
                UUID winner = null;
                for (int i = 0; i < CONTENDERS; i++) {
                    if (claims.get(i).get(10, TimeUnit.SECONDS) == 1) {
                        winners++;
                        winner = leases.get(i);
                    }
                }
                assertThat(winners).as("ronda %d", round).isEqualTo(1);
                assertThat(reload(jobId).getPublishLeaseId()).isEqualTo(winner);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("la reserva espera el FOR UPDATE del pedido manual y, si este tocó el job, no lo toma")
    void claimWaitsForTheRowLockAndSeesTheCommittedWrite() throws Exception {
        UUID sectionId = section();
        UUID jobId = duePublishingJob(sectionId);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> manual = pool.submit(() -> inTransaction(() -> {
                RecoveryGenerationJobEntity job = jobs.findByIdForUpdate(jobId).orElseThrow();
                // Como recordPublishFailure: anula la reserva y agenda el próximo intento.
                job.touch(Instant.now());
                job.setNextAttemptAt(Instant.now().plusSeconds(30));
                locked.countDown();
                await(commit);
                return null;
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

            Instant now = Instant.now();
            Future<Integer> claim = pool.submit(() -> inTransaction(
                    () -> jobs.claimDue(jobId, now, now.plusSeconds(120), UUID.randomUUID())));
            assertThatThrownBy(() -> claim.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);

            commit.countDown();
            manual.get(10, TimeUnit.SECONDS);
            assertThat(claim.get(10, TimeUnit.SECONDS)).isZero();
        } finally {
            pool.shutdownNow();
        }
        assertThat(reload(jobId).getPublishLeaseId()).isNull();
    }

    private UUID jobIdOf(UUID sectionId) {
        return inOrganization(() -> jobs.findBySectionIdOrderByCreatedAtDesc(sectionId).get(0).getId());
    }

    private UUID makeDue(UUID jobId) {
        return inTransaction(() -> {
            RecoveryGenerationJobEntity job = jobs.findByIdForUpdate(jobId).orElseThrow();
            job.setNextAttemptAt(Instant.now().minusSeconds(1));
            job.setPublishLeaseId(null);
            return jobId;
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("el test nunca soltó el lock");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
