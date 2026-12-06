package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchOutcomeTest {

    @Test
    void aPendingOutcomeCanCarryTheIdOfTheSandboxRun() {
        DispatchOutcome outcome = DispatchOutcome.pending("run-42");

        assertTrue(outcome.isPending());
        assertEquals("run-42", outcome.getSandboxExecutionId());
        assertTrue(outcome.getRunnerResult().isEmpty());
    }

    @Test
    void aPendingOutcomeWithoutAnIdReturnsNull() {
        assertTrue(DispatchOutcome.pending().isPending());
        assertNull(DispatchOutcome.pending().getSandboxExecutionId());
        assertNull(DispatchOutcome.pending(null).getSandboxExecutionId());
    }

    @Test
    void aCompletedOutcomeHasItsResultAndNoRunId() {
        RunnerResult result = RunnerResult.of(null, List.of());

        DispatchOutcome outcome = DispatchOutcome.completed(result);

        assertEquals(result, outcome.getRunnerResult().orElseThrow());
        assertNull(outcome.getSandboxExecutionId());
        assertThrows(IllegalArgumentException.class, () -> DispatchOutcome.completed(null));
    }
}
