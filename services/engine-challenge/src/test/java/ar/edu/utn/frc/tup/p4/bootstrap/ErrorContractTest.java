package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Verifies the selected new composition emits the shared RFC 9457 error contract. */
@SpringBootTest(classes = EngineTestConfiguration.class,
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "app.outbox.publisher-enabled=false",
            "app.correction.expiration-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "springdoc.swagger-ui.enabled=false"
        })
@AutoConfigureMockMvc
class ErrorContractTest {
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String REQUEST_ID = "req-error-contract";
    private static final String ROUTE = "/api/engine-challenge/challenges/%s/intentos";
    private static final String VALID_BODY = "{\"course_id\":\"" + COURSE_ID + "\",\"node_id\":\"" + NODE_ID
            + "\",\"attempt_type\":\"NORMAL\"}";

    @Autowired
    private MockMvc http;

    @Autowired
    private ChallengeRepository challenges;

    @Autowired
    private ChallengeVersionRepository versions;

    @Autowired
    private PracticalContentReceiptRepository receipts;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @MockitoBean
    private AttemptOpeningOperations openingOperations;

    @MockitoBean
    private CourseParametersProvider parameters;

    @MockitoBean
    private CourseAccessClient courseAccess;

    @BeforeEach
    void configureCourseGit() {
        when(courseAccess.hasGitOrganization(any(), any())).thenReturn(true);
    }


    @Test
    void missingCourseGitReturnsItsOwn422BeforeReservation() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(courseAccess.hasGitOrganization(COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-git-not-configured"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_COURSE_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID))
                .andExpect(header().doesNotExist("Retry-After"));
        verify(openingOperations, never()).reserve(any());
    }

    @Test
    void unauthenticatedRequestReturnsNotAuthenticatedProblem() throws Exception {
        String route = route(UUID.randomUUID());
        http.perform(post(route).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.title").value("Not authenticated"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value(route))
                .andExpect(jsonPath("$.request_id").doesNotExist());
    }

    @Test
    void wrongRoleReturnsAccessDeniedProblemWithRequestId() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(jsonPath("$.title").value("Access denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail")
                        .value("You do not have permission for this operation."))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID))
                .andExpect(jsonPath("$.requestId").doesNotExist());
    }

    @Test
    void violationEntriesUseExactlyTheSnakeCaseKeys() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        String response = http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> violation = JsonPath.read(response, "$.violations[0]");
        assertThat(violation).containsOnlyKeys("field", "message", "code", "rejected_value")
                .doesNotContainKey("rejectedValue");
    }

    @Test
    void malformedBodyReturnsInvalidRequestProblem() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{"), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-request"))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("The request is invalid."));
    }

    @Test
    void missingFieldReturnsViolationProblem() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.violations[0].field").value("course_id"))
                .andExpect(jsonPath("$.violations[0].code").value("NotNull"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"node_id\":null"})
    void missingOrNullNodeReturnsValidationProblem(String nodeField) throws Exception {
        String body = "{\"course_id\":\"" + COURSE_ID + "\",\"attempt_type\":\"NORMAL\"" + nodeField + "}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.violations[0].field").value("node_id"))
                .andExpect(jsonPath("$.violations[0].code").value("NotNull"));
    }

    @Test
    void unknownChallengeReturnsNotFoundProblem() throws Exception {
        when(parameters.current()).thenReturn(rewardParameters());
        when(parameters.forCourse(any(UUID.class), any())).thenReturn(rewardParameters());
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null));

        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-found"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("The requested resource was not found."));
    }

    @Test
    void personWithoutOrganizationGetsTheUnknownRouteBody() throws Exception {
        UUID challengeId = publishedPracticalChallenge();

        String missingOrganization = http.perform(post(route(challengeId))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.REQUEST_ID, REQUEST_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"))
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andReturn().getResponse().getContentAsString();
        String unknownRoute = http.perform(asUser(get("/api/engine-challenge/no-such-route"), "STUDENT"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(withoutVolatileMembers(missingOrganization))
                .isEqualTo(withoutVolatileMembers(unknownRoute));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "prerequisite_pending", "group_restricted", "date_restricted",
            "unit_prerequisite_pending", "origin_unavailable", "future_restriction"})
    void notEligibleStudentReturnsForbiddenProblem(String reason) throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(false, reason));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-eligible"))
                .andExpect(jsonPath("$.title").value("Student not eligible"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail")
                        .value("The student is not eligible to start this challenge."))
                .andExpect(reason == null || reason.isBlank()
                        ? jsonPath("$.reason").doesNotExist() : jsonPath("$.reason").value(reason));
    }

    @Test
    void unavailableDependencyReturnsRetryAfterProblem() throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenThrow(new RoadmapUnavailableException());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                .andExpect(jsonPath("$.title").value("Service Unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail")
                        .value("A required service is temporarily unavailable."))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
    }

    @Test
    void accountingRefusalReturnsConflictProblemWithTheReason() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any()))
                .thenThrow(new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/accounting-reservation-rejected"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Accounting rejected the reservation for this attempt."))
                .andExpect(jsonPath("$.reason").value("INSUFFICIENT_LIVES"))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
        verify(openingOperations).reserve(any());
    }

    @Test
    void unavailableAccountingReturnsRetryAfterProblem() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Accounting is down"));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").value("A required service is temporarily unavailable."))
                .andExpect(jsonPath("$.reason").doesNotExist());
        verify(openingOperations).reserve(any());
    }

    @Test
    void invalidAccountingExchangeReturnsBadGatewayProblem() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_INVALID", HttpStatus.BAD_GATEWAY, "Accounting refused the request"));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/accounting-reservation-invalid"))
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.detail").value("The request could not be processed."));
        verify(openingOperations).reserve(any());
    }

    @Test
    void malformedUserIdentityIsNotAuthenticated() throws Exception {
        http.perform(post(route(UUID.randomUUID()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "not-a-uuid")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void malformedRoleListIsNotAuthenticated() throws Exception {
        http.perform(post(route(UUID.randomUUID()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT, ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"));
    }

    @Test
    void servicePrincipalWithoutTheStudentRoleIsForbidden() throws Exception {
        http.perform(post(route(UUID.randomUUID()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "courses-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,courses.assignment.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void unsupportedMediaTypeReturnsProblem() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.TEXT_PLAIN).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/unsupported-media-type"))
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void unsupportedMethodReturnsProblem() throws Exception {
        http.perform(asUser(patch(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/method-not-allowed"))
                .andExpect(jsonPath("$.status").value(405));
    }

    // --- Common error contract (issue #270): code, params, errors and timestamp on the wire ---

    @Test
    void unauthenticatedRequestAnswersTheUnauthenticatedCode() throws Exception {
        http.perform(post(route(UUID.randomUUID())).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"));
    }

    @Test
    void wrongRoleAnswersTheForbiddenCodeAndKeepsTheHiddenDetail() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.detail").value("You do not have permission for this operation."))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
    }

    @Test
    void malformedBodyAnswersTheBadRequestCode() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{"), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-request"))
                .andExpect(jsonPath("$.detail").value("The request is invalid."));
    }

    @Test
    void missingFieldAnswersTheValidationCodeAndKeepsTheViolations() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.violations[0].field").value("course_id"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void unknownChallengeAnswersTheEngineChallengeCode() throws Exception {
        when(parameters.current()).thenReturn(rewardParameters());
        when(parameters.forCourse(any(UUID.class), any())).thenReturn(rewardParameters());
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null));

        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENGINE_CHALLENGE_NOT_FOUND"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/challenge-not-found"));
    }

    @Test
    void ineligibleStudentAnswersTheEngineEligibilityCodeBesideTheReason() throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(false, "prerequisite_pending"));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ENGINE_STUDENT_NOT_ELIGIBLE"))
                .andExpect(jsonPath("$.reason").value("prerequisite_pending"));
    }

    @Test
    void roadmapOutageAnswersServiceUnavailableNamingRoadmap() throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenThrow(new RoadmapUnavailableException());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("roadmap"))
                .andExpect(jsonPath("$.params.retryAfterSeconds").value(5))
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
    }

    @Test
    void theParamsKeysTravelInCamelCaseAsTheContractAsks() throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenThrow(new RoadmapUnavailableException());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(jsonPath("$.params.retryAfterSeconds").exists())
                .andExpect(jsonPath("$.params.retry_after_seconds").doesNotExist());
    }

    @Test
    void accountingRefusalAnswersTheEngineReservationCodeBesideTheReason() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any()))
                .thenThrow(new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ENGINE_ACCOUNTING_RESERVATION_REJECTED"))
                .andExpect(jsonPath("$.reason").value("INSUFFICIENT_LIVES"));
    }

    @Test
    void accountingOutageAnswersServiceUnavailableNamingAccounting() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Accounting is down"));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("accounting"));
    }

    @Test
    void invalidAccountingExchangeAnswersBadGatewayNamingAccounting() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenThrow(new AccountingReservationException(
                "ACCOUNTING_RESERVATION_INVALID", HttpStatus.BAD_GATEWAY, "Accounting refused the request"));

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("BAD_GATEWAY"))
                .andExpect(jsonPath("$.params.dependency").value("accounting"))
                .andExpect(jsonPath("$.params.retryAfterSeconds").doesNotExist())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/accounting-reservation-invalid"));
    }

    @Test
    void unsupportedMediaTypeAnswersItsGenericCode() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.TEXT_PLAIN).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unsupportedMethodAnswersItsGenericCode() throws Exception {
        http.perform(asUser(patch(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unsupportedMethodNamesTheReceivedVerbAndTheSupportedOnes() throws Exception {
        http.perform(asUser(patch(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.params.method").value("PATCH"))
                .andExpect(jsonPath("$.params.allowed").isArray())
                .andExpect(jsonPath("$.params.allowed").value(hasItem("POST")));
    }

    @Test
    void anUnavailableDependencyAdvertisesTheSameDelayInTheHeaderAndTheBody() throws Exception {
        UUID challengeId = publishedPracticalChallenge();
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenThrow(new RoadmapUnavailableException());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.params.retryAfterSeconds").value(5));
    }

    @Test
    void theTimestampTravelsAsAnUtcInstantWithItsZone() throws Exception {
        http.perform(post(route(UUID.randomUUID())).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.timestamp")
                        .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")));
    }

    @Test
    void everyProblemKeepsTheStandardMembersBesideTheContractOnes() throws Exception {
        String response = http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{"), "STUDENT"))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> problem = JsonPath.read(response, "$");
        assertThat(problem).containsKeys("type", "title", "status", "detail", "instance",
                "code", "params", "errors", "timestamp");
    }

    // --- errors[] per invalid field (issue #270, part 3) ---------------------------------------

    @Test
    void aMissingBodyFieldAnswersARequiredEntryWithItsWireName() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("course_id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[0].params").isEmpty());
    }

    @Test
    void aNullNodeAnswersARequiredEntryForTheNode() throws Exception {
        String body = "{\"course_id\":\"" + COURSE_ID + "\",\"attempt_type\":\"NORMAL\",\"node_id\":null}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("node_id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    void anErrorsEntryCarriesExactlyFieldCodeAndParams() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        String response = http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> entry = JsonPath.read(response, "$.errors[0]");
        assertThat(entry).containsOnlyKeys("field", "code", "params");
    }

    @Test
    void theViolationNoLongerEchoesTheValueTheUserSent() throws Exception {
        String body = "{\"node_id\":\"" + NODE_ID + "\",\"attempt_type\":\"NORMAL\"}";
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].rejected_value").value((Object) null));
    }

    @Test
    void anUnreadableBodyAnswersAnEmptyErrorsList() throws Exception {
        http.perform(asUser(post(route(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{"), "STUDENT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    // --- Validated Tema 05 problems forwarded through the authenticated route -------------------

    @Test
    void practicalStudentGitProblemKeepsItsMembersAddsTheMotorRequestIdAndOmitsRetryAfter() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(practicalProblem(
                HttpStatus.UNPROCESSABLE_ENTITY, "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED",
                "student-git-not-configured", Map.of("provider", "github"), null))
                .when(openingOperations).provision(any());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/student-git-not-configured"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.params.provider").value("github"))
                .andExpect(jsonPath("$.instance").value("/api/practical-challenge/attempts"))
                .andExpect(jsonPath("$.timestamp").value("2026-10-21T10:48:31Z"))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
    }

    @Test
    void practicalUnavailableProblemKeepsTheUpstreamRetryAfterAndAddsTheMotorRequestId() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(practicalProblem(
                HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "identity-unavailable",
                Map.of("dependency", "identity"), "12"))
                .when(openingOperations).provision(any());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "12"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/identity-unavailable"))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("identity"))
                .andExpect(jsonPath("$.instance").value("/api/practical-challenge/attempts"))
                .andExpect(jsonPath("$.timestamp").value("2026-10-21T10:48:31Z"))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
    }

    @Test
    void practicalRateLimitedProblemKeepsItsStatusAndRetryAfter() throws Exception {
        UUID challengeId = challengeReadyForReservation();
        when(openingOperations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        doThrow(practicalProblem(
                HttpStatus.TOO_MANY_REQUESTS, "PRACTICAL_GIT_PROVIDER_RATE_LIMITED",
                "provider-rate-limited", Map.of("retryAfterSeconds", 30), null))
                .when(openingOperations).provision(any());

        http.perform(asUser(post(route(challengeId))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "STUDENT"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rate-limited"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_GIT_PROVIDER_RATE_LIMITED"))
                .andExpect(jsonPath("$.instance").value("/api/practical-challenge/attempts"))
                .andExpect(jsonPath("$.timestamp").value("2026-10-21T10:48:31Z"))
                .andExpect(jsonPath("$.request_id").value(REQUEST_ID));
    }

    private static PracticalAttemptProblemException practicalProblem(
            HttpStatus status, String code, String typeSlug, Map<String, Object> params, String retryAfter) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Upstream detail");
        problem.setType(URI.create("https://tpi.utn.frc/errors/" + typeSlug));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("code", code);
        problem.setProperty("params", params);
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:31Z");
        problem.setProperty("error", status.getReasonPhrase());
        problem.setProperty("message", "Upstream detail");
        return new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, retryAfter, null);
    }

    private String route(UUID challengeId) {
        return ROUTE.formatted(challengeId);
    }

    /** A published practical challenge whose content is confirmed, so opening reaches the reservation. */
    private UUID challengeReadyForReservation() {
        UUID challengeId = publishedPracticalChallenge();
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), LocalDateTime.now()));
        when(parameters.current()).thenReturn(rewardParameters());
        when(parameters.forCourse(any(UUID.class), any())).thenReturn(rewardParameters());
        when(openingOperations.checkEligibility(any(), any(), any()))
                .thenReturn(new AttemptEligibility(true, null));
        return challengeId;
    }

    private UUID publishedPracticalChallenge() {
        UUID challengeId = UUID.randomUUID();
        LocalDateTime createdAt = LocalDateTime.now().minusDays(1);
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(STUDENT_ID)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT_ID).createdAt(createdAt).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                .versionNumber(1).title("Error contract").difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true).retries(2).approvalThreshold(60).createdBy(STUDENT_ID)
                .createdAt(createdAt).build());
        return challengeId;
    }

    private static Map<String, Object> withoutVolatileMembers(String problem) {
        Map<String, Object> members = JsonPath.parse(problem).json();
        members.remove("timestamp");
        members.remove("instance");
        return members;
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .header(IdentityHeaders.REQUEST_ID, REQUEST_ID);
    }

    private CourseParameters rewardParameters() {
        return new CourseParameters(Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null);
    }
}
