package ar.edu.utn.frc.tup.p4.reporting.repositories;

/**
 * Detailed DLT failures of one source team over its whole history.
 */
public interface SourceDeadLetterCount {

    /**
     * Team that published the records.
     *
     * @return the source team, e.g. T03
     */
    String getSourceTeam();

    /**
     * Failures of the team that went to the DLT and have a row since V155.
     *
     * @return the count, at least 1
     */
    long getFailures();
}
