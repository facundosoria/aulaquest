package com.utn.tpi.roadmap.clients.backoffice;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Contract T12 read per organization: the client asks for the effective value of each key in the
 * organization bound to the context, caches by (organization, key) and fails closed.
 */
class HttpParCatalogClientTest {

    /** Gateway URL used in the tests. */
    private static final String BASE_URL = "http://gateway";

    /** Parameters path routed by the Gateway. */
    private static final String PARAMETERS_PATH = "/api/backoffice/parameters";

    /** Opaque test token; not a real credential. */
    private static final String TOKEN = "technical-token";

    /** Backoffice audience on the platform. */
    private static final String AUDIENCE = "backoffice-service";

    /** Scope Backoffice requires, without the SCOPE_ prefix. */
    private static final String SCOPE = "backoffice.parameters.read";

    /** Window without retrying after a failure in these tests. */
    private static final Duration FAILURE_TTL = Duration.ofSeconds(5);

    /** First tenant. */
    private static final UUID ORG_A = UUID.fromString("00000000-0000-4000-8000-000000000101");

    /** Second tenant. */
    private static final UUID ORG_B = UUID.fromString("00000000-0000-4000-8000-000000000102");

    /** Simulated Backoffice. */
    private MockRestServiceServer server;

    /** Cache clock, movable by hand. */
    private AtomicLong clock;

    /** Client under test. */
    private HttpParCatalogClient client;

    /** Targets and organizations for which a token was requested. */
    private List<String> tokenRequests;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new AtomicLong();
        tokenRequests = new ArrayList<>();
        TechnicalTokenProvider tokens = target -> {
            tokenRequests.add(target + "@" + OrganizationContext.current().orElse(null));
            return TOKEN;
        };
        client = new HttpParCatalogClient(builder, properties(), new ObjectMapper(), tokens, clock::get);
    }

    @Test
    @DisplayName("Asks the effective value of the key for the context organization, with a service token")
    void fetchesTheEffectiveValueOfTheOrganization() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A)))
                .andExpect(method(GET))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(request -> assertThat(request.getHeaders().containsHeader("X-User-Id")).isFalse())
                .andRespond(par01(ORG_A, 100, 250, 500));

        ParBaseXp xp = OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());

        assertThat(xp).isEqualTo(new ParBaseXp(100, 250, 500));
        assertThat(tokenRequests).containsExactly(new TechnicalTokenTarget(AUDIENCE, SCOPE) + "@" + ORG_A);
        server.verify();
    }

    @Test
    @DisplayName("Two organizations with different values never see each other's cache")
    void partitionsTheCacheByOrganization() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_B))).andRespond(par01(ORG_B, 200, 350, 600));

        int a = OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy());
        int b = OrganizationContext.withOrganization(ORG_B, () -> client.baseXp().easy());
        int cachedA = OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy());

        assertThat(a).isEqualTo(100);
        assertThat(b).isEqualTo(200);
        assertThat(cachedA).isEqualTo(100);
        assertThat(tokenRequests).hasSize(2);
        server.verify();
    }

    @Test
    @DisplayName("Without organization in the context nothing is requested and the read fails closed")
    void missingOrganizationFailsClosedWithoutCallingBackoffice() {
        server.expect(never(), requestTo(effectiveUrl("PAR-01", ORG_A)));

        assertThatExceptionOfType(ParUnavailableException.class).isThrownBy(client::baseXp);

        assertThat(tokenRequests).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("An event for one organization invalidates only that organization")
    void invalidatingAnOrganizationKeepsTheOther() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_B))).andRespond(par01(ORG_B, 200, 350, 600));
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 111, 251, 501));
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());
        OrganizationContext.withOrganization(ORG_B, () -> client.baseXp());

        client.invalidate(ORG_A, "PAR-01");

        assertThat(OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy())).isEqualTo(111);
        assertThat(OrganizationContext.withOrganization(ORG_B, () -> client.baseXp().easy())).isEqualTo(200);
        server.verify();
    }

    @Test
    @DisplayName("A platform event (no organization) invalidates the key for every organization")
    void invalidatingThePlatformDefaultClearsEveryOrganization() {
        server.expect(times2(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        server.expect(times2(), requestTo(effectiveUrl("PAR-01", ORG_B))).andRespond(par01(ORG_B, 200, 350, 600));
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());
        OrganizationContext.withOrganization(ORG_B, () -> client.baseXp());

        client.invalidate(null, "PAR-01");
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());
        OrganizationContext.withOrganization(ORG_B, () -> client.baseXp());

        server.verify();
    }

    @Test
    @DisplayName("Invalidating another key keeps the cached one")
    void invalidatingAnotherKeyKeepsTheCachedValue() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());

        client.invalidate(ORG_A, "PAR-09");
        client.invalidate(null, "PAR-12");

        assertThat(OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy())).isEqualTo(100);
        server.verify();
    }

    @Test
    @DisplayName("Expired TTL asks again")
    void refetchesAfterTtlExpires() {
        server.expect(times2(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());

        clock.addAndGet(Duration.ofSeconds(31).toNanos());
        OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());

        server.verify();
    }

    @Test
    @DisplayName("Level curve and lives are read per key and validated")
    void levelCurveAndLivesAreReadFromTheirKeys() {
        server.expect(once(), requestTo(effectiveUrl("PAR-09", ORG_A))).andRespond(withSuccess("""
                {"key":"PAR-09","organization_id":"%s","value":[
                  {"level":1,"xpRequired":0},{"level":2,"xpRequired":500},{"level":3,"xpRequired":1200}]}
                """.formatted(ORG_A), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(effectiveUrl("PAR-12", ORG_A))).andRespond(withSuccess("""
                {"key":"PAR-12","organization_id":"%s","value":{"initial_lives":3,"max_lives":5}}
                """.formatted(ORG_A), MediaType.APPLICATION_JSON));

        List<ParLevel> curve = OrganizationContext.withOrganization(ORG_A, () -> client.levelCurve());
        ParLives lives = OrganizationContext.withOrganization(ORG_A, () -> client.lives());

        assertThat(curve).extracting(ParLevel::xpRequired).containsExactly(0, 500, 1200);
        assertThat(lives).isEqualTo(new ParLives(3, 5));
        server.verify();
    }

    @Test
    @DisplayName("A ceiling below the initial lives is rejected")
    void ceilingBelowInitialIsRejected() {
        server.expect(once(), requestTo(effectiveUrl("PAR-12", ORG_A))).andRespond(withSuccess("""
                {"key":"PAR-12","value":{"initial_lives":5,"max_lives":3}}
                """, MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.lives()));
    }

    @Test
    @DisplayName("PAR-12 with the camelCase keys Backoffice dropped in V31 is not read as valid lives")
    void legacyCamelCaseLivesAreRejected() {
        server.expect(once(), requestTo(effectiveUrl("PAR-12", ORG_A))).andRespond(withSuccess("""
                {"key":"PAR-12","value":{"initialLives":3,"maxLives":5}}
                """, MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.lives()));
    }

    @Test
    @DisplayName("A non positive base XP is rejected")
    void nonPositiveBaseXpIsRejected() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 0, 250, 500));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));
    }

    @Test
    @DisplayName("A response for another organization is rejected, never cached for the asker")
    void aResponseForAnotherOrganizationIsRejected() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_B, 200, 350, 600));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));
    }

    @Test
    @DisplayName("A 404 means Backoffice does not publish the key: fails closed")
    void anUnknownKeyFailsClosed() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));
    }

    @Test
    @DisplayName("A 5xx is remembered only for its short window and then retried")
    void aFailureIsCachedForTheFailureTtlAndThenRetried() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(withServerError());
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));
        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));

        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy())).isEqualTo(100);
        server.verify();
    }

    private void expectLevelCurveRejected(String levels) {
        server.expect(once(), requestTo(effectiveUrl("PAR-09", ORG_A))).andRespond(withSuccess(
                "{\"key\":\"PAR-09\",\"organization_id\":\"" + ORG_A + "\",\"value\":" + levels + "}",
                MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.levelCurve()));
        server.verify();
    }

    @Test
    @DisplayName("A non ascending level curve is rejected")
    void nonAscendingCurveIsRejected() {
        expectLevelCurveRejected("[{\"level\":1,\"xpRequired\":0},{\"level\":2,\"xpRequired\":0}]");
    }

    @Test
    @DisplayName("Levels out of sequence are rejected")
    void outOfSequenceLevelsAreRejected() {
        expectLevelCurveRejected("[{\"level\":1,\"xpRequired\":0},{\"level\":3,\"xpRequired\":500}]");
    }

    @Test
    @DisplayName("The level_N map is sorted by number and accepts more than ten levels")
    void mapFormIsSortedNumericallyAndAllowsMoreThanTenLevels() {
        server.expect(once(), requestTo(effectiveUrl("PAR-09", ORG_A))).andRespond(withSuccess("""
                {"key":"PAR-09","organization_id":"%s","value":{
                  "level_1":0,"level_10":4500,"level_11":5000,"level_12":5500,
                  "level_2":500,"level_3":1000,"level_4":1500,"level_5":2000,
                  "level_6":2500,"level_7":3000,"level_8":3500,"level_9":4000}}
                """.formatted(ORG_A), MediaType.APPLICATION_JSON));

        List<ParLevel> curve = OrganizationContext.withOrganization(ORG_A, () -> client.levelCurve());

        assertThat(curve).extracting(ParLevel::xpRequired)
                .containsExactly(0, 500, 1000, 1500, 2000, 2500, 3000, 3500, 4000, 4500, 5000, 5500);
        server.verify();
    }

    @Test
    @DisplayName("An empty body is rejected")
    void emptyBodyIsRejected() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A)))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));
    }

    @Test
    @DisplayName("A 200 without value is not cached as a value: it fails for the short window and then retries")
    void aResponseWithoutValueIsNotCachedUntilTheTtl() {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(withSuccess(
                "{\"key\":\"PAR-01\",\"organization_id\":\"" + ORG_A + "\"}", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, () -> client.baseXp()));

        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(OrganizationContext.withOrganization(ORG_A, () -> client.baseXp().easy())).isEqualTo(100);
        server.verify();
    }

    @Test
    @DisplayName("Concurrent calls for the same organization and key ask Backoffice once")
    void concurrentCallsLoadTheValueOnce() throws Exception {
        server.expect(once(), requestTo(effectiveUrl("PAR-01", ORG_A))).andRespond(par01(ORG_A, 100, 250, 500));
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ParBaseXp>> results = new ArrayList<>();
        try {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return OrganizationContext.withOrganization(ORG_A, () -> client.baseXp());
                }));
            }
            start.countDown();
            for (Future<ParBaseXp> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(new ParBaseXp(100, 250, 500));
            }
        } finally {
            pool.shutdownNow();
        }
        server.verify();
    }

    @Test
    @DisplayName("Without a service token Backoffice is not called and the read fails closed")
    void missingTokenFailsClosed() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer silent = MockRestServiceServer.bindTo(builder).build();
        TechnicalTokenProvider unavailable = target -> {
            throw new TechnicalTokenUnavailableException("no token");
        };
        HttpParCatalogClient failing = new HttpParCatalogClient(builder, properties(), new ObjectMapper(),
                unavailable, clock::get);

        assertThatExceptionOfType(ParUnavailableException.class)
                .isThrownBy(() -> OrganizationContext.withOrganization(ORG_A, failing::baseXp));

        silent.verify();
    }

    private static org.springframework.test.web.client.ExpectedCount times2() {
        return org.springframework.test.web.client.ExpectedCount.times(2);
    }

    private static String effectiveUrl(String key, UUID organizationId) {
        return BASE_URL + PARAMETERS_PATH + "/" + key + "/effective?organization_id=" + organizationId;
    }

    private static org.springframework.test.web.client.ResponseCreator par01(UUID organizationId, int easy,
                                                                             int medium, int hard) {
        return withSuccess("""
                {"key":"PAR-01","organization_id":"%s","value":{"easy":%d,"medium":%d,"hard":%d},"version":1}
                """.formatted(organizationId, easy, medium, hard), MediaType.APPLICATION_JSON);
    }

    private static ParCatalogProperties properties() {
        return new ParCatalogProperties(BASE_URL, PARAMETERS_PATH, Duration.ofSeconds(30), FAILURE_TTL,
                50, AUDIENCE, SCOPE, Duration.ofSeconds(2));
    }
}
