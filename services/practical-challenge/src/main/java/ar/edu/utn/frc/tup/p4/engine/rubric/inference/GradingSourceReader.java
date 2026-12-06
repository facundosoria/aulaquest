package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.List;

/**
 * Reads the source snapshot of a frozen submission for evaluation.
 *
 * <p>Implementations reuse the bounded, secret-excluding submission reader and never
 * read the mutable workspace head. They run with system privileges because no caller is
 * involved, so they must not be exposed as an HTTP operation.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GradingSourceReader {

    /**
     * Reads the allowed textual files of the exact frozen commit.
     * @param attemptId attempt that owns the submission
     * @param submittedSha frozen commit
     * @return allowed source files; never protected tests, credentials or binaries
     */
    List<SourceFile> read(String attemptId, String submittedSha);
}
