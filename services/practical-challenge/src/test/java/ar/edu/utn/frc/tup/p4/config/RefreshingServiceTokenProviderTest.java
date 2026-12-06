package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Host-owned exchange, cache, exact-key eviction and concurrency of the refreshable service-token provider. */
class RefreshingServiceTokenProviderTest {

    private static final String TOKEN_PATH = "/api/users/public/auth/token";

    private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");

    private static final UUID ACTOR = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID OTHER_ACTOR = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final UUID OTHER_ORGANIZATION = UUID.fromString("44444444-4444-4444-8444-444444444444");

    @RegisterExtension
    static final WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private AuthzProperties.ServiceToken properties;

    private RefreshingServiceTokenProvider provider;

    @BeforeEach
    void setUp() {
        properties = new AuthzProperties.ServiceToken();
        properties.setUrl(WIRE_MOCK.baseUrl() + TOKEN_PATH);
        properties.setClientId("practical-challenge-service");
        properties.setClientSecret("test-secret");
        provider = new RefreshingServiceTokenProvider(
                RestClient.builder().baseUrl(WIRE_MOCK.baseUrl()).build(), properties,
                Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
    }

    @Test
    void cachesTheExactNormalizedAudienceScopeActorAndOrganization() {
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(300)))));

        String first = provider.token("users-service", List.of("users.b", "users.a", "users.a"), ACTOR, ORGANIZATION);
        assertThat(provider.token("users-service", List.of("users.a", "users.b"), ACTOR, ORGANIZATION))
                .isEqualTo(first);
        assertTokenRequests(1);

        provider.token("users-service", List.of("users.a", "users.b"), OTHER_ACTOR, ORGANIZATION);
        assertTokenRequests(2);
        provider.token("users-service", List.of("users.a", "users.b"), ACTOR, OTHER_ORGANIZATION);
        assertTokenRequests(3);
        provider.token("course-service", List.of("users.a", "users.b"), ACTOR, ORGANIZATION);
        assertTokenRequests(4);

        WIRE_MOCK.verify(postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withRequestBody(matchingJsonPath("$.scope", equalTo("users.a users.b")))
                .withRequestBody(matchingJsonPath("$.audience", equalTo("users-service")))
                .withRequestBody(matchingJsonPath("$.on_behalf_of", equalTo(ACTOR.toString())))
                .withRequestBody(matchingJsonPath("$.organization_id", equalTo(ORGANIZATION.toString()))));
    }

    @Test
    void explicitOrglessIdentityIsCachedSeparatelyFromTenantKeys() {
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(300)))));

        String orgless = provider.token("sandbox-service", List.of("sandbox.executions.use"), null, null);
        provider.token("sandbox-service", List.of("sandbox.executions.use"), null, ORGANIZATION);

        assertThat(provider.token("sandbox-service", List.of("sandbox.executions.use"), null, null))
                .isEqualTo(orgless);
        assertTokenRequests(2);
    }

    @Test
    void invalidatesOnlyTheExactKeyAndKeepsTheDelegatedAndOrglessIdentitiesApart() {
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(300)))));
        String delegated = provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION);
        provider.token("users-service", List.of("users.read"), null, ORGANIZATION);
        assertTokenRequests(2);

        provider.invalidate("users-service", List.of("users.read"), null, ORGANIZATION);

        assertThat(provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION))
                .isEqualTo(delegated);
        assertTokenRequests(2);
        provider.token("users-service", List.of("users.read"), null, ORGANIZATION);
        assertTokenRequests(3);
    }

    @Test
    void aNewTokenIsRequestedAfterInvalidationInsteadOfReturningTheRejectedOne() {
        String rejected = jwt(NOW.plusSeconds(300));
        String renewed = jwt(NOW.plusSeconds(400));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("refresh")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("renewed")
                .willReturn(okJson(tokenResponse(rejected))));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("refresh")
                .whenScenarioStateIs("renewed")
                .willReturn(okJson(tokenResponse(renewed))));

        assertThat(provider.token("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION)).isEqualTo(rejected);
        provider.invalidate("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION);
        assertThat(provider.token("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION)).isEqualTo(renewed);
        assertTokenRequests(2);
    }

    @Test
    void aFailedRefreshFailsClosedWithoutReturningTheRejectedToken() {
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("failure")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("broken")
                .willReturn(okJson(tokenResponse(jwt(NOW.plusSeconds(300))))));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("failure")
                .whenScenarioStateIs("broken")
                .willReturn(aResponse().withStatus(500)));

        provider.token("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION);
        provider.invalidate("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION);

        assertThatThrownBy(() -> provider.token("llm-service", List.of("llm.read"), ACTOR, ORGANIZATION))
                .isInstanceOf(ServiceTokenUnavailableException.class);
        assertThat(provider.cacheSize()).isZero();
    }

    @Test
    void anExpiringTokenIsRenewedBeforeItsMargin() {
        AtomicReference<Instant> time = new AtomicReference<>(NOW);
        provider = new RefreshingServiceTokenProvider(
                RestClient.builder().baseUrl(WIRE_MOCK.baseUrl()).build(), properties, clock(time),
                new SimpleMeterRegistry());
        String first = jwt(NOW.plusSeconds(120));
        String second = jwt(NOW.plusSeconds(200));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("expiry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("renewed")
                .willReturn(okJson(tokenResponse(first))));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("expiry")
                .whenScenarioStateIs("renewed")
                .willReturn(okJson(tokenResponse(second))));

        assertThat(provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION)).isEqualTo(first);
        time.set(NOW.plusSeconds(100));
        assertThat(provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION)).isEqualTo(second);
        assertTokenRequests(2);
    }

    @Test
    void aShortOrMalformedTokenConservativelyFailsWithoutCachingIt() {
        stubToken(okJson(tokenResponse("not-a-jwt")));
        assertThatThrownBy(() -> provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION))
                .isInstanceOf(ServiceTokenUnavailableException.class);

        WIRE_MOCK.resetAll();
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(10)))));
        assertThatThrownBy(() -> provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION))
                .isInstanceOf(ServiceTokenUnavailableException.class);
        assertThat(provider.cacheSize()).isZero();
    }

    @Test
    void concurrentCallsForTheSameKeyShareOneExchange() throws Exception {
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(300)))).withFixedDelay(400));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try {
            for (int index = 0; index < 4; index++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION);
                }));
            }
            start.countDown();
            for (Future<String> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(jwt(NOW.plusSeconds(300)));
            }
        } finally {
            pool.shutdownNow();
        }
        assertTokenRequests(1);
    }

    @Test
    void invalidationDuringEmissionDoesNotResurrectTheInFlightToken() throws Exception {
        String stale = jwt(NOW.plusSeconds(300));
        String fresh = jwt(NOW.plusSeconds(400));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("during")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("renewed")
                .willReturn(okJson(tokenResponse(stale)).withFixedDelay(600)));
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH))
                .inScenario("during")
                .whenScenarioStateIs("renewed")
                .willReturn(okJson(tokenResponse(fresh))));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> inFlight = pool.submit(
                    () -> provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION));
            awaitTokenRequest();
            provider.invalidate("users-service", List.of("users.read"), ACTOR, ORGANIZATION);

            assertThat(inFlight.get(5, TimeUnit.SECONDS)).isEqualTo(stale);
            assertThat(provider.token("users-service", List.of("users.read"), ACTOR, ORGANIZATION)).isEqualTo(fresh);
        } finally {
            pool.shutdownNow();
        }
        assertTokenRequests(2);
    }

    @Test
    void theCacheStaysBoundedByTheConfiguredCapacity() {
        properties.setCacheMaxEntries(2);
        stubToken(okJson(tokenResponse(jwt(NOW.plusSeconds(300)))));

        provider.token("service-a", List.of("a.read"), ACTOR, ORGANIZATION);
        provider.token("service-b", List.of("b.read"), ACTOR, ORGANIZATION);
        provider.token("service-c", List.of("c.read"), ACTOR, ORGANIZATION);

        assertThat(provider.cacheSize()).isLessThanOrEqualTo(2);
        assertTokenRequests(3);
    }

    private void stubToken(com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder response) {
        WIRE_MOCK.stubFor(post(urlEqualTo(TOKEN_PATH)).willReturn(response));
    }

    private void assertTokenRequests(int count) {
        WIRE_MOCK.verify(count, postRequestedFor(urlEqualTo(TOKEN_PATH)));
    }

    private void awaitTokenRequest() throws InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            if (!WIRE_MOCK.findAll(postRequestedFor(urlEqualTo(TOKEN_PATH))).isEmpty()) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The token request was not received");
    }

    private static Clock clock(AtomicReference<Instant> time) {
        return new Clock() {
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
                return time.get();
            }
        };
    }

    private static String tokenResponse(String token) {
        return "{\"access_token\":\"" + token + "\"}";
    }

    private static String jwt(Instant expiration) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload = encoder.encodeToString(
                ("{\"exp\":" + expiration.getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".signature";
    }
}
