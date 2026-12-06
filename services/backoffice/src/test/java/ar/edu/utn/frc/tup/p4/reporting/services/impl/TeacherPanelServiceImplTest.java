package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.CohortLivesConfigPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class TeacherPanelServiceImplTest {

    private static final String COURSE_ID = "CS-101";

    @Mock
    private CohortSummaryQuery cohortSummaryQuery;

    @Mock
    private ReportScopeResolver reportScopeResolver;

    @Mock
    private Authentication authentication;

    @Mock
    private CohortLivesConfigPort cohortLivesConfigPort;

    private TeacherPanelServiceImpl teacherPanelService;

    @BeforeEach
    void setUp() {
        teacherPanelService = new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.of(reportScopeResolver),
                cohortLivesConfigPort);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getTeacherPanel calculates risk distribution and approval rate correctly")
    void getTeacherPanel_success() {

        StudentActivitySummaryDto student1 = StudentActivitySummaryDto.builder()
                .studentId("std-1")
                .courseId(COURSE_ID)
                .attempts(10)
                .passed(8)
                .failed(2)
                .challengesPassed(8)
                .challengesFailed(2)
                .riskLevel(RiskLevel.GREEN)
                .build();

        StudentActivitySummaryDto student2 = StudentActivitySummaryDto.builder()
                .studentId("std-2")
                .courseId(COURSE_ID)
                .attempts(10)
                .passed(4)
                .failed(6)
                .challengesPassed(4)
                .challengesFailed(6)
                .riskLevel(RiskLevel.YELLOW)
                .build();

        StudentActivitySummaryDto student3 = StudentActivitySummaryDto.builder()
                .studentId("std-3")
                .courseId(COURSE_ID)
                .attempts(10)
                .passed(2)
                .failed(8)
                .challengesPassed(2)
                .challengesFailed(8)
                .riskLevel(RiskLevel.RED)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID))
                .thenReturn(List.of(student1, student2, student3));

        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        assertNotNull(response);
        assertEquals(COURSE_ID, response.getCourseId());
        assertEquals(3, response.getStudents().size());

        verify(reportScopeResolver).resolve(COURSE_ID);

        // Settled challenges = 30, passed = 14 -> 14/30 = 46.67%
        assertEquals(new BigDecimal("46.67"), response.getCourseApprovalRate());
        assertEquals(1L, response.getRiskDistribution().get(RiskLevel.GREEN));
        assertEquals(1L, response.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(1L, response.getRiskDistribution().get(RiskLevel.RED));
    }

    @Test
    @DisplayName("getTeacherPanel returns null approval rate when course has zero attempts")
    void getTeacherPanel_zeroAttempts_nullApprovalRate() {

        StudentActivitySummaryDto student1 = StudentActivitySummaryDto.builder()
                .studentId("std-1")
                .courseId(COURSE_ID)
                .attempts(0)
                .passed(0)
                .failed(0)
                .riskLevel(RiskLevel.GREEN)
                .build();

        when(cohortSummaryQuery.getCohortSummary(COURSE_ID))
                .thenReturn(List.of(student1));

        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        assertNotNull(response);
        assertNull(response.getCourseApprovalRate());
        assertEquals(1L, response.getRiskDistribution().get(RiskLevel.GREEN));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.RED));
    }

    @Test
    @DisplayName("getTeacherPanel handles empty cohort gracefully")
    void getTeacherPanel_emptyCohort() {
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        assertNotNull(response);
        assertEquals(0, response.getStudents().size());
        assertNull(response.getCourseApprovalRate());
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.GREEN));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.RED));
    }

    @Test
    @DisplayName("getTeacherPanel returns an empty panel for a registered cohort without students")
    void getTeacherPanel_registeredCohortWithoutStudents_returnsEmptyPanel() {
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        assertEquals(COURSE_ID, response.getCourseId());
        assertEquals(0, response.getStudents().size());
    }

    @Test
    @DisplayName("getTeacherPanel without resolver throws 404 NOT_FOUND when cohort roster is empty")
    void getTeacherPanel_noResolver_emptyRoster_throwsNotFound() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin-1", null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(cohortSummaryQuery.getCohortRoster(COURSE_ID)).thenReturn(List.of());
        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> serviceWithoutResolver.getTeacherPanel(COURSE_ID));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    @DisplayName("getTeacherPanel without resolver throws 403 AccessDenied for non-admin user")
    void getTeacherPanel_noResolver_nonAdmin_throwsAccessDenied() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("prof-1", null,
                        List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))));

        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);

        assertThrows(AccessDeniedException.class,
                () -> serviceWithoutResolver.getTeacherPanel(COURSE_ID));
    }

    @Test
    @DisplayName("getTeacherPanel without resolver allows access for ROLE_ADMIN")
    void getTeacherPanel_noResolver_admin_allowed() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin-1", null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);

        CohortRosterDto roster = CohortRosterDto.builder().courseId(COURSE_ID).studentId("std-1").build();
        when(cohortSummaryQuery.getCohortRoster(COURSE_ID)).thenReturn(List.of(roster));
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        TeacherPanelResponseDto response = serviceWithoutResolver.getTeacherPanel(COURSE_ID);
        assertNotNull(response);
        assertEquals(COURSE_ID, response.getCourseId());
    }

    @Test
    @DisplayName("getTeacherPanel handles null summary list defensively without NPE")
    void getTeacherPanel_nullCohortSummary_handlesDefensively() {
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(null);

        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        assertNotNull(response);
        assertEquals(0, response.getStudents().size());
        assertNull(response.getCourseApprovalRate());
    }

    @Test
    @DisplayName("getTeacherPanel throws IllegalArgumentException when courseId is null or blank")
    void getTeacherPanel_invalidCourseId() {
        assertThrows(IllegalArgumentException.class, () -> teacherPanelService.getTeacherPanel(null));
        assertThrows(IllegalArgumentException.class, () -> teacherPanelService.getTeacherPanel("   "));
    }

    @Test
    @DisplayName("getTeacherPanel without resolver and without authentication throws 403 AccessDenied")
    void getTeacherPanel_noResolver_noAuthentication_throwsAccessDenied() {
        // GIVEN
        SecurityContextHolder.clearContext();
        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> serviceWithoutResolver.getTeacherPanel(COURSE_ID));
    }

    @Test
    @DisplayName("getTeacherPanel without resolver and with null authorities throws 403 AccessDenied")
    void getTeacherPanel_noResolver_nullAuthorities_throwsAccessDenied() {
        // GIVEN
        when(authentication.getAuthorities()).thenReturn(null);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> serviceWithoutResolver.getTeacherPanel(COURSE_ID));
    }

    @Test
    @DisplayName("getTeacherPanel without resolver allows access for a plain ADMIN authority")
    void getTeacherPanel_noResolver_plainAdmin_allowed() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin-1", null,
                        List.of(new SimpleGrantedAuthority("ADMIN"))));
        TeacherPanelServiceImpl serviceWithoutResolver =
                new TeacherPanelServiceImpl(cohortSummaryQuery, Optional.empty(), cohortLivesConfigPort);
        CohortRosterDto roster = CohortRosterDto.builder().courseId(COURSE_ID).studentId("std-1").build();
        when(cohortSummaryQuery.getCohortRoster(COURSE_ID)).thenReturn(List.of(roster));
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        TeacherPanelResponseDto response = serviceWithoutResolver.getTeacherPanel(COURSE_ID);

        // THEN
        assertNotNull(response);
        assertEquals(COURSE_ID, response.getCourseId());
    }

    @Test
    @DisplayName("getTeacherPanel does not read the roster when the resolver vouches for the cohort")
    void getTeacherPanel_withResolver_doesNotRequireRoster() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(null);

        // WHEN
        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        // THEN
        assertEquals(0, response.getStudents().size());
        verify(cohortSummaryQuery, never()).getCohortRoster(COURSE_ID);
    }

    @Test
    @DisplayName("getTeacherPanel tolerates a student whose attempts, passed and risk level are null")
    void getTeacherPanel_studentWithNullFields_handledWithoutNpe() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID))
                .thenReturn(List.of(new StudentActivitySummaryDto()));

        // WHEN
        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        // THEN
        assertNotNull(response);
        assertNull(response.getCourseApprovalRate());
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.GREEN));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.YELLOW));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.RED));
    }

    @Test
    @DisplayName("getTeacherPanel trims the course id before resolving and querying")
    void getTeacherPanel_courseIdWithWhitespace_isTrimmed() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());

        // WHEN
        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel("  " + COURSE_ID + "  ");

        // THEN
        assertEquals(COURSE_ID, response.getCourseId());
        verify(reportScopeResolver).resolve(COURSE_ID);
        verify(cohortSummaryQuery).getCohortSummary(COURSE_ID);
    }

    @Test
    @DisplayName("getTeacherPanel counts every student when they all share the same risk level")
    void getTeacherPanel_allStudentsSameRiskLevel_countsAll() {
        // GIVEN
        StudentActivitySummaryDto red1 = StudentActivitySummaryDto.builder()
                .studentId("std-1").attempts(4).passed(1).riskLevel(RiskLevel.RED).build();
        StudentActivitySummaryDto red2 = StudentActivitySummaryDto.builder()
                .studentId("std-2").attempts(4).passed(1).riskLevel(RiskLevel.RED).build();
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of(red1, red2));

        // WHEN
        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(COURSE_ID);

        // THEN
        assertEquals(2L, response.getRiskDistribution().get(RiskLevel.RED));
        assertEquals(0L, response.getRiskDistribution().get(RiskLevel.GREEN));
    }

    @Test
    @DisplayName("getTeacherPanel adds the effective PAR-12 of the cohort once, for the whole cohort")
    void getTeacherPanel_livesConfigResolved_addsItAtCohortLevel() {
        // GIVEN
        when(cohortSummaryQuery.getCohortSummary(COURSE_ID)).thenReturn(List.of());
        CohortLivesConfigDto lives = CohortLivesConfigDto.builder()
                .initialLives(4).maxLives(5).source(LivesConfigSource.COHORT).build();
        when(cohortLivesConfigPort.resolve(COURSE_ID)).thenReturn(lives);

        // WHEN
        TeacherPanelResponseDto response = teacherPanelService.getTeacherPanel(" " + COURSE_ID + " ");

        // THEN
        assertSame(lives, response.getLivesConfig());
        verify(cohortLivesConfigPort).resolve(COURSE_ID);
    }

    @Test
    @DisplayName("getTeacherPanel never resolves the PAR-12 of a course that does not exist")
    void getTeacherPanel_courseNotFound_doesNotResolveLivesConfig() {
        // GIVEN
        when(reportScopeResolver.resolve(COURSE_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found"));

        // WHEN
        assertThrows(ResponseStatusException.class, () -> teacherPanelService.getTeacherPanel(COURSE_ID));

        // THEN
        verify(cohortLivesConfigPort, never()).resolve(anyString());
    }

    @Test
    @DisplayName("getTeacherPanel never resolves the PAR-12 for a caller without access")
    void getTeacherPanel_accessDenied_doesNotResolveLivesConfig() {
        // GIVEN
        when(reportScopeResolver.resolve(COURSE_ID)).thenThrow(new AccessDeniedException("denied"));

        // WHEN
        assertThrows(AccessDeniedException.class, () -> teacherPanelService.getTeacherPanel(COURSE_ID));

        // THEN
        verify(cohortLivesConfigPort, never()).resolve(anyString());
    }
}
