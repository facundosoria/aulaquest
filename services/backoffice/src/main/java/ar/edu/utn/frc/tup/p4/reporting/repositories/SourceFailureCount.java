package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;

import java.time.OffsetDateTime;

/**
 * Failures of one source team with one status within a period.
 */
public interface SourceFailureCount {

    /**
     * Team that published the records.
     *
     * @return the source team, e.g. T03
     */
    String getSourceTeam();

    /**
     * Current status of the failures counted.
     *
     * @return FAILED or RECOVERED
     */
    IngestionFailureStatus getStatus();

    /**
     * Failures of the team with the status within the period.
     *
     * @return the count, at least 1
     */
    long getFailures();

    /**
     * Latest of those failures.
     *
     * @return the instant of the newest failure counted
     */
    OffsetDateTime getLastFailedAt();
}
