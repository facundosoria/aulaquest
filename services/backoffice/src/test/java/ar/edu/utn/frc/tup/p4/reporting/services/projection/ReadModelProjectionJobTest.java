package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReadModelProjectionJobTest {

    private static final CohortStudentId NEW_STUDENT = new CohortStudentId("c-1", "u-1");
    private static final CohortStudentId KNOWN_STUDENT = new CohortStudentId("c-1", "u-2");
    private static final ProjectionBatchResult FULL = new ProjectionBatchResult(10, Map.of(NEW_STUDENT, true), true);
    private static final ProjectionBatchResult LAST = new ProjectionBatchResult(4, Map.of(KNOWN_STUDENT, false), false);
    private static final ProjectionBatchResult NOTHING_PENDING = new ProjectionBatchResult(0, Map.of(), false);
    private static final RuntimeException DB_DOWN = new IllegalStateException("db down");

    @Mock
    private ReadModelProjector readModelProjector;

    private ReadModelProjectionProperties properties;

    private ReadModelProjectionJob job;

    // Ordered on purpose: a Map.of iteration order changes between JVM runs.
    private static Map<CohortStudentId, Boolean> bothStudents() {
        Map<CohortStudentId, Boolean> students = new LinkedHashMap<>();
        students.put(KNOWN_STUDENT, false);
        students.put(NEW_STUDENT, true);
        return students;
    }

    @BeforeEach
    void setUp() {
        properties = new ReadModelProjectionProperties();
        properties.setBatchSize(10);
        properties.setMaxBatchesPerRun(3);
        properties.setMaxConsecutiveFailures(3);
        job = new ReadModelProjectionJob(readModelProjector, properties);
    }

    @Test
    @DisplayName("Disabled projection does not touch the read model")
    void run_disabled_doesNothing() {
        // GIVEN
        properties.setEnabled(false);

        // WHEN
        job.run();
        job.refreshRisk();

        // THEN
        verifyNoInteractions(readModelProjector);
    }

    @Test
    @DisplayName("It keeps projecting while batches come full and stops at the first partial one")
    void run_fullThenPartialBatch_stopsAfterPartial() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), eq(10))).thenReturn(FULL, LAST);

        // WHEN
        job.run();

        // THEN
        verify(readModelProjector, times(2)).projectChallengeBatch(any(), eq(10));
        verify(readModelProjector, never()).projectRosterBatch(any(), anyInt());
    }

    @Test
    @DisplayName("Once caught up, each changed student's risk is recomputed once, keeping the first-evaluation flag")
    void run_caughtUp_recomputesChangedStudentsOnce() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(FULL, LAST);

        // WHEN
        job.run();

        // THEN
        verify(readModelProjector).recomputeStudentRisk(eq(NEW_STUDENT), eq(true), any());
        verify(readModelProjector).recomputeStudentRisk(eq(KNOWN_STUDENT), eq(false), any());
    }

    @Test
    @DisplayName("While catching up no risk is recomputed: a slice of history would raise false alerts")
    void run_backlogLongerThanLimit_defersRiskUntilCaughtUp() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(FULL, FULL, FULL, LAST);

        // WHEN: the first run hits the per-run limit, the second one drains the queue
        job.run();
        verify(readModelProjector, times(3)).projectChallengeBatch(any(), anyInt());
        verify(readModelProjector, never()).recomputeStudentRisk(any(), anyBoolean(), any());
        job.run();

        // THEN: the student created in the first run is still evaluated as new
        verify(readModelProjector).recomputeStudentRisk(eq(NEW_STUDENT), eq(true), any());
        verify(readModelProjector).recomputeStudentRisk(eq(KNOWN_STUDENT), eq(false), any());
    }

    @Test
    @DisplayName("With T02 enabled the roster is drained first, in its own transactions")
    void run_t02Enabled_drainsRosterThenChallenges() {
        // GIVEN
        properties.setT02RosterEnabled(true);
        when(readModelProjector.projectRosterBatch(any(), anyInt())).thenReturn(ProjectionBatchResult.EMPTY);
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(ProjectionBatchResult.EMPTY);

        // WHEN
        job.run();

        // THEN
        InOrder order = inOrder(readModelProjector);
        order.verify(readModelProjector).projectRosterBatch(any(), eq(10));
        order.verify(readModelProjector).projectChallengeBatch(any(), eq(10));
    }

    @Test
    @DisplayName("A failing roster batch does not stop the challenges, but risk waits for both")
    void run_rosterFails_stillProjectsChallengesAndDefersRisk() {
        // GIVEN
        properties.setT02RosterEnabled(true);
        when(readModelProjector.projectRosterBatch(any(), anyInt())).thenThrow(DB_DOWN);
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(LAST);

        // WHEN
        job.run();

        // THEN
        verify(readModelProjector).projectChallengeBatch(any(), anyInt());
        verify(readModelProjector, never()).recomputeStudentRisk(any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("A failed batch is logged and retried on the next run, never propagated")
    void run_batchFails_doesNotPropagate() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenThrow(DB_DOWN);

        // WHEN / THEN
        assertDoesNotThrow(job::run);
        verify(readModelProjector, never()).skipNextEvent(any(), any());
    }

    @Test
    @DisplayName("An event that keeps failing is isolated one at a time and then skipped, so it never stalls")
    void run_eventKeepsFailing_isolatesThenSkipsIt() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenThrow(DB_DOWN);
        when(readModelProjector.skipNextEvent(eq(ReadModelProjectorImpl.PROJECTOR_NAME), any()))
                .thenReturn(Optional.of("evt-bad"));

        // WHEN: three failed full batches, then three failed single-event batches
        for (int run = 0; run < 6; run++) {
            job.run();
        }

        // THEN
        verify(readModelProjector, times(3)).projectChallengeBatch(any(), eq(10));
        verify(readModelProjector, times(3)).projectChallengeBatch(any(), eq(1));
        verify(readModelProjector).skipNextEvent(eq(ReadModelProjectorImpl.PROJECTOR_NAME), any());
    }

    @Test
    @DisplayName("A failure while skipping the bad event is logged and never propagated")
    void run_skipFails_doesNotPropagate() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenThrow(DB_DOWN);
        when(readModelProjector.skipNextEvent(any(), any())).thenThrow(DB_DOWN);

        // WHEN / THEN: three failing full batches start isolation, three failing single
        // batches then reach the skip, which fails too
        assertDoesNotThrow(() -> {
            for (int run = 0; run < 6; run++) {
                job.run();
            }
        });
        verify(readModelProjector).skipNextEvent(any(), any());
    }

    @Test
    @DisplayName("After skipping the failing event the projection goes back to full batches")
    void run_afterSkip_returnsToFullBatches() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt()))
                .thenThrow(DB_DOWN, DB_DOWN, DB_DOWN, DB_DOWN, DB_DOWN, DB_DOWN)
                .thenReturn(ProjectionBatchResult.EMPTY);
        when(readModelProjector.skipNextEvent(any(), any())).thenReturn(Optional.of("evt-bad"));

        // WHEN
        for (int run = 0; run < 7; run++) {
            job.run();
        }

        // THEN: the seventh run reads a full batch again
        verify(readModelProjector, times(4)).projectChallengeBatch(any(), eq(10));
    }

    @Test
    @DisplayName("A transient failure that recovers while isolating returns to full batches once caught up")
    void run_isolationDrainsWithoutFailures_returnsToFullBatches() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt()))
                .thenThrow(DB_DOWN, DB_DOWN, DB_DOWN)
                .thenReturn(ProjectionBatchResult.EMPTY);

        // WHEN
        for (int run = 0; run < 5; run++) {
            job.run();
        }

        // THEN: run 4 isolates and drains, run 5 is a full batch again
        verify(readModelProjector, times(1)).projectChallengeBatch(any(), eq(1));
        verify(readModelProjector, times(4)).projectChallengeBatch(any(), eq(10));
        verify(readModelProjector, never()).skipNextEvent(any(), any());
    }

    @Test
    @DisplayName("With a long backlog, isolation ends once a full batch passed one at a time, not when the queue drains")
    void run_transientFailureWithBacklog_returnsToFullBatchesAfterOneBatchOfEvents() {
        // GIVEN: three transient failures, then a backlog that never drains in this test
        properties.setBatchSize(2);
        ProjectionBatchResult oneEvent = new ProjectionBatchResult(1, Map.of(), true);
        ProjectionBatchResult fullBatch = new ProjectionBatchResult(2, Map.of(), true);
        when(readModelProjector.projectChallengeBatch(any(), eq(2)))
                .thenThrow(DB_DOWN, DB_DOWN, DB_DOWN)
                .thenReturn(fullBatch);
        when(readModelProjector.projectChallengeBatch(any(), eq(1))).thenReturn(oneEvent);

        // WHEN: three failing runs, then one run of three batches
        for (int run = 0; run < 4; run++) {
            job.run();
        }

        // THEN: two isolated events cover the failed batch, the third batch is full again
        verify(readModelProjector, times(2)).projectChallengeBatch(any(), eq(1));
        verify(readModelProjector, times(4)).projectChallengeBatch(any(), eq(2));
        verify(readModelProjector, never()).skipNextEvent(any(), any());
    }

    @Test
    @DisplayName("A student whose risk keeps failing is retried and then dropped, without blocking the others")
    void run_riskKeepsFailing_retriesThenDrops() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt()))
                .thenReturn(new ProjectionBatchResult(2, bothStudents(), false))
                .thenReturn(ProjectionBatchResult.EMPTY);
        // lenient: the stub targets one student on purpose, the others must pass through
        lenient().doThrow(DB_DOWN).when(readModelProjector).recomputeStudentRisk(eq(NEW_STUDENT), anyBoolean(), any());

        // WHEN
        for (int run = 0; run < 4; run++) {
            job.run();
        }

        // THEN
        verify(readModelProjector, times(3)).recomputeStudentRisk(eq(NEW_STUDENT), eq(true), any());
        verify(readModelProjector, times(1)).recomputeStudentRisk(eq(KNOWN_STUDENT), eq(false), any());
    }

    @Test
    @DisplayName("The periodic refresh recomputes the risk of every course, one failing course does not stop the rest")
    void refreshRisk_caughtUp_recomputesEveryCourse() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(NOTHING_PENDING);
        when(readModelProjector.coursesWithReadModel()).thenReturn(List.of("c-1", "c-2"));
        lenient().doThrow(DB_DOWN).when(readModelProjector).recomputeCourseRisk(eq("c-1"), any());

        // WHEN
        job.refreshRisk();

        // THEN
        verify(readModelProjector).recomputeCourseRisk(eq("c-1"), any());
        verify(readModelProjector).recomputeCourseRisk(eq("c-2"), any());
    }

    @Test
    @DisplayName("The periodic refresh waits while the read model is catching up")
    void refreshRisk_backlog_skips() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(FULL);
        job.run();

        // WHEN
        job.refreshRisk();

        // THEN
        verify(readModelProjector, never()).coursesWithReadModel();
        verify(readModelProjector, never()).recomputeCourseRisk(any(), any());
    }

    @Test
    @DisplayName("The periodic refresh first evaluates the pending new students, so they never alert")
    void refreshRisk_pendingNewStudent_evaluatesItAsFirstBeforeTheCourses() {
        // GIVEN: a run that caught up but could not evaluate the new student
        when(readModelProjector.projectChallengeBatch(any(), anyInt()))
                .thenReturn(new ProjectionBatchResult(1, Map.of(NEW_STUDENT, true), false));
        doThrow(DB_DOWN).doNothing().when(readModelProjector)
                .recomputeStudentRisk(eq(NEW_STUDENT), anyBoolean(), any());
        when(readModelProjector.coursesWithReadModel()).thenReturn(List.of("c-1"));
        job.run();

        // WHEN
        job.refreshRisk();

        // THEN
        InOrder order = inOrder(readModelProjector);
        order.verify(readModelProjector, times(2)).recomputeStudentRisk(eq(NEW_STUDENT), eq(true), any());
        order.verify(readModelProjector).recomputeCourseRisk(eq("c-1"), any());
    }

    @Test
    @DisplayName("The periodic refresh survives a failure listing the courses")
    void refreshRisk_listingFails_doesNotPropagate() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(NOTHING_PENDING);
        when(readModelProjector.coursesWithReadModel()).thenThrow(DB_DOWN);

        // WHEN / THEN
        assertDoesNotThrow(job::refreshRisk);
        verify(readModelProjector, never()).recomputeCourseRisk(any(), any());
    }

    @Test
    @DisplayName("A zero per-run batch limit projects nothing and lets the backlog defer the risk")
    void run_zeroBatchLimit_projectsNothingAndDefersRisk() {
        // GIVEN
        properties.setMaxBatchesPerRun(0);

        // WHEN
        job.run();

        // THEN
        verify(readModelProjector, never()).projectChallengeBatch(any(), anyInt());
        verify(readModelProjector, never()).recomputeStudentRisk(any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("The periodic refresh with no courses in the read model does nothing")
    void refreshRisk_noCourses_doesNothing() {
        // GIVEN
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(NOTHING_PENDING);
        when(readModelProjector.coursesWithReadModel()).thenReturn(List.of());

        // WHEN
        job.refreshRisk();

        // THEN
        verify(readModelProjector, never()).recomputeCourseRisk(any(), any());
    }

    @Test
    @DisplayName("Replica B refreshes risk only after catching up the backlog replica A left in the database")
    void refreshRisk_otherReplicaLeftBacklog_catchesUpBeforeRefreshing() {
        // GIVEN: replica A hits its batch limit; replica B has never run the projection
        ReadModelProjectionJob replicaB = new ReadModelProjectionJob(readModelProjector, properties);
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(FULL, FULL, FULL, LAST);
        when(readModelProjector.coursesWithReadModel()).thenReturn(List.of("c-1"));
        job.run();

        // WHEN
        replicaB.refreshRisk();

        // THEN: B projects the remaining batch first, then evaluates and refreshes
        InOrder order = inOrder(readModelProjector);
        order.verify(readModelProjector, times(4)).projectChallengeBatch(any(), anyInt());
        order.verify(readModelProjector).recomputeStudentRisk(eq(KNOWN_STUDENT), eq(false), any());
        order.verify(readModelProjector).recomputeCourseRisk(eq("c-1"), any());
    }

    @Test
    @DisplayName("Replica B skips the risk refresh while the backlog in the database is still beyond its batch limit")
    void refreshRisk_backlogInTheDatabase_skipsOnAReplicaThatNeverProjected() {
        // GIVEN: a fresh replica, whose memory says nothing about the backlog
        ReadModelProjectionJob replicaB = new ReadModelProjectionJob(readModelProjector, properties);
        when(readModelProjector.projectChallengeBatch(any(), anyInt())).thenReturn(FULL);

        // WHEN
        replicaB.refreshRisk();

        // THEN
        verify(readModelProjector, never()).coursesWithReadModel();
        verify(readModelProjector, never()).recomputeCourseRisk(any(), any());
    }
}
