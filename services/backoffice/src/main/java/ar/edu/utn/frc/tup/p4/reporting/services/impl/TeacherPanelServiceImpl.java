package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.TeacherPanelService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.CohortLivesConfigPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Implementation of {@link TeacherPanelService} for HU12.
 * Aggregates student summaries, computes risk distribution and calculates
 * course-specific approval rates.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class TeacherPanelServiceImpl implements TeacherPanelService {

    /** Read model query port for cohort student activity summaries. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /** Optional access scope resolver (integrated when #311 is present). */
    private final Optional<ReportScopeResolver> reportScopeResolver;

    /** Effective PAR-12 of the cohort; it runs outside this transaction. */
    private final CohortLivesConfigPort cohortLivesConfigPort;

    /**
     * Retrieves the teacher panel for a course, aggregating student risk and metrics.
     *
     * @param courseId identifier of the course
     * @return teacher panel response containing students and course aggregates
     */
    @Override
    public TeacherPanelResponseDto getTeacherPanel(final String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("Course ID must not be null or blank");
        }
        final String cleanCourseId = courseId.trim();

        validateAccess(cleanCourseId);
        validateCourseExists(cleanCourseId);

        final List<StudentActivitySummaryDto> rawStudents = cohortSummaryQuery.getCohortSummary(cleanCourseId);
        final List<StudentActivitySummaryDto> safeStudents = rawStudents != null ? rawStudents : List.of();

        final Map<RiskLevel, Long> riskDistribution = TeacherPanelAggregates.riskDistribution(safeStudents);
        final BigDecimal approvalRate = TeacherPanelAggregates.approvalRate(safeStudents);

        log.debug("Built teacher panel for course {}: {} students, rate: {}",
                cleanCourseId, safeStudents.size(), approvalRate);

        return TeacherPanelResponseDto.builder()
                .courseId(cleanCourseId)
                .students(safeStudents)
                .riskDistribution(riskDistribution)
                .courseApprovalRate(approvalRate)
                .livesConfig(cohortLivesConfigPort.resolve(cleanCourseId))
                .build();
    }

    private void validateAccess(final String courseId) {
        if (reportScopeResolver.isEmpty()) {
            final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            final boolean isAdmin = auth != null && auth.getAuthorities() != null && auth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ADMIN".equals(a.getAuthority()));
            if (!isAdmin) {
                throw new AccessDeniedException("Teacher scope resolver is not configured; access denied");
            }
        } else {
            reportScopeResolver.get().resolve(courseId);
        }
    }

    // With the resolver, the course is known to exist: it already checked that the
    // cohort is registered for the caller's organization. A cohort without active
    // students is then an empty panel, not a missing course.
    private void validateCourseExists(final String courseId) {
        if (reportScopeResolver.isPresent()) {
            return;
        }
        final List<CohortRosterDto> roster = cohortSummaryQuery.getCohortRoster(courseId);
        if (roster == null || roster.isEmpty()) {
            throw new ResourceNotFoundException(BackofficeErrorCode.BACKOFFICE_COURSE_NOT_FOUND,
                    Map.of("courseId", courseId), "Course not found: " + courseId);
        }
    }
}
