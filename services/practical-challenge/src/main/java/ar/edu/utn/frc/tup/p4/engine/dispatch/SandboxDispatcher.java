package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import java.util.List;

/**
 * Transport between the engine and the sandbox: the way there. The engine
 * only knows it hands over a solution and gets back a {@link DispatchOutcome};
 * whether the run happens inline ({@link LocalSandboxDispatcher}) or is
 * sent by someone else and answered later ({@link HttpSandboxDispatcher})
 * is the implementation's business. The way back of an asynchronous run is the
 * event the engine consumes. It is selected by the
 * {@code app.engine.sandbox.mode} property.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SandboxDispatcher {

    /**
     * Dispatches the solution to the sandbox.
     * @param correlationKey the attempt id, with which the sender finds the pending execution to record the sandbox run id on
     * @param files the solution's files, the snapshot the static analysis ran on
     * @param testFiles the instructor's test sources, empty when the sandbox side owns them
     * @param profile the rubric being applied, which selects the image
     * @return the outcome: the runner result if known, pending otherwise
     */
    DispatchOutcome dispatch(String correlationKey, List<SourceFile> files, List<FileContent> testFiles,
            EvaluationProfile profile);

    /**
     * Dispatches with an immutable test reference captured by a stored correction.
     * @param correlationKey attempt identifier
     * @param files submitted sources
     * @param testFiles local tests
     * @param profile applied rubric
     * @param testsCommitSha pinned tests, or null for an ordinary challenge
     * @return dispatch outcome
     */
    default DispatchOutcome dispatch(String correlationKey, List<SourceFile> files, List<FileContent> testFiles,
            EvaluationProfile profile, String testsCommitSha) {
        return dispatch(correlationKey, files, testFiles, profile);
    }

    /**
     * Whether the answer comes back later, as an event, instead of as the
     * outcome of {@link #dispatch}. An asynchronous evaluation is stored as
     * partial before it is dispatched, so the row exists when the answer arrives.
     * @return {@code true} if the sandbox answers asynchronously
     */
    default boolean isAsynchronous() {
        return false;
    }
}
