package ar.edu.utn.frc.tup.p4.platform.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.dto.ServiceTokenResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/** Unit tests for service-token acquisition, caching and failure backoff. */
@ExtendWith(MockitoExtension.class)
class GatewayServiceTokenProviderTest {

    @Mock
    private RestClient restClient;
    @Mock
    private RestClient.RequestBodyUriSpec uriSpec;
    @Mock
    private RestClient.RequestBodySpec bodySpec;
    @Mock
    private RestClient.ResponseSpec responseSpec;

    private static final Duration BACKOFF = Duration.ofSeconds(5);
    private static final int CONCURRENT_CALLERS = 8;

    private MutableClock clock;
    private GatewayServiceTokenProvider provider;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-09-21T12:00:00Z"));
        provider = new GatewayServiceTokenProvider(
                restClient, "engine-service", "secret", "/api/users/public/auth/token", BACKOFF, clock);
    }

    @Test
    void shouldSendExactClientCredentialsRequest() throws Exception {
        stubResponse("token-a", 120L);
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));

        verify(bodySpec).body(request.capture());
        assertEquals(
                "{\"client_id\":\"engine-service\",\"client_secret\":\"secret\","
                        + "\"grant_type\":\"client_credentials\",\"scope\":\"courses.read\","
                        + "\"audience\":\"courses-service\"}",
                new ObjectMapper().writeValueAsString(request.getValue()));
    }

    @Test
    void shouldSendOrganizationInTheClientCredentialsRequest() throws Exception {
        stubResponse("token-a", 120L);
        UUID organization = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);

        assertEquals("token-a",
                provider.tokenFor("theoretical-challenge-service", "correction.request", organization));

        verify(bodySpec).body(request.capture());
        assertEquals(
                "{\"client_id\":\"engine-service\",\"client_secret\":\"secret\","
                        + "\"grant_type\":\"client_credentials\",\"scope\":\"correction.request\","
                        + "\"audience\":\"theoretical-challenge-service\","
                        + "\"organization_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\"}",
                new ObjectMapper().writeValueAsString(request.getValue()));
    }

    @Test
    void shouldSendTheActingEditorInTheClientCredentialsRequest() throws Exception {
        stubResponse("token-a", 120L);
        UUID organization = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID editor = UUID.fromString("dddddddd-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);

        assertEquals("token-a", provider.tokenFor("practical-challenge-service",
                "practical-challenge.publication.freeze", organization, editor));

        verify(bodySpec).body(request.capture());
        assertEquals(
                "{\"client_id\":\"engine-service\",\"client_secret\":\"secret\","
                        + "\"grant_type\":\"client_credentials\","
                        + "\"scope\":\"practical-challenge.publication.freeze\","
                        + "\"audience\":\"practical-challenge-service\","
                        + "\"organization_id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                        + "\"on_behalf_of\":\"dddddddd-aaaa-aaaa-aaaa-aaaaaaaaaaaa\"}",
                new ObjectMapper().writeValueAsString(request.getValue()));
    }

    @Test
    void shouldIsolateTokensByActingEditor() {
        stubRequest();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-machine", 120L))
                .thenReturn(newTokenResponse("token-delegated", 120L));
        UUID editor = UUID.fromString("dddddddd-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

        assertEquals("token-machine",
                provider.tokenFor("practical-challenge-service", "practical-challenge.publication.freeze"));
        assertEquals("token-delegated", provider.tokenFor("practical-challenge-service",
                "practical-challenge.publication.freeze", null, editor));

        verify(restClient, times(2)).post();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDelegateTheActingEditorToTheStarterProvider() {
        ServiceTokenProvider starter = mock(ServiceTokenProvider.class);
        ObjectProvider<ServiceTokenProvider> starters = mock(ObjectProvider.class);
        when(starters.getIfAvailable()).thenReturn(starter);
        UUID organization = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID editor = UUID.fromString("dddddddd-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        when(starter.token("practical-challenge-service", List.of("practical-challenge.publication.freeze"),
                editor, organization)).thenReturn("starter-token");
        GatewayServiceTokenProvider withStarter = new GatewayServiceTokenProvider(starters, restClient,
                "engine-service", "secret", "/api/users/public/auth/token", BACKOFF, clock);

        assertEquals("starter-token", withStarter.tokenFor("practical-challenge-service",
                "practical-challenge.publication.freeze", organization, editor));

        verifyNoInteractions(restClient);
    }

    @Test
    void shouldCacheByAudienceAndScope() {
        stubResponse("token-a", 120L);

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));

        verify(restClient).post();
    }

    @Test
    void shouldIsolateTokensForDifferentDestinations() {
        stubRequest();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-a", 120L))
                .thenReturn(newTokenResponse("token-b", 120L));

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        assertEquals("token-b", provider.tokenFor("roadmap-service", "roadmap.gate.read"));

        verify(restClient, times(2)).post();
    }

    @Test
    void shouldRenewAfterEffectiveExpiration() {
        stubRequest();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-a", 60L))
                .thenReturn(newTokenResponse("token-b", 60L));

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        clock.advanceSeconds(31L);
        assertEquals("token-b", provider.tokenFor("courses-service", "courses.read"));

        verify(restClient, times(2)).post();
    }

    @Test
    void shouldRejectInvalidResponsesAndEndpointErrors() {
        stubResponse("", 120L);
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));

        GatewayServiceTokenProvider failing = new GatewayServiceTokenProvider(
                restClient, "engine-service", "secret", "/token", BACKOFF, clock);
        when(restClient.post()).thenThrow(new RestClientException("unavailable"));
        assertThrows(ServiceTokenUnavailableException.class,
                () -> failing.tokenFor("roadmap-service", "roadmap.gate.read"));
    }

    @Test
    void shouldFailFastWithoutCallingTheEndpointDuringBackoff() {
        when(restClient.post()).thenThrow(new RestClientException("unavailable"));

        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        clock.advanceSeconds(BACKOFF.toSeconds() - 1);
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));

        verify(restClient).post();
    }

    @Test
    void shouldAskAgainOnceTheBackoffEnds() {
        when(restClient.post())
                .thenThrow(new RestClientException("unavailable"))
                .thenReturn(uriSpec);
        stubRequestAfterPost();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-a", 120L));

        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        clock.advanceSeconds(BACKOFF.toSeconds());

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        verify(restClient, times(2)).post();
    }

    @Test
    void shouldKeepOtherDestinationsWorkingDuringBackoff() {
        when(restClient.post())
                .thenThrow(new RestClientException("unavailable"))
                .thenReturn(uriSpec);
        stubRequestAfterPost();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-b", 120L));

        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        assertEquals("token-b", provider.tokenFor("roadmap-service", "roadmap.gate.read"));
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));

        verify(restClient, times(2)).post();
    }

    @Test
    void shouldBackOffAfterAnInvalidResponse() {
        stubResponse("", 120L);

        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));

        verify(restClient).post();
    }

    @Test
    void shouldNeverServeAnExpiredTokenDuringBackoff() {
        stubRequest();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse("token-a", 60L))
                .thenThrow(new RestClientException("unavailable"));

        assertEquals("token-a", provider.tokenFor("courses-service", "courses.read"));
        clock.advanceSeconds(31L);
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));
        clock.advanceSeconds(1L);
        assertThrows(ServiceTokenUnavailableException.class,
                () -> provider.tokenFor("courses-service", "courses.read"));

        verify(restClient, times(2)).post();
    }

    @Test
    void shouldLetConcurrentCallersShareOneFailedRequest() throws Exception {
        when(restClient.post()).thenThrow(new RestClientException("unavailable"));
        ExecutorService callers = Executors.newFixedThreadPool(CONCURRENT_CALLERS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> outcomes = new ArrayList<>();
        try {
            for (int caller = 0; caller < CONCURRENT_CALLERS; caller++) {
                outcomes.add(callers.submit(() -> {
                    start.await();
                    try {
                        provider.tokenFor("courses-service", "courses.read");
                        return null;
                    } catch (ServiceTokenUnavailableException expected) {
                        return expected;
                    }
                }));
            }
            start.countDown();
            for (Future<Throwable> outcome : outcomes) {
                assertInstanceOf(ServiceTokenUnavailableException.class, outcome.get(5, TimeUnit.SECONDS));
            }
        } finally {
            callers.shutdownNow();
        }

        verify(restClient).post();
    }

    @Test
    void shouldFailFastWithoutCallingTheEndpointWhenTheConfigurationIsIncomplete() {
        GatewayServiceTokenProvider unconfigured = new GatewayServiceTokenProvider(
                restClient, "", "secret", "/api/users/public/auth/token", BACKOFF, clock);

        assertThrows(ServiceTokenUnavailableException.class,
                () -> unconfigured.tokenFor("courses-service", "courses.read"));

        verifyNoInteractions(restClient);
    }

    @Test
    void aNegativeFailureBackoffIsRejectedNamingTheProperty() {
        IllegalArgumentException rejection = assertThrows(IllegalArgumentException.class,
                () -> new GatewayServiceTokenProvider(restClient, "engine-service", "secret",
                        "/api/users/public/auth/token", Duration.ofSeconds(-1), clock));

        assertTrue(rejection.getMessage().contains("app.auth.token-failure-backoff"));
        verifyNoInteractions(restClient);
    }

    @Test
    void aZeroFailureBackoffIsAllowedBecauseItOnlyDisablesTheWindow() {
        assertDoesNotThrow(() -> new GatewayServiceTokenProvider(restClient, "engine-service", "secret",
                "/api/users/public/auth/token", Duration.ZERO, clock));
    }

    @Test
    void shouldNotKeepATokenThatExpiresInsideTheRefreshSkew() {
        stubResponse("short-lived", 10L);

        assertEquals("short-lived", provider.tokenFor("courses-service", "courses.read"));
        assertEquals("short-lived", provider.tokenFor("courses-service", "courses.read"));

        verify(restClient, times(2)).post();
    }

    private void stubResponse(String token, Long expiresIn) {
        stubRequest();
        when(responseSpec.body(ServiceTokenResponse.class))
                .thenReturn(newTokenResponse(token, expiresIn));
    }

    private void stubRequest() {
        when(restClient.post()).thenReturn(uriSpec);
        stubRequestAfterPost();
    }

    private void stubRequestAfterPost() {
        when(uriSpec.uri("/api/users/public/auth/token")).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.body(any(Object.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
    }

    private ServiceTokenResponse newTokenResponse(
            String token, Long expiresIn) {
        return new ServiceTokenResponse(token, expiresIn);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initialInstant) {
            this.instant = initialInstant;
        }

        private void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
