package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

/**
 * Fault injection and error contract mapping tests for
 * {@link GatewayTheoreticalChallengeClient}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class GatewayTheoreticalChallengeFaultInjectionTest {

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private static RequestMatcher requestTo(String expectedUrl) {
        return request -> assertThat(request.getURI().toString())
                .isEqualTo(expectedUrl + "?organization_id=" + ORGANIZATION);
    }

    @Mock
    private GatewayServiceTokenProvider tokens;

    private GatewayTheoreticalChallengeClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        TheoreticalChallengeGatewayProperties properties = new TheoreticalChallengeGatewayProperties(
                "/attempts",
                "/attempts/{id}/provisioning-status",
                "/attempts/{id}/finalized",
                "/attempts/{id}/correction",
                "/challenges/{id}/content-exists",
                "/contents/{contentId}/copy",
                "/contents/copies/{challengeId}",
                "theoretical",
                "correction.request",
                "content.copy",
                "/contents/{id}/descriptor", "/deactivation/{id}");
        client = new GatewayTheoreticalChallengeClient(builder.build(), tokens, properties);
        when(tokens.tokenFor("theoretical", "correction.request")).thenReturn("service-token");
    }

    @Test
    @DisplayName("contentExists throws TheoreticalAttemptProvisioningException on 500 Server Error")
    void contentExistsThrowsOnServerError() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE_ID + "/content-exists"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client.contentExists(CHALLENGE_ID, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 content confirmation is unavailable");
    }

    @Test
    @DisplayName("contentExists throws a typed provisioning error when response has mismatched challenge_id")
    void contentExistsThrowsOnMismatchedId() {
        UUID wrongId = UUID.randomUUID();
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE_ID + "/content-exists"))
                .andRespond(withSuccess(
                        "{\"challenge_id\":\"" + wrongId + "\",\"content_exists\":true}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.contentExists(CHALLENGE_ID, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 returned an invalid content confirmation");
    }

    @Test
    @DisplayName("describe returns empty Optional on 404 Not Found")
    void describeReturnsEmptyOnNotFound() {
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE_ID + "/descriptor"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.describe(CHALLENGE_ID, ORGANIZATION)).isEmpty();
    }

    @Test
    @DisplayName("describe throws TheoreticalAttemptProvisioningException on blank source_revision")
    void describeThrowsOnBlankSourceRevision() {
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE_ID + "/descriptor"))
                .andRespond(withSuccess(
                        "{\"challenge_id\":\"" + CHALLENGE_ID + "\",\"source_revision\":\"   \"}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.describe(CHALLENGE_ID, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 returned an invalid content descriptor");
    }

    @Test
    @DisplayName("provision maps 404 to THEORETICAL_CONTENT_NOT_READY with 409 Conflict")
    void provisionMaps404ToContentNotReady() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.provision(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 has no content for this challenge")
                .extracting("code")
                .isEqualTo("THEORETICAL_CONTENT_NOT_READY");
    }

    @Test
    @DisplayName("provision maps 400 Bad Request to THEORETICAL_ATTEMPT_REJECTED with 502 Bad Gateway")
    void provisionMaps400ToAttemptRejected() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> client.provision(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 rejected attempt opening")
                .extracting("code")
                .isEqualTo("THEORETICAL_ATTEMPT_REJECTED");
    }

    @Test
    @DisplayName("provision maps the audience refusal of Tema 04 to a 403 for the student (issue #579)")
    void provisionMapsTheAudienceRefusalToForbidden() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":403,\"code\":\"CHALLENGE_NOT_AVAILABLE_FOR_STUDENT\"}"));

        assertThatThrownBy(() -> client.provision(request, ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                });
    }

    @ParameterizedTest
    @DisplayName("provision maps 401, 408, 429 and any other 403 to THEORETICAL_ATTEMPT_UNAVAILABLE")
    @EnumSource(value = HttpStatus.class, names = {"UNAUTHORIZED", "FORBIDDEN", "REQUEST_TIMEOUT", "TOO_MANY_REQUESTS"})
    void provisionMapsATransientRefusalToUnavailable(HttpStatus status) {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(status));

        assertThatThrownBy(() -> client.provision(request, ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("THEORETICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("provision throws when response body has status other than STARTED")
    void provisionThrowsWhenStatusNotStarted() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withSuccess(
                        "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"theoretical_challenge_id\":\""
                                + CHALLENGE_ID + "\",\"status\":\"PENDING\"}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.provision(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 returned an attempt with a different identity or status");
    }

    @Test
    @DisplayName("verify throws THEORETICAL_ATTEMPT_CONFLICT when status does not confirm request")
    void verifyThrowsOnMismatchedConfirmation() {
        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID.toString(), Instant.now(), null, null);

        UUID differentStudent = UUID.randomUUID();
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withSuccess(
                        "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"theoretical_challenge_id\":\""
                                + CHALLENGE_ID + "\",\"student_id\":\"" + differentStudent
                                + "\",\"status\":\"STARTED\",\"finalized\":false}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.verify(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("Tema 04 holds this attempt with a different owner")
                .extracting("code")
                .isEqualTo("THEORETICAL_ATTEMPT_CONFLICT");
    }

    @Test
    @DisplayName("findSubmission throws IllegalStateException when finalized but submission_datetime is null")
    void findSubmissionThrowsWhenFinalizedWithNullDatetime() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/finalized"))
                .andRespond(withSuccess(
                        "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"finalized\":true,\"submission_datetime\":null}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findSubmission(ATTEMPT_ID, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Tema 04 returned an invalid finalization");
    }

    @Test
    @DisplayName("findCorrection throws IllegalStateException when status is not COMPLETED")
    void findCorrectionThrowsWhenStatusNotCompleted() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT_ID + "/correction"))
                .andRespond(withSuccess(
                        "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"status\":\"EVALUATING\",\"quality\":null}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findCorrection(ATTEMPT_ID, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Tema 04 returned an invalid correction");
    }
}
