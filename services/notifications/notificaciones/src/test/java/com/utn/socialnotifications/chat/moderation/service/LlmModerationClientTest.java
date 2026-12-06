package com.utn.socialnotifications.chat.moderation.service;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.model.LlmCategory;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/**
 * Unit test suite for {@link LlmModerationClientImpl}.
 *
 * <p>{@link ServiceTokenProvider} is stubbed via Mockito so these tests
 * exercise the HTTP client behaviour in isolation. Tests that must verify
 * the {@code Authorization: Bearer} header use a fixed stub token.
 */
@DisplayName("HU 4/2 / T02 - LLM Moderation HTTP Client Tests")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class LlmModerationClientTest {

    private static final String TEST_URL =
            "http://localhost:8080/api/llm/moderation/v1/decisions";
    private static final String TEST_AUDIENCE = "llm-service";
    private static final String TEST_SCOPE    = "llm.moderation.decide";
    private static final String STUB_TOKEN    = "stub-bearer-token";

    private RestTemplate restTemplate;
    private MockRestServiceServer mockServer;
    private LlmModerationClientImpl client;
    private ServiceTokenProvider tokenProvider;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        restTemplate  = new RestTemplate();
        mockServer    = MockRestServiceServer.createServer(restTemplate);
        tokenProvider = Mockito.mock(ServiceTokenProvider.class);
        Mockito.when(tokenProvider.token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, null))
               .thenReturn(STUB_TOKEN);
        client = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE,
                restTemplate, 2, tokenProvider);
        objectMapper = new ObjectMapper();
    }

    // -------------------------------------------------------------------------
    // Happy path
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Should send Authorization: Bearer and return ALLOW / LOW when LLM approves")
    void shouldReturnAllowWhenLlmApproves() throws Exception {
        final UUID decisionId = UUID.randomUUID();
        final LlmModerationResponse responseDto = new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, decisionId, "omni-moderation", 42);

        mockServer.expect(requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + STUB_TOKEN))
                .andRespond(withSuccess(
                        objectMapper.writeValueAsString(responseDto),
                        MediaType.APPLICATION_JSON));

        final LlmModerationResponse result = client.evaluate(buildRequest("hola mundo"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.ALLOW, result.decision());
        assertEquals(LlmSeverity.LOW, result.severity());
        assertNull(result.category());
        assertEquals(decisionId, result.decisionId());
    }

    @Test
    @DisplayName("Should return BLOCK, MEDIUM and category when LLM flags insult")
    void shouldReturnBlockWhenLlmFlagsMedium() throws Exception {
        final UUID decisionId = UUID.randomUUID();
        final LlmModerationResponse responseDto = new LlmModerationResponse(
                LlmDecision.BLOCK, LlmSeverity.MEDIUM, LlmCategory.OFFENSIVE,
                decisionId, "llama-guard", 65);

        mockServer.expect(requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + STUB_TOKEN))
                .andRespond(withSuccess(
                        objectMapper.writeValueAsString(responseDto),
                        MediaType.APPLICATION_JSON));

        final LlmModerationResponse result = client.evaluate(buildRequest("sos un pelotudo"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.BLOCK, result.decision());
        assertEquals(LlmSeverity.MEDIUM, result.severity());
        assertEquals(LlmCategory.OFFENSIVE, result.category());
        assertEquals(decisionId, result.decisionId());
    }

    // -------------------------------------------------------------------------
    // Transient errors and retries
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Should return fallback PENDING when LLM returns 500 after retrying")
    void shouldFallbackToPendingOn5xx() {
        mockServer.expect(ExpectedCount.times(2), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        final LlmModerationResponse result = client.evaluate(buildRequest("mensaje sospechoso"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
        assertNull(result.severity());
        assertNull(result.category());
    }

    @Test
    @DisplayName("Should return fallback PENDING immediately on 400 without retrying")
    void shouldFallbackToPendingOn400WithoutRetry() {
        mockServer.expect(ExpectedCount.once(), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        final LlmModerationResponse result = client.evaluate(buildRequest("bad request"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    @Test
    @DisplayName("Should retry on 429 Too Many Requests and fallback to PENDING when exhausted")
    void shouldRetryOn429TooManyRequests() {
        mockServer.expect(ExpectedCount.times(2), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        final LlmModerationResponse result = client.evaluate(buildRequest("rate limited"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    @Test
    @DisplayName("Should fallback to PENDING when 2xx response has null body")
    void shouldFallbackWhenResponseBodyIsNull() {
        mockServer.expect(ExpectedCount.once(), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        final LlmModerationResponse result = client.evaluate(buildRequest("no content"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    @Test
    @DisplayName("Should retry on ResourceAccessException and fallback to PENDING")
    void shouldRetryOnResourceAccessException() {
        final RestTemplate mockTemplate = Mockito.mock(RestTemplate.class);
        Mockito.when(mockTemplate.exchange(
                Mockito.eq(TEST_URL),
                Mockito.eq(HttpMethod.POST),
                Mockito.any(),
                Mockito.eq(LlmModerationResponse.class)
        )).thenThrow(new org.springframework.web.client.ResourceAccessException("Read timed out"));

        final LlmModerationClientImpl customClient = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, mockTemplate, 2, tokenProvider);

        final LlmModerationResponse result = customClient.evaluate(buildRequest("timeout test"));

        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
        Mockito.verify(mockTemplate, Mockito.times(2)).exchange(
                Mockito.eq(TEST_URL),
                Mockito.eq(HttpMethod.POST),
                Mockito.any(),
                Mockito.eq(LlmModerationResponse.class));
    }

    @Test
    @DisplayName("Should catch unexpected RuntimeException and fallback to PENDING")
    void shouldFallbackOnUnexpectedException() {
        final RestTemplate mockTemplate = Mockito.mock(RestTemplate.class);
        Mockito.when(mockTemplate.exchange(
                Mockito.eq(TEST_URL),
                Mockito.eq(HttpMethod.POST),
                Mockito.any(),
                Mockito.eq(LlmModerationResponse.class)
        )).thenThrow(new IllegalStateException("Unexpected crash"));

        final LlmModerationClientImpl customClient = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, mockTemplate, 1, tokenProvider);

        final LlmModerationResponse result = customClient.evaluate(buildRequest("unexpected"));

        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    @Test
    @DisplayName("Should retry without sleeping and fallback to PENDING when timeout occurs")
    void shouldRetryWithoutSleepingAndFallbackToPending() {
        final RestTemplate mockTemplate = Mockito.mock(RestTemplate.class);
        Mockito.when(mockTemplate.exchange(
                Mockito.eq(TEST_URL),
                Mockito.eq(HttpMethod.POST),
                Mockito.any(),
                Mockito.eq(LlmModerationResponse.class)
        )).thenThrow(new org.springframework.web.client.ResourceAccessException("Read timed out"));

        final LlmModerationClientImpl customClient = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, mockTemplate, 2, tokenProvider);

        final LlmModerationResponse result = customClient.evaluate(buildRequest("timeout test"));

        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
        Mockito.verify(mockTemplate, Mockito.times(2)).exchange(
                Mockito.eq(TEST_URL),
                Mockito.eq(HttpMethod.POST),
                Mockito.any(),
                Mockito.eq(LlmModerationResponse.class));
    }

    // -------------------------------------------------------------------------
    // Token lifecycle
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Should fallback to PENDING when token provider fails to obtain a token")
    void shouldFallbackWhenTokenProviderFails() {
        Mockito.when(tokenProvider.token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, null))
               .thenThrow(new ServiceTokenUnavailableException());

        final LlmModerationResponse result = client.evaluate(buildRequest("any message"));

        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
        Mockito.verify(tokenProvider).token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, null);
    }

    @Test
    @DisplayName("Should fallback to PENDING on 401 without renewing or retrying")
    void shouldFallbackOnUnauthorizedWithoutRetry() {
        mockServer.expect(ExpectedCount.once(), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + STUB_TOKEN))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        final LlmModerationResponse result = client.evaluate(buildRequest("any message"));

        mockServer.verify();
        Mockito.verify(tokenProvider, Mockito.times(1)).token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, null);
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    @Test
    @DisplayName("Should propagate X-Request-Id and traceparent from MDC")
    void shouldPropagateTracingHeadersFromMdc() throws Exception {
        final String expectedReqId = "req-12345";
        final String expectedTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        org.slf4j.MDC.put("requestId", expectedReqId);
        org.slf4j.MDC.put("traceparent", expectedTraceparent);

        try {
            final UUID decisionId = UUID.randomUUID();
            final LlmModerationResponse responseDto = new LlmModerationResponse(
                    LlmDecision.ALLOW, LlmSeverity.LOW, null, decisionId, "omni-moderation", 42);

            mockServer.expect(requestTo(TEST_URL))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header("X-Request-Id", expectedReqId))
                    .andExpect(header("traceparent", expectedTraceparent))
                    .andRespond(withSuccess(
                            objectMapper.writeValueAsString(responseDto),
                            MediaType.APPLICATION_JSON));

            final LlmModerationResponse result = client.evaluate(buildRequest("hola mundo"));

            mockServer.verify();
            assertNotNull(result);
            assertEquals(LlmDecision.ALLOW, result.decision());
        } finally {
            org.slf4j.MDC.clear();
        }
    }

    @Test
    @DisplayName("Should fallback immediately on 403 without retrying")
    void shouldFallbackImmediatelyOn403() {
        mockServer.expect(ExpectedCount.once(), requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        final LlmModerationResponse result = client.evaluate(buildRequest("any message"));

        mockServer.verify();
        assertNotNull(result);
        assertEquals(LlmDecision.PENDING, result.decision());
    }

    // -------------------------------------------------------------------------
    // Organization required by the Gateway
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("Should send the owner of the cohort as the organization_id query parameter")
    void shouldSendTheOrganizationOfTheCohort() throws Exception {
        final UUID organizationId = UUID.randomUUID();
        Mockito.when(tokenProvider.token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, organizationId))
                .thenReturn(STUB_TOKEN);
        final LlmModerationClientImpl withOrganization = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, restTemplate, 2, tokenProvider);
        withOrganization.setOrganizations(cohortId -> Optional.of(organizationId));
        final LlmModerationResponse responseDto = new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "groq", 10);

        mockServer.expect(requestTo(TEST_URL + "?organization_id=" + organizationId))
                .andExpect(method(HttpMethod.POST))
                .andExpect(headerDoesNotExist("X-Organization-Id"))
                .andRespond(withSuccess(
                        objectMapper.writeValueAsString(responseDto),
                        MediaType.APPLICATION_JSON));

        final LlmModerationResponse result = withOrganization.evaluate(buildRequest("hola"));

        mockServer.verify();
        assertEquals(LlmDecision.ALLOW, result.decision());
    }

    @Test
    @DisplayName("Should request the service token for the organization of the cohort")
    void shouldRequestTheTokenForTheOrganizationOfTheCohort() throws Exception {
        final UUID organizationId = UUID.randomUUID();
        final String organizationToken = "token-of-the-organization";
        Mockito.when(tokenProvider.token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, organizationId))
                .thenReturn(organizationToken);
        final LlmModerationClientImpl withOrganization = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, restTemplate, 2, tokenProvider);
        withOrganization.setOrganizations(cohortId -> Optional.of(organizationId));
        final LlmModerationResponse responseDto = new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "groq", 10);

        mockServer.expect(requestTo(TEST_URL + "?organization_id=" + organizationId))
                .andExpect(header("Authorization", "Bearer " + organizationToken))
                .andRespond(withSuccess(
                        objectMapper.writeValueAsString(responseDto),
                        MediaType.APPLICATION_JSON));

        final LlmModerationResponse result = withOrganization.evaluate(buildRequest("hola"));

        mockServer.verify();
        assertEquals(LlmDecision.ALLOW, result.decision());
        Mockito.verify(tokenProvider, Mockito.never())
                .token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, null);
    }

    @Test
    @DisplayName("Should omit the organization_id parameter when the cohort is unknown")
    void shouldOmitTheOrganizationWhenTheCohortIsUnknown() throws Exception {
        final LlmModerationResponse responseDto = new LlmModerationResponse(
                LlmDecision.ALLOW, LlmSeverity.LOW, null, UUID.randomUUID(), "groq", 10);

        mockServer.expect(requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        objectMapper.writeValueAsString(responseDto),
                        MediaType.APPLICATION_JSON));

        final LlmModerationResponse result = client.evaluate(buildRequest("hola"));

        mockServer.verify();
        assertEquals(LlmDecision.ALLOW, result.decision());
    }

    @Test
    @DisplayName("Should look the organization up once and keep it on every retry")
    void shouldLookTheOrganizationUpOnce() {
        final UUID organizationId = UUID.randomUUID();
        Mockito.when(tokenProvider.token(TEST_AUDIENCE, List.of(TEST_SCOPE), null, organizationId))
                .thenReturn(STUB_TOKEN);
        final CohortOrganizationResolver resolver = Mockito.mock(CohortOrganizationResolver.class);
        Mockito.when(resolver.organizationOf(Mockito.anyString())).thenReturn(Optional.of(organizationId));
        final LlmModerationClientImpl withResolver = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, restTemplate, 2, tokenProvider);
        withResolver.setOrganizations(resolver);

        mockServer.expect(ExpectedCount.times(2), requestTo(TEST_URL + "?organization_id=" + organizationId))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        final LlmModerationResponse result = withResolver.evaluate(buildRequest("hola"));

        mockServer.verify();
        assertEquals(LlmDecision.PENDING, result.decision());
        Mockito.verify(resolver, Mockito.times(1)).organizationOf(Mockito.anyString());
    }

    @Test
    @DisplayName("Autowired constructor builds client with RestTemplateBuilder")
    void autowiredConstructorUsesRestTemplateBuilder() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        final LlmModerationClientImpl autowiredClient = new LlmModerationClientImpl(
                TEST_URL, TEST_AUDIENCE, TEST_SCOPE, 2500L, 3, builder, tokenProvider);
        assertNotNull(autowiredClient);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private LlmModerationRequest buildRequest(final String text) {
        return new LlmModerationRequest(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                text,
                List.of()
        );
    }
}
