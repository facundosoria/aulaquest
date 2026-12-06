package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAiClient;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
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

/** Contract tests for course-cohort AI permission reads through the Gateway. */
@ExtendWith(MockitoExtension.class)
class GatewayCourseAiClientTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String COHORT_PATH = "/api/course/course-cohorts/{courseCohortId}";
    private static final String SERVICE_ID = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final UUID COHORT_ID = UUID.fromString("2f8c6f1e-3f5b-4c1d-9f2a-1c3d4e5f6a7b");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final String COHORT_URL =
            GATEWAY + "/api/course/course-cohorts/" + COHORT_ID + "?organization_id=" + ORGANIZATION_ID;
    private static final Instant T0 = Instant.parse("2026-10-24T12:00:00Z");

    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    private MockRestServiceServer server;
    private MutableClock clock;
    private GatewayCourseAiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient http = builder.build();
        clock = new MutableClock(T0);
        client = new GatewayCourseAiClient(
                http, tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 60, clock);
    }

    @Test
    @DisplayName("Returns true when cohort explicitly has AI enabled")
    void isAiEnabledReturnsTrueWhenCohortHasAiEnabled() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));

        boolean enabled = client.isAiEnabled(COHORT_ID, ORGANIZATION_ID);

        assertThat(enabled).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Returns false when cohort has AI disabled")
    void isAiEnabledReturnsFalseWhenCohortHasAiDisabled() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":false}",
                        MediaType.APPLICATION_JSON));

        boolean enabled = client.isAiEnabled(COHORT_ID, ORGANIZATION_ID);

        assertThat(enabled).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false on null cohort ID without invoking Courses")
    void isAiEnabledReturnsFalseWhenCohortIdIsNull() {
        assertThat(client.isAiEnabled(null, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false on null organization without invoking Courses")
    void isAiEnabledReturnsFalseWhenOrganizationIsNull() {
        assertThat(client.isAiEnabled(COHORT_ID, null)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Caches each organization's answer apart, so another organization never reuses it")
    void isAiEnabledNeverReusesTheAnswerOfAnotherOrganization() {
        UUID otherOrganization = TestOrganizations.OTHER;
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(GATEWAY + "/api/course/course-cohorts/" + COHORT_ID
                        + "?organization_id=" + otherOrganization))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isTrue();
        assertThat(client.isAiEnabled(COHORT_ID, otherOrganization)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false when response body is null or empty")
    void isAiEnabledReturnsFalseWhenResponseBodyIsNull() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false when ai_enabled field is null")
    void isAiEnabledReturnsFalseWhenAiEnabledIsNull() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":null}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false when response returns a different cohort ID")
    void isAiEnabledReturnsFalseWhenCohortIdIsDifferent() {
        UUID differentId = UUID.randomUUID();
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + differentId + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false on HTTP 500 error")
    void isAiEnabledReturnsFalseOnHttpError() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false on HTTP 404 not found")
    void isAiEnabledReturnsFalseOnHttpNotFound() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false on timeout")
    void isAiEnabledReturnsFalseOnTimeout() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        server.expect(requestTo(COHORT_URL))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Fails closed: returns false when service token is unavailable")
    void isAiEnabledReturnsFalseOnTokenFailure() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class)))
                .thenThrow(new ServiceTokenUnavailableException("token unavailable"));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Caches result within TTL and refreshes when expired")
    void isAiEnabledCachesResultWithinTtlAndRefreshesAfterExpiration() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");

        // First query: remote request
        server.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));
        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isTrue();
        server.verify();

        // Second query after 30s: served from cache, no new HTTP expectation needed
        clock.advance(Duration.ofSeconds(30));
        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isTrue();

        // Third query after TTL (61s from start): new remote query
        clock.advance(Duration.ofSeconds(31));
        server.reset();
        server.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":false}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Caps configured cache TTL at 60 seconds")
    void isAiEnabledCapsConfiguredTtlAtSixtySeconds() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        RestClient.Builder cappedBuilder = RestClient.builder().baseUrl(GATEWAY);
        MockRestServiceServer cappedServer = MockRestServiceServer.bindTo(cappedBuilder).build();
        GatewayCourseAiClient cappedClient = new GatewayCourseAiClient(
                cappedBuilder.build(),
                tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 120, clock);

        cappedServer.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true}",
                        MediaType.APPLICATION_JSON));
        assertThat(cappedClient.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isTrue();
        cappedServer.verify();

        clock.advance(Duration.ofSeconds(61));
        cappedServer.reset();
        cappedServer.expect(requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":false}",
                        MediaType.APPLICATION_JSON));

        assertThat(cappedClient.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        cappedServer.verify();
    }

    @Test
    @DisplayName("Caches failure during backoff window to avoid hammering Courses")
    void isAiEnabledCachesFailureDuringBackoff() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");

        server.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();

        // Second query within 5 seconds: during 10s backoff, no remote request made
        clock.advance(Duration.ofSeconds(5));
        assertThat(client.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
    }

    @Test
    @DisplayName("Starts failure backoff after a slow Courses response completes")
    void isAiEnabledStartsBackoffAfterSlowFailedRequestCompletes() {
        when(tokenProvider.tokenFor(eq(SERVICE_ID), eq(SCOPE), any(UUID.class))).thenReturn("fixture-token");
        RestClient.Builder slowBuilder = RestClient.builder()
                .baseUrl(GATEWAY)
                .requestInterceptor((request, body, execution) -> {
                    var response = execution.execute(request, body);
                    clock.advance(Duration.ofSeconds(20));
                    return response;
                });
        MockRestServiceServer slowServer = MockRestServiceServer.bindTo(slowBuilder).build();
        GatewayCourseAiClient slowClient = new GatewayCourseAiClient(
                slowBuilder.build(), tokenProvider, COHORT_PATH, SERVICE_ID, SCOPE, 60, clock);

        slowServer.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThat(slowClient.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        slowServer.verify();

        // The full 10-second backoff starts after the simulated 20-second HTTP failure.
        clock.advance(Duration.ofSeconds(9));
        assertThat(slowClient.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        slowServer.verify();

        clock.advance(Duration.ofSeconds(2));
        slowServer.reset();
        slowServer.expect(requestTo(COHORT_URL))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertThat(slowClient.isAiEnabled(COHORT_ID, ORGANIZATION_ID)).isFalse();
        slowServer.verify();
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
