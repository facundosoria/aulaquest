package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import java.net.SocketTimeoutException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Contract tests for GatewayPracticalChallengeClient verifying the content-exists endpoint.
 */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalChallengeClientTest {

    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID PROFESSOR = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID STUDENT = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String ELIGIBILITY_PATH = "/internal/professors/{professorId}/git-authoring-eligibility";
    private static final String ELIGIBILITY_URL =
            "http://gateway.test/internal/professors/" + PROFESSOR + "/git-authoring-eligibility";
    private static final String STUDENT_ELIGIBILITY_PATH =
            "/internal/students/{studentId}/git-workspace-eligibility";
    private static final String STUDENT_ELIGIBILITY_URL =
            "http://gateway.test/internal/students/" + STUDENT + "/git-workspace-eligibility"
                    + "?course_id=" + COURSE + "&practical_challenge_id=" + CHALLENGE;
    private static final String CONTENT_SCOPE = "practical-challenge.ping.read";
    private static final String ELIGIBILITY_SCOPE = "practical-challenge.git-authoring-eligibility.read";

    @Mock
    private GatewayServiceTokenProvider tokens;

    private GatewayPracticalChallengeClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalChallengeClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical-challenge-service",
                        CONTENT_SCOPE),
                "/challenges/{id}/content-exists", ELIGIBILITY_PATH, STUDENT_ELIGIBILITY_PATH,
                ELIGIBILITY_SCOPE);
        lenient().when(tokens.tokenFor("practical-challenge-service", CONTENT_SCOPE))
                .thenReturn("service-token");
        lenient().when(tokens.tokenFor("practical-challenge-service", CONTENT_SCOPE, ORGANIZATION))
                .thenReturn("service-token");
        lenient().when(tokens.tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION))
                .thenReturn("service-token");
    }

    @Test
    void contentConfirmationTranslatesTokenOutage() {
        when(tokens.tokenFor("practical-challenge-service", CONTENT_SCOPE, ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("offline"));
        assertThatThrownBy(() -> client.contentExists(CHALLENGE, ORGANIZATION))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(error -> assertThat(((PracticalAttemptProvisioningException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    /**
     * Verifies that contentExists returns true when Tema 05 returns 200 with content_exists: true.
     */
    @Test
    @DisplayName("Returns true when Tema 05 reports content exists")
    void confirmsContentExistsWhenTema05ReportsTrue() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + CHALLENGE + "\",\"content_exists\":true}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.contentExists(CHALLENGE)).isTrue();
        server.verify();
    }

    /**
     * Verifies that contentExists returns false when Tema 05 returns 200 with content_exists: false.
     */
    @Test
    @DisplayName("Returns false when Tema 05 reports content does not exist")
    void returnsFalseWhenTema05ReportsContentDoesNotExist() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + CHALLENGE + "\",\"content_exists\":false}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.contentExists(CHALLENGE)).isFalse();
        server.verify();
    }

    /**
     * Verifies that contentExists returns false when Tema 05 returns 404 Not Found.
     */
    @Test
    @DisplayName("Returns false when Tema 05 responds with 404 Not Found")
    void returnsFalseWhenTema05RespondsNotFound() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withResourceNotFound());

        assertThat(client.contentExists(CHALLENGE)).isFalse();
        server.verify();
    }

    /**
     * Verifies that contentExists wraps 5xx errors in PracticalAttemptProvisioningException (503).
     */
    @Test
    @DisplayName("Throws PracticalAttemptProvisioningException when Tema 05 server error occurs")
    void throwsUnavailableWhenTema05Fails() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.contentExists(CHALLENGE))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
        server.verify();
    }

    @Test
    @DisplayName("Treats an absent grading_plan_active field as no active plan")
    void hasActiveGradingPlanFailsOpenWhenTheFieldIsAbsent() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + CHALLENGE + "\",\"content_exists\":true}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.hasActiveGradingPlan(CHALLENGE, ORGANIZATION)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Returns true only when Tema 05 explicitly reports an active grading plan")
    void hasActiveGradingPlanReadsTheReportedPlan() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + CHALLENGE + "\",\"content_exists\":true,"
                        + "\"grading_plan_active\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.hasActiveGradingPlan(CHALLENGE, ORGANIZATION)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Skips the grading plan guard when Tema 05 is down")
    void hasActiveGradingPlanFailsOpenWhenTema05IsDown() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withServerError());

        assertThat(client.hasActiveGradingPlan(CHALLENGE, ORGANIZATION)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Skips the grading plan guard when the confirmation names another challenge")
    void hasActiveGradingPlanFailsOpenOnAnInvalidConfirmation() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"content_exists\":true,\"grading_plan_active\":true}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.hasActiveGradingPlan(CHALLENGE, ORGANIZATION)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Accepts only the empty 204 of the eligibility preflight")
    void acceptsOnlyAnEmptyNoContent() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION);

        server.verify();
        verify(tokens).tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION);
    }

    @Test
    @DisplayName("Rejects a 204 that unexpectedly carries a body")
    void rejectsNonEmptyNoContent() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.NO_CONTENT).body("unexpected"));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Maps a coherent known 422 to the stable Git-not-configured rejection")
    void mapsKnown422ToGitNotConfigured() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED",
                                "The professor has no active link: secret@example.com")));

        assertThatThrownBy(() -> client.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED");
                    assertThat(exception.getMessage()).doesNotContain("secret@example.com");
                });
        server.verify();
    }

    @Test
    @DisplayName("Maps an unknown 422 code to a sanitized dependency failure")
    void mapsUnknown422ToUnavailable() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem("SOMETHING_ELSE", "raw upstream detail")));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Maps a malformed 422 body to a sanitized dependency failure")
    void mapsMalformed422ToUnavailable() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("not-a-problem"));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Rejects a 422 with a non-integral status number")
    void rejectsFractionalProblemStatus() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED", "detail")
                                .replace("\"status\":422", "\"status\":422.5")));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Rejects a known 422 delivered with the wrong media type")
    void rejectsKnown422WithJsonMediaType() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(problem("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED", "detail")));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Rejects a known 422 with another platform problem type")
    void rejectsKnown422WithAnotherProblemType() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED", "detail")
                                .replace("errors/professor-git-not-configured", "errors/other-problem")));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Rejects any unexpected success instead of treating it as permission")
    void rejectsUnexpected2xx() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Treats 401, 403 and 404 as unavailable, never as permission")
    void rejectsTechnicalAndMissingRouteStatuses() {
        server.expect(requestTo(ELIGIBILITY_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertUnavailable();

        server.reset();
        server.expect(requestTo(ELIGIBILITY_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertUnavailable();

        server.reset();
        server.expect(requestTo(ELIGIBILITY_URL)).andRespond(withResourceNotFound());
        assertUnavailable();

        server.verify();
    }

    @Test
    @DisplayName("Maps a transport timeout to a sanitized dependency failure")
    void mapsTimeoutToUnavailable() {
        server.expect(requestTo(ELIGIBILITY_URL))
                .andRespond(withException(new SocketTimeoutException("timed out")));

        assertUnavailable();
        server.verify();
    }

    @Test
    @DisplayName("Maps a token failure to a sanitized dependency failure")
    void mapsTokenFailureToUnavailable() {
        when(tokens.tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("token unavailable"));

        assertThatThrownBy(() -> client.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode())
                            .isEqualTo("PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE");
                });
    }

    @Test
    @DisplayName("Falls back to the general Tema 05 scope when the eligibility scope is not configured")
    void fallsBackToTheGeneralScope() {
        RestClient.Builder fallbackBuilder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer fallbackServer = MockRestServiceServer.bindTo(fallbackBuilder).build();
        var fallback = new GatewayPracticalChallengeClient(fallbackBuilder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical-challenge-service", "general.scope"),
                "/challenges/{id}/content-exists", ELIGIBILITY_PATH, STUDENT_ELIGIBILITY_PATH, " ");
        when(tokens.tokenFor("practical-challenge-service", "general.scope", ORGANIZATION))
                .thenReturn("fallback-token");
        fallbackServer.expect(requestTo(ELIGIBILITY_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fallback-token"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        fallback.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION);
        fallbackServer.verify();
    }

    @Test
    @DisplayName("Accepts only the empty 204 of the student Git workspace preflight")
    void acceptsStudentGitWorkspace204() {
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.requireStudentGitIdentity(STUDENT, COURSE, CHALLENGE, ORGANIZATION);

        server.verify();
        verify(tokens).tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION);
    }

    @Test
    @DisplayName("Forwards the coherent known student Git 422 without inventing a cause")
    void forwardsStudentGit422() {
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(studentProblem("The student has no Git account configured for the course provider")));

        assertThatThrownBy(() -> client.requireStudentGitIdentity(STUDENT, COURSE, CHALLENGE, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAttemptProblemException.class, exception -> {
                    assertThat(exception.getProblem().getStatus()).isEqualTo(422);
                    assertThat(exception.getProblem().getProperties().get("code"))
                            .isEqualTo("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
                });
        server.verify();
    }

    @Test
    @DisplayName("Treats unknown 422, 404, auth and dependency answers as unavailable, never as permission")
    void studentPreflightFailsClosedOnEveryOtherAnswer() {
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem("SOMETHING_ELSE", "detail")));
        assertStudentUnavailable();

        server.reset();
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL)).andRespond(withResourceNotFound());
        assertStudentUnavailable();

        server.reset();
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertStudentUnavailable();

        server.reset();
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL)).andRespond(withServerError());
        assertStudentUnavailable();

        server.reset();
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertStudentUnavailable();

        server.verify();
    }

    @Test
    @DisplayName("Fails closed when the student preflight route is not configured")
    void studentPreflightNeedsAConfiguredRoute() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        var unconfigured = new GatewayPracticalChallengeClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical-challenge-service",
                        CONTENT_SCOPE),
                "/challenges/{id}/content-exists", ELIGIBILITY_PATH, " ", ELIGIBILITY_SCOPE);

        assertThatThrownBy(() -> unconfigured.requireStudentGitIdentity(
                STUDENT, COURSE, CHALLENGE, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode())
                            .isEqualTo("PRACTICAL_STUDENT_GIT_ELIGIBILITY_UNAVAILABLE");
                });
    }

    @Test
    @DisplayName("Fails closed when content-exists or professor eligibility routes are unconfigured")
    void failsClosedWhenContentOrProfessorRoutesAreUnconfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        var unconfigured = new GatewayPracticalChallengeClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical-challenge-service",
                        CONTENT_SCOPE),
                " ", " ", STUDENT_ELIGIBILITY_PATH, ELIGIBILITY_SCOPE);

        assertThatThrownBy(() -> unconfigured.contentExists(CHALLENGE))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_CONTENT_UNAVAILABLE");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
        assertThatThrownBy(() -> unconfigured.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("Maps student preflight token failure and transport timeout to unavailable")
    void studentPreflightMapsTokenFailureAndTimeoutToUnavailable() {
        when(tokens.tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("token down"));
        assertStudentUnavailable();

        doReturn("service-token")
                .when(tokens).tokenFor("practical-challenge-service", ELIGIBILITY_SCOPE, ORGANIZATION);
        server.expect(requestTo(STUDENT_ELIGIBILITY_URL))
                .andRespond(withException(new SocketTimeoutException("read timed out")));
        assertStudentUnavailable();
        server.verify();
    }

    private void assertStudentUnavailable() {
        assertThatThrownBy(() -> client.requireStudentGitIdentity(STUDENT, COURSE, CHALLENGE, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode())
                            .isEqualTo("PRACTICAL_STUDENT_GIT_ELIGIBILITY_UNAVAILABLE");
                });
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client.requireProfessorGitIdentity(PROFESSOR, ORGANIZATION))
                .isInstanceOfSatisfying(PracticalAuthoringEligibilityException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode())
                            .isEqualTo("PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE");
                });
    }

    private static String problem(String code, String detail) {
        return "{\"type\":\"https://tpi.utn.frc/errors/professor-git-not-configured\","
                + "\"title\":\"Unprocessable Entity\",\"status\":422,"
                + "\"detail\":\"" + detail + "\",\"instance\":\"/api/practical-challenge/internal\","
                + "\"code\":\"" + code + "\",\"params\":{},\"errors\":[],"
                + "\"timestamp\":\"2026-10-27T10:00:00Z\"}";
    }

    @Test
    @DisplayName("The challenge copy asks for its own write scope, never the read scope")
    void challengeCopyUsesItsOwnScope() {
        GatewayPracticalChallengeClient copier = new GatewayPracticalChallengeClient(
                RestClient.builder().baseUrl("http://gateway.test").build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, null, null, "practical-challenge-service",
                        CONTENT_SCOPE, "/copies", "practical-challenge.challenge-copy.write"),
                "/challenges/{id}/content-exists", ELIGIBILITY_PATH, STUDENT_ELIGIBILITY_PATH, ELIGIBILITY_SCOPE);
        when(tokens.tokenFor("practical-challenge-service", "practical-challenge.challenge-copy.write", ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("offline"));

        assertThatThrownBy(() -> copier.copyChallenge(
                new ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyRequest(
                        CHALLENGE, UUID.randomUUID(), "1", UUID.randomUUID(), UUID.randomUUID()), ORGANIZATION))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.shared.error.PracticalChallengeCopyException.class);
        verify(tokens).tokenFor("practical-challenge-service", "practical-challenge.challenge-copy.write",
                ORGANIZATION);
        verify(tokens, org.mockito.Mockito.never()).tokenFor("practical-challenge-service", CONTENT_SCOPE,
                ORGANIZATION);
    }

    private static String studentProblem(String detail) {
        return "{\"type\":\"https://tpi.utn.frc/errors/student-git-not-configured\","
                + "\"title\":\"Unprocessable Entity\",\"status\":422,"
                + "\"detail\":\"" + detail + "\",\"instance\":\"/api/practical-challenge/internal\","
                + "\"code\":\"PRACTICAL_STUDENT_GIT_NOT_CONFIGURED\",\"params\":{\"provider\":\"github\"},"
                + "\"errors\":[],\"error\":\"student-git-not-configured\",\"message\":\"raw\","
                + "\"timestamp\":\"2026-10-27T10:00:00Z\"}";
    }
}
