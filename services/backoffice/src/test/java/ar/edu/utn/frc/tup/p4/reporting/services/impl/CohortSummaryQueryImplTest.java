package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortRoster;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortSummaryQueryImplTest {

    private static final String COURSE_ID = "course-101";
    private static final String STUDENT_ID = "student-202";
    private static final OffsetDateTime FIXED_NOW = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private CohortRosterRepository cohortRosterRepository;

    @Mock
    private StudentActivitySummaryRepository studentActivitySummaryRepository;

    private CohortSummaryQueryImpl cohortSummaryQuery;

    @BeforeEach
    void setUp() {
        cohortSummaryQuery = new CohortSummaryQueryImpl(
                cohortRosterRepository,
                studentActivitySummaryRepository,
                new ModelMapper()
        );
    }

    @Test
    @DisplayName("getCohortSummary - Given valid course ID, when summaries exist, then returns mapped DTO list")
    void getCohortSummary_validCourseId_returnsMappedDtoList() {
        // GIVEN
        StudentActivitySummary summary1 = new StudentActivitySummary(
                COURSE_ID, STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, 10, 8, 2, 3, 1, 0, RiskLevel.GREEN, null, FIXED_NOW, null);
        StudentActivitySummary summary2 = new StudentActivitySummary(
                COURSE_ID, "student-203", TestOrganizations.ORGANIZATION_ID, FIXED_NOW.minusDays(12), 5, 1, 4, 1, 4, 2, RiskLevel.RED, "INACTIVITY_10_DAYS", FIXED_NOW, RiskLevel.YELLOW);

        when(studentActivitySummaryRepository.findByCourseId(COURSE_ID))
                .thenReturn(List.of(summary1, summary2));

        // WHEN
        List<StudentActivitySummaryDto> result = cohortSummaryQuery.getCohortSummary(COURSE_ID);

        // THEN
        assertNotNull(result);
        assertEquals(2, result.size());

        StudentActivitySummaryDto dto1 = result.get(0);
        assertEquals(COURSE_ID, dto1.getCourseId());
        assertEquals(STUDENT_ID, dto1.getStudentId());
        assertEquals(10, dto1.getAttempts());
        assertEquals(8, dto1.getPassed());
        assertEquals(2, dto1.getFailed());
        // Distinct from passed/failed, so a mix-up of the attempt and challenge counters fails
        assertEquals(3, dto1.getChallengesPassed());
        assertEquals(1, dto1.getChallengesFailed());
        assertEquals(0, dto1.getLivesExhausted());
        assertEquals(RiskLevel.GREEN, dto1.getRiskLevel());

        StudentActivitySummaryDto dto2 = result.get(1);
        assertEquals("student-203", dto2.getStudentId());
        assertEquals(RiskLevel.RED, dto2.getRiskLevel());
        assertEquals("INACTIVITY_10_DAYS", dto2.getRiskFactors());
        assertEquals(RiskLevel.YELLOW, dto2.getPreviousRiskLevel());

        verify(studentActivitySummaryRepository).findByCourseId(COURSE_ID);
    }

    @Test
    @DisplayName("getCohortSummary - Given null or blank course ID, then throws IllegalArgumentException")
    void getCohortSummary_blankOrNullCourseId_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortSummary(null));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortSummary("   "));
        verify(studentActivitySummaryRepository, never()).findByCourseId(any());
    }

    @Test
    @DisplayName("getPlatformSummary - Given enrollments of several courses, then maps every one in the order read")
    void getPlatformSummary_enrollmentsOfSeveralCourses_returnsEveryMappedDtoInOrder() {
        // GIVEN: the same student in two courses is one summary per enrollment
        StudentActivitySummary first = new StudentActivitySummary(
                COURSE_ID, STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, 10, 8, 2, 3, 1, 0, RiskLevel.GREEN, null, FIXED_NOW, null);
        StudentActivitySummary second = new StudentActivitySummary(
                "course-102", STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, 4, 1, 3, 1, 2, 1, RiskLevel.RED, null, FIXED_NOW, null);
        when(studentActivitySummaryRepository.findByOrganizationIdOrderByCourseIdAscStudentIdAsc(TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of(first, second));

        // WHEN
        List<StudentActivitySummaryDto> result = cohortSummaryQuery.getPlatformSummary(TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertEquals(2, result.size());
        assertEquals(COURSE_ID, result.get(0).getCourseId());
        assertEquals(RiskLevel.GREEN, result.get(0).getRiskLevel());
        assertEquals("course-102", result.get(1).getCourseId());
        assertEquals(STUDENT_ID, result.get(1).getStudentId());
        assertEquals(RiskLevel.RED, result.get(1).getRiskLevel());
        // The order comes from the query, so a refresh of the panel never reorders it.
        verify(studentActivitySummaryRepository).findByOrganizationIdOrderByCourseIdAscStudentIdAsc(TestOrganizations.ORGANIZATION_ID);
        verify(studentActivitySummaryRepository, never()).findAll();
    }

    @Test
    @DisplayName("getPlatformSummary - Given no enrollment, then returns an empty list, never null")
    void getPlatformSummary_noEnrollments_returnsEmptyList() {
        // GIVEN
        when(studentActivitySummaryRepository.findByOrganizationIdOrderByCourseIdAscStudentIdAsc(TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of());

        // WHEN
        List<StudentActivitySummaryDto> result = cohortSummaryQuery.getPlatformSummary(TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("getStudentSummary - Given existing course and student, then returns Optional with DTO")
    void getStudentSummary_existingStudent_returnsOptionalWithDto() {
        // GIVEN
        StudentActivitySummary summary = new StudentActivitySummary(
                COURSE_ID, STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, 15, 12, 3, 5, 2, 0, RiskLevel.GREEN, null, FIXED_NOW, null);

        when(studentActivitySummaryRepository.findByCourseIdAndStudentId(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(summary));

        // WHEN
        Optional<StudentActivitySummaryDto> result = cohortSummaryQuery.getStudentSummary(COURSE_ID, STUDENT_ID);

        // THEN
        assertTrue(result.isPresent());
        StudentActivitySummaryDto dto = result.get();
        assertEquals(COURSE_ID, dto.getCourseId());
        assertEquals(STUDENT_ID, dto.getStudentId());
        assertEquals(15, dto.getAttempts());
        assertEquals(12, dto.getPassed());
        assertEquals(3, dto.getFailed());
        assertEquals(5, dto.getChallengesPassed());
        assertEquals(2, dto.getChallengesFailed());
        assertEquals(RiskLevel.GREEN, dto.getRiskLevel());

        verify(studentActivitySummaryRepository).findByCourseIdAndStudentId(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("getStudentSummary - Given non-existing student, then returns empty Optional")
    void getStudentSummary_nonExistingStudent_returnsEmptyOptional() {
        // GIVEN
        when(studentActivitySummaryRepository.findByCourseIdAndStudentId(COURSE_ID, "unknown"))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<StudentActivitySummaryDto> result = cohortSummaryQuery.getStudentSummary(COURSE_ID, "unknown");

        // THEN
        assertFalse(result.isPresent());
        verify(studentActivitySummaryRepository).findByCourseIdAndStudentId(COURSE_ID, "unknown");
    }

    @Test
    @DisplayName("getStudentSummary - Given null or blank course or student ID, then throws IllegalArgumentException")
    void getStudentSummary_blankOrNullParams_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getStudentSummary(null, STUDENT_ID));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getStudentSummary("  ", STUDENT_ID));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getStudentSummary(COURSE_ID, null));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getStudentSummary(COURSE_ID, "  "));

        verify(studentActivitySummaryRepository, never()).findByCourseIdAndStudentId(any(), any());
    }

    @Test
    @DisplayName("getCohortSummaryByRiskLevel - Given valid course and risk level, then returns matching DTOs")
    void getCohortSummaryByRiskLevel_validRiskLevel_returnsMatchingDtos() {
        // GIVEN
        StudentActivitySummary summary = new StudentActivitySummary(
                COURSE_ID, STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, 20, 5, 15, 5, 15, 3, RiskLevel.RED, "FAILURE_RATE_60", FIXED_NOW, RiskLevel.YELLOW);

        when(studentActivitySummaryRepository.findByCourseIdAndRiskLevel(COURSE_ID, RiskLevel.RED))
                .thenReturn(List.of(summary));

        // WHEN
        List<StudentActivitySummaryDto> result = cohortSummaryQuery.getCohortSummaryByRiskLevel(COURSE_ID, RiskLevel.RED);

        // THEN
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(RiskLevel.RED, result.get(0).getRiskLevel());
        assertEquals("FAILURE_RATE_60", result.get(0).getRiskFactors());

        verify(studentActivitySummaryRepository).findByCourseIdAndRiskLevel(COURSE_ID, RiskLevel.RED);
    }

    @Test
    @DisplayName("getCohortSummaryByRiskLevel - Given null risk level or course ID, then throws IllegalArgumentException")
    void getCohortSummaryByRiskLevel_nullParams_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortSummaryByRiskLevel(null, RiskLevel.RED));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortSummaryByRiskLevel("  ", RiskLevel.RED));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortSummaryByRiskLevel(COURSE_ID, null));

        verify(studentActivitySummaryRepository, never()).findByCourseIdAndRiskLevel(any(), any());
    }

    @Test
    @DisplayName("getCohortRoster - Given valid course ID, then returns roster DTO list")
    void getCohortRoster_validCourseId_returnsRosterDtoList() {
        // GIVEN
        CohortRoster roster1 = new CohortRoster(COURSE_ID, STUDENT_ID, TestOrganizations.ORGANIZATION_ID, FIXED_NOW, "T02_SYNC");
        CohortRoster roster2 = new CohortRoster(COURSE_ID, "student-203", TestOrganizations.ORGANIZATION_ID, FIXED_NOW, "T02_MANUAL");

        when(cohortRosterRepository.findByCourseId(COURSE_ID))
                .thenReturn(List.of(roster1, roster2));

        // WHEN
        List<CohortRosterDto> result = cohortSummaryQuery.getCohortRoster(COURSE_ID);

        // THEN
        assertNotNull(result);
        assertEquals(2, result.size());

        assertEquals(COURSE_ID, result.get(0).getCourseId());
        assertEquals(STUDENT_ID, result.get(0).getStudentId());
        assertEquals("T02_SYNC", result.get(0).getSource());

        assertEquals(COURSE_ID, result.get(1).getCourseId());
        assertEquals("student-203", result.get(1).getStudentId());
        assertEquals("T02_MANUAL", result.get(1).getSource());

        verify(cohortRosterRepository).findByCourseId(COURSE_ID);
    }

    @Test
    @DisplayName("getCohortRoster - Given null or blank course ID, then throws IllegalArgumentException")
    void getCohortRoster_blankOrNullCourseId_throwsIllegalArgumentException() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortRoster(null));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.getCohortRoster("  "));

        verify(cohortRosterRepository, never()).findByCourseId(any());
    }

    @Test
    @DisplayName("isStudentEnrolled - Given enrolled student, then returns true")
    void isStudentEnrolled_enrolled_returnsTrue() {
        // GIVEN
        when(cohortRosterRepository.existsByCourseIdAndStudentId(COURSE_ID, STUDENT_ID))
                .thenReturn(true);

        // WHEN
        boolean result = cohortSummaryQuery.isStudentEnrolled(COURSE_ID, STUDENT_ID);

        // THEN
        assertTrue(result);
        verify(cohortRosterRepository).existsByCourseIdAndStudentId(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("isStudentEnrolled - Given non-enrolled student, then returns false")
    void isStudentEnrolled_notEnrolled_returnsFalse() {
        // GIVEN
        when(cohortRosterRepository.existsByCourseIdAndStudentId(COURSE_ID, "unknown"))
                .thenReturn(false);

        // WHEN
        boolean result = cohortSummaryQuery.isStudentEnrolled(COURSE_ID, "unknown");

        // THEN
        assertFalse(result);
        verify(cohortRosterRepository).existsByCourseIdAndStudentId(COURSE_ID, "unknown");
    }

    @Test
    @DisplayName("isStudentEnrolled - Given null or blank parameters, then returns false without querying repository")
    void isStudentEnrolled_blankOrNullParams_returnsFalse() {
        // GIVEN / WHEN / THEN
        assertFalse(cohortSummaryQuery.isStudentEnrolled(null, STUDENT_ID));
        assertFalse(cohortSummaryQuery.isStudentEnrolled("  ", STUDENT_ID));
        assertFalse(cohortSummaryQuery.isStudentEnrolled(COURSE_ID, null));
        assertFalse(cohortSummaryQuery.isStudentEnrolled(COURSE_ID, "  "));

        verify(cohortRosterRepository, never()).existsByCourseIdAndStudentId(any(), any());
    }

    @Test
    @DisplayName("hasCohortSummary asks the database for one row of the course")
    void hasCohortSummary_allStudents_asksForOneRow() {
        // GIVEN
        when(studentActivitySummaryRepository.existsByCourseId(COURSE_ID)).thenReturn(true);

        // WHEN / THEN
        assertTrue(cohortSummaryQuery.hasCohortSummary(" " + COURSE_ID + " ", false));
        verify(studentActivitySummaryRepository, never()).findByCourseId(any());
    }

    @Test
    @DisplayName("hasCohortSummary counts only yellow and red students when asked for those at risk")
    void hasCohortSummary_onlyAtRisk_asksForYellowAndRed() {
        // GIVEN
        when(studentActivitySummaryRepository.existsByCourseIdAndRiskLevelIn(COURSE_ID,
                List.of(RiskLevel.RED, RiskLevel.YELLOW))).thenReturn(false);

        // WHEN / THEN
        assertFalse(cohortSummaryQuery.hasCohortSummary(COURSE_ID, true));
        verify(studentActivitySummaryRepository, never()).existsByCourseId(any());
    }

    @Test
    @DisplayName("hasCohortSummary rejects a blank course")
    void hasCohortSummary_blankCourse_throws() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.hasCohortSummary(" ", false));
        assertThrows(IllegalArgumentException.class, () -> cohortSummaryQuery.hasCohortSummary(null, true));
    }
}
