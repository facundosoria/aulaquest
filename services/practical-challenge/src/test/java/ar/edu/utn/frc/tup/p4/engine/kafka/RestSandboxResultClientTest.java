package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The claim-check call, against a mocked gateway.
 */
class RestSandboxResultClientTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private static final String RESULT_URL = "http://gateway.test/api/sandbox/executions/" + EXECUTION_ID
            + "?organization_id=" + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID;

    private static final String BODY = "{\"compiled\":true,\"passed\":1,\"total\":1}";

    private static final String CORRELATION = "bug-fix-baseline:6a2f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private MockRestServiceServer server;

    private RestSandboxResultClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestSandboxResultClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
    }

    @Test
    void readsTheRunWithAServiceTokenForTheSandbox() {
        server.expect(requestTo(RESULT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess("{\"execution_id\":\"e-1\",\"status\":\"COMPLETED\",\"result\":{\"stdout\":\"\",\"stderr\":\"\",\"reports\":[{\"name\":\"TEST-Main.xml\",\"content\":\"PHRlc3Qv\"}],\"exit_code\":0},\"unknownField\":\"ignored\"}",
                        MediaType.APPLICATION_JSON));

        SandboxExecutionResultPayload body = client.fetchResult(EXECUTION_ID);

        assertEquals("COMPLETED", body.getStatus());
        assertEquals(0, body.getResult().getExitCode());
        assertEquals("TEST-Main.xml", body.getResult().getReports().get(0).getName());
        server.verify();
    }

    @Test
    void aRejectedTokenIsEvictedWithoutRepeatingTheResultRead() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID)).thenReturn("tok-1");
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer isolated = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient isolatedClient = new RestSandboxResultClient(builder.build(),
                new SandboxClientProperties(), tokens, SandboxOrganizationResolverTestSupport.resolved());
        isolated.expect(requestTo(RESULT_URL)).andRespond(withStatus(org.springframework.http.HttpStatus.UNAUTHORIZED));

        assertThrows(SandboxResultUnavailableException.class, () -> isolatedClient.fetchResult(EXECUTION_ID));

        verify(tokens).invalidate("sandbox-service", "sandbox.executions.use",
                SandboxOrganizationResolverTestSupport.ORGANIZATION_ID);
        isolated.verify();
    }

    @Test
    void aFailureOfTheGatewayIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withServerError());

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void aRunTheSandboxDoesNotKnowIsReportedAsNotFound() {
        server.expect(requestTo(RESULT_URL)).andRespond(withStatus(org.springframework.http.HttpStatus.NOT_FOUND));

        assertThrows(SandboxResultNotFoundException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void anAnswerWithoutABodyIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess());

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void theTokenIsReusedForTheNextCallsInsteadOfRequestingOneEachTime() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        server.expect(requestTo(RESULT_URL)).andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        client.fetchResult(EXECUTION_ID);
        client.fetchResult(EXECUTION_ID);

        server.verify();
    }

    @Test
    void anAnswerLargerThanTheLimitIsRejectedWithoutBeingParsed() {
        SandboxClientProperties small = new SandboxClientProperties();
        small.setMaxResponseBytes(64);
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer limited = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient limitedClient = new RestSandboxResultClient(builder.build(), small,
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
        limited.expect(requestTo(RESULT_URL)).andRespond(withSuccess(
                "{\"status\":\"COMPLETED\",\"padding\":\"" + "x".repeat(200) + "\"}", MediaType.APPLICATION_JSON));

        assertThrows(InvalidSandboxResultException.class, () -> limitedClient.fetchResult(EXECUTION_ID));
    }

    @Test
    void anAnswerThatFitsTheLimitIsRead() {
        SandboxClientProperties exact = new SandboxClientProperties();
        exact.setMaxResponseBytes(BODY.length());
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer limited = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient limitedClient = new RestSandboxResultClient(builder.build(), exact,
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
        limited.expect(requestTo(RESULT_URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        limitedClient.fetchResult(EXECUTION_ID);

        limited.verify();
    }

    @Test
    void readsTheNormalizedRunOfTheSecondVersion() {
        server.expect(requestTo(RESULT_URL))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess(
                        "{\"schemaVersion\":2,\"status\":\"COMPLETED\",\"compiled\":true,"
                                + "\"tests\":[{\"className\":\"Main\",\"methodName\":\"sum\",\"state\":\"PASSED\"}],"
                                + "\"unknownField\":\"ignored\"}",
                        MediaType.APPLICATION_JSON));

        SandboxNormalizedResultPayload body = client.fetchNormalizedResult(EXECUTION_ID);

        assertEquals(2, body.getSchemaVersion());
        assertEquals("COMPLETED", body.getStatus());
        assertTrue(body.getCompiled());
        assertEquals("sum", body.getTests().get(0).getMethodName());
        server.verify();
    }

    @Test
    void anEmptyGradingJobAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess());

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchGradingJobResult(EXECUTION_ID));
    }

    @Test
    void anEmptyNormalizedAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess());

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchNormalizedResult(EXECUTION_ID));
    }

    @Test
    void aNullResultAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void aNullGradingJobAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchGradingJobResult(EXECUTION_ID));
    }

    @Test
    void aNullNormalizedAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchNormalizedResult(EXECUTION_ID));
    }

    @Test
    void aMalformedResultAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("{ not-json", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void aMalformedGradingJobAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("{ not-json", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchGradingJobResult(EXECUTION_ID));
    }

    @Test
    void aMalformedNormalizedAnswerIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("{ not-json", MediaType.APPLICATION_JSON));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchNormalizedResult(EXECUTION_ID));
    }

    @Test
    void aTransportFailureWhileFetchingIsReportedAsUnavailable() {
        server.expect(requestTo(RESULT_URL))
                .andRespond(withException(new java.net.ConnectException("connection refused")));

        assertThrows(SandboxResultUnavailableException.class, () -> client.fetchResult(EXECUTION_ID));
    }

    @Test
    void readsAnEarlyCompletedRunWithTheOrganizationOfItsDurableCorrelation() {
        SandboxOrganizationResolver resolver = mock(SandboxOrganizationResolver.class);
        when(resolver.requireOrganizationFor(CORRELATION, EXECUTION_ID))
                .thenReturn(SandboxOrganizationResolverTestSupport.ORGANIZATION_ID);
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer early = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient earlyClient = new RestSandboxResultClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), resolver);
        early.expect(requestTo(RESULT_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        SandboxGradingJobPayload body = earlyClient.fetchGradingJobResult(EXECUTION_ID, CORRELATION);

        assertNotNull(body);
        early.verify();
    }

    @Test
    void readsAnEarlyCompletedNormalizedRunWithTheOrganizationOfItsDurableCorrelation() {
        SandboxOrganizationResolver resolver = mock(SandboxOrganizationResolver.class);
        when(resolver.requireOrganizationFor(CORRELATION, EXECUTION_ID))
                .thenReturn(SandboxOrganizationResolverTestSupport.ORGANIZATION_ID);
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer early = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient earlyClient = new RestSandboxResultClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), resolver);
        early.expect(requestTo(RESULT_URL)).andRespond(withSuccess(
                "{\"schemaVersion\":2,\"status\":\"COMPLETED\",\"compiled\":true,\"tests\":[]}",
                MediaType.APPLICATION_JSON));

        SandboxNormalizedResultPayload body = earlyClient.fetchNormalizedResult(EXECUTION_ID, CORRELATION);

        assertNotNull(body);
        early.verify();
    }

    @Test
    void refusesToReadAnExecutionAlreadyClaimedByAnotherOwner() {
        SandboxOrganizationResolver resolver = mock(SandboxOrganizationResolver.class);
        when(resolver.requireOrganizationFor(CORRELATION, EXECUTION_ID))
                .thenThrow(new ResourceNotFoundException());
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer early = MockRestServiceServer.bindTo(builder).build();
        RestSandboxResultClient earlyClient = new RestSandboxResultClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), resolver);

        assertThrows(ResourceNotFoundException.class,
                () -> earlyClient.fetchResult(EXECUTION_ID, CORRELATION));
        early.verify();
    }

}
