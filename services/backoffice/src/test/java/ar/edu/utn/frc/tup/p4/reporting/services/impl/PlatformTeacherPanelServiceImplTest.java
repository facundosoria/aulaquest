package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class PlatformTeacherPanelServiceImplTest {

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @InjectMocks
    private PlatformTeacherPanelServiceImpl service;

    private static final UUID ORGANIZATION = TestOrganizations.ORGANIZATION_ID;

    @BeforeEach
    void resolveTheOrganizationScope() {
        lenient().when(reportScopeResolver.resolve(null)).thenReturn(ReportScope.forOrganization(ORGANIZATION));
    }

    private static StudentActivitySummaryDto enrollment(String courseId, String studentId, RiskLevel riskLevel,
                                                        Integer challengesPassed, Integer challengesFailed) {
        return StudentActivitySummaryDto.builder()
                .courseId(courseId)
                .studentId(studentId)
                .riskLevel(riskLevel)
                .challengesPassed(challengesPassed)
                .challengesFailed(challengesFailed)
                .build();
    }

    @Test
    @DisplayName("getPlatformPanel - Given enrollments of several courses, then counts them all and keeps each course")
    void getPlatformPanel_enrollmentsOfSeveralCourses_aggregatesThemAll() {
        // GIVEN: the same student in two courses counts once per enrollment
        List<StudentActivitySummaryDto> enrollments = List.of(
                enrollment("C-1", "S-1", RiskLevel.RED, 1, 3),
                enrollment("C-2", "S-1", RiskLevel.GREEN, 4, 0),
                enrollment("C-2", "S-2", RiskLevel.YELLOW, 1, 1),
                enrollment("C-2", "S-3", null, null, null));
        when(cohortSummaryQuery.getPlatformSummary(ORGANIZATION)).thenReturn(enrollments);

        // WHEN
        TeacherPanelResponseDto panel = service.getPlatformPanel();

        // THEN
        assertEquals(enrollments, panel.getStudents());
        assertEquals(1L, panel.getRiskDistribution().get(RiskLevel.RED));
        assertEquals(1L, panel.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(1L, panel.getRiskDistribution().get(RiskLevel.GREEN));
        // 6 passed out of 10 settled challenges
        assertEquals(0, new BigDecimal("60.00").compareTo(panel.getCourseApprovalRate()));
        assertNull(panel.getCourseId());
        assertNull(panel.getLivesConfig());
    }

    @Test
    @DisplayName("getPlatformPanel - Given no enrollment, then answers an empty panel with every level at zero")
    void getPlatformPanel_noEnrollments_answersEmptyPanel() {
        // GIVEN
        when(cohortSummaryQuery.getPlatformSummary(ORGANIZATION)).thenReturn(List.of());

        // WHEN
        TeacherPanelResponseDto panel = service.getPlatformPanel();

        // THEN
        assertTrue(panel.getStudents().isEmpty());
        assertEquals(0L, panel.getRiskDistribution().get(RiskLevel.RED));
        assertEquals(0L, panel.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(0L, panel.getRiskDistribution().get(RiskLevel.GREEN));
        assertNull(panel.getCourseApprovalRate());
    }

    @Test
    @DisplayName("getPlatformPanel - Then applies the organization scope before reading, or RLS lets no row through")
    void getPlatformPanel_always_resolvesThePlatformScopeBeforeReading() {
        // GIVEN
        when(cohortSummaryQuery.getPlatformSummary(ORGANIZATION)).thenReturn(List.of());

        // WHEN
        service.getPlatformPanel();

        // THEN: null asks the resolver for every course of the caller's organization and the read is filtered by it
        InOrder order = inOrder(reportScopeResolver, cohortSummaryQuery);
        order.verify(reportScopeResolver).resolve(null);
        order.verify(cohortSummaryQuery).getPlatformSummary(ORGANIZATION);
    }

    @Test
    @DisplayName("getPlatformPanel - Given a caller the resolver denies, then reads nothing")
    void getPlatformPanel_scopeDenied_readsNothing() {
        // GIVEN
        when(reportScopeResolver.resolve(null)).thenThrow(new AccessDeniedException("not ADMIN"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.getPlatformPanel());
        verify(cohortSummaryQuery, never()).getPlatformSummary(any());
    }

    @Test
    @DisplayName("getPlatformPanel - Given only open challenges, then the approval rate is null, never zero")
    void getPlatformPanel_noSettledChallenge_approvalRateIsNull() {
        // GIVEN
        when(cohortSummaryQuery.getPlatformSummary(ORGANIZATION))
                .thenReturn(List.of(enrollment("C-1", "S-1", RiskLevel.GREEN, 0, 0)));

        // WHEN
        TeacherPanelResponseDto panel = service.getPlatformPanel();

        // THEN
        assertNull(panel.getCourseApprovalRate());
    }

    @Test
    @DisplayName("getPlatformPanel - Given a rate with periodic decimals, then rounds it half up to two decimals")
    void getPlatformPanel_periodicRate_roundsHalfUpToTwoDecimals() {
        // GIVEN: 2 passed out of 3 settled
        when(cohortSummaryQuery.getPlatformSummary(ORGANIZATION))
                .thenReturn(List.of(enrollment("C-1", "S-1", RiskLevel.GREEN, 2, 1)));

        // WHEN
        TeacherPanelResponseDto panel = service.getPlatformPanel();

        // THEN
        assertEquals(0, new BigDecimal("66.67").compareTo(panel.getCourseApprovalRate()));
    }
}
