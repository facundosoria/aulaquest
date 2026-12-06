package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Fault injection, wire contracts, and RFC 7240 resilience tests for
 * {@link GatewayPracticalAttemptProvisioningClient}.
 * Validates MockRestServiceServer wire calls, permanent rejections, and headers.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class GatewayPracticalProvisioningWireFaultInjectionTest {

    private static final String SERVICE_ID = "practical-service";
    private static final String SCOPE = "practical.attempt.create";
    private static final String PATH = "/api/practical-challenge/attempts";
    private static final UUID ATTEMPT_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID =
            UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COURSE_ID =
            UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID STUDENT_ID =
            UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private GatewayPracticalAttemptProvisioningClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("jwt-token");

        PracticalChallengeGatewayProperties properties = new PracticalChallengeGatewayProperties(
                PATH, null, SERVICE_ID, SCOPE);

        client = new GatewayPracticalAttemptProvisioningClient(
                builder.build(), tokenProvider, properties);
    }

    private PracticalAttemptCreationRequest createRequest(UUID courseId) {
        return new PracticalAttemptCreationRequest(
                ATTEMPT_ID,
                CHALLENGE_ID,
                STUDENT_ID,
                courseId);
    }

    @Test
    @DisplayName("create throws when attemptCreationPath is blank")
    void createThrowsWhenCreationPathIsBlank() {
        PracticalChallengeGatewayProperties blankProps = new PracticalChallengeGatewayProperties(
                "   ", null, SERVICE_ID, SCOPE);
        GatewayPracticalAttemptProvisioningClient unconfigured =
                new GatewayPracticalAttemptProvisioningClient(
                        RestClient.builder().baseUrl("http://gateway.test").build(),
                        tokenProvider,
                        blankProps);

        assertThatThrownBy(() -> unconfigured.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
    }

    @Test
    @DisplayName("create throws unavailable when token provider fails")
    void createThrowsWhenTokenProviderFails() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Auth down"));

        assertThatThrownBy(() -> client.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
    }

    @Test
    @DisplayName("create sends Prefer respond-async header when respondAsync is true")
    void createSendsPreferRespondAsyncHeader() {
        String expectedUri = "http://gateway.test" + PATH;
        String successJson = String.format("""
                {
                  "id": "%s",
                  "practical_challenge_id": "%s",
                  "requested_course_id": "%s",
                  "status": "PROVISIONING"
                }
                """, ATTEMPT_ID, CHALLENGE_ID, COURSE_ID);

        server.expect(requestTo(expectedUri))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Prefer", "respond-async"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer jwt-token"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(successJson));

        PracticalAttemptCreationResponse response = client.create(createRequest(COURSE_ID), true);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.status()).isEqualTo("PROVISIONING");
        server.verify();
    }

    @Test
    @DisplayName("create maps 409 Conflict without problem details to PRACTICAL_ATTEMPT_CONFLICT")
    void createMapsConflictWithoutProblemDetails() {
        String expectedUri = "http://gateway.test" + PATH;

        server.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.TEXT_PLAIN)
                        .body("Attempt already exists"));

        assertThatThrownBy(() -> client.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ATTEMPT_CONFLICT");

        server.verify();
    }

    @Test
    @DisplayName("create maps 400 Bad Request to permanent PRACTICAL_ATTEMPT_REJECTED")
    void createMapsPermanentClientError() {
        String expectedUri = "http://gateway.test" + PATH;

        server.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.TEXT_PLAIN)
                        .body("Invalid student enrollment"));

        assertThatThrownBy(() -> client.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ATTEMPT_REJECTED");

        server.verify();
    }

    @Test
    @DisplayName("create maps 503 permanent code to BAD_GATEWAY internal status")
    void createMapsPermanent503CodeToBadGateway() {
        String expectedUri = "http://gateway.test" + PATH;
        String problemJson = """
                {
                  "timestamp": "2026-10-27T10:00:00Z",
                  "type": "https://tpi.utn.frc/errors/workspace-not-configured",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "Workspace template missing",
                  "detail": "Workspace template missing",
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_WORKSPACE_NOT_CONFIGURED",
                  "params": {},
                  "errors": []
                }
                """;

        server.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problemJson));

        assertThatThrownBy(() -> client.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProblemException.class)
                .satisfies(ex -> {
                    PracticalAttemptProblemException prob = (PracticalAttemptProblemException) ex;
                    assertThat(prob.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });

        server.verify();
    }

    @Test
    @DisplayName("create throws invalid response when courseId differs in response")
    void createThrowsWhenRequestedCourseIdDiffers() {
        String expectedUri = "http://gateway.test" + PATH;
        UUID mismatchedCourseId = UUID.randomUUID();
        String json = String.format("""
                {
                  "id": "%s",
                  "practical_challenge_id": "%s",
                  "requested_course_id": "%s",
                  "status": "STARTED"
                }
                """, ATTEMPT_ID, CHALLENGE_ID, mismatchedCourseId);

        server.expect(requestTo(expectedUri))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(json));

        assertThatThrownBy(() -> client.create(createRequest(COURSE_ID), false))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ATTEMPT_INVALID_RESPONSE");

        server.verify();
    }
}
