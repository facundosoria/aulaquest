package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseConflictException;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationStatusException;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortArchiveConflictException;
import ar.edu.utn.frc.tup.p4.services.studentRoster.RosterDuplicateException;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRuleException;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Covers the handlers whose exceptions the API cannot raise through a real
 * request: the gateway builds the identity from the very header the endpoints
 * require, and a missing path variable means the mapping and the handler
 * declaration disagree. They stay mapped so a future endpoint that can trigger
 * them still answers with the documented problem.
 */
class ApiExceptionHandlerMappingTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private final MockHttpServletRequest request =
            new MockHttpServletRequest("GET", "/api/course/contract-test");

    @Test
    void mapsALostRosterRaceToBadRequestAndKeepsTheMessage() {
        ProblemDetail problem = handler.handleRosterDuplicate(
                new RosterDuplicateException("The student is already enrolled in the cohort",
                        new IllegalStateException("uq_student_roster_active_email")),
                request);
        assertEquals(HttpStatus.BAD_REQUEST, HttpStatus.valueOf(problem.getStatus()));
        assertEquals("COURSE_STUDENT_ALREADY_ENROLLED", problem.getProperties().get("code"));
        assertEquals("The student is already enrolled in the cohort", problem.getDetail());
        assertEquals(ErrorTypes.VALIDATION, problem.getType());
    }

    @Test
    void mapsBackofficeClientErrorsToTheirStatusAndProblemType() {
        ProblemDetail problem = handler.handleBackofficeParameterException(
                new BackofficeParameterException("Backoffice rejected parameter validation", HttpStatus.NOT_FOUND),
                request);

        assertEquals(HttpStatus.NOT_FOUND.value(), problem.getStatus());
        assertEquals(ErrorTypes.RESOURCE_NOT_FOUND, problem.getType());
        assertEquals("NOT_FOUND", problem.getProperties().get("code"));
        assertEquals("Backoffice rejected the parameter request", problem.getDetail());
    }

    @Test
    void mapsBackofficeFailuresToRetryableServiceUnavailableProblems() {
        ProblemDetail problem = handler.handleBackofficeParameterException(
                new BackofficeParameterException("Backoffice is unavailable", HttpStatus.INTERNAL_SERVER_ERROR),
                request);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), problem.getStatus());
        assertEquals(ErrorTypes.SERVICE_UNAVAILABLE, problem.getType());
        assertEquals("SERVICE_UNAVAILABLE", problem.getProperties().get("code"));
    }

    @Test
    void mapsDatabaseOptimisticConflictToTheDocumentedError() {
        ProblemDetail problem = handler.handleOptimisticConflict(
                new OptimisticLockingFailureException("Concurrent write"), request);
        assertEquals(409, problem.getStatus());
        assertEquals("CONFLICT", problem.getProperties().get("code"));
        assertEquals(ErrorTypes.CONFLICT, problem.getType());
        assertEquals("The resource was modified; reload before applying your changes again",
                problem.getDetail());
    }

    @Test
    void mapsContentOptimisticConflictToTheContentMessage() {
        ProblemDetail problem = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException(CourseContent.class, "content-id"), request);

        assertEquals("Content was modified; reload before applying your changes again", problem.getDetail());
    }

    @Test
    void mapsARealContentConflictBuiltFromTheJpaEntityName() {
        // Hibernate translates a stale entity with its JPA entity name, which is
        // the simple class name unless @Entity(name = ...) changes it.
        ProblemDetail problem = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException("CourseContent", "content-id"), request);

        assertEquals("Content was modified; reload before applying your changes again", problem.getDetail());
    }

    @Test
    void mapsContentConflictBuiltFromTheFullyQualifiedName() {
        ProblemDetail problem = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException(CourseContent.class.getName(), "content-id"), request);

        assertEquals("Content was modified; reload before applying your changes again", problem.getDetail());
    }

    @Test
    void keepsTheSectionMessageForAnotherEntity() {
        ProblemDetail problem = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException("CourseSection", "section-id"), request);

        assertEquals("Section was modified; reload before applying your changes again", problem.getDetail());
        assertEquals("COURSE_SECTION_CONCURRENT_MODIFICATION", problem.getProperties().get("code"));
    }

    @Test
    void mapsAnUnknownEntityConflictToAGenericMessage() {
        ProblemDetail problem = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException("Enrollment", "enrollment-id"), request);

        assertEquals("The resource was modified; reload before applying your changes again", problem.getDetail());
    }

    @Test
    void mapsACohortArchiveConflictToOneSlugPerReasonAndKeepsTheReasonInCode() {
        ProblemDetail problem = handler.handleCohortArchiveConflict(
                new CohortArchiveConflictException(CohortArchiveConflictCodeDto.PENDING_ENROLLMENTS,
                        "The cohort still has enrollments"),
                request);

        assertEquals(409, problem.getStatus());
        assertEquals("https://tpi.utn.frc/errors/pending-enrollments", problem.getType().toString());
        assertEquals("PENDING_ENROLLMENTS", problem.getProperties().get("code"));
        assertEquals("The cohort still has enrollments", problem.getDetail());
    }

    @Test
    void mapsATakenNameToItsOwnSlugAndKeepsTheReasonInCode() {
        ProblemDetail problem = handler.handleNameConflict(
                new NameConflictException(NameConflictException.Code.COURSE_COHORT_NAME_TAKEN,
                        "A Course Cohort with this name already exists"),
                request);

        assertEquals(409, problem.getStatus());
        assertEquals("https://tpi.utn.frc/errors/course-cohort-name-taken", problem.getType().toString());
        assertEquals("COURSE_COHORT_NAME_TAKEN", problem.getProperties().get("code"));
        assertEquals("A Course Cohort with this name already exists", problem.getDetail());
    }

    @Test
    void mapsACourseBaseConflictToItsOwnSlugAndKeepsTheReasonInCode() {
        ProblemDetail problem = handler.handleCourseBaseConflict(
                new CourseBaseConflictException(CourseErrorCodeDto.COURSE_BASE_HAS_COHORTS,
                        "The Course Base has draft or active cohorts"),
                request);

        assertEquals(409, problem.getStatus());
        assertEquals("https://tpi.utn.frc/errors/course-base-has-cohorts", problem.getType().toString());
        assertEquals("COURSE_BASE_HAS_COHORTS", problem.getProperties().get("code"));
        assertEquals("The Course Base has draft or active cohorts", problem.getDetail());
        assertEquals("/api/course/contract-test", problem.getInstance().toString());
    }

    @Test
    void turnsAnyArchiveConflictReasonIntoItsOwnType() {
        assertEquals("https://tpi.utn.frc/errors/cohort-not-active",
                ErrorTypes.conflictOf(CohortArchiveConflictCodeDto.COHORT_NOT_ACTIVE.getValue()).toString());
        assertEquals("https://tpi.utn.frc/errors/missing-final-academic-status",
                ErrorTypes.conflictOf(
                        CohortArchiveConflictCodeDto.MISSING_FINAL_ACADEMIC_STATUS.getValue()).toString());
        assertEquals("https://tpi.utn.frc/errors/open-challenge-attempts",
                ErrorTypes.conflictOf(CohortArchiveConflictCodeDto.OPEN_CHALLENGE_ATTEMPTS.getValue())
                        .toString());
    }

    @Test
    void mapsAMissingRequiredHeaderToBadRequest() throws Exception {
        MissingRequestHeaderException exception =
                new MissingRequestHeaderException("X-User-Id", pathVariableParameter());

        ProblemDetail problem = handler.handleMissingRequestHeaderException(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, HttpStatus.valueOf(problem.getStatus()));
        assertEquals("VALIDATION_ERROR", problem.getProperties().get("code"));
        assertEquals("Missing required header: X-User-Id", problem.getDetail());
    }

    @Test
    void mapsAMissingPathVariableToInternalServerError() throws Exception {
        MissingPathVariableException exception =
                new MissingPathVariableException("courseCohortId", pathVariableParameter());

        ProblemDetail problem = handler.handleMissingPathVariableException(exception, request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.valueOf(problem.getStatus()));
        assertEquals("INTERNAL_ERROR", problem.getProperties().get("code"));
        assertEquals("The endpoint mapping does not provide the declared path variable",
                problem.getDetail());
    }

    @Test
    void reportsTheRequestIdTheGatewaySent() {
        request.addHeader("X-Request-Id", "abc-123");

        ProblemDetail problem = handler.handleOptimisticConflict(
                new OptimisticLockingFailureException("Concurrent write"), request);

        assertEquals("abc-123", problem.getProperties().get("request_id"));
        assertEquals("/api/course/contract-test", problem.getInstance().toString());
        assertEquals("The resource was modified; reload before applying your changes again",
                problem.getProperties().get("message"));
    }

    @Test
    void mapsCalibrationStatusWithItsStableCode() {
        ProblemDetail problem = handler.handleCalibrationStatus(
                CalibrationStatusException.unverifiable(new IllegalStateException("LLM down")), request);

        assertEquals(503, problem.getStatus());
        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE,
                problem.getProperties().get("code"));
        assertEquals(CalibrationStatusException.UNVERIFIABLE_DETAIL, problem.getDetail());
    }

    @Test
    void mapsAttendanceRuleExceptionWithRuleCode() {
        ProblemDetail problem = handler.handleAttendanceRule(
                new AttendanceRuleException(HttpStatus.BAD_REQUEST, "ATT_RULE_01", "Attendance rule broken"),
                request);
        assertEquals(400, problem.getStatus());
        assertEquals("ATT_RULE_01", problem.getProperties().get("code"));
        assertEquals("Attendance rule broken", problem.getDetail());
    }

    @Test
    void mapsCohortArchiveConflictWithPendingEvaluationsDetails() {
        OffsetDateTime now = OffsetDateTime.now();
        ProblemDetail problem = handler.handleCohortArchiveConflict(
                new CohortArchiveConflictException(CohortArchiveConflictCodeDto.PENDING_LLM_EVALUATIONS,
                        "Pending evaluations exist", 5L, now),
                request);
        assertEquals(409, problem.getStatus());
        assertEquals("PENDING_LLM_EVALUATIONS", problem.getProperties().get("code"));
        assertEquals(5L, problem.getProperties().get("pending_count"));
        assertEquals(now.toInstant().toString(), problem.getProperties().get("oldest_pending_at"));
    }

    @Test
    void mapsResponseStatusExceptionWithAndWithoutReason() {
        ProblemDetail problemWithReason = handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden action"), request);
        assertEquals(403, problemWithReason.getStatus());
        assertEquals("Forbidden action", problemWithReason.getDetail());

        ProblemDetail problemNoReason = handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatus.BAD_REQUEST), request);
        assertEquals(400, problemNoReason.getStatus());
        assertNotNull(problemNoReason.getDetail());
    }

    @Test
    void mapsUnexpectedExceptionTo500() {
        ProblemDetail problem = handler.handleUnexpectedException(new RuntimeException("crash"), request);
        assertEquals(500, problem.getStatus());
        assertEquals(ErrorTypes.UNEXPECTED_ERROR, problem.getType());
    }

    @Test
    void mapsAccessDeniedAndAuthenticationExceptions() {
        ProblemDetail denied = handler.handleAccessDenied(new AccessDeniedException("Access is denied"), request);
        assertEquals(403, denied.getStatus());
        assertEquals(CourseErrorCodeDto.FORBIDDEN.getValue(), denied.getProperties().get("code"));

        ProblemDetail unauth = handler.handleAuthentication(new BadCredentialsException("bad creds"), request);
        assertEquals(401, unauth.getStatus());
        assertEquals(ErrorTypes.NOT_AUTHENTICATED, unauth.getType());
    }

    @Test
    void mapsMethodAndMediaTypeNotSupported() {
        ProblemDetail methodNotSupp = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"), request);
        assertEquals(405, methodNotSupp.getStatus());
        assertEquals(ErrorTypes.METHOD_NOT_ALLOWED, methodNotSupp.getType());

        ProblemDetail mediaNotSupp = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("Unsupported media type"), request);
        assertEquals(415, mediaNotSupp.getStatus());
        assertEquals(ErrorTypes.UNSUPPORTED_MEDIA_TYPE, mediaNotSupp.getType());
    }

    @Test
    void mapsUnmappedRouteNoResourceFound() {
        ProblemDetail problem = handler.handleUnmappedRoute(
                new org.springframework.web.servlet.NoHandlerFoundException(
                        "GET", "/unknown", new org.springframework.http.HttpHeaders()), request);
        assertEquals(404, problem.getStatus());
        assertEquals(ErrorTypes.ROUTE_NOT_FOUND, problem.getType());
    }

    @Test
    void mapsMissingServletRequestParameter() {
        ProblemDetail problem = handler.handleMissingServletRequestParameterException(
                new MissingServletRequestParameterException("filter", "String"), request);
        assertEquals(400, problem.getStatus());
        assertEquals("Missing required parameter: filter", problem.getDetail());
    }

    @Test
    void mapsMethodArgumentTypeMismatch() throws Exception {
        MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
                "abc", UUID.class, "cohortId", pathVariableParameter(), null);
        ProblemDetail problem = handler.handleMethodArgumentTypeMismatchException(ex, request);
        assertEquals(400, problem.getStatus());
        assertEquals("Invalid value for cohortId: UUID expected", problem.getDetail());
    }

    @Test
    void mapsHttpMessageNotReadableExceptionFallback() {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("unreadable", (org.springframework.http.HttpInputMessage) null);
        ProblemDetail problem = handler.handleHttpMessageNotReadableException(ex, request);
        assertEquals(400, problem.getStatus());
        assertEquals("Request body is malformed or carries an invalid value", problem.getDetail());
    }

    /**
     * Builds the reflective description of a handler parameter, which both
     * missing value exceptions require only to describe the offending argument.
     *
     * @return method parameter used to describe the missing value
     * @throws NoSuchMethodException when the helper signature changes
     */
    private MethodParameter pathVariableParameter() throws NoSuchMethodException {
        Method method = MissingValueEndpoint.class.getDeclaredMethod("findById", String.class);
        return new MethodParameter(method, 0);
    }

    /** Holder for a handler signature, never instantiated. */
    private static final class MissingValueEndpoint {

        private MissingValueEndpoint() {
            // Signature holder for reflective parameter lookup.
        }

        @SuppressWarnings("unused")
        void findById(String id) {
            // Not executed: only the signature is read reflectively.
        }
    }
}
