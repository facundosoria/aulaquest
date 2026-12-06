package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Freshness of each report (HU10, 10-M1), computed at read time over the
 * ingestion statistics: no job stores it, so it is never older than the
 * request.
 */
@Service
@RequiredArgsConstructor
public class DataFreshnessProviderImpl implements DataFreshnessProvider {

    /** Per-team ingestion statistics, with their freshness against PAR-23. */
    private final IngestionStatsQuery ingestionStatsQuery;

    // Deliberately not @Transactional, like IngestionStatsQuery: reading a
    // missing PAR-23 inside an enclosing transaction would end in a 500.
    /**
     * Computes how fresh the given sources are.
     *
     * @param sourceTeams source themes the report reads from
     * @return the report's freshness
     */
    @Override
    public DataFreshnessDto freshnessOf(Collection<String> sourceTeams) {
        Set<String> teams = normalize(sourceTeams);
        List<SourceIngestionStatsDto> allStats = ingestionStatsQuery.findStatsForReport();
        Map<String, SourceIngestionStatsDto> statsByTeam = allStats.stream()
                .collect(Collectors.toMap(SourceIngestionStatsDto::getSourceTeam, Function.identity(),
                        (first, second) -> first));
        // The stats were judged against the PAR-23 they read; reuse it so the
        // threshold shown always matches the stale flags. Read it only when
        // nothing was ingested yet.
        int thresholdMinutes = allStats.isEmpty()
                ? ingestionStatsQuery.freshnessThresholdMinutes()
                : allStats.get(0).getThresholdMinutes();
        List<SourceFreshnessDto> sources = teams.stream()
                .map(team -> toSourceFreshness(team, statsByTeam.get(team)))
                .toList();
        return DataFreshnessDto.builder()
                .asOf(oldestLastEvent(sources))
                .stale(sources.stream().anyMatch(source -> source.getStatus() != FreshnessStatus.FRESH))
                .thresholdMinutes(thresholdMinutes)
                .sources(sources)
                .build();
    }

    /**
     * Trims and upper-cases the teams (they are stored as "T03"), then drops
     * blanks and repeats, keeping the declared order.
     *
     * @param sourceTeams the teams as declared by the report
     * @return the distinct teams
     */
    static Set<String> normalize(Collection<String> sourceTeams) {
        Set<String> teams = sourceTeams == null
                ? Set.of()
                : sourceTeams.stream()
                        .filter(Objects::nonNull)
                        .map(team -> team.trim().toUpperCase(Locale.ROOT))
                        .filter(team -> !team.isEmpty())
                        .collect(Collectors.toCollection(LinkedHashSet::new));
        if (teams.isEmpty()) {
            throw new IllegalArgumentException("A report must declare at least one source team");
        }
        return teams;
    }

    /**
     * Freshness of one source; a team without an ingestion row never published.
     *
     * @param sourceTeam the team
     * @param stats its statistics, or null when it has no ingestion row
     * @return the source's freshness
     */
    static SourceFreshnessDto toSourceFreshness(String sourceTeam, SourceIngestionStatsDto stats) {
        if (stats == null || stats.getLastEventAt() == null) {
            return SourceFreshnessDto.builder()
                    .sourceTeam(sourceTeam)
                    .status(FreshnessStatus.NO_EVENTS)
                    .build();
        }
        return SourceFreshnessDto.builder()
                .sourceTeam(sourceTeam)
                .status(stats.isStale() ? FreshnessStatus.STALE : FreshnessStatus.FRESH)
                .lastEventAt(stats.getLastEventAt())
                .minutesSinceLastEvent(stats.getMinutesSinceLastEvent())
                .build();
    }

    /**
     * Oldest last event among the sources that published.
     *
     * @param sources the report's sources
     * @return the instant, or null when none of them published
     */
    static OffsetDateTime oldestLastEvent(List<SourceFreshnessDto> sources) {
        return sources.stream()
                .map(SourceFreshnessDto::getLastEventAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }
}
