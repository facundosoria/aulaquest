package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("ProjectionRetryState Tests")
class ProjectionRetryStateTest {

    @Test
    @DisplayName("failures accumulate and a committed batch clears them")
    void failuresAccumulateAndSuccessClears() {
        ProjectionRetryState state = new ProjectionRetryState("p");

        assertEquals(1, state.recordFailure());
        assertEquals(2, state.recordFailure());
        state.recordSuccess();

        assertEquals(0, state.getFailures());
        assertEquals("p", state.getProjector());
    }

    @Test
    @DisplayName("startIsolating switches mode and clears the counters")
    void startIsolatingResetsCounters() {
        ProjectionRetryState state = new ProjectionRetryState("p");
        state.recordFailure();
        state.recordIsolatedEvents(4);

        state.startIsolating();

        assertTrue(state.isIsolating());
        assertEquals(0, state.getFailures());
        assertEquals(0, state.getIsolatedEvents());
    }

    @Test
    @DisplayName("isolated events add up until reset returns to full batches")
    void isolatedEventsAccumulateUntilReset() {
        ProjectionRetryState state = new ProjectionRetryState("p");
        state.startIsolating();

        assertEquals(3, state.recordIsolatedEvents(3));
        assertEquals(5, state.recordIsolatedEvents(2));
        state.reset();

        assertFalse(state.isIsolating());
        assertEquals(0, state.getIsolatedEvents());
        assertEquals(0, state.getFailures());
    }
}
