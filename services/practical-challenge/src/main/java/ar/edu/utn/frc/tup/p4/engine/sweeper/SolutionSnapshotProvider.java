package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.List;
import java.util.Optional;

/**
 * Port to the solution that was delivered for an attempt. The snapshot the
 * static analysis ran on is not stored with the correction, so handing the
 * solution to the sandbox again needs it from where it lives (the frozen
 * commit of the attempt). Without an implementation the sweeper cannot
 * re-dispatch: it still reconciles the runs the sandbox knows, and gives up
 * the ones it would have had to send again.
 */
public interface SolutionSnapshotProvider {

    /**
     * Finds the delivered solution of an attempt.
     * @param attemptId the attempt id
     * @return the files of the delivered commit, or empty if they cannot be read
     */
    Optional<List<SourceFile>> findFiles(String attemptId);
}
