package com.utn.tpi.roadmap.clients.users;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Contract, batching, caching and tenant isolation regressions for issue #473. */
class BatchUserProfilesClientTest {

    private static final UUID ORG = new UUID(0, 1);
    private static final UUID OTHER_ORG = new UUID(0, 2);
    private static final UUID ANA = new UUID(1, 1);
    private static final UUID BETO = new UUID(1, 2);
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final Duration MISSING_TTL = Duration.ofMinutes(5);
    private static final Duration FAILURE_TTL = Duration.ofSeconds(30);
    private static final Duration BUDGET = Duration.ofSeconds(5);
    private final AtomicLong clock = new AtomicLong();
    private final List<String> scopes = new ArrayList<>();
    private MockRestServiceServer server;
    private HttpUserProfilesClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpUserProfilesClient(builder, properties(), target -> {
            scopes.add(target.scope());
            assertThat(target.audience()).isEqualTo("users-service");
            return "batch-token";
        }, clock::get);
    }

    @Test
    void sendsSnakeCaseBodyOrganizationAndDedicatedScope() {
        server.expect(requestTo(url(ORG))).andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer batch-token"))
                .andExpect(content().json("{\"user_ids\":[\"" + ANA + "\",\"" + BETO + "\"]}"))
                .andRespond(withSuccess("[" + row(BETO) + "," + row(ANA) + "]", MediaType.APPLICATION_JSON));
        Map<UUID, UserProfile> result = lookup(List.of(ANA, BETO));
        assertThat(result).containsOnlyKeys(ANA, BETO);
        assertThat(result.get(ANA)).isEqualTo(new UserProfile(ANA, "Ana", "Sosa", null, "https://cdn/avatar"));
        assertThat(scopes).containsExactly("users.profile.mini.read");
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 199, 200, 201, 400, 401})
    void boundsBatchesAndDeduplicatesBeforePartitioning(int size) {
        List<UUID> ids = ids(size);
        for (int offset = 0; offset < size; offset += 200) {
            List<UUID> batch = ids.subList(offset, Math.min(offset + 200, size));
            String body = "{\"user_ids\":[" + String.join(",", batch.stream().map(id -> "\"" + id + "\"").toList()) + "]}";
            server.expect(requestTo(url(ORG))).andExpect(content().json(body))
                    .andRespond(withSuccess(rows(batch), MediaType.APPLICATION_JSON));
        }
        List<UUID> repeated = new ArrayList<>(ids);
        repeated.addAll(ids);
        assertThat(lookup(repeated)).hasSize(size);
        assertThat(lookup(ids)).hasSize(size);
        assertThat(scopes).hasSize((size + 199) / 200);
        server.verify();
    }

    @Test
    void emptyInputAndMissingOrganizationMakeNoRequest() {
        assertThat(lookup(List.of())).isEmpty();
        assertThat(client.profilesOf(List.of(ANA))).isEmpty();
        assertThat(scopes).isEmpty();
        server.verify();
    }

    @Test
    void explicitNotFoundExpiresBeforeFoundProfiles() {
        expect("[" + absent(ANA) + "," + row(BETO) + "]");
        expect("[" + row(ANA) + "]");
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(BETO);
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(BETO);
        clock.addAndGet(MISSING_TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(ANA, BETO);
        server.verify();
    }

    @Test
    void foundProfilesExpireBeforeSignedAvatarUrls() {
        expect(rows(List.of(ANA)));
        expect(rows(List.of(ANA)));
        lookup(List.of(ANA));
        clock.addAndGet(TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA))).containsOnlyKeys(ANA);
        server.verify();
    }

    @Test
    void incompleteProfileDoesNotHideOtherStudents() {
        expect("[" + row(ANA).replace("\"Sosa\"", "\"\"") + "," + row(BETO) + "]");
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(BETO);
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(BETO);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 429, 500, 503})
    void failuresBackOffWithoutNegativeCaching(int status) {
        expect(rows(List.of(ANA)));
        server.expect(requestTo(url(ORG))).andRespond(withStatus(HttpStatus.valueOf(status)));
        expect(rows(List.of(BETO)));
        lookup(List.of(ANA));
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(ANA);
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(ANA);
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(ANA, BETO);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "{\"data\":[]}", "[null]", "[{}]", "garbage"})
    void malformedResponsesAreRetriedAfterFailureTtl(String response) {
        expect(response);
        expect(rows(List.of(ANA)));
        assertThat(lookup(List.of(ANA))).isEmpty();
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA))).containsOnlyKeys(ANA);
        server.verify();
    }

    @Test
    void foreignAndDuplicateRowsCannotPolluteCache() {
        expect("[" + row(BETO) + "]");
        expect("[" + row(ANA) + "," + row(ANA) + "]");
        expect(rows(List.of(ANA, BETO)));
        assertThat(lookup(List.of(ANA))).isEmpty();
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA, BETO))).isEmpty();
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());
        assertThat(lookup(List.of(ANA, BETO))).hasSize(2);
        server.verify();
    }

    @Test
    void budgetStopsBetweenBatchesAndKeepsCompletedBatch() {
        List<UUID> ids = ids(201);
        server.expect(requestTo(url(ORG))).andRespond(request -> {
            clock.addAndGet(BUDGET.plusSeconds(1).toNanos());
            return withSuccess(rows(ids.subList(0, 200)), MediaType.APPLICATION_JSON).createResponse(request);
        });
        expect(rows(ids.subList(200, 201)));
        assertThat(lookup(ids)).hasSize(200);
        assertThat(lookup(ids)).hasSize(201);
        server.verify();
    }

    @Test
    void failureInLaterBatchPreservesSuccessfulEarlierBatch() {
        List<UUID> ids = ids(201);
        expect(rows(ids.subList(0, 200)));
        server.expect(requestTo(url(ORG))).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(lookup(ids)).hasSize(200);
        assertThat(lookup(ids)).hasSize(200);
        server.verify();
    }

    @Test
    void organizationsDoNotShareFoundMissingOrFailures() {
        expect("[" + row(ANA) + "," + absent(BETO) + "]");
        server.expect(requestTo(url(OTHER_ORG))).andRespond(withSuccess(
                "[" + absent(ANA) + "," + row(BETO) + "]", MediaType.APPLICATION_JSON));
        UUID third = new UUID(1, 3);
        server.expect(requestTo(url(ORG))).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(url(OTHER_ORG))).andRespond(withSuccess(rows(List.of(third)), MediaType.APPLICATION_JSON));
        assertThat(lookup(List.of(ANA, BETO))).containsOnlyKeys(ANA);
        assertThat(OrganizationContext.withOrganization(OTHER_ORG,
                () -> client.profilesOf(List.of(ANA, BETO)))).containsOnlyKeys(BETO);
        lookup(List.of(third));
        assertThat(OrganizationContext.withOrganization(OTHER_ORG,
                () -> client.profilesOf(List.of(third)))).containsOnlyKeys(third);
        server.verify();
    }

    @Test
    void unavailableTokenDoesNotCallUsers() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpUserProfilesClient noToken = new HttpUserProfilesClient(builder, properties(), target -> {
            throw new TechnicalTokenUnavailableException("Unavailable");
        }, clock::get);
        assertThat(OrganizationContext.withOrganization(ORG, () -> noToken.profilesOf(List.of(ANA)))).isEmpty();
        untouched.verify();
    }

    private Map<UUID, UserProfile> lookup(List<UUID> ids) {
        return OrganizationContext.withOrganization(ORG, () -> client.profilesOf(ids));
    }

    private void expect(String body) {
        server.expect(requestTo(url(ORG))).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static String url(UUID organization) {
        return "http://gateway/api/users/profile/mini/by-ids?organization_id=" + organization;
    }

    private static List<UUID> ids(int size) {
        return IntStream.range(0, size).mapToObj(index -> new UUID(2, index)).toList();
    }

    private static String rows(List<UUID> ids) {
        return "[" + String.join(",", ids.stream().map(BatchUserProfilesClientTest::row).toList()) + "]";
    }

    private static String row(UUID id) {
        return "{\"id\":\"" + id + "\",\"found\":true,\"first_names\":\"Ana\",\"last_names\":\"Sosa\","
                + "\"github_username\":\"ana\",\"avatar_url\":\"https://cdn/avatar\"}";
    }

    private static String absent(UUID id) {
        return "{\"id\":\"" + id + "\",\"found\":false}";
    }

    private static UserProfilesProperties properties() {
        return new UserProfilesProperties("http://gateway", "/api/users/profile/{userId}", Duration.ofSeconds(2),
                new UserProfilesProperties.Token("users-service", "users.profile.read", "users.legajo.read"),
                new UserProfilesProperties.Cache(TTL, MISSING_TTL, 5000, BUDGET, FAILURE_TTL), ClientMode.HTTP);
    }
}
