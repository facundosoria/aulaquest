package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ArchivedChallengeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptBusinessException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests covering {@link GlobalExceptionHandler} RFC 9457 problem detail mappings,
 * status code translation, Retry-After header injection, and information sanitization.
 */
@SuppressWarnings("PMD.CommentSize")
class GlobalExceptionHandlerTest {

    private final ProblemDetailsFactory factory = new ProblemDetailsFactory(mock(ObjectMapper.class));
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(factory);

    @Test
    @DisplayName("Handles AttemptBusinessException with SERVICE_UNAVAILABLE status by setting Retry-After header")
    void handleAttemptBusinessServiceUnavailable() {
        AttemptBusinessException exception = new TestAttemptBusinessException(
                "DEPENDENCY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Underlying connection failed");
        HttpServletRequest request = mockRequest("/api/intentos/123/submission");

        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");

        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
        assertThat(body.getDetail()).isEqualTo("A required service is temporarily unavailable.");
    }

    @Test
    @DisplayName("Handles AttemptBusinessException with custom status by deriving slug type and omitting Retry-After")
    void handleAttemptBusinessOtherStatus() {
        AttemptBusinessException exception = new TestAttemptBusinessException(
                "ATTEMPT_LIMIT_EXCEEDED", HttpStatus.CONFLICT, "Attempts exhausted");
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();

        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/attempt-limit-exceeded");
        assertThat(body.getDetail()).isEqualTo("The request conflicts with the current resource state.");
    }

    @Test
    @DisplayName("Handles AttemptCooldownActiveException by injecting available_at ISO instant property")
    void handleCooldownActive() {
        Instant availableAt = Instant.parse("2026-10-14T15:30:00Z");
        AttemptCooldownActiveException exception = new AttemptCooldownActiveException(availableAt);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleCooldownActive(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/attempt-cooldown-active");
        assertThat(body.getProperties()).containsEntry("available_at", "2026-10-14T15:30:00Z");
        assertThat(body.getDetail()).contains("2026-10-14T15:30:00Z");
    }

    @Test
    @DisplayName("Handles AttemptCategoryNotAllowedException by naming refused category in detail")
    void handleCategoryNotAllowed() {
        AttemptCategoryNotAllowedException exception =
                new AttemptCategoryNotAllowedException(ChallengeCategory.RECOVERY);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleCategoryNotAllowed(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getDetail()).isEqualTo("This challenge does not allow RECOVERY attempts.");
    }

    @Test
    @DisplayName("Handles AttemptCategoryNotAllowedException with reason property and param when provided")
    void handleCategoryNotAllowedWithReason() {
        AttemptCategoryNotAllowedException exception =
                new AttemptCategoryNotAllowedException(ChallengeCategory.LLM,
                        AttemptCategoryNotAllowedException.REASON_COURSE_AI_DISABLED);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleCategoryNotAllowed(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getProperties()).containsEntry("reason", "COURSE_AI_DISABLED");
        assertThat(body.getProperties().get("params")).isEqualTo(
                Map.of("category", "LLM", "reason", "COURSE_AI_DISABLED"));
        assertThat(body.getDetail()).isEqualTo("This challenge does not allow LLM attempts.");
    }

    @Test
    @DisplayName("Handles AccountingReservationRejectedException by injecting raw refusal reason property")
    void handleReservationRejected() {
        AccountingReservationRejectedException exception =
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleReservationRejected(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getProperties()).containsEntry("reason", "INSUFFICIENT_LIVES");
        assertThat(body.getDetail()).isEqualTo("Accounting rejected the reservation for this attempt.");
    }

    @Test
    @DisplayName("Handles CourseServiceUnavailableException with 503 and Retry-After header")
    void handleCourseServiceUnavailable() {
        CourseServiceUnavailableException exception =
                new CourseServiceUnavailableException(new RuntimeException("Courses gateway timeout"));
        HttpServletRequest request = mockRequest("/api/engine-challenge/courses/check");

        ResponseEntity<ProblemDetail> response = handler.handleCourseServiceUnavailable(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
    }

    @Test
    @DisplayName("Maps a confirmed Git eligibility rejection to the stable 422 problem")
    void handlePracticalAuthoringEligibilityRejection() {
        PracticalAuthoringEligibilityException exception =
                PracticalAuthoringEligibilityException.gitNotConfigured();
        HttpServletRequest request = mockRequest("/api/engine-challenge/challenges");

        ResponseEntity<ProblemDetail> response = handler.handlePracticalAuthoringEligibility(exception, request);

        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value());
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/professor-git-not-configured");
        assertThat(body.getProperties())
                .containsEntry("code", "PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED")
                .containsEntry("params", Map.of())
                .containsEntry("errors", List.of());
        assertThat(body.getDetail())
                .isEqualTo("The professor must link a complete Git identity before authoring a practical challenge.");
    }

    @Test
    @DisplayName("Maps an unverifiable Git eligibility dependency to a sanitized 503")
    void handlePracticalAuthoringEligibilityUnavailable() {
        PracticalAuthoringEligibilityException exception = PracticalAuthoringEligibilityException.unavailable(
                new IllegalStateException("upstream-secret@example.com"));
        HttpServletRequest request = mockRequest("/api/engine-challenge/challenges");

        ResponseEntity<ProblemDetail> response = handler.handlePracticalAuthoringEligibility(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/service-unavailable");
        assertThat(body.getProperties())
                .containsEntry("code", "PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE")
                .containsEntry("params", Map.of("dependency", "practical", "retryAfterSeconds", 5));
        assertThat(body.getDetail()).doesNotContain("upstream-secret");
    }

    @Test
    @DisplayName("Forwards a validated Tema 05 problem with its original members")
    void handlePracticalProblemPreservesUpstreamMembers() {
        ProblemDetail upstream = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The student has no Git account configured for the course provider");
        upstream.setType(URI.create("https://tpi.utn.frc/errors/student-git-not-configured"));
        upstream.setTitle("Unprocessable Entity");
        upstream.setInstance(URI.create("/api/practical-challenge/attempts"));
        upstream.setProperty("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        upstream.setProperty("params", Map.of("provider", "github"));
        upstream.setProperty("error", "Unprocessable Entity");
        upstream.setProperty("message",
                "The student has no Git account configured for the course provider");
        upstream.setProperty("errors", List.of());
        upstream.setProperty("timestamp", "2026-10-21T10:48:31Z");
        PracticalAttemptProblemException exception =
                new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, upstream, null, null);
        HttpServletRequest request = mockRequest("/api/engine-challenge/challenges/1/intentos", "req-motor-7");

        ResponseEntity<ProblemDetail> response = handler.handlePracticalProblem(exception, request);

        assertThat(response.getStatusCode().value()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value());
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value());
        assertThat(body.getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/student-git-not-configured");
        assertThat(body.getTitle()).isEqualTo("Unprocessable Entity");
        assertThat(body.getDetail())
                .isEqualTo("The student has no Git account configured for the course provider");
        assertThat(body.getInstance().toString()).isEqualTo("/api/practical-challenge/attempts");
        assertThat(body.getProperties())
                .containsEntry("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED")
                .containsEntry("params", Map.of("provider", "github"))
                .containsEntry("errors", List.of())
                .containsEntry("timestamp", "2026-10-21T10:48:31Z")
                .containsEntry("request_id", "req-motor-7")
                .containsEntry("error", "Unprocessable Entity")
                .containsEntry("message",
                        "The student has no Git account configured for the course provider");
    }

    @Test
    @DisplayName("Forwards the upstream Retry-After without adding a default one")
    void handlePracticalProblemKeepsTheUpstreamRetryAfter() {
        ProblemDetail upstream = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The student identity could not be resolved");
        upstream.setType(URI.create("https://tpi.utn.frc/errors/identity-unavailable"));
        upstream.setTitle("Service Unavailable");
        upstream.setProperty("code", "SERVICE_UNAVAILABLE");
        upstream.setProperty("params", Map.of("dependency", "identity"));
        upstream.setProperty("error", "Service Unavailable");
        upstream.setProperty("message", "The student identity could not be resolved");
        upstream.setProperty("errors", List.of());
        upstream.setProperty("retry_after_seconds", 17L);
        PracticalAttemptProblemException exception =
                new PracticalAttemptProblemException(HttpStatus.SERVICE_UNAVAILABLE, upstream, "17", null);
        HttpServletRequest request = mockRequest("/api/engine-challenge/challenges/1/intentos", "req-motor-8");

        ResponseEntity<ProblemDetail> response = handler.handlePracticalProblem(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("17");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties())
                .containsEntry("params", Map.of("dependency", "identity"))
                .containsEntry("request_id", "req-motor-8")
                .containsEntry("error", "Service Unavailable")
                .containsEntry("message", "The student identity could not be resolved")
                .containsEntry("retry_after_seconds", 17L);
    }

    @Test
    @DisplayName("Handles ValidationException by normalizing field names to snake_case in violations list")
    void handleValidation() {
        ValidationException exception = new ValidationException(
                "dueDate must be in the future", "dueDate", "2020-01-01");
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleValidation(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/validation-failed");

        @SuppressWarnings("unchecked")
        List<Map<String, String>> violations = (List<Map<String, String>>) body.getProperties().get("violations");
        assertThat(violations).hasSize(1);
        Map<String, String> violation = violations.get(0);
        assertThat(violation).containsEntry("field", "due_date");
        assertThat(violation).containsEntry("rejected_value", null);
    }

    @Test
    @DisplayName("Handles ChallengeOwnershipException with 403 Forbidden access-denied")
    void handleChallengeOwnershipDenied() {
        ChallengeOwnershipException exception = new ChallengeOwnershipException(UUID.randomUUID());
        HttpServletRequest request = mockRequest("/api/challenge/123");

        ResponseEntity<ProblemDetail> response = handler.handleAccessDenied(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
        assertThat(body.getDetail()).isEqualTo("You do not have permission for this operation.");
    }

    @Test
    @DisplayName("Handles CourseAccessDeniedException with 403 Forbidden access-denied")
    void handleCourseAccessDenied() {
        CourseAccessDeniedException exception = new CourseAccessDeniedException("Not in course");
        HttpServletRequest request = mockRequest("/api/challenge/123");

        ResponseEntity<ProblemDetail> response = handler.handleAccessDenied(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
    }

    @Test
    @DisplayName("Handles Spring AccessDeniedException with 403 Forbidden")
    void handleSpringAccessDenied() {
        AccessDeniedException exception = new AccessDeniedException("Method security failure");
        HttpServletRequest request = mockRequest("/api/admin/outbox");

        ResponseEntity<ProblemDetail> response = handler.handleSpringAccessDenied(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
    }

    @Test
    @DisplayName("Handles IncompleteChallengeException with 409 Conflict")
    void handleIncompleteChallenge() {
        IncompleteChallengeException exception = new IncompleteChallengeException("Missing material");
        HttpServletRequest request = mockRequest("/api/challenge/123/status");

        ResponseEntity<ProblemDetail> response = handler.handleIncompleteChallenge(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/incomplete-challenge");
    }

    @Test
    @DisplayName("Handles ChallengeVersionNotFoundException with 404 Not Found")
    void handleResourceNotFound() {
        ChallengeVersionNotFoundException exception = new ChallengeVersionNotFoundException("Version 5 not found");
        HttpServletRequest request = mockRequest("/api/challenge/123/versions/5");

        ResponseEntity<ProblemDetail> response = handler.handleResourceNotFound(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/resource-not-found");
    }

    @Test
    @DisplayName("Handles StaleVersionException with 409 Edit Conflict")
    void handleStaleVersionConflict() {
        StaleVersionException exception = new StaleVersionException("Concurrent edit conflict");
        HttpServletRequest request = mockRequest("/api/challenge/123");

        ResponseEntity<ProblemDetail> response = handler.handleEditConflict(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/edit-conflict");
        assertThat(body.getDetail()).isEqualTo("The request conflicts with the current resource state.");
    }

    @Test
    @DisplayName("Handles ArchivedChallengeConflictException with 409 Edit Conflict")
    void handleArchivedChallengeConflict() {
        ArchivedChallengeConflictException exception = new ArchivedChallengeConflictException(UUID.randomUUID());
        HttpServletRequest request = mockRequest("/api/challenge/123");

        ResponseEntity<ProblemDetail> response = handler.handleEditConflict(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/edit-conflict");
    }

    @Test
    @DisplayName("Handles InvalidStateTransitionException with 409 Conflict")
    void handleInvalidTransition() {
        InvalidStateTransitionException exception =
                new InvalidStateTransitionException(ChallengeStatus.DRAFT, ChallengeStatus.DRAFT);
        HttpServletRequest request = mockRequest("/api/challenge/123/status");

        ResponseEntity<ProblemDetail> response = handler.handleInvalidTransition(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/invalid-state-transition");
    }

    @Test
    @DisplayName("Logs a WARN with the resource id, from and to when a transition is rejected")
    void handleInvalidTransitionLogsWarn() {
        Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        MDC.put("requestId", "req-7");
        try {
            HttpServletRequest request = mockRequest("/api/challenge/123/status");
            when(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE))
                    .thenReturn(Map.of("id", "123"));

            handler.handleInvalidTransition(
                    new InvalidStateTransitionException(ChallengeStatus.ARCHIVED, ChallengeStatus.PUBLISHED), request);

            assertThat(appender.list).anySatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage())
                        .contains("resourceId=123", "from=ARCHIVED", "to=PUBLISHED", "requestId=req-7");
            });
        } finally {
            MDC.remove("requestId");
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("Handles InvalidIdentityException with 401 Unauthorized")
    void handleInvalidIdentity() {
        InvalidIdentityException exception = new InvalidIdentityException(new IllegalArgumentException("Malformed token header"));
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleInvalidIdentity(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/not-authenticated");
    }

    @Test
    @DisplayName("Handles HttpMessageNotReadableException with 400 Bad Request invalid-request")
    void handleMalformedRequest() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "Malformed JSON syntax", mock(HttpInputMessage.class));
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleMalformedRequest(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/invalid-request");
    }

    @Test
    @DisplayName("Handles HttpMediaTypeNotAcceptableException with 406 Not Acceptable")
    void handleNotAcceptable() {
        HttpMediaTypeNotAcceptableException exception =
                new HttpMediaTypeNotAcceptableException("Media type not acceptable");
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleNotAcceptable(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/not-acceptable");
    }

    @Test
    @DisplayName("Handles HttpMediaTypeNotSupportedException with 415 Unsupported Media Type")
    void handleUnsupportedMediaType() {
        HttpMediaTypeNotSupportedException exception =
                new HttpMediaTypeNotSupportedException("Unsupported content-type");
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleUnsupportedMediaType(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/unsupported-media-type");
    }

    @Test
    @DisplayName("Handles HttpRequestMethodNotSupportedException with 405 Method Not Allowed")
    void handleMethodNotAllowed() {
        HttpRequestMethodNotSupportedException exception =
                new HttpRequestMethodNotSupportedException("DELETE");
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleMethodNotAllowed(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/method-not-allowed");
    }

    @Test
    @DisplayName("Handles NoResourceFoundException with 404 Route Not Found")
    void handleRouteNotFound() {
        NoResourceFoundException exception =
                new NoResourceFoundException(HttpMethod.GET, "/api/nonexistent/path", "/api/nonexistent/path");
        HttpServletRequest request = mockRequest("/api/nonexistent/path");

        ResponseEntity<ProblemDetail> response = handler.handleRouteNotFound(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/route-not-found");
    }

    @Test
    @DisplayName("Handles generic Exception with 500 and sanitizes internal exception messages")
    void handleUnexpectedSanitizesInternalException() {
        RuntimeException internalError = new RuntimeException("CRITICAL: database root password leaked in sql syntax error");
        HttpServletRequest request = mockRequest("/api/challenge");

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(internalError, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
        assertThat(body.getDetail()).isEqualTo("An unexpected error occurred.");
        assertThat(body.getDetail()).doesNotContain("database root password");
    }

    @Test
    @DisplayName("A return-value constraint is sanitized as an unexpected error, never as client input")
    void parameterValidationForAReturnValueFallsBackToUnexpected() {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(true);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleParameterValidation(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
    }

    @Test
    @DisplayName("A parameter constraint on a request body answers the invalid-request detail")
    void parameterValidationOnARequestBodyAnswersInvalidRequest() {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(false);
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleParameterValidation(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getDetail()).isEqualTo("The request is invalid.");
    }

    @Test
    @DisplayName("A BAD_REQUEST business error keeps the sanitized invalid-request detail")
    void handleAttemptBusinessBadRequestKeepsTheInvalidRequestDetail() {
        AttemptBusinessException exception = new TestAttemptBusinessException(
                "INVALID_ATTEMPT_INPUT", HttpStatus.BAD_REQUEST, "Rejected input");
        HttpServletRequest request = mockRequest("/api/intentos/open");

        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getDetail()).isEqualTo("The request is invalid.");
        assertThat(response.getBody().getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/invalid-attempt-input");
    }

    @Test
    @DisplayName("An UNAUTHORIZED business error keeps the identity-required detail")
    void handleAttemptBusinessUnauthorizedKeepsTheIdentityDetail() {
        AttemptBusinessException exception = new TestAttemptBusinessException(
                "IDENTITY_REQUIRED", HttpStatus.UNAUTHORIZED, "No session");
        HttpServletRequest request = mockRequest("/api/intentos/me");

        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().getDetail())
                .isEqualTo("A valid identity is required for this request.");
    }

    @Test
    @DisplayName("An unavailable dependency names the downstream HTTP status in the cause tag")
    void handleAttemptBusinessUnavailableReportsTheDownstreamHttpStatus() {
        HttpServerErrorException downstream = HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable",
                HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        AttemptBusinessException exception = new TestAttemptBusinessExceptionWithCause(
                "DEPENDENCY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Upstream failed", downstream);
        HttpServletRequest request = mockRequest("/api/intentos/123/submission");

        ResponseEntity<ProblemDetail> response = handler.handleAttemptBusiness(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(response.getBody().getDetail())
                .isEqualTo("A required service is temporarily unavailable.");
    }

    private HttpServletRequest mockRequest(String uri) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        return request;
    }

    private HttpServletRequest mockRequest(String uri, String requestId) {
        HttpServletRequest request = mockRequest(uri);
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn(requestId);
        return request;
    }

    private static class TestAttemptBusinessException extends AttemptBusinessException {
        TestAttemptBusinessException(String code, HttpStatus status, String message) {
            super(code, status, message);
        }
    }

    private static class TestAttemptBusinessExceptionWithCause extends AttemptBusinessException {
        TestAttemptBusinessExceptionWithCause(String code, HttpStatus status, String message, Throwable cause) {
            super(code, status, message, cause);
        }
    }
}
