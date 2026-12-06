package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.time.Instant;

/**
 * Counts the failed runs of an attempt, which unlock the next tutor hint step.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface TutorFailedRunsPort {

    /**
     * Counts the runs the desktop app reported finished with a non-zero exit code after a moment.
     * @param attemptId the attempt
     * @param since the instant the current hint step was reached
     * @return the number of failed runs, 0 when the evidence store cannot be read
     */
    int failedRunsSince(String attemptId, Instant since);
}
