package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformTeacherPanelService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

// The permission does not reach PostgreSQL: V150 forces RLS by organization
// on student_activity_summary, so the organization scope is applied in this
// transaction before reading, as PlatformOverviewQueryImpl does. The query
// also filters by it, so the panel never depends on RLS alone.
/**
 * Implementation of {@link PlatformTeacherPanelService}: the panel of every
 * course, counted the same way as the panel of one course.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlatformTeacherPanelServiceImpl implements PlatformTeacherPanelService {

    /** Decides and applies the caller's scope: its organization's courses. */
    private final ReportScopeResolver reportScopeResolver;

    /** Read model query port for student activity summaries. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /**
     * {@inheritDoc}
     */
    @Override
    public TeacherPanelResponseDto getPlatformPanel() {
        final ReportScope scope = reportScopeResolver.resolve(null);
        final List<StudentActivitySummaryDto> students =
                cohortSummaryQuery.getPlatformSummary(scope.getOrganizationId());
        final BigDecimal approvalRate = TeacherPanelAggregates.approvalRate(students);

        log.debug("Built teacher panel of the platform: {} enrollments, rate: {}", students.size(), approvalRate);

        return TeacherPanelResponseDto.builder()
                .students(students)
                .riskDistribution(TeacherPanelAggregates.riskDistribution(students))
                .courseApprovalRate(approvalRate)
                .build();
    }
}
