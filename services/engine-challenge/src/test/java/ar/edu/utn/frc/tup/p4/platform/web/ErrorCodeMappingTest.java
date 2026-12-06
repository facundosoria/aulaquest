package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ArchivedChallengeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptBusinessException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.GradingPlanModeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException.Reason;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.ObjectMapper;

/**
 * Verifies the stable {@code code} and {@code params} each handler answers under the platform
 * common error contract (issue #270), while the type slug and the detail stay as they were.
 */
@SuppressWarnings("PMD.CommentSize")
class ErrorCodeMappingTest {

    private final ProblemDetailsFactory factory = new ProblemDetailsFactory(mock(ObjectMapper.class));
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(factory);
    private final HttpServletRequest request = request("/api/engine-challenge/challenges");

    // --- Business errors -------------------------------------------------------------------

    @Test
    void theoreticalArchiveRefusalAnswersReasonsAndStableConflictCode() {
        TheoreticalArchiveException refused = new TheoreticalArchiveException(
                "THEORETICAL_ARCHIVE_NOT_ALLOWED", HttpStatus.CONFLICT,
                "Tema 04 does not permit archival", List.of("open_attempt"), null);
        ResponseEntity<ProblemDetail> response = handler.handleTheoreticalArchive(refused, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties())
                .containsEntry("code", "ENGINE_THEORETICAL_ARCHIVE_NOT_ALLOWED");
        assertThat(params(response.getBody())).containsEntry("reasons", List.of("open_attempt"));
    }

    @Test
    void unavailableTheoreticalArchiveCheckAnswersDependencyAndNoReasons() {
        TheoreticalArchiveException unavailable = new TheoreticalArchiveException(
                "THEORETICAL_ARCHIVE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Tema 04 unavailable", List.of(), null);
        ResponseEntity<ProblemDetail> response = handler.handleTheoreticalArchive(unavailable, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().getProperties()).containsEntry("code", "SERVICE_UNAVAILABLE");
        assertThat(params(response.getBody())).containsEntry("dependency", "theoretical");
    }

    @ParameterizedTest
    @CsvSource({
        "ATTEMPTS_EXHAUSTED, CONFLICT, ENGINE_ATTEMPTS_EXHAUSTED, attempts-exhausted",
        "ATTEMPT_ALREADY_CLOSED, CONFLICT, ENGINE_ATTEMPT_ALREADY_CLOSED, attempt-already-closed",
        "ATTEMPT_NOT_FOUND, NOT_FOUND, ENGINE_ATTEMPT_NOT_FOUND, attempt-not-found",
        "ATTEMPT_OWNERSHIP_FORBIDDEN, FORBIDDEN, ENGINE_ATTEMPT_OWNERSHIP_FORBIDDEN, attempt-ownership-forbidden",
        "ATTEMPT_RESULT_CONFLICT, CONFLICT, ENGINE_ATTEMPT_RESULT_CONFLICT, attempt-result-conflict",
        "ACTIVE_ATTEMPT_EXISTS, CONFLICT, ENGINE_ACTIVE_ATTEMPT_EXISTS, active-attempt-exists",
        "CHALLENGE_NOT_FOUND, NOT_FOUND, ENGINE_CHALLENGE_NOT_FOUND, challenge-not-found",
        "CHALLENGE_UNAVAILABLE, CONFLICT, ENGINE_CHALLENGE_UNAVAILABLE, challenge-unavailable",
        "CHALLENGE_VERSION_UNAVAILABLE, CONFLICT, ENGINE_CHALLENGE_VERSION_UNAVAILABLE, challenge-version-unavailable",
        "INVALID_ATTEMPT_TIMING, CONFLICT, ENGINE_INVALID_ATTEMPT_TIMING, invalid-attempt-timing",
        "LATE_DELIVERY_REJECTED, CONFLICT, ENGINE_LATE_DELIVERY_REJECTED, late-delivery-rejected",
        "PRACTICAL_CONTENT_NOT_READY, CONFLICT, ENGINE_PRACTICAL_CONTENT_NOT_READY, practical-content-not-ready",
        "THEORETICAL_CONTENT_NOT_READY, CONFLICT, ENGINE_THEORETICAL_CONTENT_NOT_READY, theoretical-content-not-ready",
        "THEORETICAL_COPY_REJECTED, BAD_GATEWAY, ENGINE_THEORETICAL_COPY_REJECTED, theoretical-copy-rejected",
        "ROADMAP_RESOURCE_NOT_FOUND, NOT_FOUND, ENGINE_ROADMAP_RESOURCE_NOT_FOUND, roadmap-resource-not-found"
    })
    void aBusinessErrorAnswersItsEngineCodeAndKeepsItsTypeSlug(
            String businessCode, HttpStatus status, String code, String slug) {
        ProblemDetail body = handler.handleAttemptBusiness(business(businessCode, status), request).getBody();

        assertThat(body).isNotNull();
        assertThat(body.getProperties()).containsEntry("code", code);
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/" + slug);
        assertThat(params(body)).isEmpty();
    }

    @Test
    void aBusinessErrorWithoutAnEngineCodeAnswersTheGenericCodeOfItsStatus() {
        ProblemDetail body = handler.handleAttemptBusiness(
                business("A_RULE_ADDED_LATER", HttpStatus.CONFLICT), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "CONFLICT");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/a-rule-added-later");
    }

    @Test
    void theEngineOwnWriteContentionKeepsItsCodeAndTheSharedUnavailableSlug() {
        ProblemDetail body = handler.handleAttemptBusiness(
                business("CHALLENGE_WRITE_CONTENTION", HttpStatus.SERVICE_UNAVAILABLE), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_WRITE_CONTENTION");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
        assertThat(params(body)).doesNotContainKey("dependency").containsEntry("retryAfterSeconds", 5);
    }

    @Test
    void anArchiveReadinessFailureKeepsItsOwnCode() {
        ProblemDetail body = handler.handleAttemptBusiness(
                business("ARCHIVE_READINESS_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_ARCHIVE_READINESS_UNAVAILABLE");
        assertThat(params(body)).doesNotContainKey("dependency");
    }

    // --- Dependency failures ---------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
        "ACCOUNTING_RESERVATION_UNAVAILABLE, accounting",
        "ROADMAP_UNAVAILABLE, roadmap",
        "THEORETICAL_ATTEMPT_UNAVAILABLE, theoretical",
        "THEORETICAL_COPY_UNAVAILABLE, theoretical",
        "PRACTICAL_ATTEMPT_UNAVAILABLE, practical",
        "PRACTICAL_CONTENT_UNAVAILABLE, practical"
    })
    void anUnavailableDependencyAnswersServiceUnavailableNamingTheDependency(
            String businessCode, String dependency) {
        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(
                business(businessCode, HttpStatus.SERVICE_UNAVAILABLE), request);

        ProblemDetail body = response.getBody();
        assertThat(body.getProperties()).containsEntry("code", "SERVICE_UNAVAILABLE");
        assertThat(params(body)).containsEntry("dependency", dependency).containsEntry("retryAfterSeconds", 5);
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
    }

    @ParameterizedTest
    @CsvSource({
        "ACCOUNTING_RESERVATION_INVALID, accounting, accounting-reservation-invalid",
        "THEORETICAL_ATTEMPT_INVALID_RESPONSE, theoretical, theoretical-attempt-invalid-response",
        "THEORETICAL_COPY_INVALID_RESPONSE, theoretical, theoretical-copy-invalid-response",
        "PRACTICAL_ATTEMPT_INVALID_RESPONSE, practical, practical-attempt-invalid-response"
    })
    void anUnreadableDependencyAnswerIsABadGatewayNamingTheDependency(
            String businessCode, String dependency, String slug) {
        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(
                business(businessCode, HttpStatus.BAD_GATEWAY), request);

        ProblemDetail body = response.getBody();
        assertThat(body.getProperties()).containsEntry("code", "BAD_GATEWAY");
        assertThat(params(body)).containsExactlyEntriesOf(Map.of("dependency", dependency));
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/" + slug);
        assertThat(response.getHeaders().getFirst("Retry-After")).isNull();
    }

    @Test
    void aRealAccountingOutageIsReportedAsItsDependency() {
        AccountingReservationException down = new AccountingReservationException(
                "ACCOUNTING_RESERVATION_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Accounting is down");

        ProblemDetail body = handler.handleAttemptBusiness(down, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "SERVICE_UNAVAILABLE");
        assertThat(params(body)).containsEntry("dependency", "accounting");
    }

    @Test
    void aRoadmapOutageIsReportedAsItsDependency() {
        ProblemDetail body = handler.handleAttemptBusiness(new RoadmapUnavailableException(), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "SERVICE_UNAVAILABLE");
        assertThat(params(body)).containsEntry("dependency", "roadmap");
    }

    @Test
    void anUnavailableCoursesServiceIsReportedAsItsDependency() {
        ProblemDetail body = handler.handleCourseServiceUnavailable(
                new CourseServiceUnavailableException(new RuntimeException("timeout")), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "SERVICE_UNAVAILABLE");
        assertThat(params(body)).containsEntry("dependency", "courses").containsEntry("retryAfterSeconds", 5);
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
    }

    @Test
    void theDependencyFailureKeepsTheDetailTheFrontendAlreadyHides() {
        ProblemDetail body = handler.handleAttemptBusiness(
                business("ROADMAP_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE), request).getBody();

        assertThat(body.getDetail()).isEqualTo("A required service is temporarily unavailable.");
    }

    // --- Specific business handlers --------------------------------------------------------

    @Test
    void aCooldownAnswersItsEngineCodeAndKeepsAvailableAt() {
        ProblemDetail body = handler.handleCooldownActive(
                new AttemptCooldownActiveException(Instant.parse("2026-10-14T15:30:00Z")), request).getBody();

        assertThat(body.getProperties())
                .containsEntry("code", "ENGINE_ATTEMPT_COOLDOWN_ACTIVE")
                .containsEntry("available_at", "2026-10-14T15:30:00Z");
    }

    @Test
    void aRefusedAttemptTypeAnswersItsEngineCode() {
        ProblemDetail body = handler.handleCategoryNotAllowed(
                new AttemptCategoryNotAllowedException(ChallengeCategory.RECOVERY), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_ATTEMPT_TYPE_NOT_ALLOWED");
    }

    @Test
    void aRefusedReservationAnswersItsEngineCodeAndKeepsTheReason() {
        ProblemDetail body = handler.handleReservationRejected(
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null), request).getBody();

        assertThat(body.getProperties())
                .containsEntry("code", "ENGINE_ACCOUNTING_RESERVATION_REJECTED")
                .containsEntry("reason", "INSUFFICIENT_LIVES");
    }

    @Test
    void anIncompleteChallengeAnswersItsEngineCode() {
        ProblemDetail body = handler.handleIncompleteChallenge(
                new IncompleteChallengeException("Missing material"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_INCOMPLETE");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/incomplete-challenge");
    }

    @Test
    void anIncompleteChallengeCarriesItsReasonInParams() {
        ProblemDetail body = handler.handleIncompleteChallenge(
                new IncompleteChallengeException(IncompleteChallengeException.PRACTICAL_CONTENT_NOT_CONFIRMED,
                        "Practical content has not been confirmed by Tema 05"), request).getBody();

        assertThat(body.getProperties())
                .containsEntry("code", "ENGINE_CHALLENGE_INCOMPLETE")
                .containsEntry("params", Map.of("reason", "PRACTICAL_CONTENT_NOT_CONFIRMED"));
    }

    @Test
    void anIncompleteChallengeWithoutReasonKeepsEmptyParams() {
        ProblemDetail body = handler.handleIncompleteChallenge(
                new IncompleteChallengeException("Missing material"), request).getBody();

        assertThat(body.getProperties()).containsEntry("params", Map.of());
    }

    @Test
    void aGradingPlanModeConflictAnswersItsOwnTypeAndCode() {
        ProblemDetail body = handler.handleGradingPlanModeConflict(
                new GradingPlanModeConflictException(), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_GRADING_PLAN_MODE_CONFLICT");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/grading-plan-mode-conflict");
        assertThat(body.getDetail()).contains("automatic grading mode");
    }

    @ParameterizedTest
    @CsvSource({
        "DISABLED, ENGINE_PUBLICATION_FREEZE_DISABLED",
        "NOT_PRACTICAL, ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL",
        "NOT_DRAFT, ENGINE_PUBLICATION_FREEZE_NOT_DRAFT",
        "OPERATION_REUSED, ENGINE_PUBLICATION_FREEZE_OPERATION_REUSED",
        "IDENTITY_CONFLICT, ENGINE_PUBLICATION_FREEZE_IDENTITY_CONFLICT"
    })
    void aRefusedPublicationFreezeAnswersACodeOfItsOwnCause(Reason reason, String expectedCode) {
        ResponseEntity<ProblemDetail> response = handler.handlePublicationFreezeConflict(
                new PublicationFreezeConflictException(reason), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties())
                .containsEntry("code", expectedCode);
        assertThat(response.getBody().getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/publication-freeze-conflict");
    }

    @Test
    void aMissingVersionAnswersItsEngineCode() {
        ProblemDetail body = handler.handleResourceNotFound(
                new ChallengeVersionNotFoundException("Version 5 not found"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_VERSION_NOT_FOUND");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/resource-not-found");
    }

    @Test
    void anInvalidTransitionAnswersItsEngineCode() {
        ProblemDetail body = handler.handleInvalidTransition(
                new InvalidStateTransitionException(ChallengeStatus.ARCHIVED, ChallengeStatus.DRAFT), request)
                .getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_INVALID_STATE_TRANSITION");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/invalid-state-transition");
    }

    // --- Generic codes ---------------------------------------------------------------------

    @Test
    void aDomainValidationAnswersValidationError() {
        ProblemDetail body = handler.handleValidation(
                new ValidationException("dueDate must be in the future", "dueDate", "2020-01-01"), request)
                .getBody();

        assertThat(body.getProperties()).containsEntry("code", "VALIDATION_ERROR").containsKey("violations");
    }

    @Test
    void aParameterConstraintAnswersValidationError() {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(false);

        ProblemDetail body = handler.handleParameterValidation(exception, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "VALIDATION_ERROR");
    }

    @Test
    void aReturnValueConstraintIsAnInternalError() {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(true);

        ProblemDetail body = handler.handleParameterValidation(exception, request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "INTERNAL_ERROR");
    }

    @Test
    void aMalformedBodyIsABadRequest() {
        ProblemDetail body = handler.handleMalformedRequest(
                new HttpMessageNotReadableException("Malformed", mock(HttpInputMessage.class)), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "BAD_REQUEST");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/invalid-request");
    }

    @Test
    void anOwnershipRefusalNamesTheChallengeOwnerCause() {
        ProblemDetail body = handler.handleAccessDenied(
                new ChallengeOwnershipException(UUID.randomUUID()), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_NOT_OWNER");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
        assertThat(body.getDetail()).isEqualTo("You do not have permission for this operation.");
    }

    @Test
    void aCourseAccessRefusalNamesTheCourseCause() {
        ProblemDetail body = handler.handleAccessDenied(
                new CourseAccessDeniedException("Not in course"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_COURSE_ACCESS_DENIED");
        assertThat(body.getDetail()).isEqualTo("You do not have permission for this operation.");
    }

    @Test
    void aCourseOfAnotherOrganizationIsNotFound() {
        ResponseEntity<ProblemDetail> response = handler.handleCourseNotFound(
                new CourseNotFoundException("Course does not exist in the requester's organization"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().getProperties()).containsEntry("code", "NOT_FOUND");
        assertThat(response.getBody().getDetail()).doesNotContain("organization");
    }

    @Test
    void aMethodSecurityRefusalIsForbidden() {
        ProblemDetail body = handler.handleSpringAccessDenied(
                new AccessDeniedException("Method security"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "FORBIDDEN");
    }

    @Test
    void anEditOnAnArchivedChallengeNamesTheArchivedCause() {
        ProblemDetail body = handler.handleEditConflict(
                new ArchivedChallengeConflictException(UUID.randomUUID()), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_ARCHIVED");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/edit-conflict");
    }

    @Test
    void anEditOnAStaleVersionNamesTheStaleVersionCause() {
        ProblemDetail body = handler.handleEditConflict(
                new StaleVersionException("Concurrent edit"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ENGINE_CHALLENGE_STALE_VERSION");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/edit-conflict");
        assertThat(body.getDetail()).isEqualTo("The request conflicts with the current resource state.");
    }

    @Test
    void anInvalidIdentityIsUnauthenticated() {
        ProblemDetail body = handler.handleInvalidIdentity(
                new InvalidIdentityException(new IllegalArgumentException("Malformed")), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "UNAUTHENTICATED");
    }

    @Test
    void anUnacceptableMediaTypeIsNotAcceptable() {
        ProblemDetail body = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException("Not acceptable"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "NOT_ACCEPTABLE");
    }

    @Test
    void anUnsupportedMediaTypeIsUnsupportedMediaType() {
        ProblemDetail body = handler.handleUnsupportedMediaType(
                new HttpMediaTypeNotSupportedException("Unsupported"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void anUnsupportedMethodIsMethodNotAllowed() {
        ProblemDetail body = handler.handleMethodNotAllowed(
                new HttpRequestMethodNotSupportedException("DELETE"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "METHOD_NOT_ALLOWED");
    }

    @Test
    void anUnknownPathIsRouteNotFoundNotAMissingResource() {
        ProblemDetail body = handler.handleRouteNotFound(
                new NoResourceFoundException(HttpMethod.GET, "/api/nope", "/api/nope"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "ROUTE_NOT_FOUND");
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/route-not-found");
    }

    @Test
    void anUnexpectedFailureIsAnInternalErrorWithoutInternalDetails() {
        ProblemDetail body = handler.handleUnexpected(
                new IllegalStateException("password=secret in SQL"), request).getBody();

        assertThat(body.getProperties()).containsEntry("code", "INTERNAL_ERROR");
        assertThat(body.getDetail()).isEqualTo("An unexpected error occurred.").doesNotContain("secret");
        assertThat(params(body)).isEmpty();
    }

    // --- Variable data as named params (part 2 of issue #270) -------------------------------

    @Test
    void aCooldownNamesTheAvailabilityInstantAsAParam() {
        ProblemDetail body = handler.handleCooldownActive(
                new AttemptCooldownActiveException(Instant.parse("2026-10-14T15:30:00Z")), request).getBody();

        assertThat(params(body)).containsExactlyEntriesOf(Map.of("availableAt", "2026-10-14T15:30:00Z"));
    }

    @Test
    void aRefusedAttemptTypeNamesTheCategoryAsAParam() {
        ProblemDetail body = handler.handleCategoryNotAllowed(
                new AttemptCategoryNotAllowedException(ChallengeCategory.RECOVERY), request).getBody();

        assertThat(params(body)).containsExactlyEntriesOf(Map.of("category", "RECOVERY"));
    }

    @Test
    void aRefusedReservationNamesTheAccountingReasonAsAParam() {
        ProblemDetail body = handler.handleReservationRejected(
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null), request).getBody();

        assertThat(params(body)).containsExactlyEntriesOf(Map.of("reason", "INSUFFICIENT_LIVES"));
    }

    @Test
    void aRefusedReservationWithoutReasonHasNoReasonParam() {
        ProblemDetail body = handler.handleReservationRejected(
                new AccountingReservationRejectedException(null, null), request).getBody();

        assertThat(params(body)).isEmpty();
    }

    @Test
    void anInvalidTransitionNamesBothStatesAsParams() {
        ProblemDetail body = handler.handleInvalidTransition(
                new InvalidStateTransitionException(ChallengeStatus.ARCHIVED, ChallengeStatus.PUBLISHED), request)
                .getBody();

        assertThat(params(body)).containsEntry("from", "ARCHIVED").containsEntry("to", "PUBLISHED").hasSize(2);
    }

    @Test
    void anUnsupportedMethodNamesTheVerbAndTheAllowedOnes() {
        ProblemDetail body = handler.handleMethodNotAllowed(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET", "POST")), request).getBody();

        assertThat(params(body)).containsEntry("method", "DELETE").containsEntry("allowed", List.of("GET", "POST"));
    }

    @Test
    void anUnsupportedMethodWithoutKnownAlternativesNamesOnlyTheVerb() {
        ProblemDetail body = handler.handleMethodNotAllowed(
                new HttpRequestMethodNotSupportedException("DELETE"), request).getBody();

        assertThat(params(body)).containsExactlyEntriesOf(Map.of("method", "DELETE"));
    }

    @Test
    void theNamedParamsAreAddedWithoutDroppingTheLegacyExtensions() {
        ProblemDetail cooldown = handler.handleCooldownActive(
                new AttemptCooldownActiveException(Instant.parse("2026-10-14T15:30:00Z")), request).getBody();
        ProblemDetail reservation = handler.handleReservationRejected(
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null), request).getBody();

        assertThat(cooldown.getProperties()).containsEntry("available_at", "2026-10-14T15:30:00Z");
        assertThat(reservation.getProperties()).containsEntry("reason", "INSUFFICIENT_LIVES");
    }

    @Test
    void anOptionalParamIsOmittedWhenItsValueIsMissingOrBlank() {
        assertThat(GlobalExceptionHandler.optional("reason", null)).isEmpty();
        assertThat(GlobalExceptionHandler.optional("reason", "  ")).isEmpty();
        assertThat(GlobalExceptionHandler.optional("reason", "date_restricted"))
                .containsExactlyEntriesOf(Map.of("reason", "date_restricted"));
    }

    // --- Contract members on every handler -------------------------------------------------

    @Test
    void everyHandlerAnswersTheFourContractMembers() {
        ProblemDetail business = handler.handleAttemptBusiness(
                business("ATTEMPTS_EXHAUSTED", HttpStatus.CONFLICT), request).getBody();
        ProblemDetail dependency = handler.handleAttemptBusiness(
                business("ROADMAP_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE), request).getBody();
        ProblemDetail generic = handler.handleSpringAccessDenied(new AccessDeniedException("x"), request).getBody();
        ProblemDetail unexpected = handler.handleUnexpected(new RuntimeException("x"), request).getBody();

        for (ProblemDetail body : new ProblemDetail[] {business, dependency, generic, unexpected}) {
            assertThat(body.getProperties()).containsKeys("code", "params", "errors", "timestamp");
        }
    }

    private static AttemptBusinessException business(String code, HttpStatus status) {
        return new TestBusinessException(code, status);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> params(ProblemDetail body) {
        return (Map<String, Object>) body.getProperties().get("params");
    }

    private static HttpServletRequest request(String uri) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        return request;
    }

    /** Business failure with any internal code, as the engine services raise them. */
    private static final class TestBusinessException extends AttemptBusinessException {
        private static final long serialVersionUID = 1L;

        TestBusinessException(String code, HttpStatus status) {
            super(code, status, "Test failure " + code);
        }
    }
}
