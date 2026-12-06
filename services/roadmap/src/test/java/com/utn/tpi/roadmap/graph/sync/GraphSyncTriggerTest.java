package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.support.FixedRoadmapOrganizations;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks.PendingMark;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Disparo de la copia a Neo4j (T-18.3): copia y borra la marca, y si la copia
 * falla deja la marca con un intento más. Con el circuito abierto no toca Neo4j.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GraphSyncTrigger")
class GraphSyncTriggerTest {

    @Mock
    private RoadmapProjector projector;

    @Mock
    private GraphSyncMarks marks;

    @Mock
    private GraphAvailability availability;

    private final UUID roadmapId = UUID.randomUUID();

    private final PendingMark mark = new PendingMark(roadmapId, Instant.now(), 0, 1);

    private GraphSyncTrigger trigger() {
        lenient().when(availability.isAvailable()).thenReturn(true);
        lenient().when(availability.allowRequest()).thenReturn(true);
        return new GraphSyncTrigger(projector, marks, new GraphSyncProperties(20, 100), new SyncTaskExecutor(),
                new FixedRoadmapOrganizations(), availability);
    }

    @Nested
    @DisplayName("copia de un roadmap marcado")
    class Sync {

        @Test
        void copiesAndClearsTheMarkAfterTheCommit() {
            when(marks.of(roadmapId)).thenReturn(Optional.of(mark));
            when(marks.clear(mark)).thenReturn(true);

            trigger().onStructureChanged(new GraphStructureChanged(Set.of(roadmapId)));

            verify(projector).project(roadmapId);
            verify(marks).clear(mark);
        }

        @Test
        void doesNothingWhenTheRoadmapHasNoMarkLeft() {
            when(marks.of(roadmapId)).thenReturn(Optional.empty());

            assertThat(trigger().syncNow(roadmapId)).isFalse();

            verify(projector, never()).project(any());
        }

        @Test
        void keepsTheMarkWhenSomeoneMarkedAgainDuringTheCopy() {
            when(marks.of(roadmapId)).thenReturn(Optional.of(mark));
            when(marks.clear(mark)).thenReturn(false);

            assertThat(trigger().syncNow(roadmapId)).isFalse();

            verify(projector).project(roadmapId);
        }

        @Test
        void recordsTheFailureAndKeepsTheMarkWhenNeo4jIsDown() {
            when(marks.of(roadmapId)).thenReturn(Optional.of(mark));
            doThrow(new IllegalStateException("Neo4j no responde")).when(projector).project(roadmapId);

            assertThat(trigger().syncNow(roadmapId)).isFalse();

            verify(marks).recordFailure(roadmapId, "Neo4j no responde");
            verify(marks, never()).clear(any());
        }
    }

    @Nested
    @DisplayName("respaldo programado")
    class Retry {

        @Test
        void copiesEveryPendingMarkAndCountsTheOnesThatWorked() {
            UUID broken = UUID.randomUUID();
            PendingMark brokenMark = new PendingMark(broken, Instant.now(), 2, 1);
            when(marks.pending(anyInt())).thenReturn(List.of(brokenMark, mark));
            doThrow(new IllegalStateException("caído")).when(projector).project(broken);
            when(marks.clear(mark)).thenReturn(true);

            assertThat(trigger().retryPending()).isEqualTo(1);

            verify(marks).recordFailure(broken, "caído");
            verify(projector).project(roadmapId);
        }

        @Test
        void asksForAtMostTheConfiguredBatch() {
            when(marks.pending(20)).thenReturn(List.of());

            assertThat(trigger().retryPending()).isZero();

            verify(marks).pending(20);
        }

        @Test
        void retryCopiesEachMarkInTheOrganizationPersistedOnItsRoadmap() {
            when(marks.pending(20)).thenReturn(List.of(mark));
            when(projector.project(roadmapId)).thenAnswer(invocation -> {
                assertThat(OrganizationContext.requireCurrent()).isEqualTo(TestOrganization.ID);
                return true;
            });
            when(marks.clear(mark)).thenReturn(true);

            assertThat(trigger().retryPending()).isEqualTo(1);

            assertThat(OrganizationContext.current()).isEmpty();
        }

        @Test
        void aMarkWhoseRoadmapHasNoOrganizationIsRecordedAsAFailureAndNeverCopied() {
            when(marks.pending(20)).thenReturn(List.of(mark));
            lenient().when(availability.isAvailable()).thenReturn(true);
            lenient().when(availability.allowRequest()).thenReturn(true);
            GraphSyncTrigger withoutOrganization = new GraphSyncTrigger(projector, marks,
                    new GraphSyncProperties(20, 100), new SyncTaskExecutor(),
                    new FixedRoadmapOrganizations(Optional.empty()), availability);

            assertThat(withoutOrganization.retryPending()).isZero();

            verify(marks).recordFailure(eq(roadmapId), any());
            verify(projector, never()).project(any());
            verify(marks, never()).clear(any());
        }

        @Test
        void immediateExecutorCopiesInTheOrganizationPersistedOnTheRoadmap() {
            when(marks.of(roadmapId)).thenReturn(Optional.of(mark));
            when(projector.project(roadmapId)).thenAnswer(invocation -> {
                assertThat(OrganizationContext.requireCurrent()).isEqualTo(TestOrganization.ID);
                return true;
            });

            trigger().onStructureChanged(new GraphStructureChanged(Set.of(roadmapId)));

            verify(projector).project(roadmapId);
            assertThat(OrganizationContext.current()).isEmpty();
        }
    }

    @Nested
    @DisplayName("copia directa de la reconstrucción (T-18.2)")
    class DirectCopy {

        @Test
        void copiesWithoutTouchingTheMarks() {
            when(projector.project(roadmapId)).thenReturn(true);

            assertThat(trigger().projectNow(roadmapId)).isTrue();

            verifyNoInteractions(marks);
        }

        @Test
        void tellsARoadmapThatIsNotInPostgres() {
            when(projector.project(roadmapId)).thenReturn(false);

            assertThat(trigger().projectNow(roadmapId)).isFalse();
        }

        // Dos hilos piden copiar a la vez: uno por el respaldo de una marca y
        // otro por la reconstrucción. Nunca hay dos copias en curso.
        @Test
        void neverRunsAtTheSameTimeAsAPendingCopy() throws Exception {
            AtomicInteger running = new AtomicInteger();
            AtomicInteger maxRunning = new AtomicInteger();
            when(marks.of(roadmapId)).thenReturn(Optional.of(mark));
            when(projector.project(roadmapId)).thenAnswer(invocation -> {
                maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
                Thread.sleep(50);
                running.decrementAndGet();
                return true;
            });
            GraphSyncTrigger trigger = trigger();
            ExecutorService threads = Executors.newFixedThreadPool(2);
            try {
                Future<?> retry = threads.submit(() -> trigger.syncNow(roadmapId));
                Future<?> rebuild = threads.submit(() -> trigger.projectNow(roadmapId));
                retry.get(5, TimeUnit.SECONDS);
                rebuild.get(5, TimeUnit.SECONDS);
            } finally {
                threads.shutdownNow();
            }

            assertThat(maxRunning.get()).isEqualTo(1);
            verify(projector, times(2)).project(roadmapId);
        }

        @Test
        void aFullQueueDoesNotFailTheEditAndLeavesTheMarkForTheRetry() {
            lenient().when(availability.isAvailable()).thenReturn(true);
            TaskExecutor fullQueue = task -> {
                throw new TaskRejectedException("cola llena");
            };
            GraphSyncTrigger trigger = new GraphSyncTrigger(projector, marks, new GraphSyncProperties(20, 1),
                    fullQueue, new FixedRoadmapOrganizations(), availability);

            assertThatCode(() -> trigger.onStructureChanged(new GraphStructureChanged(Set.of(roadmapId))))
                    .doesNotThrowAnyException();

            verifyNoInteractions(projector, marks);
        }

        @Test
        void withTheCircuitOpenSkipsTheImmediateCopyAndTheRetry() {
            when(availability.isAvailable()).thenReturn(false);
            GraphSyncTrigger open = new GraphSyncTrigger(projector, marks, new GraphSyncProperties(20, 100),
                    new SyncTaskExecutor(), new FixedRoadmapOrganizations(), availability);

            open.onStructureChanged(new GraphStructureChanged(Set.of(roadmapId)));

            assertThat(open.retryPending()).isZero();
            verifyNoInteractions(projector, marks);
        }

        @Test
        void projectNowFailsFastWhenTheCircuitIsOpen() {
            when(availability.allowRequest()).thenReturn(false);
            GraphSyncTrigger open = new GraphSyncTrigger(projector, marks, new GraphSyncProperties(20, 100),
                    new SyncTaskExecutor(), new FixedRoadmapOrganizations(), availability);

            assertThatThrownBy(() -> open.projectNow(roadmapId))
                    .isInstanceOf(ApiException.class)
                    .satisfies(error -> assertThat(((ApiException) error).getMessageKey())
                            .isEqualTo("graph.unavailable"));
        }
    }
}
