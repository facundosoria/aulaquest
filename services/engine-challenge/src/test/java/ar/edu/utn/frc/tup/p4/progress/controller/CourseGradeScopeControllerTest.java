package ar.edu.utn.frc.tup.p4.progress.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeScopeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Conversion of the body scope into the filters the course grade queries use. */
class CourseGradeScopeControllerTest {
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID MANDATORY = UUID.randomUUID();

    @Test
    @DisplayName("No body means the same filters as a GET without parameters")
    void noBodyIsEmptyFilters() {
        assertThat(CourseGradeScopeController.filters(null, true)).isEqualTo(CourseGradeFilters.empty());
        assertThat(CourseGradeScopeController.filters(null, false)).isEqualTo(CourseGradeFilters.empty());
    }

    @Test
    @DisplayName("A body with every field null is the same as no body")
    void allNullBodyIsEmptyFilters() {
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(null, null, null, null, null);

        assertThat(CourseGradeScopeController.filters(scope, true)).isEqualTo(CourseGradeFilters.empty());
    }

    @Test
    @DisplayName("A cohort view keeps every field of the body")
    void cohortViewKeepsEveryField() {
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(
                List.of(STUDENT), List.of(CHALLENGE), List.of(MANDATORY), CourseGradeRule.AVERAGE_ALL, 70);

        CourseGradeFilters filters = CourseGradeScopeController.filters(scope, true);

        assertThat(filters.studentIds()).containsExactly(STUDENT);
        assertThat(filters.challengeIds()).containsExactly(CHALLENGE);
        assertThat(filters.mandatoryChallengeIds()).containsExactly(MANDATORY);
        assertThat(filters.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(filters.approvalThreshold()).isEqualTo(70);
    }

    @Test
    @DisplayName("A single-student view drops the roster and keeps the rest")
    void singleStudentViewDropsTheRoster() {
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(
                List.of(STUDENT), List.of(CHALLENGE), List.of(MANDATORY), CourseGradeRule.AVERAGE_MANDATORY, 55);

        CourseGradeFilters filters = CourseGradeScopeController.filters(scope, false);

        assertThat(filters.studentIds()).isEmpty();
        assertThat(filters.challengeIds()).containsExactly(CHALLENGE);
        assertThat(filters.mandatoryChallengeIds()).containsExactly(MANDATORY);
        assertThat(filters.rule()).isEqualTo(CourseGradeRule.AVERAGE_MANDATORY);
        assertThat(filters.approvalThreshold()).isEqualTo(55);
    }

    @Test
    @DisplayName("Repeated identifiers are kept once and in their first order")
    void repeatedIdentifiersAreKeptOnce() {
        UUID other = UUID.randomUUID();
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(
                List.of(STUDENT, STUDENT), List.of(CHALLENGE, other, CHALLENGE), null, null, null);

        CourseGradeFilters filters = CourseGradeScopeController.filters(scope, true);

        assertThat(filters.studentIds()).containsExactly(STUDENT);
        assertThat(filters.challengeIds()).containsExactly(CHALLENGE, other);
        assertThat(filters.mandatoryChallengeIds()).isEmpty();
    }

    @Test
    @DisplayName("The body form and the query form produce the same filters")
    void bodyAndQueryFormsAgree() {
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(
                List.of(STUDENT), List.of(CHALLENGE), List.of(MANDATORY), CourseGradeRule.AVERAGE_ALL, 60);

        assertThat(CourseGradeScopeController.filters(scope, true)).isEqualTo(CourseGradeFilters.of(
                List.of(STUDENT), List.of(CHALLENGE), List.of(MANDATORY), CourseGradeRule.AVERAGE_ALL, 60));
    }

    @Test
    @DisplayName("The body allows the same number of identifiers as the query form")
    void bodyLimitMatchesTheQueryForm() {
        assertThat(CourseGradeScopeRequest.MAX_SCOPE_IDS).isEqualTo(200);
        assertThat(CourseGradeScopeRequest.MIN_THRESHOLD).isZero();
        assertThat(CourseGradeScopeRequest.MAX_THRESHOLD).isEqualTo(100);
    }

    @Test
    @DisplayName("Controller routes service and person callers across all six scope endpoints")
    void controllerDelegatesAllScopeEndpoints() {
        CourseGradeQueries queries = mock(CourseGradeQueries.class);
        CourseGradeScopeController controller = new CourseGradeScopeController(queries);
        UUID courseId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();

        TestingAuthenticationToken serviceAuth = new TestingAuthenticationToken(
                "roadmap-service", null, List.of(new SimpleGrantedAuthority(
                        CourseGradeScopeController.GRADES_ROSTER_SCOPE)));
        serviceAuth.setDetails(GatewayPrincipal.service(orgId));

        TestingAuthenticationToken personAuth = new TestingAuthenticationToken(
                callerId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
        personAuth.setDetails(GatewayPrincipal.user(orgId));

        CourseGradesResponse gradesResponse = mock(CourseGradesResponse.class);
        CourseGradeMatrixResponse matrixResponse = mock(CourseGradeMatrixResponse.class);
        CourseGradeResponse studentGrade = mock(CourseGradeResponse.class);
        CourseGradeBreakdownResponse breakdown = mock(CourseGradeBreakdownResponse.class);

        CourseGradeFilters secondPage = CourseGradeFilters.empty().withRosterPage(2, 50);
        when(queries.getCourseGradesForService(orgId, courseId, secondPage))
                .thenReturn(gradesResponse);
        when(queries.getCourseGrades(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, CourseGradeFilters.empty()))
                .thenReturn(gradesResponse);
        when(queries.getCourseGradeMatrix(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId,
                CourseGradeFilters.empty())).thenReturn(matrixResponse);
        when(queries.getStudentGrade(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, STUDENT,
                CourseGradeFilters.empty())).thenReturn(studentGrade);
        when(queries.getStudentGrade(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, null,
                CourseGradeFilters.empty())).thenReturn(studentGrade);
        when(queries.getStudentGradeBreakdown(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, STUDENT,
                CourseGradeFilters.empty())).thenReturn(breakdown);
        when(queries.getStudentGradeBreakdown(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, null,
                CourseGradeFilters.empty())).thenReturn(breakdown);

        int size = CourseGradeFilters.MAX_ROSTER_PAGE_SIZE;
        assertThat(controller.queryCourseGrades(courseId, null, 2, 50, serviceAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.queryCourseGrades(courseId, null, 0, size, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.queryCourseGradeMatrix(courseId, null, 0, size, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.queryStudentGrade(courseId, STUDENT, null, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.queryOwnGrade(courseId, null, personAuth).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(controller.queryStudentGradeBreakdown(courseId, STUDENT, null, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(controller.queryOwnGradeBreakdown(courseId, null, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        verify(queries).getCourseGradesForService(orgId, courseId, secondPage);
        verify(queries).getCourseGrades(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId,
                CourseGradeFilters.empty());
    }

    @Test
    @DisplayName("The summary body keeps its scope and the enrolled count, so it answers like the GET form")
    void summaryBodyKeepsTheScopeAndTheEnrolledCount() {
        CourseGradeQueries queries = mock(CourseGradeQueries.class);
        CourseGradeScopeController controller = new CourseGradeScopeController(queries);
        UUID courseId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        TestingAuthenticationToken personAuth = new TestingAuthenticationToken(
                callerId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
        personAuth.setDetails(GatewayPrincipal.user(orgId));
        CourseGradeScopeRequest scope = new CourseGradeScopeRequest(
                null, List.of(CHALLENGE, MANDATORY), List.of(MANDATORY), null, null);
        CourseGradeFilters expected = CourseGradeFilters.of(
                null, List.of(CHALLENGE, MANDATORY), List.of(MANDATORY), null, null).withEnrolledCount(30);
        CourseGradeSummaryResponse summary = mock(CourseGradeSummaryResponse.class);
        when(queries.getCourseGradeSummary(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, expected))
                .thenReturn(summary);

        var response = controller.queryCourseGradeSummary(courseId, scope, 30, personAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(summary);
        verify(queries).getCourseGradeSummary(callerId, List.of("ROLE_PROFESSOR"), orgId, courseId, expected);
    }

    @Test
    @DisplayName("A summary without body or enrolled count reads with empty filters")
    void summaryWithoutBodyReadsWithEmptyFilters() {
        CourseGradeQueries queries = mock(CourseGradeQueries.class);
        CourseGradeScopeController controller = new CourseGradeScopeController(queries);
        UUID courseId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        TestingAuthenticationToken personAuth = new TestingAuthenticationToken(
                callerId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_GESTOR")));
        personAuth.setDetails(GatewayPrincipal.user(orgId));
        CourseGradeFilters expected = CourseGradeFilters.empty().withEnrolledCount(null);
        when(queries.getCourseGradeSummary(callerId, List.of("ROLE_GESTOR"), orgId, courseId, expected))
                .thenReturn(mock(CourseGradeSummaryResponse.class));

        assertThat(controller.queryCourseGradeSummary(courseId, null, null, personAuth).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(queries).getCourseGradeSummary(callerId, List.of("ROLE_GESTOR"), orgId, courseId, expected);
    }

    @Test
    @DisplayName("Invalid caller identity fails with InvalidIdentityException and null authorities map to empty")
    void invalidCallerIdentityAndNullAuthorities() {
        CourseGradeQueries queries = mock(CourseGradeQueries.class);
        CourseGradeScopeController controller = new CourseGradeScopeController(queries);
        UUID courseId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();

        Authentication badIdentity = mock(Authentication.class);
        when(badIdentity.getName()).thenReturn("not-a-uuid");

        int size = CourseGradeFilters.MAX_ROSTER_PAGE_SIZE;
        assertThatThrownBy(() -> controller.queryCourseGradeMatrix(courseId, null, 0, size, badIdentity))
                .isInstanceOf(InvalidIdentityException.class);

        UUID callerId = UUID.randomUUID();
        Authentication nullAuthorities = mock(Authentication.class);
        when(nullAuthorities.getName()).thenReturn(callerId.toString());
        when(nullAuthorities.getDetails()).thenReturn(GatewayPrincipal.user(orgId));
        when(nullAuthorities.getAuthorities()).thenReturn(null);
        when(queries.getCourseGradeMatrix(callerId, List.of(), orgId, courseId, CourseGradeFilters.empty()))
                .thenReturn(mock(CourseGradeMatrixResponse.class));

        assertThat(controller.queryCourseGradeMatrix(courseId, null, 0, size, nullAuthorities).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        verify(queries).getCourseGradeMatrix(callerId, List.of(), orgId, courseId, CourseGradeFilters.empty());
    }
}
