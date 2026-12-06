package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.List;
import java.util.UUID;

/**
 * Port that keeps what a re-correction run measured while the sandbox answer is at hand, for a consumer that
 * needs more than the single quality the engine computes. The runners call it once per finished run and never
 * depend on what it does: a recorder that fails must not turn a finished run into an error.
 *
 * <p>It exists because the sandbox answer of the remote runner is only available when its result notice is
 * handled, and the grade of an attempt graded by a global plan is not the quality of the engine but the
 * weighted sum of its criteria.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RegradeEvidenceRecorder {

    /**
     * Records what the run measured.
     * @param regradeId the re-correction the run belongs to
     * @param attempt the attempt that was run again, read only
     * @param files the files that were run
     * @param runnerResult the sandbox answer of the run
     */
    void record(UUID regradeId, AttemptEntity attempt, List<SourceFile> files, RunnerResult runnerResult);

    /**
     * Records whether the mandatory condition of the challenge type held for the run, once the run was graded. The
     * default does nothing, for a recorder that has no use for it.
     * @param regradeId the re-correction the run belongs to
     * @param met whether the condition held
     */
    default void recordTypeGate(UUID regradeId, boolean met) {
        // Intentionally empty: only the recorder of plan retest evidence keeps the gate.
    }
}
