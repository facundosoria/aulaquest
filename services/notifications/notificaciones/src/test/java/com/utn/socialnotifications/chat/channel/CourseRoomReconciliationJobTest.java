package com.utn.socialnotifications.chat.channel;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The nightly switch of the course room reconciliation (HU3/29, T03).
 */
@DisplayName("Course room reconciliation job")
@SuppressWarnings("PMD.CommentSize")
class CourseRoomReconciliationJobTest {

    /** The pass itself. */
    private final CourseRoomReconciler reconciler = mock(CourseRoomReconciler.class);

    @Test
    @DisplayName("runs one real pass when it is enabled")
    void runsWhenEnabled() {
        when(reconciler.reconcile(false))
                .thenReturn(new CourseRoomReconciliationReport(false, 0, 0, 0, 0, 0, List.of()));

        new CourseRoomReconciliationJob(reconciler, true).nightly();

        verify(reconciler).reconcile(false);
    }

    @Test
    @DisplayName("does nothing when it is switched off")
    void doesNothingWhenDisabled() {
        new CourseRoomReconciliationJob(reconciler, false).nightly();

        verify(reconciler, never()).reconcile(anyBoolean());
    }

    @Test
    @DisplayName("a pass that blows up does not escape the scheduler")
    void failureIsContained() {
        when(reconciler.reconcile(false)).thenThrow(new IllegalStateException("boom"));

        new CourseRoomReconciliationJob(reconciler, true).nightly();

        verify(reconciler).reconcile(false);
    }
}
