package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorGrade;
import com.utn.tpi.roadmap.clients.motor.MotorGradesClient;
import com.utn.tpi.roadmap.clients.motor.MotorGradesUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RankingScoreSource;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.RankingMotorScores.ChallengeScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Lectura de la nota del Motor para el ranking por notas: alcance, cruce, flag y caché. */
@ExtendWith(MockitoExtension.class)
class RankingMotorScoresTest {

    private static final List<NodeType> TYPES = List.of(NodeType.THEORETICAL_CHALLENGE);

    private static final Duration TTL = Duration.ofSeconds(10);

    private final UUID cohort = UUID.randomUUID();
    private final UUID roadmap = UUID.randomUUID();
    private final UUID optional = UUID.randomUUID();
    private final UUID mandatory = UUID.randomUUID();
    private final UUID graded = UUID.randomUUID();
    private final UUID ungraded = UUID.randomUUID();
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);

    @Mock
    private ObjectProvider<MotorGradesClient> clients;

    @Mock
    private MotorGradesClient client;

    @Mock
    private XpScopeService xpScopes;

    @Mock
    private NodeRepository nodes;

    @Test
    @DisplayName("Por defecto (LOCAL) la nota del Motor no se usa")
    void localSourceIsNotEnabled() {
        assertThat(scores(RankingScoreSource.LOCAL, TTL).enabled()).isFalse();
        assertThat(scores(RankingScoreSource.MOTOR, TTL).enabled()).isTrue();
    }

    @Test
    @DisplayName("El alcance son los desafíos del ámbito, sin repetir, con los obligatorios marcados")
    void scopeHasTheChallengesOfTheScope() {
        XpScope scope = XpScope.ofCourse(cohort);
        when(xpScopes.roadmapIdsOf(scope)).thenReturn(List.of(roadmap));
        when(nodes.findChallengeScope(List.of(roadmap), TYPES)).thenReturn(List.of(
                new Object[] {optional, false}, new Object[] {mandatory, true}, new Object[] {optional, false}));

        ChallengeScope challenges = scores(RankingScoreSource.MOTOR, TTL).challengeScopeOf(scope, TYPES);

        assertThat(challenges.challengeIds()).containsExactlyInAnyOrder(optional, mandatory);
        assertThat(challenges.mandatoryChallengeIds()).containsExactly(mandatory);
    }

    @Test
    @DisplayName("Pide las notas con ese alcance; un alumno sin nota que cuente queda sin entrada")
    void asksWithTheScopeAndKeepsOnlyCountedGrades() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList())).thenReturn(Map.of(
                graded, new MotorGrade(graded, new BigDecimal("87.50"), 0),
                ungraded, new MotorGrade(ungraded, null, 1)));

        Map<UUID, Double> result = scores(RankingScoreSource.MOTOR, TTL).scoresOf(XpScope.ofCourse(cohort), scope());

        assertThat(result).containsOnly(Map.entry(graded, 87.5));
        verify(client).gradesOf(cohort, List.of(mandatory), List.of(mandatory));
    }

    @Test
    @DisplayName("Un ámbito sin desafíos no llama al Motor")
    void emptyScopeDoesNotCall() {
        assertThat(scores(RankingScoreSource.MOTOR, TTL)
                .scoresOf(XpScope.ofCourse(cohort), new ChallengeScope(Set.of(), Set.of()))).isEmpty();
        verify(clients, never()).getIfAvailable();
    }

    @Test
    @DisplayName("Muchos alumnos abriendo el ranking en la ventana de la caché: una sola llamada al Motor")
    void manyRequestsInTheWindowCallOnce() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("70"), 0)));
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);

        for (int i = 0; i < 150; i++) {
            assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 70.0);
        }
        verify(client, times(1)).gradesOf(any(), anyList(), anyList());

        nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));
        scores.scoresOf(scope, scope());
        verify(client, times(2)).gradesOf(any(), anyList(), anyList());
    }

    @Test
    @DisplayName("Vencido el TTL se sirve la nota anterior mientras se recarga: ningún pedido espera al Motor")
    void expiredEntryIsServedWhileItReloads() throws InterruptedException {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch reloaded = new java.util.concurrent.CountDownLatch(1);
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("70"), 0)))
                .thenAnswer(invocation -> {
                    // Un Motor lento: la recarga queda frenada hasta que el test la libera.
                    release.await(5, TimeUnit.SECONDS);
                    return Map.of(graded, new MotorGrade(graded, new BigDecimal("80"), 0));
                });
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            RankingMotorScores scores = new RankingMotorScores(new RankingScoreProperties(RankingScoreSource.MOTOR,
                    new RankingScoreProperties.MotorScoresCache(TTL, Duration.ofSeconds(60), 50)), clients,
                    xpScopes, nodes, nanos::get, task -> pool.execute(() -> {
                        task.run();
                        reloaded.countDown();
                    }));
            XpScope scope = XpScope.ofCourse(cohort);
            scores.scoresOf(scope, scope());
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));

            // Con la recarga todavía frenada, el pedido recibe la nota anterior sin esperar.
            assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 70.0);

            release.countDown();
            assertThat(reloaded.await(5, TimeUnit.SECONDS)).isTrue();
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                    .untilAsserted(() -> assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 80.0));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Pasada la edad máxima no se sirve lo anterior: el pedido espera la nota nueva")
    void entryOlderThanMaxStaleIsNotServed() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("70"), 0)))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("80"), 0)));
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);
        scores.scoresOf(scope, scope());

        nanos.addAndGet(TimeUnit.SECONDS.toNanos(61));

        assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 80.0);
    }

    @Test
    @DisplayName("La recarga pide el token con la organización de la entrada, aunque corra en otro hilo")
    void reloadKeepsTheOrganizationOfTheEntry() throws InterruptedException {
        UUID organization = UUID.randomUUID();
        List<UUID> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch reloaded = new java.util.concurrent.CountDownLatch(2);
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList())).thenAnswer(invocation -> {
            seen.add(OrganizationContext.current().orElse(null));
            reloaded.countDown();
            return Map.of();
        });
        // La recarga corre en un hilo del pool, que no hereda la organización del que la dispara.
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            RankingMotorScores scores = new RankingMotorScores(new RankingScoreProperties(RankingScoreSource.MOTOR,
                    new RankingScoreProperties.MotorScoresCache(TTL, Duration.ofSeconds(60), 50)), clients,
                    xpScopes, nodes, nanos::get, pool);
            XpScope scope = XpScope.ofCourse(cohort);
            OrganizationContext.withOrganization(organization, () -> scores.scoresOf(scope, scope()));
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));

            OrganizationContext.withOrganization(organization, () -> scores.scoresOf(scope, scope()));

            assertThat(reloaded.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(seen).containsExactly(organization, organization);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Una recarga que falla no pisa las notas buenas: se siguen sirviendo")
    void failedReloadKeepsPreviousGrades() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("70"), 0)))
                .thenThrow(new MotorGradesUnavailableException("caído"));
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);
        scores.scoresOf(scope, scope());

        nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));

        // La recarga falla y se conserva la nota; tampoco se reintenta en cada pedido.
        assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 70.0);
        assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 70.0);
        verify(client, times(2)).gradesOf(any(), anyList(), anyList());
    }

    @Test
    @DisplayName("Las notas conservadas vencen a max-stale contado desde que se leyeron, no desde la última recarga")
    void keptGradesExpireAtMaxStaleFromTheirFirstRead() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of(graded, new MotorGrade(graded, new BigDecimal("70"), 0)))
                .thenThrow(new MotorGradesUnavailableException("caído"));
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);
        scores.scoresOf(scope, scope());

        for (int second = 11; second <= 55; second += 11) {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));
            assertThat(scores.scoresOf(scope, scope())).containsEntry(graded, 70.0);
        }
        nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));

        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> scores.scoresOf(scope, scope()));
    }

    @Test
    @DisplayName("Por defecto la recarga corre en hilos virtuales propios, no en el pool común de la JVM")
    void refreshRunsOnItsOwnVirtualThreads() throws InterruptedException {
        java.util.concurrent.atomic.AtomicReference<Thread> refreshThread =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.CountDownLatch reloaded = new java.util.concurrent.CountDownLatch(1);
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList()))
                .thenReturn(Map.of())
                .thenAnswer(invocation -> {
                    refreshThread.set(Thread.currentThread());
                    reloaded.countDown();
                    return Map.of();
                });
        RankingMotorScores scores = new RankingMotorScores(new RankingScoreProperties(RankingScoreSource.MOTOR,
                new RankingScoreProperties.MotorScoresCache(TTL, Duration.ofSeconds(60), 50)), clients, xpScopes,
                nodes, nanos::get, null);
        try {
            XpScope scope = XpScope.ofCourse(cohort);
            scores.scoresOf(scope, scope());
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(11));

            scores.scoresOf(scope, scope());

            assertThat(reloaded.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(refreshThread.get().isVirtual()).isTrue();
            assertThat(refreshThread.get().getName()).startsWith(RankingMotorScores.REFRESH_THREAD_PREFIX);
        } finally {
            scores.close();
        }
    }

    @Test
    @DisplayName("Una edad máxima menor que el TTL frena el arranque")
    void maxStaleBelowTtlIsRejected() {
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() ->
                new RankingScoreProperties.MotorScoresCache(Duration.ofSeconds(10), Duration.ofSeconds(5), 50));
    }

    @Test
    @DisplayName("Otro alcance u otra organización no comparten la entrada de la caché")
    void cacheKeyIncludesScopeAndOrganization() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList())).thenReturn(Map.of());
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);

        OrganizationContext.withOrganization(UUID.randomUUID(), () -> scores.scoresOf(scope, scope()));
        OrganizationContext.withOrganization(UUID.randomUUID(), () -> scores.scoresOf(scope, scope()));
        scores.scoresOf(scope, new ChallengeScope(Set.of(optional, mandatory), Set.of(mandatory)));

        verify(client, times(3)).gradesOf(any(), anyList(), anyList());
    }

    @Test
    @DisplayName("Una falla también queda en la ventana: un Motor caído no recibe una llamada por pedido")
    void failureIsCachedForTheWindow() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList())).thenThrow(new MotorGradesUnavailableException("caído"));
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, TTL);
        XpScope scope = XpScope.ofCourse(cohort);

        for (int i = 0; i < 3; i++) {
            assertThatExceptionOfType(MotorGradesUnavailableException.class)
                    .isThrownBy(() -> scores.scoresOf(scope, scope()));
        }
        verify(client, times(1)).gradesOf(any(), anyList(), anyList());
    }

    @Test
    @DisplayName("Con TTL cero no hay caché: cada pedido llama")
    void zeroTtlDisablesTheCache() {
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.gradesOf(any(), anyList(), anyList())).thenReturn(Map.of());
        RankingMotorScores scores = scores(RankingScoreSource.MOTOR, Duration.ZERO);

        scores.scoresOf(XpScope.ofCourse(cohort), scope());
        scores.scoresOf(XpScope.ofCourse(cohort), scope());

        verify(client, times(2)).gradesOf(any(), anyList(), anyList());
    }

    @Test
    @DisplayName("Sin cliente HTTP del Motor es indisponibilidad, no 'sin notas'")
    void missingClientIsUnavailability() {
        lenient().when(clients.getIfAvailable()).thenReturn(null);

        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> scores(RankingScoreSource.MOTOR, TTL).scoresOf(XpScope.ofCourse(cohort), scope()));
    }

    private ChallengeScope scope() {
        return new ChallengeScope(Set.of(mandatory), Set.of(mandatory));
    }

    private RankingMotorScores scores(RankingScoreSource source, Duration ttl) {
        Duration maxStale = ttl.isZero() ? Duration.ZERO : Duration.ofSeconds(60);
        // Ejecutor en el mismo hilo: la recarga en segundo plano termina antes de volver.
        return new RankingMotorScores(new RankingScoreProperties(source,
                new RankingScoreProperties.MotorScoresCache(ttl, maxStale, 50)), clients, xpScopes, nodes,
                nanos::get, Runnable::run);
    }
}
