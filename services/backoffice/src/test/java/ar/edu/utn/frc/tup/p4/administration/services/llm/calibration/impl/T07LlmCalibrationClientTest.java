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
 * Tests of the real {@link T07LlmCalibrationClient} against a WireMock Gateway
 * (T07 contract, institutional calibration): the profile is passed on as T07
 * sends it, and upstream failures map to {@link LlmCalibrationException}.
 */
@Tag("unit")
class T07LlmCalibrationClientTest {

    /** Institutional calibration profile of T07 behind the Gateway. */
    private static final String PROFILE = "/api/llm/admin/institutional-calibration/profile";

    /**
     * Profile as T07 may answer it: its schema is a free object, so the
     * client must keep every field, known or not.
     */
    private static final String PROFILE_JSON = """
            {
              "goldenSetVersionId": "9b1e2c3a-0000-4000-8000-000000000020",
              "rubricVersionId": "9b1e2c3a-0000-4000-8000-000000000010",
              "configuredAt": "2026-10-04T12:00:00Z",
              "extra": {"kept": true}
            }
            """;

    private WireMockServer gateway;
    private T07LlmCalibrationClient client;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor("llm-service", "llm.institutional-calibration.manage")).thenReturn("tok-1");
        T07ClientProperties properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        RestClient restClient = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(),
                properties, tokenProvider);
        client = new T07LlmCalibrationClient(restClient, new T07ErrorTranslator(new ObjectMapper()));
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    @Test
    @DisplayName("The profile is passed on as T07 sends it, with every field")
    void findInstitutionalProfile_t07Answers_returnsEveryFieldAsSent() {
        // GIVEN T07 answers the profile
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(okJson(PROFILE_JSON)));

        // WHEN
        Optional<Map<String, Object>> profile = client.findInstitutionalProfile();

        // THEN
        assertTrue(profile.isPresent());
        assertEquals("9b1e2c3a-0000-4000-8000-000000000020", profile.get().get("goldenSetVersionId"));
        assertEquals("9b1e2c3a-0000-4000-8000-000000000010", profile.get().get("rubricVersionId"));
        assertEquals("2026-10-04T12:00:00Z", profile.get().get("configuredAt"));
        assertEquals(Map.of("kept", true), profile.get().get("extra"));
    }

    @Test
    @DisplayName("The call carries the Backoffice service token")
    void findInstitutionalProfile_anyCall_sendsTheServiceToken() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(okJson(PROFILE_JSON)));

        // WHEN
        client.findInstitutionalProfile();

        // THEN
        gateway.verify(getRequestedFor(urlEqualTo(PROFILE)).withHeader("Authorization", equalTo("Bearer tok-1")));
    }

    @Test
    @DisplayName("A 404 of T07 means there is no profile configured, not an error")
    void findInstitutionalProfile_t07Answers404_returnsEmpty() {
        // GIVEN T07 has no profile
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(aResponse().withStatus(404)));

        // WHEN
        Optional<Map<String, Object>> profile = client.findInstitutionalProfile();

        // THEN
        assertTrue(profile.isEmpty());
    }

    @Test
    @DisplayName("A 204 of T07 also means there is no profile")
    void findInstitutionalProfile_t07Answers204_returnsEmpty() {
        // GIVEN T07 answers 204 without a body
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(aResponse().withStatus(204)));

        // WHEN
        Optional<Map<String, Object>> profile = client.findInstitutionalProfile();

        // THEN
        assertTrue(profile.isEmpty());
    }

    @Test
    @DisplayName("A 200 without a body is no profile either, never null")
    void findInstitutionalProfile_t07AnswersNoBody_returnsEmpty() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(ok()));

        // WHEN
        Optional<Map<String, Object>> profile = client.findInstitutionalProfile();

        // THEN
        assertTrue(profile.isEmpty());
    }

    @Test
    @DisplayName("An answer that is not JSON maps to a 502, not to unavailable")
    void findInstitutionalProfile_unreadableBody_throws502() {
        // GIVEN T07 answers 200 with a body that is not JSON
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(ok("not-json")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findInstitutionalProfile());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("An answer that is JSON but not an object maps to a 502")
    void findInstitutionalProfile_answerIsAnArray_throws502() {
        // GIVEN T07 answers a list where the contract says an object
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(okJson("[1, 2]")));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findInstitutionalProfile());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("A connection failure of T07 maps to a 503")
    void findInstitutionalProfile_connectionReset_throws503() {
        // GIVEN the connection to T07 is reset
        gateway.stubFor(get(urlEqualTo(PROFILE))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findInstitutionalProfile());

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("An unavailable T07 maps to a 503")
    void findInstitutionalProfile_t07Down_throws503() {
        // GIVEN T07 answers 503
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(aResponse().withStatus(503)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findInstitutionalProfile());

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("A 403 of T07 is the Backoffice scope problem and maps to 502")
    void findInstitutionalProfile_t07RejectsTheScope_throws502() {
        // GIVEN T07 refuses the service token for this scope
        gateway.stubFor(get(urlEqualTo(PROFILE)).willReturn(aResponse().withStatus(403)));

        // WHEN
        LlmCalibrationException exception = assertThrows(LlmCalibrationException.class,
                () -> client.findInstitutionalProfile());

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }
}
