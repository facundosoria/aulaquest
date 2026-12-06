package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CourseKpiPageRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.kpi.CsatKpiDto;
import ar.edu.utn.frc.tup.p4.reporting.mappers.CsatKpiMapper;
import ar.edu.utn.frc.tup.p4.reporting.services.CsatKpiService;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.SurveySummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseCsatKpi;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiResult;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.PlatformCsatAggregator;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.PlatformCsatResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// Deliberately not @Transactional, like DataFreshnessProviderImpl: the scope is
// applied inside SurveySummaryQuery, which owns the read-only transaction. The
// access check runs first, so a denied caller stops before PAR-18 and the
// freshness are read. A missing PAR-18 inside an open transaction would end
// in a 500.
/**
 * Implementation of {@link CsatKpiService}: reads the counts inside the scope
 * of the caller, applies PAR-18 and maps the result to the frozen DTO.
 */
@Service
@RequiredArgsConstructor
public class CsatKpiServiceImpl implements CsatKpiService {

    /** Source theme of the survey summaries: T02 delivers them. */
    static final List<String> SOURCE_TEAMS = List.of("T02");

    /** Counts of the surveys, read inside the scope of the caller. */
    private final SurveySummaryQuery surveySummaryQuery;

    /** Minimum sample of a survey (PAR-18), with its default of 5. */
    private final MinimumSampleProvider minimumSampleProvider;

    /** Freshness of the data behind each report (HU10). */
    private final DataFreshnessProvider dataFreshnessProvider;

    /** Maps the calculation result to the frozen DTO. */
    private final CsatKpiMapper csatKpiMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public CsatKpiDto getCourseKpis(String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        String cleanCourseId = courseId.trim();
        Optional<CourseSurveyCounts> counts = surveySummaryQuery.findCourseCounts(cleanCourseId);
        CsatKpiResult result = counts
                .map(c -> CsatKpiCalculator.calculate(c.counts(), c.npsCounts(), minimumSample()))
                .orElseGet(() -> CsatKpiCalculator.calculate(null, null, minimumSample()));
        return csatKpiMapper.toDto(cleanCourseId, result, dataFreshnessProvider.freshnessOf(SOURCE_TEAMS));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CsatKpiDto> getPlatformKpis() {
        List<CourseSurveyCounts> counts = surveySummaryQuery.findPlatformCounts();
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(counts, minimumSample());
        DataFreshnessDto freshness = dataFreshnessProvider.freshnessOf(SOURCE_TEAMS);
        List<CsatKpiDto> kpis = new ArrayList<>();
        kpis.add(csatKpiMapper.toDto(TenantContext.ALL_COURSES, result.consolidated(), freshness));
        for (CourseCsatKpi course : result.byCourse()) {
            kpis.add(csatKpiMapper.toDto(course.courseId(), course.kpi(), freshness));
        }
        return kpis;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageDto<CsatKpiDto> getPlatformCoursePage(CourseKpiPageRequestDto request) {
        List<CsatKpiDto> platform = getPlatformKpis();
        List<CsatKpiDto> courses = platform.subList(1, platform.size());
        return PageDto.of(CourseKpiPageFilter.apply(courses, request), request.resolvedPage(),
                request.resolvedSize());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CsatKpiDto getPlatformConsolidated() {
        List<CourseSurveyCounts> counts = surveySummaryQuery.findPlatformCounts();
        PlatformCsatResult result = PlatformCsatAggregator.aggregate(counts, minimumSample());
        return csatKpiMapper.toDto(TenantContext.ALL_COURSES, result.consolidated(),
                dataFreshnessProvider.freshnessOf(SOURCE_TEAMS));
    }

    /**
     * Minimum sample from PAR-18, or 5 when it is missing or not a positive number.
     *
     * @return the minimum number of answers to show the values
     */
    private int minimumSample() {
        return minimumSampleProvider.getMinimumSample();
    }
}
