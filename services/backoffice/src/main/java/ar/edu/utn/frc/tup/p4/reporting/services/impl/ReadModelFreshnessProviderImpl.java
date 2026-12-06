package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.ReadModelFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.ReadModelProjector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

/**
 * Freshness of the reports over the cohort read model (HU10, #305): the
 * ingestion freshness, with each projected source dated by what the read
 * model already holds.
 */
@Service
@RequiredArgsConstructor
public class ReadModelFreshnessProviderImpl implements ReadModelFreshnessProvider {

    /** Freshness of the ingested data, against PAR-23. */
    private final DataFreshnessProvider dataFreshnessProvider;

    /** Tells which ingested events are not in the read model yet. */
    private final ReadModelProjector readModelProjector;

    // Deliberately not @Transactional, like DataFreshnessProviderImpl: reading
    // a missing PAR-23 inside an enclosing transaction would end in a 500.
    /**
     * {@inheritDoc}
     */
    @Override
    public DataFreshnessDto freshness() {
        return freshnessOf(readModelProjector.sourceTeams());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DataFreshnessDto freshnessOf(Collection<String> sourceTeams) {
        return freshnessOf(sourceTeams, OffsetDateTime.now(ZoneOffset.UTC));
    }

    /**
     * Computes the read model freshness at a given instant.
     *
     * @param sourceTeams source themes the report reads from
     * @param now instant of the read
     * @return the freshness of the report
     */
    DataFreshnessDto freshnessOf(Collection<String> sourceTeams, OffsetDateTime now) {
        DataFreshnessDto ingestion = dataFreshnessProvider.freshnessOf(sourceTeams);
        int thresholdMinutes = ingestion.getThresholdMinutes();
        List<SourceFreshnessDto> sources = ingestion.getSources().stream()
                .map(source -> readModelProjector.oldestUnprojectedEvent(source.getSourceTeam(), now)
                        .map(waitingSince -> withProjectionLag(source, waitingSince, thresholdMinutes, now))
                        .orElse(source))
                .toList();
        return DataFreshnessDto.builder()
                .asOf(DataFreshnessProviderImpl.oldestLastEvent(sources))
                .stale(sources.stream().anyMatch(source -> source.getStatus() != FreshnessStatus.FRESH))
                .thresholdMinutes(thresholdMinutes)
                .sources(sources)
                .build();
    }

    // The read model holds everything received before the oldest waiting
    // event, so that instant dates the source. A source already stale stays
    // stale: the projection can only make it older. waitingSince is the
    // receivedAt of that event and thresholdMinutes is PAR-23.
    /**
     * Dates a source by its oldest event still waiting to be projected.
     * @param source the ingestion freshness of the source
     * @param waitingSince oldest event not projected yet
     * @param thresholdMinutes PAR-23, in minutes
     * @param now instant of the read
     * @return the source as the read model sees it
     */
    static SourceFreshnessDto withProjectionLag(SourceFreshnessDto source, OffsetDateTime waitingSince,
            int thresholdMinutes, OffsetDateTime now) {
        if (source.getLastEventAt() == null) {
            return source;
        }
        OffsetDateTime projectedUntil = waitingSince.isBefore(source.getLastEventAt())
                ? waitingSince
                : source.getLastEventAt();
        long minutesBehind = Math.max(0L, Duration.between(projectedUntil, now).toMinutes());
        boolean stale = source.getStatus() == FreshnessStatus.STALE || minutesBehind > thresholdMinutes;
        return SourceFreshnessDto.builder()
                .sourceTeam(source.getSourceTeam())
                .status(stale ? FreshnessStatus.STALE : FreshnessStatus.FRESH)
                .lastEventAt(projectedUntil)
                .minutesSinceLastEvent(minutesBehind)
                .build();
    }
}
