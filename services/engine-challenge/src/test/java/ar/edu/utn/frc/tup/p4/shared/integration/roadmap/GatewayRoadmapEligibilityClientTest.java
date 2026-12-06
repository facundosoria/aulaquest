package ar.edu.utn.frc.tup.p4.shared.integration.roadmap;

import java.time.Instant;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.databind.json.JsonMapper;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapEligibilityClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityEnvelope;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapIneligibilityReason;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Unit tests for GatewayRoadmapEligibilityClient. */
@ExtendWith(MockitoExtension.class)
class GatewayRoadmapEligibilityClientTest {

    private static final String DEFAULT_PATH =
            "/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility";
    private static final String SERVICE_ID = "roadmap-service";
    private static final String SCOPE = "roadmap.gate.read";

    @Mock
    private RestClient restClient;

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    @Mock
    @SuppressWarnings("rawtypes")
    private RestClient.RequestHeadersUriSpec uriSpec;

    @Mock
    @SuppressWarnings("rawtypes")
    private RestClient.RequestHeadersSpec headersSpec;

    @Mock
    private RestClient.ResponseSpec responseSpec;

    private GatewayRoadmapEligibilityClient client;

    @BeforeEach
    void setUp() {
        client = new GatewayRoadmapEligibilityClient(restClient, tokenProvider, DEFAULT_PATH, SERVICE_ID, SCOPE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReturnPositiveEligibilityWhenEligible() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(HttpHeaders.AUTHORIZATION, "Bearer test-token")).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        RoadmapEligibilityResponse response = client.check(studentId, courseId, nodeId);

        assertThat(response.eligible()).isTrue();
        assertThat(response.reason()).isNull();
        assertThat(response.ineligibilityReason()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReturnNegativeEligibilityWithReason() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(HttpHeaders.AUTHORIZATION, "Bearer test-token")).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(false, "prerequisite_pending")));

        RoadmapEligibilityResponse response = client.check(studentId, courseId, nodeId);

        assertThat(response.eligible()).isFalse();
        assertThat(response.reason()).isEqualTo("prerequisite_pending");
        assertThat(response.ineligibilityReason()).isEqualTo(RoadmapIneligibilityReason.PREREQUISITE_PENDING);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPutStudentIdInUriVariablesAndDefaultPath() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        client.check(studentId, courseId, nodeId);

        verify(uriSpec).uri(eq(DEFAULT_PATH), captor.capture());
        assertThat(captor.getValue())
                .containsEntry("studentId", studentId)
                .containsEntry("courseId", courseId)
                .containsEntry("nodeId", nodeId);
    }

    @Test
    @SuppressWarnings("unchecked")
    void anOpeningCheckCarriesNoIntentAndAPreviewCarriesIntentPreview() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString(), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        client.check(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        client.checkPreview(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        verify(uriSpec).uri(eq(DEFAULT_PATH), anyMap());
        verify(uriSpec).uri(eq(DEFAULT_PATH + "?intent=PREVIEW"), anyMap());
    }

    @Test
    void shouldDeserializePlatformEligibilityEnvelope() throws Exception {
        String payload = """
                {"data":{"eligible":true,"reason":null},"message":null,"success":true,
                 "timestamp":"2026-09-28T00:00:00Z"}
                """;

        RoadmapEligibilityEnvelope envelope = new ObjectMapper()
                .readValue(payload, RoadmapEligibilityEnvelope.class);

        assertThat(envelope.data().eligible()).isTrue();
        assertThat(envelope.success()).isTrue();
    }

    /**
     * The obligatoriness Roadmap reports travels as {@code is_mandatory} (G09-HU39):
     * it must survive deserialization when present and stay null when the gate omits it,
     * so Motor keeps the version value instead of inventing one.
     *
     * @throws Exception when the fixture payload cannot be parsed
     */
    @Test
    void shouldDeserializeTheReportedObligatorinessWhenPresentAndNullWhenAbsent() throws Exception {
        String reported = """
                {"data":{"eligible":true,"reason":null,"is_mandatory":true,
                 "challenge_id":"22222222-2222-2222-2222-222222222222","attempt_type":"NORMAL"},
                 "success":true}
                """;
        String absent = """
                {"data":{"eligible":true,"reason":null},"success":true}
                """;
        ObjectMapper mapper = new ObjectMapper();

        RoadmapEligibilityResponse withFlag = mapper
                .readValue(reported, RoadmapEligibilityEnvelope.class).data();
        RoadmapEligibilityResponse withoutFlag = mapper
                .readValue(absent, RoadmapEligibilityEnvelope.class).data();

        assertThat(withFlag.isMandatory()).isTrue();
        assertThat(withoutFlag.isMandatory()).isNull();
    }

    @Test
    void shouldDeserializeTheCourseSectionWhenPresentNullOrAbsent() throws Exception {
        UUID section = UUID.fromString("33333333-3333-3333-3333-333333333333");
        ObjectMapper mapper = new ObjectMapper();
        String reported = "{\"data\":{\"eligible\":true,\"reason\":null,\"course_section_id\":\"" + section
                + "\"},\"success\":true}";
        String explicitNull = "{\"data\":{\"eligible\":true,\"course_section_id\":null},\"success\":true}";
        String absent = "{\"data\":{\"eligible\":true,\"reason\":null},\"success\":true}";

        assertThat(mapper.readValue(reported, RoadmapEligibilityEnvelope.class).data().courseSectionId())
                .isEqualTo(section);
        assertThat(mapper.readValue(explicitNull, RoadmapEligibilityEnvelope.class).data().courseSectionId())
                .isNull();
        assertThat(mapper.readValue(absent, RoadmapEligibilityEnvelope.class).data().courseSectionId()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"group_restricted, GROUP_RESTRICTED", "date_restricted, DATE_RESTRICTED",
            "unit_prerequisite_pending, UNIT_PREREQUISITE_PENDING", "origin_unavailable, ORIGIN_UNAVAILABLE",
            "challenge_unavailable, CHALLENGE_UNAVAILABLE",
            "recovery_pending, RECOVERY_PENDING", "future_restriction, "})
    void shouldDeserializeIneligibilityReasonsWithoutLosingUnknownValues(
            String reason, RoadmapIneligibilityReason knownReason) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String payload = "{\"data\":{\"eligible\":false,\"reason\":\"" + reason + "\"},\"success\":true}";

        RoadmapEligibilityResponse response = mapper.readValue(payload, RoadmapEligibilityEnvelope.class).data();

        assertThat(response.eligible()).isFalse();
        assertThat(response.reason()).isEqualTo(reason);
        assertThat(response.ineligibilityReason()).isEqualTo(knownReason);
        if (knownReason != null) {
            assertThat(mapper.writeValueAsString(knownReason)).isEqualTo("\"" + reason + "\"");
        }
    }

    @Test
    void shouldDeserializeTheReportedAttemptTypeAndKeepIgnoringTheRemainingUnknownFields() throws Exception {
        String payload = """
                {"data":{"eligible":false,"reason":"origin_unavailable",
                 "challenge_id":"22222222-2222-2222-2222-222222222222","attempt_type":"LIVES",
                 "is_exam":true},
                 "success":true}
                """;
        String withoutReportedType = """
                {"data":{"eligible":true,"reason":null},"success":true}
                """;
        ObjectMapper mapper = new ObjectMapper();

        RoadmapEligibilityResponse reported = mapper
                .readValue(payload, RoadmapEligibilityEnvelope.class).data();
        RoadmapEligibilityResponse absent = mapper
                .readValue(withoutReportedType, RoadmapEligibilityEnvelope.class).data();

        assertThat(reported.eligible()).isFalse();
        assertThat(reported.reason()).isEqualTo("origin_unavailable");
        assertThat(reported.ineligibilityReason()).isEqualTo(RoadmapIneligibilityReason.ORIGIN_UNAVAILABLE);
        assertThat(reported.attemptType()).isEqualTo("LIVES");
        assertThat(reported.isExam()).isTrue();
        assertThat(absent.attemptType()).isNull();
        assertThat(absent.isExam()).isNull();
    }

    @Test
    void shouldDeserializeChallengeUnavailableGateReason() throws Exception {
        String payload = """
                {"data":{"eligible":false,"reason":"challenge_unavailable",
                 "challenge_id":"3f2504e0-4f89-11d3-9a0c-0305e82c3301","attempt_type":"NORMAL"},
                 "success":true}
                """;

        RoadmapEligibilityResponse response = new ObjectMapper()
                .readValue(payload, RoadmapEligibilityEnvelope.class).data();

        assertThat(response.eligible()).isFalse();
        assertThat(response.reason()).isEqualTo("challenge_unavailable");
        assertThat(response.ineligibilityReason()).isEqualTo(RoadmapIneligibilityReason.CHALLENGE_UNAVAILABLE);
    }

    @Test
    void shouldThrowRoadmapUnavailableExceptionWhenPathIsBlank() {
        GatewayRoadmapEligibilityClient unconfiguredClient = new GatewayRoadmapEligibilityClient(
                restClient, tokenProvider, "", SERVICE_ID, SCOPE);

        assertThatThrownBy(() -> unconfiguredClient.check(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapRoadmapNotFoundToNotFound() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class)).thenThrow(
                HttpClientErrorException.create(
                        HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0],
                        StandardCharsets.UTF_8));

        assertThatThrownBy(() -> client.check(studentId, courseId, nodeId))
                .isInstanceOf(RoadmapResourceNotFoundException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldThrowRoadmapUnavailableExceptionOnRestClientException() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenThrow(new RestClientException("Connection timed out"));

        assertThatThrownBy(() -> client.check(studentId, courseId, nodeId))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    void shouldThrowRoadmapUnavailableExceptionWhenServiceTokenFails() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Users service down"));
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);

        assertThatThrownBy(() -> client.check(studentId, courseId, nodeId))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldThrowRoadmapUnavailableExceptionWhenResponseBodyIsNull() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class)).thenReturn(null);

        assertThatThrownBy(() -> client.check(studentId, courseId, nodeId))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aForbiddenAnswerIsTranslatedToNotEligible() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        ArgumentCaptor<RestClient.ResponseSpec.ErrorHandler> handler =
                ArgumentCaptor.forClass(RestClient.ResponseSpec.ErrorHandler.class);
        when(responseSpec.onStatus(any(), handler.capture())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        client.check(studentId, courseId, nodeId);

        assertThatThrownBy(() -> handler.getValue()
                .handle(mock(ClientHttpRequest.class), mock(ClientHttpResponse.class)))
                .isInstanceOf(StudentNotEligibleException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRoadmapServerFailureOtherThanNotFoundIsUnavailable() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class)).thenThrow(
                HttpServerErrorException.create(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                        HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8));

        assertThatThrownBy(() -> client.check(studentId, courseId, nodeId))
                .isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aPathWithoutPlaceholdersGetsTheEligibilityRouteAppended() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        GatewayRoadmapEligibilityClient joinedPaths = new GatewayRoadmapEligibilityClient(
                restClient, tokenProvider, "/api/roadmap", SERVICE_ID, SCOPE);

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString(), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        joinedPaths.check(studentId, courseId, nodeId);

        verify(uriSpec).uri(
                eq("/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility"),
                anyMap());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLegacyOpeningAuthorizationPathIsTranslatedToTheEligibilityRoute() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        GatewayRoadmapEligibilityClient legacyPath = new GatewayRoadmapEligibilityClient(
                restClient, tokenProvider, "/autorizaciones/apertura", SERVICE_ID, SCOPE);

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-token");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString(), anyMap())).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        legacyPath.check(studentId, courseId, nodeId);

        verify(uriSpec).uri(
                eq("/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility"),
                anyMap());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aBlankServiceTokenLeavesTheAuthorizationHeaderOut() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("   ");
        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(eq(DEFAULT_PATH), anyMap())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.onStatus(any(), any())).thenReturn(responseSpec);
        when(responseSpec.body(RoadmapEligibilityEnvelope.class))
                .thenReturn(envelope(new RoadmapEligibilityResponse(true, null)));

        client.check(studentId, courseId, nodeId);

        verify(headersSpec, never()).header(eq(HttpHeaders.AUTHORIZATION), anyString());
    }

    private RoadmapEligibilityEnvelope envelope(RoadmapEligibilityResponse data) {
        return new RoadmapEligibilityEnvelope(data, null, true, "2026-09-28T00:00:00Z");
    }

    /**
     * The per-student exception travels as {@code student_exception} next to {@code effective_until}
     * (teacher reopening). Both are optional: an absent or null block means no exception.
     *
     * @throws Exception when the fixture payload cannot be parsed
     */
    @Test
    void shouldDeserializeTheStudentExceptionWhenPresentAndNullWhenAbsent() throws Exception {
        ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        String reported = """
                {"data":{"eligible":true,"reason":null,
                 "student_exception":{"available_until":"2026-11-20T23:59:59Z","allowed_retries":2},
                 "effective_until":"2026-11-20T23:59:59Z"},
                 "message":null,"success":true,"timestamp":"2026-11-13T00:00:00Z"}
                """;
        String explicitNull = """
                {"data":{"eligible":true,"reason":null,"student_exception":null,"effective_until":null},
                 "message":null,"success":true,"timestamp":"2026-11-13T00:00:00Z"}
                """;
        String absent = """
                {"data":{"eligible":true,"reason":null},"message":null,"success":true,
                 "timestamp":"2026-11-13T00:00:00Z"}
                """;

        RoadmapEligibilityResponse withBlock = mapper.readValue(reported, RoadmapEligibilityEnvelope.class).data();
        assertThat(withBlock.studentException().availableUntil()).isEqualTo(Instant.parse("2026-11-20T23:59:59Z"));
        assertThat(withBlock.studentException().allowedRetries()).isEqualTo(2);
        assertThat(withBlock.effectiveUntil()).isEqualTo(Instant.parse("2026-11-20T23:59:59Z"));

        RoadmapEligibilityResponse nullBlock = mapper.readValue(explicitNull, RoadmapEligibilityEnvelope.class).data();
        assertThat(nullBlock.studentException()).isNull();
        assertThat(nullBlock.effectiveUntil()).isNull();

        RoadmapEligibilityResponse withoutBlock = mapper.readValue(absent, RoadmapEligibilityEnvelope.class).data();
        assertThat(withoutBlock.studentException()).isNull();
        assertThat(withoutBlock.effectiveUntil()).isNull();
    }

    /**
     * An exception that only grants retries reports no {@code available_until}: the block is present but
     * the closing instant stays absent.
     *
     * @throws Exception when the fixture payload cannot be parsed
     */
    @Test
    void shouldDeserializeARetriesOnlyExceptionWithoutAClosingInstant() throws Exception {
        ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        String payload = """
                {"data":{"eligible":true,"reason":null,
                 "student_exception":{"available_until":null,"allowed_retries":3},"effective_until":null},
                 "message":null,"success":true,"timestamp":"2026-11-13T00:00:00Z"}
                """;

        RoadmapEligibilityResponse response = mapper.readValue(payload, RoadmapEligibilityEnvelope.class).data();

        assertThat(response.studentException().availableUntil()).isNull();
        assertThat(response.studentException().allowedRetries()).isEqualTo(3);
    }
}
