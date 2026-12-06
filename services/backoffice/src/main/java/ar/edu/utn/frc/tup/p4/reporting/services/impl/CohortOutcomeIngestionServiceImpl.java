package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortAcademicOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchived;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortOutcomeIngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;

/**
 * Default {@link CohortOutcomeIngestionService}: one row per cohort,
 * replaced as a whole.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CohortOutcomeIngestionServiceImpl
        implements CohortOutcomeIngestionService {

    /** Stored counts of the archived cohorts. */
    private final CohortAcademicOutcomeRepository outcomeRepository;

    /** Database transaction scope coordinator. */
    private final TenantContext tenantContext;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void record(CohortArchived archived) {
        if (archived == null || archived.courseId() == null
                || archived.organizationId() == null) {
            return;
        }
        tenantContext.apply(
                ReportScope.forOrganization(archived.organizationId()));
        CohortAcademicOutcome outcome = outcomeRepository
                .findById(archived.courseId())
                .orElseGet(() -> {
                    CohortAcademicOutcome created = new CohortAcademicOutcome();
                    created.setCourseId(archived.courseId());
                    created.setOrganizationId(archived.organizationId());
                    return created;
                });
        outcome.setValidatedEnrollments(archived.validatedEnrollments());
        outcome.setStatusCounts(new HashMap<>(archived.statusCounts()));
        outcomeRepository.save(outcome);
        log.info("Stored the final academic status counts of cohort {} "
                + "({} validated enrollments)",
                archived.courseId(), archived.validatedEnrollments());
    }
}
