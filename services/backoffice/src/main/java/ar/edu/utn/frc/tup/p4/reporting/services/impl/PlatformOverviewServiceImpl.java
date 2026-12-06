package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.PlatformOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewService;
import ar.edu.utn.frc.tup.p4.reporting.services.ReadModelFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.overview.PlatformOverviewCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.overview.PlatformOverviewCounts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

// Deliberately not @Transactional, like CsatKpiServiceImpl: the scope is
// applied inside PlatformOverviewQuery, which owns the read-only transaction.
// The counts are read first, so a denied caller stops before PAR-18 and the
// freshness are read.
/**
 * Implementation of {@link PlatformOverviewService}: reads the counts in the
 * caller's scope, applies PAR-18 and adds the freshness of the read model.
 */
@Service
@RequiredArgsConstructor
public class PlatformOverviewServiceImpl implements PlatformOverviewService {

    /** Raw counts, read inside the caller's scope. */
    private final PlatformOverviewQuery platformOverviewQuery;

    /** PAR-18, the fewest students whose aggregates may be shown. */
    private final MinimumSampleProvider minimumSampleProvider;

    /** Freshness of the read model behind the counts (HU10). */
    private final ReadModelFreshnessProvider readModelFreshnessProvider;

    /** Clock of the generation time. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public PlatformOverviewDto getOverview() {
        PlatformOverviewCounts counts = platformOverviewQuery.findCounts();
        int minimumSample = minimumSampleProvider.getMinimumSample();
        DataFreshnessDto freshness = readModelFreshnessProvider.freshness();
        return PlatformOverviewDto.builder()
                .generatedAt(OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC))
                .freshness(freshness)
                .riskDistribution(PlatformOverviewCalculator.riskDistribution(counts, minimumSample))
                .activeStudents(PlatformOverviewCalculator.activeStudents(counts, minimumSample))
                .approvalRate(PlatformOverviewCalculator.approvalRate(counts, minimumSample))
                .openAlerts(PlatformOverviewCalculator.openAlerts(counts))
                .build();
    }
}
