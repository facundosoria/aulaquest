package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPeriodQueryDto;

import java.util.UUID;

/**
 * Read side of the ingestion monitor over an explicit period: the state of
 * every known source, the failures and the history of accepted events.
 * The freshness endpoint ({@link IngestionStatsQuery}) stays as it was for
 * the screens that read it.
 */
public interface IngestionMonitorQuery {

    /**
     * Summary and per-source state over a period.
     *
     * @param query period; the last 24 hours when omitted
     * @return the overview, with every known source even when disabled
     * (a 400 when the period is reversed or longer than 31 days)
     */
    IngestionOverviewDto overview(IngestionPeriodQueryDto query);

    /**
     * Failures of a period, newest first.
     *
     * @param query filters, period and page
     * @return the page of failures
     */
    IngestionPageDto<IngestionFailureDto> failures(IngestionFailureQueryDto query);

    /**
     * Accepted events of a period, in the requested order.
     *
     * @param query filters, period, order and page
     * @return the page of events
     */
    IngestionPageDto<IngestedEventDto> history(IngestionHistoryQueryDto query);

    /**
     * One accepted event with the failures of the same event before it.
     *
     * @param id row of the event in ingested_event
     * @return the event and its trace
     * (a 404 when no event has the id)
     */
    IngestedEventDetailDto event(UUID id);
}
