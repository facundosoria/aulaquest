package ar.edu.utn.frc.tup.p4.shared.integration.theoretical;

import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalContentCopyException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Snake-case HTTP contracts offered by Tema 04. */
@ExtendWith(MockitoExtension.class)
class GatewayTheoreticalChallengeClientTest {
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();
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
        client = new GatewayTheoreticalChallengeClient(builder.build(), tokens,
                new TheoreticalChallengeGatewayProperties("/attempts", "/attempts/{id}/provisioning-status",
                        "/attempts/{id}/finalized", "/attempts/{id}/correction",
                        "/challenges/{id}/content-exists", "/contents/{contentId}/copy",
                        "/contents/copies/{challengeId}", "theoretical", "correction.request", "content.copy",
                        "/contents/{id}/descriptor",
                        "/api/theoretical-challenge/challenges/{id}/deactivation-check"));
        lenient().when(tokens.tokenFor("theoretical", "correction.request")).thenReturn("service-token");
        lenient().when(tokens.tokenFor("theoretical", "correction.request", ORGANIZATION))
                .thenReturn("service-token");
    }

    @Test
    void contentConfirmationTranslatesTokenOutage() {
        when(tokens.tokenFor("theoretical", "correction.request", ORGANIZATION))
                .thenThrow(new ServiceTokenUnavailableException("offline"));
        assertThatThrownBy(() -> client.contentExists(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(error -> assertThat(((TheoreticalAttemptProvisioningException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    @Test
    void deactivationCheckUsesServiceTokenAndAcceptsAllowed() {
        server.expect(requestTo("http://gateway.test/api/theoretical-challenge/challenges/"
                        + CHALLENGE + "/deactivation-check"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess("{\"allowed\":true,\"reasons\":[]}", MediaType.APPLICATION_JSON));
        assertThat(client.checkDeactivation(CHALLENGE, ORGANIZATION)).isEqualTo(List.of());
        server.verify();
    }

    @Test
    void deactivationCheckReportsRefusalReasons() {
        server.expect(requestTo("http://gateway.test/api/theoretical-challenge/challenges/"
                        + CHALLENGE + "/deactivation-check"))
                .andRespond(withSuccess("{\"allowed\":false,\"reasons\":[\"OPEN_ATTEMPTS\"]}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .satisfies(failure -> {
                    TheoreticalArchiveException archive = (TheoreticalArchiveException) failure;
                    assertThat(archive.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(archive.getReasons()).containsExactly("OPEN_ATTEMPTS");
                });
    }

    @Test
    void notFoundDeactivationCheckFailsClosed() {
        server.expect(requestTo("http://gateway.test/api/theoretical-challenge/challenges/"
                        + CHALLENGE + "/deactivation-check"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void failedOrInvalidDeactivationCheckIsUnavailable() {
        String path = "http://gateway.test/api/theoretical-challenge/challenges/"
                + CHALLENGE + "/deactivation-check";
        server.expect(requestTo(path)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        server.expect(requestTo(path)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThatThrownBy(() -> client.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void blankDeactivationPathFailsClosed() {
        GatewayTheoreticalChallengeClient withoutPath = new GatewayTheoreticalChallengeClient(
                RestClient.builder().baseUrl("http://gateway.test").build(), tokens,
                new TheoreticalChallengeGatewayProperties("/attempts", "/status", "/finalized", "/correction",
                        "/exists", "/copy", "/copy-status", "theoretical", "regular", "copy", "/descriptor",
                        " "));
        assertThatThrownBy(() -> withoutPath.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void deactivationTimeoutIsUnavailable() {
        server.expect(requestTo("http://gateway.test/api/theoretical-challenge/challenges/"
                        + CHALLENGE + "/deactivation-check"))
                .andRespond(request -> {
                    throw new ResourceAccessException("timeout", new SocketTimeoutException("read timeout"));
                });
        assertThatThrownBy(() -> client.checkDeactivation(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void opensAndConfirmsAnAttemptWithTheOriginalIdentity() {
        server.expect(requestTo("http://gateway.test/attempts"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT.toString()))
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.theoreticalChallengeId").doesNotExist())
                .andExpect(jsonPath("$.studentId").doesNotExist())
                .andExpect(jsonPath("$.closesAt").doesNotExist())
                .andExpect(jsonPath("$.student_id").value(STUDENT.toString()))
                .andExpect(jsonPath("$.theoretical_challenge_id").value(CHALLENGE.toString()))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                                + CHALLENGE + "\",\"status\":\"STARTED\"}"));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                        + CHALLENGE + "\",\"student_id\":\"" + STUDENT + "\",\"finalized\":false}",
                        MediaType.APPLICATION_JSON));
        client.provision(request(null), ORGANIZATION);
        client.verify(request(null), ORGANIZATION);
        server.verify();
    }

    @Test
    void verifiesAfterAmbiguousConflictButRejectsWrongOwner() {
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                        + CHALLENGE + "\",\"student_id\":\"" + UUID.randomUUID()
                        + "\",\"finalized\":false}", MediaType.APPLICATION_JSON));
        client.provision(request(null), ORGANIZATION);
        assertThatThrownBy(() -> client.verify(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void anAttemptAlreadyClosedInTema04IsAConflict() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                        + CHALLENGE + "\",\"student_id\":\"" + STUDENT + "\",\"finalized\":true}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.verify(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aConfirmationForAnotherAttemptIsAnInvalidUpstreamResponse() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + UUID.randomUUID() + "\",\"theoretical_challenge_id\":\""
                        + CHALLENGE + "\",\"student_id\":\"" + STUDENT + "\",\"finalized\":false}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.verify(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void anOpeningWithoutContentInTema04IsAConflict() {
        server.expect(requestTo("http://gateway.test/attempts")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.provision(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void anOpeningRejectedByTema04IsABadGateway() {
        // A bare 403 may clear on a retry; 422 is a refusal of this identity.
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThatThrownBy(() -> client.provision(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void anUnreachableContentCheckIsServiceUnavailable() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThatThrownBy(() -> client.contentExists(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void contentCheckTimeoutTranslatesToServiceUnavailable() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andRespond(request -> {
                    throw new ResourceAccessException("Connection timed out", new SocketTimeoutException("Read timed out"));
                });

        assertThatThrownBy(() -> client.contentExists(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(exception -> {
                    TheoreticalAttemptProvisioningException failure = (TheoreticalAttemptProvisioningException) exception;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("THEORETICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getMessage()).contains("Tema 04 content confirmation is unavailable");
                });

        server.verify();
    }

    @Test
    void lostProvisioningResponseIsConfirmedByVerifyAndUnavailableWhenVerifyFails() {
        TheoreticalAttemptCreationRequest request = request(null);
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(req -> {
                    throw new ResourceAccessException("Connection timed out", new SocketTimeoutException("Read timed out"));
                });
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatCode(() -> client.provision(request, ORGANIZATION)).doesNotThrowAnyException();

        assertThatThrownBy(() -> client.verify(request, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .satisfies(exception -> {
                    TheoreticalAttemptProvisioningException failure = (TheoreticalAttemptProvisioningException) exception;
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("THEORETICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getMessage()).contains("Tema 04 attempt opening could not be confirmed");
                });

        server.verify();
    }

    @Test
    void describesTheContentWithItsRevisionAndQuestionsWithTheServiceToken() {
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE + "/descriptor"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess(descriptor(CHALLENGE, "sha256:abc"), MediaType.APPLICATION_JSON));

        TheoreticalContentDescriptorResponse descriptor = client.describe(CHALLENGE, ORGANIZATION).orElseThrow();

        assertThat(descriptor.sourceRevision()).isEqualTo("sha256:abc");
        assertThat(descriptor.totalPoints()).isEqualByComparingTo("10");
        assertThat(descriptor.quizMode()).isEqualTo("STANDARD");
        assertThat(descriptor.questions()).singleElement().satisfies(question -> {
            assertThat(question.order()).isEqualTo(1);
            assertThat(question.statement()).isEqualTo("¿Qué es la recursión?");
            assertThat(question.payload().get("options").size()).isEqualTo(2);
        });
        server.verify();
    }

    @Test
    void aChallengeWithoutContentHasNoDescriptor() {
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE + "/descriptor"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.describe(CHALLENGE, ORGANIZATION)).isEmpty();
    }

    @Test
    void anUnreachableDescriptorIsServiceUnavailable() {
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE + "/descriptor"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.describe(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void readsWhetherTema04HoldsTheSubmissionForAProfessor() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/finalized"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"finalized\":true,"
                        + "\"submission_datetime\":\"2026-09-26T12:15:00Z\",\"awaiting_manual_correction\":true}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/finalized"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"finalized\":true,"
                        + "\"submission_datetime\":\"2026-09-26T12:15:00Z\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/finalized"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.findFinalization(ATTEMPT, ORGANIZATION).orElseThrow().awaitsManualCorrection()).isTrue();
        // A provider that predates the field is not a manual wait; a 404 has no finalization at all.
        assertThat(client.findFinalization(ATTEMPT, ORGANIZATION).orElseThrow().awaitsManualCorrection()).isFalse();
        assertThat(client.findFinalization(ATTEMPT, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"other, sha256:abc", "same, ''"})
    void aDescriptorOfAnotherChallengeOrWithoutRevisionIsRejected(String identity, String revision) {
        UUID described = "same".equals(identity) ? CHALLENGE : UUID.randomUUID();
        server.expect(requestTo("http://gateway.test/contents/" + CHALLENGE + "/descriptor"))
                .andRespond(withSuccess(descriptor(described, revision), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.describe(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("status").isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    private static String descriptor(UUID challengeId, String revision) {
        return "{\"challenge_id\":\"" + challengeId + "\",\"content_id\":\"" + UUID.randomUUID()
                + "\",\"source_revision\":\"" + revision + "\",\"total_points\":10,\"correction\":\"IMMEDIATE\","
                + "\"grade_scale\":10,\"quiz_mode\":\"STANDARD\",\"presentation_mode\":\"CLASSIC\","
                + "\"navigation\":\"FREE\",\"level_kind\":\"WALKWAY\",\"questions\":[{\"order\":1,\"points\":10,"
                + "\"type\":\"SINGLE_CHOICE\",\"statement\":\"¿Qué es la recursión?\","
                + "\"payload\":{\"options\":[\"A\",\"B\"]}}]}";
    }

    @Test
    void readsContentAndTheAuthoritativeDeliveryAndGrade() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + CHALLENGE + "\",\"content_exists\":true}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/finalized"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT
                        + "\",\"finalized\":true,\"submission_datetime\":\"2026-09-26T12:15:00Z\"}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/correction"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT
                        + "\",\"status\":\"COMPLETED\",\"quality\":81.25}", MediaType.APPLICATION_JSON));
        assertThat(client.contentExists(CHALLENGE, ORGANIZATION)).isTrue();
        assertThat(client.findSubmission(ATTEMPT, ORGANIZATION).orElseThrow()).isEqualTo(Instant.parse("2026-09-26T12:15:00Z"));
        assertThat(client.findCorrection(ATTEMPT, ORGANIZATION).orElseThrow().quality()).isEqualByComparingTo("81.25");
    }

    @ParameterizedTest
    @CsvSource({
        "2026-10-03T12:15:00.123456789Z",
        "2026-10-03T12:15:00.123456Z"
    })
    void opensAndConfirmsTheSentDeadlineAtMicrosecondPrecision(String remoteDeadline) {
        Instant deadline = Instant.parse("2026-10-03T12:15:00.123456789Z").truncatedTo(ChronoUnit.MICROS);
        TheoreticalAttemptCreationRequest request = request(deadline);
        server.expect(requestTo("http://gateway.test/attempts"))
                .andExpect(jsonPath("$.closes_at").value(deadline.toString()))
                .andExpect(jsonPath("$.closesAt").doesNotExist())
                .andExpect(jsonPath("$.on_time_limit").doesNotExist())
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                                + CHALLENGE + "\",\"status\":\"STARTED\"}"));
        expectProvisioningStatus(Instant.parse(remoteDeadline));

        client.provision(request, ORGANIZATION);
        client.verify(request, ORGANIZATION);

        server.verify();
    }

    @ParameterizedTest
    @CsvSource(value = {
        "2026-10-03T12:15:00.123456789Z, 2026-10-03T12:15:00.123457Z",
        "NULL, 2026-10-03T12:15:00Z",
        "2026-10-03T12:15:00Z, NULL"
    }, nullValues = "NULL")
    void rejectsAConfirmationWithADifferentDeadline(String expected, String remote) {
        Instant deadline = expected == null ? null : Instant.parse(expected);
        expectProvisioningStatus(remote == null ? null : Instant.parse(remote));

        assertThatThrownBy(() -> client.verify(request(deadline), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("code", "status")
                .containsExactly("THEORETICAL_ATTEMPT_CONFLICT", HttpStatus.CONFLICT);

        server.verify();
    }

    @Test
    void aContentConfirmationForAnotherChallengeIsRejected() {
        server.expect(requestTo("http://gateway.test/challenges/" + CHALLENGE + "/content-exists"))
                .andRespond(withSuccess("{\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"content_exists\":true}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.contentExists(CHALLENGE, ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("invalid content confirmation");
    }

    @Test
    void anOpeningAnsweredWithAnotherSuccessStatusIsRejected() {
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                                + CHALLENGE + "\",\"status\":\"STARTED\"}"));

        assertThatThrownBy(() -> client.provision(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("code", "status")
                .containsExactly("THEORETICAL_ATTEMPT_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY);
    }

    @Test
    void anOpeningAnsweredWithAnotherAttemptIsRejected() {
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"attempt_id\":\"" + UUID.randomUUID()
                                + "\",\"theoretical_challenge_id\":\"" + CHALLENGE
                                + "\",\"status\":\"STARTED\"}"));

        assertThatThrownBy(() -> client.provision(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .hasMessageContaining("different identity or status");
    }

    @Test
    void anOpeningFailureThatIsNeitherANetworkNorAnHttpFailureIsUnavailable() {
        server.expect(requestTo("http://gateway.test/attempts"))
                .andRespond(request -> {
                    throw new RestClientException("gateway went away");
                });

        assertThatThrownBy(() -> client.provision(request(null), ORGANIZATION))
                .isInstanceOf(TheoreticalAttemptProvisioningException.class)
                .extracting("code", "status")
                .containsExactly("THEORETICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void aFinalizationWithoutItsAuthoritativeTimestampIsRejected() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/finalized"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"finalized\":true}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findSubmission(ATTEMPT, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("invalid finalization");
    }

    @Test
    void aCorrectionThatIsNotCompletedIsRejected() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/correction"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT
                        + "\",\"status\":\"STARTED\",\"quality\":81.25}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findCorrection(ATTEMPT, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("invalid correction");
    }

    private void expectProvisioningStatus(Instant deadline) {
        String closesAt = deadline == null ? "null" : "\"" + deadline + "\"";
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/provisioning-status"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + ATTEMPT + "\",\"theoretical_challenge_id\":\""
                        + CHALLENGE + "\",\"student_id\":\"" + STUDENT + "\",\"closes_at\":" + closesAt
                        + ",\"finalized\":false}", MediaType.APPLICATION_JSON));
    }

    private TheoreticalAttemptCreationRequest request(Instant deadline) {
        return new TheoreticalAttemptCreationRequest(ATTEMPT, CHALLENGE, STUDENT.toString(), deadline);
    }

    @Test
    void missingCorrectionIsNotAZeroGrade() {
        server.expect(requestTo("http://gateway.test/attempts/" + ATTEMPT + "/correction"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(client.findCorrection(ATTEMPT, ORGANIZATION)).isEmpty();
    }

    private static final UUID COPY = UUID.randomUUID();
    private static final UUID PROFESSOR = UUID.randomUUID();

    private static TheoreticalContentCopyRequest copyRequest() {
        return new TheoreticalContentCopyRequest(
                "rev-1", COPY, PROFESSOR);
    }

    private static String copyBody(UUID challenge, UUID author) {
        return "{\"challenge_id\":\"" + challenge + "\",\"content_id\":\"content-1\",\"author_id\":\""
                + author + "\"}";
    }

    private void expectCopyPost(ResponseCreator answer) {
        lenient().when(tokens.tokenFor("theoretical", "content.copy", ORGANIZATION)).thenReturn("copy-token");
        server.expect(request -> assertThat(request.getURI().getPath()).isEqualTo("/contents/origin-1/copy"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer copy-token"))
                .andRespond(answer);
    }

    @Test
    void aConfirmedCopyIsReturned() {
        expectCopyPost(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                .body(copyBody(COPY, PROFESSOR)));

        assertThat(client.copyContent("origin-1", copyRequest(), ORGANIZATION).contentId()).isEqualTo("content-1");
    }

    @ParameterizedTest
    @CsvSource({"404,THEORETICAL_COPY_ORIGIN_INVALID", "409,THEORETICAL_COPY_CONFLICT",
        "503,THEORETICAL_COPY_UNAVAILABLE", "400,THEORETICAL_COPY_REJECTED"})
    void aCopyRefusalKeepsItsMeaning(int status, String code) {
        expectCopyPost(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.copyContent("origin-1", copyRequest(), ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalContentCopyException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(code));
    }

    @Test
    void aCopyWithAnotherIdentityIsInvalid() {
        expectCopyPost(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                .body(copyBody(UUID.randomUUID(), PROFESSOR)));

        assertThatThrownBy(() -> client.copyContent("origin-1", copyRequest(), ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalContentCopyException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("THEORETICAL_COPY_INVALID_RESPONSE"));
    }

    @Test
    void aLostCopyResponseIsAnUnknownOutcome() {
        expectCopyPost(request -> {
            throw new IOException("connection reset");
        });

        assertThatThrownBy(() -> client.copyContent("origin-1", copyRequest(), ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalContentCopyException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("THEORETICAL_COPY_UNAVAILABLE"));
    }

    @Test
    void findCopyReadsTheConfirmationOrNothingYet() {
        lenient().when(tokens.tokenFor("theoretical", "content.copy", ORGANIZATION)).thenReturn("copy-token");
        server.expect(request -> assertThat(request.getURI().getPath()).isEqualTo("/contents/copies/" + COPY))
                .andRespond(withSuccess(copyBody(COPY, PROFESSOR), MediaType.APPLICATION_JSON));
        server.expect(request -> assertThat(request.getURI().getPath()).isEqualTo("/contents/copies/" + COPY))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(request -> assertThat(request.getURI().getPath()).isEqualTo("/contents/copies/" + COPY))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(client.findCopy(copyRequest(), ORGANIZATION)).isPresent();
        assertThat(client.findCopy(copyRequest(), ORGANIZATION)).isEmpty();
        assertThatThrownBy(() -> client.findCopy(copyRequest(), ORGANIZATION))
                .isInstanceOfSatisfying(TheoreticalContentCopyException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("THEORETICAL_COPY_UNAVAILABLE"));
    }
}
