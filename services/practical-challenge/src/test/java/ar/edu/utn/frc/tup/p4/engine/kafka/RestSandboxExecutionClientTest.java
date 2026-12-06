package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxDispatchStatus;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The real dispatch call, against a mocked gateway.
 */
class RestSandboxExecutionClientTest {

    private static final String SUBMIT_URL = "http://gateway.test/api/sandbox/executions?organization_id="
            + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID;

    private static final String REGRADE_URL = "http://gateway.test/api/sandbox/admin/executions/exec-1/regrade?organization_id="
            + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID;

    private static final String ACCEPTED_BODY =
            "{\"execution_id\":\"exec-1\",\"status\":\"QUEUED\",\"queue_position\":3,\"unknownField\":\"ignored\"}";

    private MockRestServiceServer server;

    private RestSandboxExecutionClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestSandboxExecutionClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
    }

    @Test
    void dispatchesTheExecutionByReferenceWithTheAttemptInTheBody() {
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andExpect(header("Idempotency-Key", "attempt-1"))
                .andExpect(request -> assertNull(request.getHeaders().get("attempt_id")))
                .andExpect(content().string(containsString("\"profile_id\":\"java21-junit\"")))
                .andExpect(content().string(containsString("\"student_id\":\"student-1\"")))
                .andExpect(content().string(containsString("\"course_id\":\"course-1\"")))
                .andExpect(content().string(containsString("\"attempt_id\":\"attempt-1\"")))
                .andExpect(content().string(containsString(
                        "\"source\":{\"repo\":\"owner/attempt\",\"sha\":\"delivered-sha\"}")))
                .andExpect(content().string(containsString(
                        "\"tests\":{\"repo\":\"owner/template\",\"sha\":\"pinned-tests-sha\",\"path\":\"tests\"}")))
                .andExpect(content().string(not(containsString("\"files\""))))
                .andExpect(content().string(not(containsString("\"content\""))))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED_BODY));

        SandboxExecutionResult result = client.submitExecution(request());

        assertEquals("exec-1", result.getExecutionId());
        assertEquals(SandboxDispatchStatus.QUEUED, result.getStatus());
        assertEquals(3, result.getQueuePosition());
        server.verify();
    }

    @Test
    void carriesThePublicationIdentityOnlyWhenTheAttemptIsPinnedToAPublication() {
        String publicationId = "0b7f5a52-8f0e-3c1d-9a44-5d2d6f0e1c11";
        String revision = "a".repeat(64);
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(content().string(containsString("\"publication_id\":\"" + publicationId + "\"")))
                .andExpect(content().string(containsString("\"publication_revision\":\"" + revision + "\"")))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED_BODY));
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(content().string(not(containsString("publication"))))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED_BODY));

        client.submitExecution(SandboxExecutionRequest.builder().attemptId("attempt-1").profileId("java21-junit")
                .studentId("student-1").courseId("course-1").sourceRepo("owner/attempt").sourceSha("delivered-sha")
                .testsRepo("owner/template").testsSha("pinned-tests-sha").testsPath("tests")
                .idempotencyKey("attempt-1").publicationId(publicationId).publicationRevision(revision).build());
        client.submitExecution(request());

        server.verify();
    }

    @Test
    void requestsARegradeOfTheExecutionWithTheIdempotencyKey() {
        server.expect(requestTo(REGRADE_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andExpect(header("Idempotency-Key", "regrade-c1-0"))
                .andRespond(withStatus(HttpStatus.ACCEPTED));

        client.regrade("exec-1", "regrade-c1-0");

        server.verify();
    }

    @Test
    void aRegradeRefusedForGoodIsRejectedAndAnOutageIsUnavailable() {
        server.expect(requestTo(REGRADE_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"code\":\"EXECUTION_NOT_REGRADEABLE\"}"));
        server.expect(requestTo(REGRADE_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThrows(SandboxRejectedException.class, () -> client.regrade("exec-1", "k"));
        assertThrows(SandboxUnavailableException.class, () -> client.regrade("exec-1", "k"));
    }

    @Test
    void aNonSuccessfulAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
    }

    @Test
    void aFullQueueCanBeRetriedWithTheSameDeliveryIdentity() {
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(header("Idempotency-Key", request().getIdempotencyKey()))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"code\":\"QUEUE_FULL\"}"));
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(header("Idempotency-Key", request().getIdempotencyKey()))
                .andRespond(withStatus(HttpStatus.ACCEPTED)
                        .contentType(MediaType.APPLICATION_JSON).body(ACCEPTED_BODY));

        SandboxUnavailableException unavailable = assertThrows(SandboxUnavailableException.class,
                () -> client.submitExecution(request()));
        assertEquals(SandboxUnavailableException.class, unavailable.getClass());
        assertEquals("exec-1", client.submitExecution(request()).getExecutionId());
        server.verify();
    }

    @Test
    void aRejectedExecutionIsReportedWithTheCodeOfTheProblem() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"code\":\"INVALID_PATH\",\"detail\":\"Alguna ruta del bundle es inválida\"}"));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertEquals("The sandbox rejected the execution (INVALID_PATH)", rejected.getMessage());
    }

    @Test
    void aKnownKeySentWithDifferentContentIsAnIdempotencyConflict() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"code\":\"SANDBOX_IDEMPOTENCY_CONFLICT\",\"detail\":\"same key, different content\"}"));

        SandboxIdempotencyConflictException conflict = assertThrows(SandboxIdempotencyConflictException.class,
                () -> client.submitExecution(request()));
        assertEquals("The sandbox rejected the execution (SANDBOX_IDEMPOTENCY_CONFLICT)", conflict.getMessage());
    }

    @Test
    void aConflictWithAnotherCodeIsAnOrdinaryRejection() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"code\":\"SOMETHING_ELSE\"}"));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertFalse(rejected instanceof SandboxIdempotencyConflictException);
        assertEquals("The sandbox rejected the execution (SOMETHING_ELSE)", rejected.getMessage());
    }

    @Test
    void theIdempotencyCodeOnAnotherStatusIsAnOrdinaryRejection() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"code\":\"SANDBOX_IDEMPOTENCY_CONFLICT\"}"));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertFalse(rejected instanceof SandboxIdempotencyConflictException);
    }

    @Test
    void aRejectedSharedTokenMakesTheSandboxCallUnavailable() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(SUBMIT_URL)).andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED_BODY));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
        client.submitExecution(request());

        server.verify();
    }

    @Test
    void aRejectedTokenIsEvictedWithoutRepeatingTheSubmit() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID)).thenReturn("tok-1");
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer isolated = MockRestServiceServer.bindTo(builder).build();
        RestSandboxExecutionClient isolatedClient = new RestSandboxExecutionClient(builder.build(),
                new SandboxClientProperties(), tokens, SandboxOrganizationResolverTestSupport.resolved());
        isolated.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThrows(SandboxUnavailableException.class, () -> isolatedClient.submitExecution(request()));

        verify(tokens).invalidate("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID);
        isolated.verify();
    }

    @Test
    void aRejectedTokenIsEvictedWithoutRepeatingTheRegrade() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID)).thenReturn("tok-1");
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer isolated = MockRestServiceServer.bindTo(builder).build();
        RestSandboxExecutionClient isolatedClient = new RestSandboxExecutionClient(builder.build(),
                new SandboxClientProperties(), tokens, SandboxOrganizationResolverTestSupport.resolved());
        isolated.expect(requestTo(REGRADE_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThrows(SandboxUnavailableException.class, () -> isolatedClient.regrade("exec-1", "attempt-1"));

        verify(tokens).invalidate("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID);
        isolated.verify();
    }

    @Test
    void anAnswerWithoutAnExecutionIdIsReportedAsUnavailable() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"QUEUED\"}"));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
    }

    @Test
    void anAnswerWithoutABodyIsReportedAsUnavailable() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.ACCEPTED));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
    }

    @Test
    void aTransportFailureWhileDispatchingIsReportedAsUnavailable() {
        server.expect(requestTo(SUBMIT_URL))
                .andRespond(withException(new java.net.ConnectException("connection refused")));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
    }

    @Test
    void aRejectionWithoutAReadableBodyIsReportedWithNoDetail() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertEquals("The sandbox rejected the execution", rejected.getMessage());
    }

    @Test
    void aRejectionWithAnEmptyBodyIsReportedWithNoDetail() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body(""));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertEquals("The sandbox rejected the execution", rejected.getMessage());
    }

    @Test
    void aRejectionWithoutACodeEchoesTheProblemBody() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"detail\":\"ruta inválida\"}"));

        SandboxRejectedException rejected = assertThrows(SandboxRejectedException.class,
                () -> client.submitExecution(request()));
        assertEquals("The sandbox rejected the execution: {\"detail\":\"ruta inválida\"}", rejected.getMessage());
    }

    @Test
    void aMalformedAcceptedAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(SUBMIT_URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON).body("{ not-json"));

        assertThrows(SandboxUnavailableException.class, () -> client.submitExecution(request()));
    }

    private SandboxExecutionRequest request() {
        return SandboxExecutionRequest.builder()
                .attemptId("attempt-1")
                .profileId("java21-junit")
                .studentId("student-1")
                .courseId("course-1")
                .sourceRepo("owner/attempt")
                .sourceSha("delivered-sha")
                .testsRepo("owner/template")
                .testsSha("pinned-tests-sha")
                .testsPath("tests")
                .idempotencyKey("attempt-1")
                .build();
    }

}
