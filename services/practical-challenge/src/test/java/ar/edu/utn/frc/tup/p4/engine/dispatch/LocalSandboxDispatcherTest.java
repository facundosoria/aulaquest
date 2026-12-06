package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.StubRunnerClient;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerClient;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class LocalSandboxDispatcherTest {

    private final List<SourceFile> files = List.of(SourceFile.builder().path("Main.java").content("class Main {}").build());

    @Test
    void returnsTheRunnersResultAsCompleted() {
        RunnerResult runnerResult = RunnerResult.of(null, List.of());

        DispatchOutcome outcome = new LocalSandboxDispatcher(StubRunnerClient.returning(runnerResult))
                .dispatch("attempt-1", files, List.of(), EvaluationProfiles.advanced());

        assertFalse(outcome.isPending());
        assertSame(runnerResult, outcome.getRunnerResult().orElseThrow());
    }

    @Test
    void turnsARunnerFailureIntoAPendingOutcome() {
        DispatchOutcome outcome = new LocalSandboxDispatcher(StubRunnerClient.down("sandbox unreachable"))
                .dispatch("attempt-1", files, List.of(), EvaluationProfiles.advanced());

        assertTrue(outcome.isPending());
        assertTrue(outcome.getRunnerResult().isEmpty());
    }

    @Test
    void csharpNeverRunsInTheLocalRunner() {
        RunnerClient runner = mock(RunnerClient.class);
        EvaluationProfile profile = EvaluationProfile.builder().language(ProgrammingLanguage.CSHARP).build();

        DispatchOutcome outcome = new LocalSandboxDispatcher(runner)
                .dispatch("attempt-1", files, List.of(), profile);

        assertTrue(outcome.isPending());
        verifyNoInteractions(runner);
    }

    @Test
    void theLocalDispatcherIsSynchronous() {
        assertFalse(new LocalSandboxDispatcher(StubRunnerClient.down("x")).isAsynchronous());
    }

    @Test
    void aCompletedOutcomeNeedsAResult() {
        assertThrows(IllegalArgumentException.class, () -> DispatchOutcome.completed(null));
    }

    @Test
    void thePendingOutcomeCarriesNoResult() {
        assertTrue(DispatchOutcome.pending().isPending());
    }
}
