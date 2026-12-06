package ar.edu.utn.frc.tup.p4.progress.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryFilterState;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistoryPaginationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.AttemptHistorySummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryStudentsResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentAttemptHistoryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Unit tests for {@link CourseGradeController} verifying all REST endpoints,
 * query parameter normalizations, identity validations and edge cases.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CourseGradeController Unit Tests")
class CourseGradeControllerTest {

    @Mock
    private CourseGradeQueries courseGradeQueries;

    @InjectMocks
    private CourseGradeController controller;

    private UUID professorId;
    private UUID studentId;
    private UUID courseId;
    private UUID challengeId;
    private Authentication auth;

    @BeforeEach
    void setUp() {
        professorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        auth = organized(new TestingAuthenticationToken(professorId.toString(), "credentials", "ROLE_PROFESSOR"));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    @DisplayName("getCourseGrades: returns 200 OK with cohort grades using explicit filters")
    void getCourseGradesReturnsGradesWithFilters() {
        CourseGradesResponse expected = new CourseGradesResponse(
                courseId, LocalDateTime.now(), CourseGradeRule.AVERAGE_ALL, 70, List.of(), 0);

        when(courseGradeQueries.getCourseGrades(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradesResponse> response = controller.getCourseGrades(
                courseId, List.of(challengeId), List.of(challengeId), CourseGradeRule.AVERAGE_ALL, 70, new RosterPageParams(List.of(studentId), 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getCourseGrades(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("getCourseGrades: returns 200 OK with cohort grades using null filters")
    void getCourseGradesReturnsGradesWithNullFilters() {
        CourseGradesResponse expected = new CourseGradesResponse(
                courseId, LocalDateTime.now(), CourseGradeRule.AVERAGE_ALL, 60, List.of(), 0);

        when(courseGradeQueries.getCourseGrades(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradesResponse> response = controller.getCourseGrades(
                courseId, null, null, null, null, new RosterPageParams(null, 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
    }

    @Test
    @DisplayName("getCourseGradeSummary: returns 200 OK with cohort grade summary")
    void getCourseGradeSummaryReturnsSummary() {
        CourseGradeSummaryStudentsResponse students = new CourseGradeSummaryStudentsResponse(1, 1, 0, 0, 0, 0);
        CourseGradeSummaryResponse expected = new CourseGradeSummaryResponse(
                courseId, Instant.now(), CourseGradeSummaryStatus.AVAILABLE, CourseGradeRule.AVERAGE_MANDATORY,
                60, students, null, List.of());

        when(courseGradeQueries.getCourseGradeSummary(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradeSummaryResponse> response = controller.getCourseGradeSummary(
                courseId, List.of(challengeId), null, CourseGradeRule.AVERAGE_MANDATORY, 60,
                new GradeSummaryScopeParams(List.of(studentId), null), auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getCourseGradeSummary(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("getStudentGrade: returns 200 OK with single student grade")
    void getStudentGradeReturnsStudentGrade() {
        CourseGradeResponse expected = new CourseGradeResponse(
                studentId, BigDecimal.valueOf(85.5), CourseGradeStatus.APPROVED,
                CourseGradeRule.AVERAGE_ALL, 70, 5, 4, 3, 3, 0,
                LocalDateTime.now());

        when(courseGradeQueries.getStudentGrade(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(studentId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradeResponse> response = controller.getStudentGrade(
                courseId, studentId, List.of(challengeId), null, CourseGradeRule.AVERAGE_ALL, 70, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getStudentGrade(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(studentId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("getStudentGradeBreakdown: returns 200 OK with student attempt breakdown")
    void getStudentGradeBreakdownReturnsBreakdown() {
        CourseGradeBreakdownResponse expected = new CourseGradeBreakdownResponse(
                studentId, BigDecimal.valueOf(90.0), CourseGradeStatus.APPROVED,
                CourseGradeRule.AVERAGE_MANDATORY, 70, LocalDateTime.now(), List.of());

        when(courseGradeQueries.getStudentGradeBreakdown(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(studentId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradeBreakdownResponse> response = controller.getStudentGradeBreakdown(
                courseId, studentId, null, null, null, null, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getStudentGradeBreakdown(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(studentId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("getCourseGradeMatrix: returns 200 OK with matrix response")
    void getCourseGradeMatrixReturnsMatrix() {
        CourseGradeMatrixResponse expected = new CourseGradeMatrixResponse(
                courseId, LocalDateTime.now(), CourseGradeRule.AVERAGE_ALL, 70, List.of(), List.of(), 0L);

        when(courseGradeQueries.getCourseGradeMatrix(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradeMatrixResponse> response = controller.getCourseGradeMatrix(
                courseId, List.of(challengeId), null, CourseGradeRule.AVERAGE_ALL, 70, new RosterPageParams(List.of(studentId), 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getCourseGradeMatrix(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("extractUserId: throws InvalidIdentityException when Authentication is null")
    void extractUserIdThrowsWhenAuthIsNull() {
        assertThatThrownBy(() -> controller.getCourseGrades(
                courseId, null, null, null, null, new RosterPageParams(null, 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), null))
                .isInstanceOf(InvalidIdentityException.class);
    }

    @Test
    @DisplayName("extractUserId: throws InvalidIdentityException when Authentication name is not UUID")
    void extractUserIdThrowsWhenAuthNameIsNotUUID() {
        Authentication invalidAuth = new TestingAuthenticationToken("not-a-valid-uuid", "creds");

        assertThatThrownBy(() -> controller.getCourseGrades(
                courseId, null, null, null, null, new RosterPageParams(null, 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), invalidAuth))
                .isInstanceOf(InvalidIdentityException.class);
    }

    @Test
    @DisplayName("extractRoles: returns empty list when authorities are null")
    void extractRolesHandlesNullAuthorities() {
        Authentication mockAuth = org.mockito.Mockito.mock(Authentication.class);
        when(mockAuth.getName()).thenReturn(professorId.toString());
        when(mockAuth.getAuthorities()).thenReturn(null);
        when(mockAuth.getDetails()).thenReturn(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));

        CourseGradesResponse expected = new CourseGradesResponse(
                courseId, LocalDateTime.now(), CourseGradeRule.AVERAGE_ALL, 60, List.of(), 0);

        when(courseGradeQueries.getCourseGrades(
                eq(professorId), eq(List.of()), any(), eq(courseId), any(CourseGradeFilters.class)))
                .thenReturn(expected);

        ResponseEntity<CourseGradesResponse> response = controller.getCourseGrades(
                courseId, null, null, null, null, new RosterPageParams(null, 0, CourseGradeFilters.MAX_ROSTER_PAGE_SIZE), mockAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(courseGradeQueries).getCourseGrades(
                eq(professorId), eq(List.of()), any(), eq(courseId), any(CourseGradeFilters.class));
    }

    @Test
    @DisplayName("getOwnAttemptHistory: returns 200 OK with paged attempt history for authenticated student")
    void getOwnAttemptHistoryReturns200WithPagedHistory() {
        StudentAttemptHistoryResponse expected = new StudentAttemptHistoryResponse(
                List.of(),
                new AttemptHistoryPaginationResponse(0, 8, 0, 0),
                new AttemptHistorySummaryResponse(
                        studentId, BigDecimal.valueOf(80), CourseGradeStatus.APPROVED,
                        CourseGradeRule.AVERAGE_ALL, 70, LocalDateTime.now(), 5, 4, 2, 2, 0, 100, BigDecimal.valueOf(50)),
                null,
                true,
                LocalDateTime.now());

        when(courseGradeQueries.getOwnAttemptHistory(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), any(AttemptHistoryQuery.class)))
                .thenReturn(expected);

        ResponseEntity<StudentAttemptHistoryResponse> response = controller.getOwnAttemptHistory(
                courseId, new AttemptHistoryParams(0, 8, "test", "passed", ChallengeType.THEORETICAL, challengeId), auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(courseGradeQueries).getOwnAttemptHistory(
                eq(professorId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId),
                eq(new AttemptHistoryQuery(0, 8, "test", AttemptHistoryFilterState.PASSED, ChallengeType.THEORETICAL, challengeId)));
    }

    @Test
    @DisplayName("getOwnAttemptHistory: throws ValidationException on invalid state filter")
    void getOwnAttemptHistoryThrowsOnInvalidState() {
        assertThatThrownBy(() -> controller.getOwnAttemptHistory(
                courseId, new AttemptHistoryParams(null, null, null, "invalid_state", null, null), auth))
                .isInstanceOf(ValidationException.class);
    }

    private static Authentication organized(AbstractAuthenticationToken authentication) {
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
