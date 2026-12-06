package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// The late submissions do not come from the events of Practicals but from the
// counts the refresh job stores, so the events of T05 say nothing about how
// old they are: the freshness of that figure is the instant of its refresh.
/**
 * Freshness of the attempt counts Practicals (T05) answered by REST, dated by
 * the refresh that stored them. Always on, like the table it reads: it does
 * not depend on the refresh being enabled, because an empty or old table must
 * show as such.
 */
@Component
public class PracticeSnapshotFreshness {

    /** Source theme of the counts. */
    public static final String SOURCE_TEAM = "T05";

    /** Stored counts of the courses. */
    private final PracticeCourseSummaryRepository summaryRepository;

    /** Source of the instant the age of the counts is measured at. */
    private final Clock clock;

    /** Minutes after which a refresh is too old (a few refresh periods). */
    private final int thresholdMinutes;

    /**
     * Creates the provider.
     *
     * @param repository stored counts of the courses
     * @param currentClock source of the current instant
     * @param staleAfterMinutes minutes after which the counts count as stale
     */
    public PracticeSnapshotFreshness(PracticeCourseSummaryRepository repository, Clock currentClock,
            @Value("${reporting.practice.freshness-threshold-minutes:90}") int staleAfterMinutes) {
        this.summaryRepository = repository;
        this.clock = currentClock;
        this.thresholdMinutes = staleAfterMinutes;
    }

    // Row level security narrows the platform view to the organization of the
    // caller, as for the rows the report reads, so this runs in the same scope.
    /**
     * Gives the oldest refresh among the courses a report of that scope reads.
     *
     * @param scope data the caller may read, already applied to the transaction
     * @return the instant, empty when none of those courses was refreshed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<OffsetDateTime> oldestSyncOf(ReportScope scope) {
        if (scope.isAllCourses()) {
            return summaryRepository.findOldestSyncedAt();
        }
        return summaryRepository.findById(scope.getCourseId()).map(PracticeCourseSummary::getSyncedAt);
    }

    // The threshold of the answer stays the one of the ingestion (PAR-23) when
    // the report also reads events; the counts are judged against their own,
    // because they are refreshed every half hour and PAR-23 is 15 minutes.
    /**
     * Puts the freshness of the counts next to the one of the rest of a report.
     *
     * @param others freshness of the other metrics, or null without them
     * @param oldestSync oldest refresh read, or null when none was refreshed
     * @return the freshness of the whole report
     */
    public DataFreshnessDto freshnessOf(DataFreshnessDto others, OffsetDateTime oldestSync) {
        SourceFreshnessDto snapshot = sourceOf(oldestSync);
        List<SourceFreshnessDto> sources = new ArrayList<>();
        if (others != null && others.getSources() != null) {
            sources.addAll(others.getSources());
        }
        sources.add(snapshot);
        boolean stale = (others != null && others.isStale()) || snapshot.getStatus() != FreshnessStatus.FRESH;
        return DataFreshnessDto.builder()
                .asOf(sources.stream().map(SourceFreshnessDto::getLastEventAt).filter(Objects::nonNull)
                        .min(Comparator.naturalOrder()).orElse(null))
                .stale(stale)
                .thresholdMinutes(others == null ? thresholdMinutes : others.getThresholdMinutes())
                .sources(sources)
                .build();
    }

    private SourceFreshnessDto sourceOf(OffsetDateTime oldestSync) {
        if (oldestSync == null) {
            return SourceFreshnessDto.builder().sourceTeam(SOURCE_TEAM).status(FreshnessStatus.NO_EVENTS).build();
        }
        long minutes = Math.max(0L, Duration.between(oldestSync, OffsetDateTime.now(clock)).toMinutes());
        return SourceFreshnessDto.builder()
                .sourceTeam(SOURCE_TEAM)
                .status(minutes > thresholdMinutes ? FreshnessStatus.STALE : FreshnessStatus.FRESH)
                .lastEventAt(oldestSync)
                .minutesSinceLastEvent(minutes)
                .build();
    }
}
