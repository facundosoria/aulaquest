package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyNpsSummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveyNpsSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Default {@link SurveyIngestionService} implementation.
 * Uses atomic DB upserts for answers, and replacement on closed event (R5).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SurveyIngestionServiceImpl implements SurveyIngestionService {

    /** Aggregated counts repository. */
    private final SurveySummaryRepository surveySummaryRepository;

    /** Aggregated NPS counts repository. */
    private final SurveyNpsSummaryRepository surveyNpsSummaryRepository;

    /** Database transaction scope coordinator. */
    private final TenantContext tenantContext;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void record(SurveyAnswered answered) {
        if (answered == null || answered.courseId() == null || answered.dimension() == null) {
            return;
        }
        tenantContext.apply(ReportScope.forOrganization(answered.organizationId()));
        int affected = surveySummaryRepository.upsertAnswer(answered);
        if (affected == 0) {
            log.info("Survey answer ignored for closed survey courseId={} dimension={}",
                    answered.courseId(), answered.dimension());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void recordClosed(SurveySummaryClosed closed) {
        if (closed == null || closed.courseId() == null) {
            return;
        }
        tenantContext.apply(ReportScope.forOrganization(closed.organizationId()));
        Optional<SurveySummary> existingOpt = surveySummaryRepository.findByCourseIdAndDimension(
                closed.courseId(), SurveyDimension.COURSE);
        if (existingOpt.isPresent() && existingOpt.get().isSurveyClosed()) {
            log.warn("Survey summary for course {} is already closed; ignoring closed survey event",
                    closed.courseId());
            return;
        }

        SurveySummary summary = existingOpt.orElseGet(() -> {
            SurveySummary created = new SurveySummary();
            created.setCourseId(closed.courseId());
            created.setDimension(SurveyDimension.COURSE);
            created.setOrganizationId(closed.organizationId());
            return created;
        });

        // A block the event does not carry keeps what the open survey already counted.
        if (closed.csatCounts() != null) {
            summary.setOneStar(closed.csatCounts().oneStar());
            summary.setTwoStars(closed.csatCounts().twoStars());
            summary.setThreeStars(closed.csatCounts().threeStars());
            summary.setFourStars(closed.csatCounts().fourStars());
            summary.setFiveStars(closed.csatCounts().fiveStars());
            summary.setAbstentions(closed.csatCounts().abstentions());
        }
        if (closed.eligibleStudents() != null) {
            summary.setEligibleStudents(closed.eligibleStudents());
        }
        summary.setSubmissions(closed.submissions());
        summary.setSurveyClosed(true);
        surveySummaryRepository.save(summary);

        if (closed.npsCounts() != null) {
            SurveyNpsSummary npsSummary = surveyNpsSummaryRepository.findByOrganizationIdAndCourseId(
                    closed.organizationId(), closed.courseId())
                    .orElseGet(() -> {
                        SurveyNpsSummary created = new SurveyNpsSummary();
                        created.setCourseId(closed.courseId());
                        created.setOrganizationId(closed.organizationId());
                        return created;
                    });
            npsSummary.setScore1(closed.npsCounts().score1());
            npsSummary.setScore2(closed.npsCounts().score2());
            npsSummary.setScore3(closed.npsCounts().score3());
            npsSummary.setScore4(closed.npsCounts().score4());
            npsSummary.setScore5(closed.npsCounts().score5());
            npsSummary.setScore6(closed.npsCounts().score6());
            npsSummary.setScore7(closed.npsCounts().score7());
            npsSummary.setScore8(closed.npsCounts().score8());
            npsSummary.setScore9(closed.npsCounts().score9());
            npsSummary.setScore10(closed.npsCounts().score10());
            surveyNpsSummaryRepository.save(npsSummary);
        }
    }
}
