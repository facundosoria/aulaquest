package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07RestClientFactory;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests of the active evaluator model read of the real
 * {@link T07LlmCalibrationClient} against a WireMock Gateway: the route, the
 * golden-set scope, the empty body T07 answers while no model is active and
 * the mapping of upstream failures to {@link LlmCalibrationException}.
 */
@Tag("unit")
class T07LlmCalibrationClientActiveModelTest {

    /** Active evaluator model of T07 behind the Gateway. */
    private static final String ACTIVE = "/api/llm/admin/evaluator-models/active";

    /** Active model as T07 answers it: snake_case, nulls omitted. */
    private static final String ACTIVE_JSON = """
            {
              "id": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
              "credential_id": "1b2c3d4e-0000-4000-8000-000000000001",
              "provider_key": "anthropic",
              "credential_name": "Anthropic",
              "model_id": "claude-sonnet",
              "state": "ACTIVE",
              "created_at": "2026-10-01T10:00:00Z",
              "capabilities": {"chat": true}
            }
            """;

    private WireMockServer gateway;
    private T07LlmCalibrationClient client;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        // Only the golden-set scope gets a token: any other scope sends none.
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor("llm-service", "llm.golden-set.manage")).thenReturn("tok-golden");
        T07ClientProperties properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        RestClient restClient = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(),
                properties, tokenProvider);
        client = new T07LlmCalibrationClient(restClient, new T07ErrorTranslator(new ObjectMapper()));
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        gateway.stop();
    }

    @Test
    @DisplayName("The active model is read from its route and passed on with the keys of T07")
    void findActiveEvaluatorModel_t07Answers_returnsEveryFieldAsSent() {
        // GIVEN T07 answers the active model
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(okJson(ACTIVE_JSON)));

        // WHEN
        Optional<Map<String, Object>> active = client.findActiveEvaluatorModel();

        // THEN
        assertTrue(active.isPresent());
        assertEquals("7c9e6679-7425-40de-944b-e07fc1f90ae7", active.get().get("id"));
        assertEquals("claude-sonnet", active.get().get("model_id"));
        assertEquals("ACTIVE", active.get().get("state"));
        assertEquals(Map.of("chat", true), active.get().get("capabilities"));
    }

    @Test
    @DisplayName("The evaluator models route uses the golden-set scope")
    void findActiveEvaluatorModel_anyCall_sendsTheGoldenSetToken() {
        // GIVEN T07 answers the active model
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(okJson(ACTIVE_JSON)));

        // WHEN
        client.findActiveEvaluatorModel();

        // THEN
        gateway.verify(1, getRequestedFor(urlEqualTo(ACTIVE))
                .withHeader("Authorization", equalTo("Bearer tok-golden")));
    }

    @Test
    @DisplayName("A 200 without a body means T07 has no active model")
    void findActiveEvaluatorModel_emptyBody_returnsEmpty() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(ok()));

        // WHEN
        Optional<Map<String, Object>> active = client.findActiveEvaluatorModel();

        // THEN
        assertTrue(active.isEmpty());
    }

    @Test
    @DisplayName("An object without fields is no active model either")
    void findActiveEvaluatorModel_emptyObject_returnsEmpty() {
        // GIVEN T07 answers an empty object
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(okJson("{}")));

        // WHEN
        Optional<Map<String, Object>> active = client.findActiveEvaluatorModel();

        // THEN
        assertTrue(active.isEmpty());
    }

    @ParameterizedTest(name = "T07 {0} -> {1}")
    @CsvSource({"400, 400", "401, 502", "403, 502", "404, 404", "409, 409", "422, 400",
        "429, 503", "500, 502", "503, 503", "504, 503"})
    @DisplayName("An error of T07 is translated, never answered as a 500")
    void findActiveEvaluatorModel_t07Fails_throwsTheTranslatedStatus(int upstream, int expected) {
        // GIVEN T07 answers an error
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(aResponse().withStatus(upstream)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findActiveEvaluatorModel());

        // THEN
        assertEquals(HttpStatus.valueOf(expected), exception.getStatusCode());
    }

    @Test
    @DisplayName("A connection failure maps to a 503")
    void findActiveEvaluatorModel_connectionReset_throws503() {
        // GIVEN the connection to T07 is reset
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findActiveEvaluatorModel());

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @ParameterizedTest(name = "body {0}")
    @ValueSource(strings = {"[1, 2]", "\"model\""})
    @DisplayName("JSON that is not an object maps to a 502")
    void findActiveEvaluatorModel_answerIsNotAnObject_throws502(String body) {
        // GIVEN T07 answers JSON that is not a model
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(okJson(body)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findActiveEvaluatorModel());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals(T07LlmCalibrationClient.UNREADABLE_MODEL_MESSAGE, exception.getReason());
    }

    @Test
    @DisplayName("A body that is not JSON maps to a 502, not to unavailable")
    void findActiveEvaluatorModel_unreadableBody_throws502() {
        // GIVEN T07 answers 200 with a body that is not JSON
        gateway.stubFor(get(urlEqualTo(ACTIVE)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("not-json")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findActiveEvaluatorModel());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }
}
