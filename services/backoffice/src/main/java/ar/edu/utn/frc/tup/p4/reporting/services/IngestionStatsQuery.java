package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;

import java.util.List;

/**
 * Read port for ingestion statistics and freshness.
 */
public interface IngestionStatsQuery {

    /**
     * Lists the statistics of each source theme with ingestion data.
     * @return one entry per source theme, or an empty list
     */
    List<SourceIngestionStatsDto> findAllSourceStats();

    /**
     * Reads the aggregate freshness used inside an organization-scoped report.
     * The public ingestion monitor remains restricted to platform administrators.
     *
     * @return one entry per source theme, or an empty list
     */
    List<SourceIngestionStatsDto> findStatsForReport();

    /**
     * Returns the freshness threshold for statistics.
     * @return PAR-23 in minutes, or 15 when it is missing or invalid
     */
    int freshnessThresholdMinutes();
}
