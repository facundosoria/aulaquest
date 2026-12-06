package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Foto corta de las matrículas de una cohorte: comparte una sola lectura entre
 * pedidos simultáneos, no repite el pull mientras está vigente y nunca guarda
 * una falla ni cruza organizaciones.
 */
class CohortEnrollmentSnapshotsTest {

    /** Vigencia de la foto en los escenarios. */
    private static final Duration TTL = Duration.ofSeconds(30);

    /** Espera máxima de los escenarios concurrentes, en segundos. */
    private static final long WAIT_SECONDS = 5;

    /** Cohorte del escenario. */
    private final UUID cohort = UUID.randomUUID();

    /** Alumno que reporta Courses. */
    private final UUID student = UUID.randomUUID();

    /** Reloj manual de la caché, en nanosegundos. */
    private final AtomicLong nanos = new AtomicLong();

    /** Foto bajo prueba. */
    private final CohortEnrollmentSnapshots snapshots = new CohortEnrollmentSnapshots(TTL, (Ticker) nanos::get);

    /** Lecturas hechas a Courses. */
    private final AtomicInteger reads = new AtomicInteger();

    private Supplier<Set<UUID>> countingReader() {
        return () -> {
            reads.incrementAndGet();
            return Set.of(student);
        };
    }

    @Test
    @DisplayName("devuelve lo que leyó de Courses")
    void returnsTheReadStudents() {
        assertThat(snapshots.load(cohort, countingReader())).containsExactly(student);
    }

    @Test
    @DisplayName("mientras la foto está vigente no vuelve a leer Courses")
    void reusesTheSnapshotWithinItsTtl() {
        snapshots.load(cohort, countingReader());
        nanos.addAndGet(TTL.minusSeconds(1).toNanos());

        assertThat(snapshots.load(cohort, countingReader())).containsExactly(student);

        assertThat(reads).hasValue(1);
    }

    @Test
    @DisplayName("una foto sin alumnos también evita repetir el pull")
    void reusesAnEmptySnapshot() {
        Supplier<Set<UUID>> emptyReader = () -> {
            reads.incrementAndGet();
            return Set.of();
        };

        snapshots.load(cohort, emptyReader);
        snapshots.load(cohort, emptyReader);

        assertThat(reads).hasValue(1);
    }

    @Test
    @DisplayName("al vencer la foto vuelve a leer Courses")
    void readsAgainAfterTheTtl() {
        snapshots.load(cohort, countingReader());
        nanos.addAndGet(TTL.plusSeconds(1).toNanos());

        snapshots.load(cohort, countingReader());

        assertThat(reads).hasValue(2);
    }

    @Test
    @DisplayName("una falla no se guarda: el siguiente pedido vuelve a leer")
    void failuresAreNotCached() {
        Supplier<Set<UUID>> failing = () -> {
            throw new ParticipantsUnavailableException(new IllegalStateException("caída"));
        };

        assertThatThrownBy(() -> snapshots.load(cohort, failing))
                .isInstanceOf(ParticipantsUnavailableException.class);

        assertThat(snapshots.load(cohort, countingReader())).containsExactly(student);
    }

    @Test
    @DisplayName("cohortes distintas no comparten la foto")
    void cohortsDoNotShareSnapshots() {
        snapshots.load(cohort, countingReader());
        snapshots.load(UUID.randomUUID(), countingReader());

        assertThat(reads).hasValue(2);
    }

    @Test
    @DisplayName("organizaciones distintas no comparten la foto")
    void organizationsDoNotShareSnapshots() {
        OrganizationContext.withOrganization(UUID.randomUUID(), () -> snapshots.load(cohort, countingReader()));
        OrganizationContext.withOrganization(UUID.randomUUID(), () -> snapshots.load(cohort, countingReader()));

        assertThat(reads).hasValue(2);
    }

    @Test
    @DisplayName("dos pedidos simultáneos hacen una sola lectura")
    void concurrentRequestsShareOneRead() throws Exception {
        CountDownLatch readStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Set<UUID>> leader = CompletableFuture.supplyAsync(() -> snapshots.load(cohort, () -> {
            reads.incrementAndGet();
            readStarted.countDown();
            await(release);
            return Set.of(student);
        }));
        assertThat(readStarted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Set<UUID>> follower = CompletableFuture.supplyAsync(
                () -> snapshots.load(cohort, countingReader()));
        release.countDown();

        assertThat(leader.get(WAIT_SECONDS, TimeUnit.SECONDS)).containsExactly(student);
        assertThat(follower.get(WAIT_SECONDS, TimeUnit.SECONDS)).containsExactly(student);
        assertThat(reads).hasValue(1);
    }

    @Test
    @DisplayName("quien espera una lectura que falla recibe la misma indisponibilidad")
    void followersReceiveTheReadFailure() throws Exception {
        CountDownLatch readStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Set<UUID>> leader = CompletableFuture.supplyAsync(() -> snapshots.load(cohort, () -> {
            readStarted.countDown();
            await(release);
            throw new ParticipantsUnavailableException(new IllegalStateException("caída"));
        }));
        assertThat(readStarted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Set<UUID>> follower = new CompletableFuture<>();
        Thread waiting = new Thread(() -> {
            try {
                follower.complete(snapshots.load(cohort, countingReader()));
            } catch (RuntimeException e) {
                follower.completeExceptionally(e);
            }
        });
        waiting.start();
        awaitBlocked(waiting);
        release.countDown();

        assertThatThrownBy(() -> leader.get(WAIT_SECONDS, TimeUnit.SECONDS))
                .hasCauseInstanceOf(ParticipantsUnavailableException.class);
        assertThatThrownBy(() -> follower.get(WAIT_SECONDS, TimeUnit.SECONDS))
                .hasCauseInstanceOf(ParticipantsUnavailableException.class);
        assertThat(reads).hasValue(0);
    }

    private static void awaitBlocked(Thread thread) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (thread.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertThat(thread.getState()).isEqualTo(Thread.State.WAITING);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
