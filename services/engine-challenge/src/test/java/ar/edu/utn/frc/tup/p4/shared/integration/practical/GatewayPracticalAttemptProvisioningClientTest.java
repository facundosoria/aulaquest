package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for the Tema 05 attempt provisioning Gateway client.
 * Verifies request serialization, authentication via Gateway service token,
 * error mapping, upstream rejection handling, and retryability classifications.
 */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalAttemptProvisioningClientTest {

    /**
     * Relative API path for practical attempt creation.
     */
    private static final String PATH = "/api/practical-challenge/attempts";

    /**
     * Relative API path template for checking provisioning status.
     */
    private static final String STATUS_PATH = PATH + "/{id}/provisioning-status";

    /**
     * Service identifier and target audience for Tema 05.
     */
    private static final String SERVICE_ID = "practical-challenge-service";

    /**
     * Service token authorization scope required for attempt provisioning.
     */
    private static final String SCOPE = "practical-challenge.ping.read";

    /**
     * Test attempt identifier.
     */
    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    /**
     * Test practical challenge identifier.
     */
    private static final UUID CHALLENGE_ID = UUID.randomUUID();

    /**
     * Test student identifier.
     */
    private static final UUID STUDENT_ID = UUID.randomUUID();

    /**
     * Test course identifier.
     */
    private static final UUID COURSE_ID = UUID.randomUUID();

    /**
     * Mock REST client for Gateway communication.
     */
    @Mock
    private RestClient restClient;

    /**
     * Mock provider for Gateway service authentication tokens.
     */
    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    /**
     * Mock request body URI specification builder.
     */
    @Mock
    private RestClient.RequestBodyUriSpec uriSpec;

    /**
     * Mock request body specification builder.
     */
    @Mock
    private RestClient.RequestBodySpec bodySpec;

    /**
     * Mock response specification builder.
     */
    @Mock
    private RestClient.ResponseSpec responseSpec;

    /**
     * Instance of the provisioning client under test.
     */
    private GatewayPracticalAttemptProvisioningClient client;

    /**
     * Configures the test fixture before each test execution.
     */
    @BeforeEach
    void setUp() {
        client = new GatewayPracticalAttemptProvisioningClient(
                restClient, tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));
    }

    /**
     * Verifies that the client sends attempt identifiers, course context, and authorization header.
     */
    @Test
    void postsAttemptAndCourseIdentifiersWithServiceToken() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.parse("2026-09-26T12:00:00Z"),
                        "STARTED", COURSE_ID)));

        PracticalAttemptCreationRequest expected = request();
        PracticalAttemptCreationResponse response = client.create(expected);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.practicalChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.status()).isEqualTo("STARTED");
        ArgumentCaptor<PracticalAttemptCreationRequest> request =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(bodySpec).body(request.capture());
        assertThat(request.getValue()).isEqualTo(expected);
        verify(tokenProvider).tokenFor(SERVICE_ID, SCOPE);
    }

    /**
     * Verifies that the asynchronous opening sends Prefer: respond-async, keeps the body unchanged
     * and accepts the immediate STARTED answer.
     */
    @Test
    void sendsPreferRespondAsyncOnlyWhenRequested() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.header("Prefer", "respond-async")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .header("Preference-Applied", "respond-async")
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.parse("2026-09-26T12:00:00Z"),
                        "STARTED", COURSE_ID)));

        PracticalAttemptCreationRequest expected = request();
        PracticalAttemptCreationResponse response = client.create(expected, true);

        assertThat(response.status()).isEqualTo("STARTED");
        verify(bodySpec).header("Prefer", "respond-async");
        verify(bodySpec).body(expected);
    }

    /**
     * Verifies that the synchronous opening never sends the Prefer header.
     */
    @Test
    void omitsPreferHeaderOnTheSynchronousPath() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.parse("2026-09-26T12:00:00Z"),
                        "STARTED", COURSE_ID)));

        client.create(request(), false);

        verify(bodySpec, never()).header(eq("Prefer"), anyString());
    }

    /**
     * Verifies that an immediate asynchronous answer is accepted while the workspace is still
     * being prepared, so requesting {@code Prefer: respond-async} does not cancel the attempt.
     */
    @Test
    void acceptsAnImmediateProvisioningAnswerWhenTheOpeningIsAsynchronous() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.header("Prefer", "respond-async")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .header("Preference-Applied", "respond-async")
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.parse("2026-09-26T12:00:00Z"),
                        "PROVISIONING", COURSE_ID)));

        PracticalAttemptCreationResponse response = client.create(request(), true);

        assertThat(response.status()).isEqualTo("PROVISIONING");
    }

    /**
     * Verifies that the synchronous opening never accepts a creation answer whose workspace is
     * still being prepared: that path must confirm readiness before it returns.
     */
    @Test
    void rejectsAProvisioningAnswerOnTheSynchronousPath() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.parse("2026-09-26T12:00:00Z"),
                        "PROVISIONING", COURSE_ID)));

        PracticalAttemptCreationRequest expected = request();

        assertThatThrownBy(() -> client.create(expected, false))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        exception -> assertThat(exception.getCode())
                                .isEqualTo("PRACTICAL_ATTEMPT_INVALID_RESPONSE"));
    }

    /**
     * Verifies that request serialization produces snake_case and excludes Git template metadata.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesAttemptAndCourseWithoutGitCommitReference() throws Exception {
        String json = new ObjectMapper().writeValueAsString(request());

        assertThat(json).contains("\"attempt_id\"", "\"practical_challenge_id\"", "\"student_id\"",
                "\"course_id\":\"" + COURSE_ID + "\"")
                .doesNotContain("templateCommitSha", "contentId", "attemptId", "practicalChallengeId", "studentId", "courseId");
    }

    /**
     * Verifies that the effective LLM permission travels as an explicit snake_case boolean and
     * that an omitted compatibility value fails closed.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesTheEffectiveLlmAllowedAsAnExplicitSnakeCaseBoolean() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String omitted = mapper.writeValueAsString(request());
        String allowed = mapper.writeValueAsString(new PracticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, null, true));

        assertThat(omitted).contains("\"llm_allowed\":false").doesNotContain("llmAllowed");
        assertThat(allowed).contains("\"llm_allowed\":true").doesNotContain("llmAllowed");
    }

    /**
     * Verifies that the node AI roles travel as an optional snake_case array and that an
     * inherited challenge evaluator omits the member.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesTheNodeAiRolesAsAnOptionalSnakeCaseArray() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String inherited = mapper.writeValueAsString(new PracticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, null, true, null, null, null, null,
                false, null, null, null));
        String nodeRoles = mapper.writeValueAsString(new PracticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, null, true, null, null,
                List.of("TUTOR", "CORRECTOR"), null, false, null, null, null));

        assertThat(inherited).doesNotContain("ai_roles").doesNotContain("aiRoles");
        assertThat(nodeRoles).contains("\"ai_roles\":[\"TUTOR\",\"CORRECTOR\"]").doesNotContain("aiRoles");
    }

    /**
     * Verifies that the course section travels as snake_case when Roadmap reported one and
     * that the member is omitted otherwise, so the opening never depends on it.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesTheCourseSectionOnlyWhenReported() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        UUID section = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String omitted = mapper.writeValueAsString(request());
        String reported = mapper.writeValueAsString(new PracticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, null, false, null, null, null, section,
                false, null, null, null));

        assertThat(omitted).doesNotContain("course_section_id").doesNotContain("courseSectionId");
        assertThat(reported).contains("\"course_section_id\":\"" + section + "\"")
                .doesNotContain("courseSectionId");
    }

    /**
     * Verifies that the grading mode travels as a snake_case string and is omitted when unknown.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesTheGradingModeOnlyWhenKnown() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String omitted = mapper.writeValueAsString(request());

        assertThat(omitted).doesNotContain("grading_mode").doesNotContain("gradingMode");
        for (GradingMode mode : GradingMode.values()) {
            String json = mapper.writeValueAsString(new PracticalAttemptCreationRequest(
                    ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, null, false, mode, null, null, null,
                    false, null, null, null));

            assertThat(json).contains("\"grading_mode\":\"" + mode.name() + "\"").doesNotContain("gradingMode");
        }
    }

    /**
     * Verifies that deadline and course cohort are correctly formatted in snake_case on the wire.
     *
     * @throws Exception if JSON serialization fails
     */
    @Test
    void serializesDeadlineAndCourseCohortInSnakeCase() throws Exception {
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        PracticalAttemptCreationRequest req = new PracticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID, COURSE_ID, deadline);
        String json = new ObjectMapper().writeValueAsString(req);

        assertThat(json).contains("\"course_cohort_id\":\"" + COURSE_ID + "\"")
                .contains("\"deadline\":\"2026-10-15T18:00:00Z\"");
    }

    /**
     * Verifies that unexpected or expanded Git commit fields in Tema 05 responses are safely ignored.
     *
     * @throws Exception if JSON deserialization fails
     */
    @Test
    void ignoresGitCommitMetadataInTheExpandedTema05Response() throws Exception {
        String json = "{\"id\":\"" + ATTEMPT_ID + "\",\"practical_challenge_id\":\"" + CHALLENGE_ID
                + "\",\"challenge_title\":\"Sorting\",\"creation_datetime\":\"2026-09-26T12:00:00Z\","
                + "\"status\":\"STARTED\",\"versionCommitSha\":\"git-sha\","
                + "\"requested_course_id\":\"" + COURSE_ID + "\","
                + "\"requestedTemplateCommitSha\":\"git-sha\"}";

        PracticalAttemptCreationResponse response = new ObjectMapper().readValue(
                json, PracticalAttemptCreationResponse.class);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.practicalChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.requestedCourseId()).isEqualTo(COURSE_ID);
    }

    /**
     * Verifies that invoking the client without a configured creation path throws SERVICE_UNAVAILABLE.
     */
    @Test
    void rejectsAnUnconfiguredRouteWithoutCallingGateway() {
        GatewayPracticalAttemptProvisioningClient unconfigured = new GatewayPracticalAttemptProvisioningClient(
                restClient, tokenProvider, new PracticalChallengeGatewayProperties("", STATUS_PATH, SERVICE_ID, SCOPE));

        assertThatThrownBy(() -> unconfigured.create(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(restClient, never()).post();
    }

    /**
     * Verifies that an HTTP 409 Conflict response maps to PRACTICAL_ATTEMPT_CONFLICT without assuming workspace presence.
     */
    @Test
    void reportsConflictWithoutAssumingTheWorkspaceExists() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class))
                .thenThrow(new HttpClientErrorException(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    /**
     * Verifies that a 409 carrying the validated bug-fix baseline problem is forwarded as the
     * definitive answer it is, with its original status and cause, instead of the generic
     * ambiguous conflict that used to be polled until a retryable 503.
     */
    @Test
    void preservesTheDefinitiveBaselineConflictFromTema05() {
        stubCreateFailing(409, bugFixBaselineProblem());

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    // BAD_GATEWAY is the internal definitive classification, mirroring the
                    // permanent-rejection mapping of every other validated 4xx problem.
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.isAmbiguousOutcome()).isFalse();
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/bug-fix-baseline-not-ready");
                    assertThat(problem.getTitle()).isEqualTo("Conflict");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
                });
    }

    /**
     * Verifies that the validated refusal exposes the upstream code and the 4xx status the engine
     * persists on the attempt, so the attempt response can explain why it never started.
     */
    @Test
    void exposesTheUpstreamCodeAndFourXxStatusOfAValidatedRefusal() {
        stubCreateFailing(409, bugFixBaselineProblem());

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.upstreamCode()).isEqualTo("PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
                    assertThat(failure.upstreamHttpStatus()).isEqualTo(409);
                });
    }

    /**
     * Verifies that a retryable validated problem keeps no upstream status: only definitive 4xx
     * refusals are persisted with their status.
     */
    @Test
    void keepsNoUpstreamStatusForARetryableValidatedProblem() {
        stubCreateFailing(429, rateLimitedProblem());

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.upstreamCode()).isEqualTo("PRACTICAL_GIT_PROVIDER_RATE_LIMITED");
                    assertThat(failure.upstreamHttpStatus()).isNull();
                });
    }

    /**
     * Verifies that a 409 asking for the creator's approval of the grading prompt is a definitive
     * answer, not the ambiguous "attempt already exists" conflict that gets polled.
     */
    @Test
    void preservesTheDefinitiveGradingPromptApprovalConflictFromTema05() {
        stubCreateFailing(409, gradingPromptApprovalProblem());

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.isAmbiguousOutcome()).isFalse();
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/grading-prompt-approval-required");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED");
                });
    }

    /**
     * Verifies that a 409 saying the grading plan needs the automatic grading mode closes the attempt
     * instead of being polled forever as "the attempt already exists".
     */
    @Test
    void preservesTheDefinitiveGradingPlanModeConflictFromTema05() {
        stubCreateFailing(409, gradingPlanModeProblem());

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.isAmbiguousOutcome()).isFalse();
                    assertThat(failure.getProblem().getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/grading-plan-mode-unsupported");
                    assertThat(failure.getProblem().getProperties())
                            .containsEntry("code", "PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED");
                });
    }

    /**
     * Verifies that a 409 without a validated problem body keeps the legacy ambiguous
     * conflict, so the workspace status is checked instead of the attempt being closed.
     */
    @Test
    void keepsTheGenericConflictWhenThe409CarriesNoValidatedProblem() {
        stubCreateFailing(409, "{\"detail\":\"unexpected conflict\"}");

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_CONFLICT");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(exception.isAmbiguousOutcome()).isTrue();
                });
    }

    /**
     * Verifies that permanent upstream 4xx client errors map to BAD_GATEWAY while suppressing sensitive upstream details.
     *
     * @param upstreamStatus HTTP status code returned by the upstream service
     */
    @ParameterizedTest
    @ValueSource(ints = {400, 404, 422})
    void reportsClientErrorsAsPermanentRejectionWithoutExposingTheUpstreamDetail(int upstreamStatus) {
        stubCreateFailing(upstreamStatus, "{\"detail\":\"secret-internal-field must be a UUID\"}");

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getMessage())
                            .contains("HTTP " + upstreamStatus)
                            .doesNotContain("secret-internal-field");
                    assertThat(exception.getCause()).isInstanceOf(RestClientResponseException.class);
                });
    }

    /**
     * Verifies that a structured student Git problem from Tema 05 reaches the caller unchanged
     * while the engine keeps classifying it as a permanent rejection.
     */
    @Test
    void preservesTheStudentGitProblemFromTema05() {
        stubCreateFailing(422, studentGitProblem(), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.getRetryAfter()).isNull();
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/student-git-not-configured");
                    assertThat(problem.getTitle()).isEqualTo("Unprocessable Entity");
                    assertThat(problem.getDetail())
                            .isEqualTo("The student has no Git account configured for the course provider");
                    assertThat(problem.getInstance().toString())
                            .isEqualTo("/api/practical-challenge/attempts");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED")
                            .containsEntry("params", Map.of("provider", "github"))
                            .containsEntry("errors", List.of())
                            .containsEntry("timestamp", "2026-10-21T10:48:31.222000000Z")
                            .containsEntry("error", "Unprocessable Entity")
                            .containsEntry("message",
                                    "The student has no Git account configured for the course provider");
                });
    }

    /**
     * Verifies that a structured dependency problem from Tema 05 keeps its status, members and
     * Retry-After, while the engine treats it as a permanent rejection so it is not repeated.
     */
    @Test
    void preservesTheStructuredDependencyProblemAndItsRetryAfter() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "17");
        stubCreateFailing(503, identityProblem(), headers);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getRetryAfter()).isEqualTo("17");
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/identity-unavailable");
                    assertThat(problem.getDetail()).isEqualTo("The student identity could not be resolved");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "SERVICE_UNAVAILABLE")
                            .containsEntry("params", Map.of("dependency", "identity"))
                            .containsEntry("errors", List.of())
                            .containsEntry("error", "Service Unavailable")
                            .containsEntry("message", "The student identity could not be resolved");
                });
    }

    /**
     * Verifies that the provider rate limit emitted by the opening keeps its status, code,
     * params, legacy retry member and Retry-After.
     */
    @Test
    void preservesTheProviderRateLimitedProblemAndItsRetryAfter() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "42");
        stubCreateFailing(429, rateLimitedProblem(), headers);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getRetryAfter()).isEqualTo("42");
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/provider-rate-limited");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "PRACTICAL_GIT_PROVIDER_RATE_LIMITED")
                            .containsEntry("params", Map.of("retryAfterSeconds", 42))
                            .containsEntry("retry_after_seconds", 42L);
                });
    }

    /**
     * Verifies that a permanent provider rejection emitted by the opening keeps its status,
     * code and params.
     */
    @Test
    void preservesTheProviderRejectedProblem() {
        stubCreateFailing(502, providerRejectedProblem(), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    ProblemDetail problem = failure.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY.value());
                    assertThat(problem.getType().toString())
                            .isEqualTo("https://tpi.utn.frc/errors/provider-rejected");
                    assertThat(problem.getProperties())
                            .containsEntry("code", "BAD_GATEWAY")
                            .containsEntry("params", Map.of("dependency", "git-provider"));
                });
    }

    /**
     * Verifies that the permanent workspace-not-configured 503 is classified as a definitive
     * failure, so the attempt is cancelled instead of retried, while its cause is preserved.
     */
    @Test
    void classifiesPermanentWorkspaceNotConfigured503AsDefinitive() {
        stubCreateFailing(503, workspaceNotConfiguredProblem(), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.isAmbiguousOutcome()).isFalse();
                    assertThat(failure.getRetryAfter()).isNull();
                    assertThat(failure.getProblem().getStatus())
                            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
                    assertThat(failure.getProblem().getProperties())
                            .containsEntry("code", "PRACTICAL_WORKSPACE_NOT_CONFIGURED");
                });
    }

    /**
     * Verifies that the permanent rejected-credential 503 is classified as a definitive
     * failure, so the attempt is cancelled instead of retried, while its cause is preserved.
     */
    @Test
    void classifiesPermanentCredentialRejected503AsDefinitive() {
        stubCreateFailing(503, credentialRejectedProblem(), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(failure.isAmbiguousOutcome()).isFalse();
                    assertThat(failure.getProblem().getProperties())
                            .containsEntry("code", "PRACTICAL_GIT_CREDENTIAL_REJECTED");
                });
    }

    /**
     * Verifies that the workspace-provisioning 503 stays ambiguous, so the caller keeps
     * checking the workspace and can still recover it as READY.
     */
    @Test
    void keepsWorkspaceProvisioning503Ambiguous() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "9");
        stubCreateFailing(503, workspaceProvisioningProblem(), headers);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.isAmbiguousOutcome()).isTrue();
                    assertThat(failure.getRetryAfter()).isEqualTo("9");
                    assertThat(failure.getProblem().getProperties())
                            .containsEntry("code", "PRACTICAL_WORKSPACE_PROVISIONING");
                });
    }

    /**
     * Verifies that a structured body with a known shape but a code outside the confirmed
     * opening contract is not forwarded and keeps the legacy sanitized rejection.
     */
    @Test
    void doesNotForwardAnUnknownStructuredCode() {
        String body = studentGitProblem().replace("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                "PRACTICAL_ATTEMPT_ALREADY_EXECUTED");
        stubCreateFailing(422, body, null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that a structured body whose code is not a stable machine code is not forwarded and
     * keeps the legacy sanitized rejection.
     */
    @Test
    void doesNotForwardAProblemWithAnUnsafeCode() {
        String body = studentGitProblem().replace("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED", "leaked internal detail");
        stubCreateFailing(422, body, null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });
    }

    /**
     * Verifies that a structured body whose declared status disagrees with the transport status is
     * not forwarded and keeps the legacy sanitized rejection.
     */
    @Test
    void doesNotForwardAProblemWhoseDeclaredStatusDiffersFromTheTransport() {
        stubCreateFailing(422, studentGitProblem().replace("\"status\": 422", "\"status\": 500"), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that a malformed instance URI is not forwarded and keeps the legacy rejection.
     */
    @Test
    void doesNotForwardAProblemWithAMalformedInstanceUri() {
        stubCreateFailing(422,
                studentGitProblem().replace("\"/api/practical-challenge/attempts\"", "\"http://[\""), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that a malformed timestamp is not forwarded and keeps the legacy rejection.
     */
    @Test
    void doesNotForwardAProblemWithAMalformedTimestamp() {
        stubCreateFailing(422,
                studentGitProblem().replace("\"2026-10-21T10:48:31.222000000Z\"",
                        "\"2026-10-21 10:48:31\""), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that params with an unexpected shape are not forwarded and keep the legacy rejection.
     */
    @Test
    void doesNotForwardAProblemWithMalformedParams() {
        stubCreateFailing(422,
                studentGitProblem().replace("\"params\": {\"provider\": \"github\"}", "\"params\": \"github\""),
                null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that an oversized problem body is not forwarded and keeps the legacy rejection.
     */
    @Test
    void doesNotForwardAnOversizedProblemBody() {
        stubCreateFailing(422, studentGitProblem() + " ".repeat(17_000), null);

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception).isNotInstanceOf(PracticalAttemptProblemException.class);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                });
    }

    /**
     * Verifies that 401, 403, 408, 429, and 5xx errors map to SERVICE_UNAVAILABLE so they remain retryable.
     *
     * @param upstreamStatus HTTP status code returned by the upstream service
     */
    @ParameterizedTest
    @ValueSource(ints = {401, 403, 408, 429, 500, 502, 503, 504})
    void keepsAuthenticationTimeoutThrottlingAndServerErrorsRetryable(int upstreamStatus) {
        stubCreateFailing(upstreamStatus, "");

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    /**
     * Verifies that network connection timeouts map to PRACTICAL_ATTEMPT_UNAVAILABLE without retrying.
     */
    @Test
    void reportsTimeoutAsAnUnknownRemoteOutcomeWithoutRetrying() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenThrow(new ResourceAccessException("timeout"));

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .hasMessageContaining("unknown");
        verify(restClient).post();
    }

    /**
     * Verifies that a creation response referencing an unexpected course ID is rejected with BAD_GATEWAY.
     */
    @Test
    void rejectsResponseForAnotherCourse() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new PracticalAttemptCreationResponse(
                        ATTEMPT_ID, CHALLENGE_ID, "Sorting", Instant.now(), "STARTED", UUID.randomUUID())));

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    /**
     * Verifies that a creation response referencing an unexpected attempt ID is rejected with BAD_GATEWAY.
     */
    @Test
    void rejectsResponseForAnotherAttempt() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class)).thenReturn(ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new PracticalAttemptCreationResponse(
                        UUID.randomUUID(), CHALLENGE_ID, "Sorting", Instant.now(), "STARTED", COURSE_ID)));

        assertThatThrownBy(() -> client.create(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    /**
     * Verifies that 409 Conflict preserves its dedicated error code and avoids warning log noise.
     */
    @Test
    void keepsConflictCodeAndSkipsRejectionLoggingWhenUpstreamReturns409() {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            stubCreateFailing(409, "{\"detail\":\"already exists\"}");

            assertThatThrownBy(() -> client.create(request()))
                    .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                        assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_CONFLICT");
                        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(exception.getCause()).isInstanceOf(RestClientResponseException.class);
                    });
            assertThat(appender.list).isEmpty();
        } finally {
            detachAppender(appender);
        }
    }

    /**
     * Verifies that error response bodies are sanitized, single-line normalized, and capped at 300 characters in logs.
     */
    @Test
    void logsUpstreamBodyTruncatedToThreeHundredCharsOnASingleLine() {
        ListAppender<ILoggingEvent> appender = attachAppender();
        try {
            String body = "first\nsecond\nthird " + "x".repeat(500);
            stubCreateFailing(400, body);

            assertThatThrownBy(() -> client.create(request()))
                    .isInstanceOf(PracticalAttemptProvisioningException.class);

            assertThat(appender.list).hasSize(1);
            String message = appender.list.get(0).getFormattedMessage();
            String logged = message.substring(message.indexOf("upstreamBody=") + "upstreamBody=".length());
            assertThat(message).contains("upstreamStatus=400");
            assertThat(logged).hasSize(300).startsWith("first second").doesNotContain("\n", "\r");
        } finally {
            detachAppender(appender);
        }
    }

    /**
     * Attaches a test log appender to capture logs emitted by the provisioning client.
     *
     * @return active list appender
     */
    private ListAppender<ILoggingEvent> attachAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(GatewayPracticalAttemptProvisioningClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    /**
     * Detaches and stops the test log appender.
     *
     * @param appender log appender to stop and remove
     */
    private void detachAppender(ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(GatewayPracticalAttemptProvisioningClient.class);
        logger.detachAppender(appender);
        appender.stop();
    }

    /**
     * Stubs the REST client to throw an exception with the specified upstream status and response body.
     *
     * @param upstreamStatus HTTP status code returned by the mock upstream
     * @param body raw response body string
     */
    private void stubCreateFailing(int upstreamStatus, String body) {
        stubCreateFailing(upstreamStatus, body, null);
    }

    /**
     * Stubs the REST client to throw an exception with the specified upstream status, body and headers.
     *
     * @param upstreamStatus HTTP status code returned by the mock upstream
     * @param body raw response body string
     * @param headers response headers, possibly null
     */
    private void stubCreateFailing(int upstreamStatus, String body, HttpHeaders headers) {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(PATH)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class))
                .thenThrow(new RestClientResponseException(
                        "upstream " + upstreamStatus, HttpStatusCode.valueOf(upstreamStatus), "upstream",
                        headers, body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }

    private static String studentGitProblem() {
        return """
                {
                  "timestamp": "2026-10-21T10:48:31.222000000Z",
                  "type": "https://tpi.utn.frc/errors/student-git-not-configured",
                  "status": 422,
                  "error": "Unprocessable Entity",
                  "message": "The student has no Git account configured for the course provider",
                  "detail": "The student has no Git account configured for the course provider",
                  "title": "Unprocessable Entity",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                  "params": {"provider": "github"},
                  "errors": []
                }
                """;
    }

    private static String bugFixBaselineProblem() {
        return """
                {
                  "timestamp": "2026-10-23T18:00:00.123456000Z",
                  "type": "https://tpi.utn.frc/errors/bug-fix-baseline-not-ready",
                  "status": 409,
                  "error": "Conflict",
                  "message": "No run of the original code is ready for the current commits",
                  "detail": "No run of the original code is ready for the current commits",
                  "title": "Conflict",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_BUG_FIX_BASELINE_NOT_READY",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static String gradingPromptApprovalProblem() {
        return """
                {
                  "timestamp": "2026-10-24T05:10:00.123456000Z",
                  "type": "https://tpi.utn.frc/errors/grading-prompt-approval-required",
                  "status": 409,
                  "error": "Conflict",
                  "message": "The current grading prompt requires creator approval before starting LLM attempts",
                  "detail": "The current grading prompt requires creator approval before starting LLM attempts",
                  "title": "Conflict",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static String gradingPlanModeProblem() {
        return """
                {
                  "timestamp": "2026-11-10T13:22:06.962000000Z",
                  "type": "https://tpi.utn.frc/errors/grading-plan-mode-unsupported",
                  "status": 409,
                  "error": "Conflict",
                  "message": "A grading plan requires an automatic Motor grading mode",
                  "detail": "A grading plan requires an automatic Motor grading mode",
                  "title": "Conflict",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static String identityProblem() {
        return """
                {
                  "timestamp": "2026-10-21T10:48:30.895000000Z",
                  "type": "https://tpi.utn.frc/errors/identity-unavailable",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "The student identity could not be resolved",
                  "detail": "The student identity could not be resolved",
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "SERVICE_UNAVAILABLE",
                  "params": {"dependency": "identity"},
                  "errors": []
                }
                """;
    }

    private static String rateLimitedProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:03Z",
                  "type": "https://tpi.utn.frc/errors/provider-rate-limited",
                  "status": 429,
                  "error": "Too Many Requests",
                  "message": "The Git provider asked to slow down",
                  "detail": "The Git provider asked to slow down",
                  "retry_after_seconds": 42,
                  "title": "Too Many Requests",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_GIT_PROVIDER_RATE_LIMITED",
                  "params": {"retryAfterSeconds": 42},
                  "errors": []
                }
                """;
    }

    private static String providerRejectedProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:04Z",
                  "type": "https://tpi.utn.frc/errors/provider-rejected",
                  "status": 502,
                  "error": "Bad Gateway",
                  "message": "The Git provider rejected the request",
                  "detail": "The Git provider rejected the request",
                  "title": "Bad Gateway",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "BAD_GATEWAY",
                  "params": {"dependency": "git-provider"},
                  "errors": []
                }
                """;
    }

    private static String workspaceNotConfiguredProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:06Z",
                  "type": "https://tpi.utn.frc/errors/workspace-not-configured",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "The workspace for this challenge is not configured",
                  "detail": "The workspace for this challenge is not configured",
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_WORKSPACE_NOT_CONFIGURED",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static String credentialRejectedProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:07Z",
                  "type": "https://tpi.utn.frc/errors/provider-credential-rejected",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "The Git provider rejected the configured credentials",
                  "detail": "The Git provider rejected the configured credentials",
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_GIT_CREDENTIAL_REJECTED",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static String workspaceProvisioningProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:05Z",
                  "type": "https://tpi.utn.frc/errors/workspace-provisioning",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "The workspace is still being prepared",
                  "detail": "The workspace is still being prepared",
                  "retry_after_seconds": 9,
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_WORKSPACE_PROVISIONING",
                  "params": {},
                  "errors": []
                }
                """;
    }

    /**
     * Constructs a default practical attempt creation request for tests.
     *
     * @return populated creation request record
     */
    private PracticalAttemptCreationRequest request() {
        return new PracticalAttemptCreationRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID);
    }
}
