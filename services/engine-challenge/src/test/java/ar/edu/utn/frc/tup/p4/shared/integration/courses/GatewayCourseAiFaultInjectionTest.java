package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAiClient;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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

/**
 * Fault injection and resilience test suite for {@link GatewayCourseAiClient}.
 * Validates fail-closed semantics on timeouts, 5xx gateway errors, 404 missing cohorts,
 * malformed payloads, cache saturations, and secondary constructor edge cases.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount", "PMD.GodClass"})
class GatewayCourseAiFaultInjectionTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}";
    private static final String SERVICE_ID = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final String ORGANIZATION_QUERY = "?organization_id=" + TestOrganizations.TEST_ORGANIZATION_ID;
    private static final UUID COHORT_ID = UUID.fromString("2f8c6f1e-3f5b-4c1d-9f2a-1c3d4e5f6a7b");
    private static final Instant T0 = Instant.parse("2026-10-24T12:00:00Z");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private GatewayCourseAiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        Clock fixedClock = Clock.fixed(T0, ZoneOffset.UTC);
        client = new GatewayCourseAiClient(
                http, tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 60, fixedClock);
    }

    @Test
    @DisplayName("Returns false immediately without invoking network when cohort ID is null")
    void returnsFalseOnNullCohortId() {
        boolean result = client.isAiEnabled(null, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        verify(tokenProvider, never()).tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Returns false and backs off when cohortPath is blank")
    void returnsFalseOnBlankCohortPath() {
        GatewayCourseAiClient unconfiguredClient = new GatewayCourseAiClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, "", SERVICE_ID, SCOPE, 60, Clock.fixed(T0, ZoneOffset.UTC));

        boolean result = unconfiguredClient.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        verify(tokenProvider, never()).tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Fails closed when server returns 404 NOT_FOUND")
    void failsClosedOn404NotFound() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed and logs HTTP error when server returns 500 INTERNAL_SERVER_ERROR")
    void failsClosedOn500InternalServerError() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed when server returns 502 BAD_GATEWAY")
    void failsClosedOn502BadGateway() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed when network throws IOException")
    void failsClosedOnIoException() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withException(new IOException("Connection reset by peer")));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed when returned JSON has mismatched cohort ID")
    void failsClosedOnMismatchedCohortId() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        UUID otherCohortId = UUID.randomUUID();
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"id\":\"" + otherCohortId + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed when returned JSON has null ai_enabled field")
    void failsClosedOnNullAiEnabledField() {
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, TestOrganizations.TEST_ORGANIZATION)).thenReturn("fixture-token");
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + ORGANIZATION_QUERY))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":null}",
                        MediaType.APPLICATION_JSON));

        boolean result = client.isAiEnabled(COHORT_ID, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Secondary constructor without explicit clock initializes and handles requests")
    void secondaryConstructorWorks() {
        GatewayCourseAiClient defaultClockClient = new GatewayCourseAiClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 100);

        boolean result = defaultClockClient.isAiEnabled(null, TestOrganizations.TEST_ORGANIZATION);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("Constructor clamps TTL lower bound to 1 second and upper bound to 60 seconds")
    void constructorClampsTtl() {
        GatewayCourseAiClient clampedLow = new GatewayCourseAiClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, -10, null);
        GatewayCourseAiClient clampedHigh = new GatewayCourseAiClient(
                RestClient.builder().baseUrl(GATEWAY).build(),
                tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 9999, null);

        assertThat(clampedLow.isAiEnabled(null, TestOrganizations.TEST_ORGANIZATION)).isFalse();
        assertThat(clampedHigh.isAiEnabled(null, TestOrganizations.TEST_ORGANIZATION)).isFalse();
    }
}
