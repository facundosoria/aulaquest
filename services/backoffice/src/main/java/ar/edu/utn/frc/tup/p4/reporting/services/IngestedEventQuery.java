package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;

import java.util.List;

/**
 * Latest events accepted from other teams (S7, HU08).
 */
public interface IngestedEventQuery {

    /**
     * Latest accepted events, newest first.
     *
     * @param sourceTeam team to filter by; null or blank returns every team
     * @param limit maximum number of events, between 1 and 200
     * @return the events, empty when none matches
     * @throws IllegalArgumentException when the limit is out of range
     */
    List<IngestedEventDto> findLatestEvents(String sourceTeam, int limit);

    /**
     * One page of the accepted events, newest first.
     * @param sourceTeam team to filter by; null or blank returns every team
     * @param limit events per page, between 1 and 200
     * @param page zero-based page, 0 being the newest events
     * @return the events of that page, empty when it is past the last one
     * @throws IllegalArgumentException when the limit or the page is out of range
     */
    List<IngestedEventDto> findLatestEvents(String sourceTeam, int limit, int page);
}
