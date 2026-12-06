package ar.edu.utn.frc.tup.p4.challenges.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer.Outcome;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeRequest;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Wire contract of the Practical publication freeze: snake_case, status mapping, never a guessed confirmation. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class GatewayPracticalFreezePortTest {

    private static final String URL = "http://gateway.test/api/practical-challenge/publications/freeze";
    private static final UUID CHALLENGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID OPERATION = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final UUID EDITOR = UUID.fromString("dddddddd-0000-0000-0000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("cccccccc-0000-0000-0000-000000000001");
    private static final UUID LEDGER = UUID.fromString("eeeeeeee-0000-0000-0000-000000000001");
    private static final String SCOPE = "practical-challenge.publication.freeze";
    private static final String PUBLICATION = "f0f0f0f0-0000-4000-8000-000000000001";
    private static final String URL_WITH_ORGANIZATION = URL + "?organization_id=" + ORGANIZATION;
    private static final FreezeRequest REQUEST = new FreezeRequest(CHALLENGE, OPERATION, "draft-1", EDITOR,
            ORGANIZATION);

    @Mock
    private GatewayServiceTokenProvider tokens;

    private GatewayPracticalFreezePort port;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        port = new GatewayPracticalFreezePort(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical-challenge-service", "unused"),
                "/api/practical-challenge/publications/freeze", SCOPE);
    }

    private void token() {
        when(tokens.tokenFor("practical-challenge-service", SCOPE, ORGANIZATION, EDITOR))
                .thenReturn("service-token");
    }

    private static String answer(String status, String challengeId, String draftRevision) {
        return "{\"status\":\"" + status + "\",\"publication\":{\"publication_id\":\"" + PUBLICATION + "\","
                + "\"publication_revision\":\"rev-1\",\"challenge_id\":\"" + challengeId + "\","
                + "\"draft_revision\":\"" + draftRevision + "\",\"main_sha\":\"" + "a".repeat(40) + "\","
                + "\"tests_sha\":\"" + "b".repeat(40) + "\",\"ledger_version_id\":\"" + LEDGER + "\","
                + "\"composition_sha256\":\"" + "c".repeat(64) + "\","
                + "\"composition_canonical_sha256\":\"" + "f".repeat(64) + "\","
                + "\"evaluation_sha256\":\"" + "d".repeat(64) + "\","
                + "\"runtime_digests\":[{\"component_id\":\"api\",\"runtime_ref\":\"java\","
                + "\"runtime_digest\":\"sha256:" + "9".repeat(64) + "\"}],"
                + "\"created_at\":\"2026-10-28T00:00:00Z\"},\"diagnostics\":[]}";
    }

    private static String frozen(String status) {
        return answer(status, CHALLENGE.toString(), "draft-1");
    }

    private void respond(HttpStatus status, String body) {
        server.expect(requestTo(URL_WITH_ORGANIZATION))
                .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON).body(body));
    }

    @Test
    @DisplayName("sends the snake_case request with the organization query and the service token")
    void sendsSnakeCaseRequest() {
        token();
        server.expect(requestTo(URL_WITH_ORGANIZATION))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("organization_id", ORGANIZATION.toString()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE.toString()))
                .andExpect(jsonPath("$.operation_id").value(OPERATION.toString()))
                .andExpect(jsonPath("$.draft_revision").value("draft-1"))
                .andExpect(jsonPath("$.requested_by").value(EDITOR.toString()))
                .andExpect(jsonPath("$.challengeId").doesNotExist())
                .andExpect(jsonPath("$.operationId").doesNotExist())
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body(frozen("FROZEN")));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.FROZEN);
        server.verify();
    }

    @Test
    @DisplayName("201 FROZEN becomes a confirmable answer carrying the full Practical identity")
    void frozenIsConfirmable() {
        token();
        respond(HttpStatus.CREATED, frozen("FROZEN"));

        FreezeAnswer answer = port.freeze(REQUEST);

        assertThat(answer.confirmable()).isTrue();
        assertThat(answer.publicationId()).isEqualTo(PUBLICATION);
        assertThat(answer.revision()).isEqualTo("rev-1");
        assertThat(answer.identity().mainSha()).isEqualTo("a".repeat(40));
        assertThat(answer.identity().testsSha()).isEqualTo("b".repeat(40));
        assertThat(answer.identity().ledgerVersionId()).isEqualTo(LEDGER);
        assertThat(answer.identity().compositionSha256()).isEqualTo("c".repeat(64));
        assertThat(answer.identity().evaluationSha256()).isEqualTo("d".repeat(64));
    }

    @Test
    @DisplayName("200 REPLAYED confirms the same way, so a retry reconciles an ambiguous earlier call")
    void replayedIsConfirmable() {
        token();
        respond(HttpStatus.OK, frozen("REPLAYED"));

        assertThat(port.freeze(REQUEST).confirmable()).isTrue();
    }

    @Test
    @DisplayName("a FROZEN body under 200, or REPLAYED under 201, is not trusted")
    void statusAndHttpMustAgree() {
        token();
        respond(HttpStatus.OK, frozen("FROZEN"));
        respond(HttpStatus.CREATED, frozen("REPLAYED"));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("an answer for another challenge or another draft revision is never confirmed")
    void echoMustMatchTheRequest() {
        token();
        respond(HttpStatus.CREATED, answer("FROZEN", UUID.randomUUID().toString(), "draft-1"));
        respond(HttpStatus.CREATED, answer("FROZEN", CHALLENGE.toString(), "draft-2"));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("a FROZEN answer missing part of the identity stays unavailable")
    void incompleteIdentityIsUnavailable() {
        token();
        respond(HttpStatus.CREATED, frozen("FROZEN").replace("\"main_sha\":\"" + "a".repeat(40) + "\",", ""));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("422 REJECTED closes with the diagnostics, component first when present")
    void rejectedCarriesDiagnostics() {
        token();
        respond(HttpStatus.UNPROCESSABLE_CONTENT, "{\"status\":\"REJECTED\",\"diagnostics\":["
                + "{\"code\":\"RUNTIME_DIGEST_UNVERIFIED\",\"component_id\":\"api\",\"message\":\"No digest\"},"
                + "{\"code\":\"BASELINE_STALE\",\"message\":\"Refs moved\"}]}");

        FreezeAnswer answer = port.freeze(REQUEST);

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).containsExactly(
                "RUNTIME_DIGEST_UNVERIFIED (api): No digest", "BASELINE_STALE: Refs moved");
    }

    @Test
    @DisplayName("422 REJECTED with only COMPOSITION_ABSENT_LEGACY is a v1 draft Tema 05 never freezes")
    void compositionAbsentIsLegacy() {
        token();
        respond(HttpStatus.UNPROCESSABLE_CONTENT, "{\"status\":\"REJECTED\",\"diagnostics\":["
                + "{\"code\":\"COMPOSITION_ABSENT_LEGACY\",\"message\":\"No composition\"}]}");

        FreezeAnswer answer = port.freeze(REQUEST);

        assertThat(answer.outcome()).isEqualTo(Outcome.LEGACY);
        assertThat(answer.confirmable()).isFalse();
        assertThat(answer.diagnostics()).containsExactly("COMPOSITION_ABSENT_LEGACY: No composition");
    }

    @Test
    @DisplayName("COMPOSITION_ABSENT_LEGACY next to another refusal, or outside a 422, is not a legacy draft")
    void compositionAbsentWithOtherCodesIsRejected() {
        token();
        respond(HttpStatus.UNPROCESSABLE_CONTENT, "{\"status\":\"REJECTED\",\"diagnostics\":["
                + "{\"code\":\"COMPOSITION_ABSENT_LEGACY\",\"message\":\"No composition\"},"
                + "{\"code\":\"EVALUATION_UNVERIFIED\",\"message\":\"No evaluation\"}]}");
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.REJECTED);

        server.reset();
        token();
        respond(HttpStatus.SERVICE_UNAVAILABLE, "{\"status\":\"DISABLED\",\"diagnostics\":["
                + "{\"code\":\"COMPOSITION_ABSENT_LEGACY\",\"message\":\"No composition\"}]}");
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("a FROZEN answer whose publication_id is not a UUID is unavailable, never confirmed")
    void nonUuidPublicationIsUnavailable() {
        token();
        respond(HttpStatus.CREATED, frozen("FROZEN").replace(PUBLICATION, "pub-1"));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("409 CONFLICT is a definitive refusal, never a confirmation")
    void conflictIsRejected() {
        token();
        respond(HttpStatus.CONFLICT, "{\"status\":\"CONFLICT\",\"diagnostics\":"
                + "[{\"code\":\"CHALLENGE_ALREADY_PUBLISHED\",\"message\":\"other content\"}]}");

        FreezeAnswer answer = port.freeze(REQUEST);

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).containsExactly("CHALLENGE_ALREADY_PUBLISHED: other content");
    }

    @Test
    @DisplayName("503 DISABLED leaves the journal pending")
    void disabledPeerIsUnavailable() {
        token();
        respond(HttpStatus.SERVICE_UNAVAILABLE, "{\"status\":\"DISABLED\",\"diagnostics\":"
                + "[{\"code\":\"PUBLICATION_FREEZE_DISABLED\",\"message\":\"off\"}]}");

        FreezeAnswer answer = port.freeze(REQUEST);

        assertThat(answer.outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(answer.diagnostics()).containsExactly("PUBLICATION_FREEZE_DISABLED: off");
    }

    @Test
    @DisplayName("a refusal status under the wrong HTTP code is not definitive")
    void refusalUnderWrongHttpCodeIsUnavailable() {
        token();
        respond(HttpStatus.OK, "{\"status\":\"REJECTED\",\"diagnostics\":[{\"code\":\"X\",\"message\":\"y\"}]}");

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("401, 403 and 5xx without a usable body are unavailable")
    void authAndServerFailuresAreUnavailable() {
        token();
        server.expect(requestTo(URL_WITH_ORGANIZATION)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(URL_WITH_ORGANIZATION)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(URL_WITH_ORGANIZATION)).andRespond(withStatus(HttpStatus.BAD_GATEWAY).body("<html>"));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("a malformed 2xx body is unavailable")
    void malformedBodyIsUnavailable() {
        token();
        respond(HttpStatus.CREATED, "{not json");

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("a network failure is unavailable, so the same operation can be retried")
    void networkFailureIsUnavailable() {
        token();
        server.expect(requestTo(URL_WITH_ORGANIZATION)).andRespond(request -> {
            throw new IOException("connection reset");
        });

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
    }

    @Test
    @DisplayName("without a service token nothing is sent")
    void missingTokenSendsNothing() {
        when(tokens.tokenFor("practical-challenge-service", SCOPE, ORGANIZATION, EDITOR))
                .thenThrow(new ServiceTokenUnavailableException("no token"));

        assertThat(port.freeze(REQUEST).outcome()).isEqualTo(Outcome.UNAVAILABLE);
        server.verify();
    }

    @Test
    @DisplayName("without an owning organization nothing is sent: Tema 05 requires organization_id")
    void missingOrganizationSendsNothing() {
        FreezeAnswer answer = port.freeze(new FreezeRequest(CHALLENGE, OPERATION, "draft-1", EDITOR, null));

        assertThat(answer.outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(answer.diagnostics()).containsExactly(
                "The freeze has no owning organization to send to Tema 05");
        server.verify();
        verifyNoInteractions(tokens);
    }

    @Test
    @DisplayName("without an acting editor nothing is sent: Tema 05 compares requested_by with the delegate")
    void missingEditorSendsNothing() {
        FreezeAnswer answer = port.freeze(
                new FreezeRequest(CHALLENGE, OPERATION, "draft-1", null, ORGANIZATION));

        assertThat(answer.outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(answer.diagnostics()).containsExactly(
                "The freeze has no acting editor to delegate to Tema 05");
        server.verify();
        verifyNoInteractions(tokens);
    }
}
