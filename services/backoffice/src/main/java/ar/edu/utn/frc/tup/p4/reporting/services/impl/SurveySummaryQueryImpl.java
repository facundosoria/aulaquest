package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.SurveySummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CourseSurveyCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Implementation of {@link SurveySummaryQuery} over the survey summary tables.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SurveySummaryQueryImpl implements SurveySummaryQuery {

    /** Decides and applies the scope of the caller. */
    private final ReportScopeResolver reportScopeResolver;

    /** Stored survey counts. */
    private final SurveySummaryRepository surveySummaryRepository;

    /** Stored NPS counts. */
    private final SurveyNpsSummaryRepository surveyNpsSummaryRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<CourseSurveyCounts> findCourseCounts(String courseId) {
        String cleanCourseId = courseId.trim();
        reportScopeResolver.resolve(cleanCourseId);
        Optional<SurveySummary> summaryOpt = surveySummaryRepository.findByCourseIdAndDimension(
                cleanCourseId, SurveyDimension.COURSE);
        if (summaryOpt.isEmpty()) {
            return Optional.empty();
        }
        NpsCounts npsCounts = surveyNpsSummaryRepository.findByCourseId(cleanCourseId)
                .map(SurveyNpsSummary::toCounts)
                .orElse(null);
        return Optional.of(new CourseSurveyCounts(cleanCourseId, summaryOpt.get().toCounts(), npsCounts));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CourseSurveyCounts> findPlatformCounts() {
        reportScopeResolver.resolve(null);
        List<SurveySummary> summaries = surveySummaryRepository.findByDimensionOrderByCourseIdAsc(
                SurveyDimension.COURSE);
        Map<String, NpsCounts> npsByCourse = surveyNpsSummaryRepository.findAll().stream()
                .collect(Collectors.toMap(SurveyNpsSummary::getCourseId, SurveyNpsSummary::toCounts));
        return summaries.stream()
                .map(summary -> new CourseSurveyCounts(
                        summary.getCourseId(),
                        summary.toCounts(),
                        npsByCourse.get(summary.getCourseId())))
                .toList();
    }
}
